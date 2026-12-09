package com.toefly.classroom.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toefly.classroom.application.port.in.DependencyUnavailableException;
import com.toefly.classroom.application.port.out.TutorSeatsPort;
import com.toefly.common.test.ApicurioTestcontainersConfiguration;
import com.toefly.common.test.JwtFixtures;
import com.toefly.common.test.KafkaTestcontainersConfiguration;
import com.toefly.common.test.OutboxAssertions;
import com.toefly.common.test.PostgresTestcontainersConfiguration;
import com.toefly.common.test.contract.ContractCoverage;
import com.toefly.common.test.contract.ContractTests;
import com.toefly.common.test.contract.OutboxMessageReceiver;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * classroom-service against PostgreSQL (outbox) with Kafka and Apicurio for the event serializer; billing-service is a
 * fake of its port (the HTTP adapter has its own WireMock test). Covers the demo DoD of stage 10: invitation by code,
 * joining, the roster, comments on an essay, leaving, and the rule that a tutor reaches only their own students.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    ClassroomComponentIT.Fakes.class
})
class ClassroomComponentIT {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String ENROLLED = "toefly.classroom.student-enrolled.v1";
    static final String UNENROLLED = "toefly.classroom.student-unenrolled.v1";
    static final String COMMENT_ADDED = "toefly.classroom.comment-added.v1";

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        static final FakeSeats SEATS = new FakeSeats();

        @Bean
        @Primary
        TutorSeatsPort fakeSeats() {
            return SEATS;
        }
    }

    /** billing-service answers with the plan of the tutor, or is down. */
    static final class FakeSeats implements TutorSeatsPort {
        volatile boolean down;

        @Override
        public Seats seats(UUID tutorId) {
            if (down) {
                throw new DependencyUnavailableException("billing-service", new IllegalStateException("down"));
            }
            return new Seats(30, 0, 30);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @MockitoBean
    JwtDecoder jwtDecoder;

    UUID tutor;
    UUID student;

    @BeforeEach
    void setUp() {
        Fakes.SEATS.down = false;
        tutor = UUID.randomUUID();
        student = UUID.randomUUID();
    }

    // ---- invitation and joining ----

    @Test
    @DisplayName("AC-22.02.1, AC-22.03.2: a tutor with a plan invites by code; the learner joins; student-enrolled")
    void tutorInvitesAndLearnerJoins() throws Exception {
        mvc.perform(get("/api/v1/tutor-profile").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.displayName").value("Anna K."))
                .andExpect(jsonPath("$.workspace.state").value("NONE"));
        mvc.perform(post("/api/v1/invitations")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ENTITLEMENT_REQUIRED"));

        activate(tutor, 10);
        mvc.perform(
                        put("/api/v1/tutor-profile")
                                .with(user(tutor, "Anna K.", "TUTOR"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"displayName\":\"Anna Kowalska\",\"bio\":\"TOEFL coach\",\"timezone\":\"Europe/Warsaw\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"0\""))
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.workspace.state").value("ACTIVE"))
                .andExpect(jsonPath("$.workspace.seatLimit").value(10));
        mvc.perform(put("/api/v1/tutor-profile")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Anna K.\"}"))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(put("/api/v1/tutor-profile")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\":\"Anna Kowalska\",\"bio\":\"TOEFL coach\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""));

        UUID key = UUID.randomUUID();
        JsonNode invitation = invite(tutor, key, null);
        String code = invitation.path("code").asString();
        assertThat(code).matches("[A-HJ-NP-Z2-9]{8}");
        assertThat(invitation.path("url").asString())
                .endsWith("/join/" + invitation.path("token").asString());
        assertThat(invitation.path("maxUses").asInt()).isEqualTo(10);
        assertThat(invitation.path("status").asString()).isEqualTo("PENDING");
        mvc.perform(post("/api/v1/invitations")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("Idempotency-Key", key))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.invitationId")
                        .value(invitation.path("invitationId").asString()));

        mvc.perform(get("/api/v1/invitations/" + code + "/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tutorName").value("Anna Kowalska"))
                .andExpect(jsonPath("$.tutorBio").value("TOEFL coach"))
                .andExpect(jsonPath("$.valid").value(true))
                .andExpect(jsonPath("$.scopes.length()").value(7))
                .andExpect(jsonPath("$.hiddenFromTutor[0]").value("TUTOR_CHAT"));

        String typed =
                code.substring(0, 4).toLowerCase() + "-" + code.substring(4).toLowerCase();
        JsonNode enrollment = accept(student, typed, false)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.tutorName").value("Anna Kowalska"))
                .andReturn()
                .getResponse()
                .getContentAsString()
                .transform(JSON::readTree);
        var event = OutboxAssertions.published(jdbc, ENROLLED).stream()
                .filter(published -> published.partitionKey().equals(student.toString()))
                .toList();
        assertThat(event).hasSize(1);

        mvc.perform(get("/api/v1/students").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].displayName").value("Maria P."))
                .andExpect(jsonPath("$.items[0].email").value("maria@example.com"))
                .andExpect(jsonPath("$.seatsUsed").value(1))
                .andExpect(jsonPath("$.seatLimit").value(10));
        mvc.perform(get("/api/v1/students/" + student).with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentId")
                        .value(enrollment.path("enrollmentId").asString()));
        mvc.perform(get("/api/v1/enrollments").with(learner(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.items[0].tutorName").value("Anna Kowalska"));
        mvc.perform(get("/internal/v1/tutors/" + tutor + "/enrollments")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].studentId").value(student.toString()));
        mvc.perform(get("/api/v1/invitations").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].usesCount").value(1));
    }

    @Test
    @DisplayName("AC-22.02.2, AC-22.03.4: a revoked invitation is no longer valid; joined learners stay")
    void revokedInvitation() throws Exception {
        activate(tutor, 10);
        JsonNode invitation = invite(tutor, UUID.randomUUID(), 5);
        String code = invitation.path("code").asString();
        accept(student, code, false).andExpect(status().isCreated());

        mvc.perform(delete("/api/v1/invitations/"
                                + invitation.path("invitationId").asString())
                        .with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/invitations/" + code + "/preview"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
        accept(UUID.randomUUID(), code, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVITATION_EXPIRED"));
        mvc.perform(get("/api/v1/students").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(jsonPath("$.items.length()").value(1));
    }

    @Test
    @DisplayName("AC-22.04.1, docs/04 §3.13: no free seat refuses the join; without billing-service it fails closed")
    void seatsAndBilling() throws Exception {
        activate(tutor, 1);
        String code = invite(tutor, UUID.randomUUID(), 5).path("code").asString();
        accept(student, code, false).andExpect(status().isCreated());

        accept(UUID.randomUUID(), code, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_LIMIT_REACHED"));
        mvc.perform(post("/api/v1/invitations")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEAT_LIMIT_REACHED"));

        activate(tutor, 10);
        Fakes.SEATS.down = true;
        accept(UUID.randomUUID(), code, false)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"))
                .andExpect(jsonPath("$.dependency").value("billing-service"));
    }

    @Test
    @DisplayName("AC-22.03.3: one tutor at a time; with consent the learner leaves the old tutor for the new one")
    void oneTutorAtATime() throws Exception {
        UUID other = UUID.randomUUID();
        activate(tutor, 10);
        activate(other, 10);
        accept(student, invite(tutor, UUID.randomUUID(), null).path("code").asString(), false)
                .andExpect(status().isCreated());
        String code = invite(other, UUID.randomUUID(), null).path("code").asString();

        accept(student, code, false)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_ENROLLED"))
                .andExpect(jsonPath("$.currentTutorName").value("Anna K."));
        accept(student, code, true).andExpect(status().isCreated());

        assertThat(OutboxAssertions.published(jdbc, UNENROLLED).stream()
                        .filter(event -> event.partitionKey().equals(student.toString())))
                .hasSize(1);
        mvc.perform(get("/api/v1/students/" + student).with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/students/" + student).with(user(other, "Ben O.", "TUTOR")))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("AC-22.02.4: 10 wrong codes in 10 minutes lock the code input of the account")
    void wrongCodesLockTheInput() throws Exception {
        activate(tutor, 10);
        String code = invite(tutor, UUID.randomUUID(), null).path("code").asString();
        for (int i = 0; i < 10; i++) {
            accept(student, "ZZZZZZZZ", false).andExpect(status().isNotFound());
        }

        accept(student, code, false)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.code").value("CODE_ATTEMPTS_EXCEEDED"));
    }

    @Test
    @DisplayName("AC-22.03.7: a tutor account (every account is also a STUDENT) cannot join as a learner")
    void tutorCannotJoin() throws Exception {
        UUID other = UUID.randomUUID();
        activate(tutor, 10);
        String code = invite(tutor, UUID.randomUUID(), null).path("code").asString();

        accept(other, code, false, "STUDENT", "TUTOR")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TUTOR_CANNOT_JOIN"));
    }

    // ---- comments ----

    @Test
    @DisplayName("AC-25.01.1–25.01.4: the tutor comments on an essay range; the learner answers; comment-added")
    void commentsOnAnEssay() throws Exception {
        UUID submissionVersion = join();

        JsonNode thread = body(mvc.perform(post("/api/v1/comment-threads")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(JSON.writeValueAsString(Map.of(
                                "targetType", "SUBMISSION_VERSION",
                                "targetId", submissionVersion.toString(),
                                "studentId", student.toString(),
                                "anchor", Map.of("start", 12, "end", 40, "quote", "remote work is better"),
                                "body", "Give an example here: <b>why</b>?"))))
                .andExpect(status().isCreated()));
        String threadId = thread.path("threadId").asString();
        assertThat(thread.path("comments").get(0).path("authorRole").asString()).isEqualTo("TUTOR");
        assertThat(thread.path("comments").get(0).path("body").asString())
                .isEqualTo("Give an example here: <b>why</b>?");

        mvc.perform(get("/api/v1/comment-threads")
                        .with(learner(student))
                        .param("targetType", "SUBMISSION_VERSION")
                        .param("targetId", submissionVersion.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].anchor.start").value(12))
                .andExpect(jsonPath("$.items[0].comments[0].authorName").value("Anna K."));
        mvc.perform(post("/api/v1/comment-threads/" + threadId + "/comments")
                        .with(learner(student))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"For example, I save two hours a day.\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.authorRole").value("STUDENT"))
                .andExpect(jsonPath("$.authorName").value("Maria P."));
        mvc.perform(patch("/api/v1/comment-threads/" + threadId)
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolved\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resolved").value(true))
                .andExpect(jsonPath("$.comments.length()").value(2));

        assertThat(OutboxAssertions.published(jdbc, COMMENT_ADDED).stream()
                        .filter(event -> event.partitionKey().equals(student.toString())))
                .hasSize(2);
    }

    @Test
    @DisplayName("AC-26.02.1, AC-26.02.4, INV-CLS-06: after leaving the tutor gets 403; the learner keeps the threads")
    void leavingEndsTheTutorsAccess() throws Exception {
        UUID submissionVersion = join();
        String threadId = body(mvc.perform(post("/api/v1/comment-threads")
                                .with(user(tutor, "Anna K.", "TUTOR"))
                                .header("Idempotency-Key", UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(threadRequest(submissionVersion, student)))
                        .andExpect(status().isCreated()))
                .path("threadId")
                .asString();
        String enrollmentId = body(mvc.perform(get("/api/v1/enrollments").with(learner(student))))
                .path("items")
                .get(0)
                .path("enrollmentId")
                .asString();

        mvc.perform(delete("/api/v1/enrollments/" + enrollmentId).with(learner(student)))
                .andExpect(status().isNoContent());

        assertThat(OutboxAssertions.published(jdbc, UNENROLLED).stream()
                        .filter(event -> event.partitionKey().equals(student.toString())))
                .hasSize(1);
        mvc.perform(get("/api/v1/students/" + student).with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_YOUR_STUDENT"));
        mvc.perform(get("/api/v1/comment-threads")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .param("targetType", "SUBMISSION_VERSION")
                        .param("targetId", submissionVersion.toString())
                        .param("studentId", student.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/students").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/comment-threads")
                        .with(learner(student))
                        .param("targetType", "SUBMISSION_VERSION")
                        .param("targetId", submissionVersion.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(post("/api/v1/comment-threads/" + threadId + "/comments")
                        .with(learner(student))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Are you there?\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TUTORING_ENDED"));
        mvc.perform(post("/api/v1/comment-threads")
                        .with(learner(student))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(threadRequest(submissionVersion, null)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_TUTOR"));
    }

    // ---- a tutor reaches only their own students ----

    @Test
    @DisplayName("AC-22.06.5, INV-CLS-05: another tutor gets 403 or 404 on every operation with the learner")
    void anotherTutorSeesNothing() throws Exception {
        UUID submissionVersion = join();
        String threadId = body(mvc.perform(post("/api/v1/comment-threads")
                                .with(user(tutor, "Anna K.", "TUTOR"))
                                .header("Idempotency-Key", UUID.randomUUID())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(threadRequest(submissionVersion, student)))
                        .andExpect(status().isCreated()))
                .path("threadId")
                .asString();
        String enrollmentId = body(mvc.perform(
                        get("/api/v1/students/" + student).with(user(tutor, "Anna K.", "TUTOR"))))
                .path("enrollmentId")
                .asString();
        String invitationId = body(mvc.perform(get("/api/v1/invitations").with(user(tutor, "Anna K.", "TUTOR"))))
                .path("items")
                .get(0)
                .path("invitationId")
                .asString();
        UUID stranger = UUID.randomUUID();
        activate(stranger, 10);
        var other = user(stranger, "Eve S.", "TUTOR");

        mvc.perform(get("/api/v1/students").with(other))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/students/" + student).with(user(stranger, "Eve S.", "TUTOR")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_YOUR_STUDENT"));
        mvc.perform(get("/api/v1/comment-threads")
                        .with(user(stranger, "Eve S.", "TUTOR"))
                        .param("targetType", "SUBMISSION_VERSION")
                        .param("targetId", submissionVersion.toString())
                        .param("studentId", student.toString()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/comment-threads")
                        .with(user(stranger, "Eve S.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(threadRequest(submissionVersion, student)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/comment-threads/" + threadId + "/comments")
                        .with(user(stranger, "Eve S.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\"Hello\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/v1/comment-threads/" + threadId)
                        .with(user(stranger, "Eve S.", "TUTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"resolved\":true}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/enrollments/" + enrollmentId).with(user(stranger, "Eve S.", "TUTOR")))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/invitations/" + invitationId).with(user(stranger, "Eve S.", "TUTOR")))
                .andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT count(*) FROM enrollment WHERE student_id = :s AND status = 'ACTIVE'")
                        .param("s", student)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Roles: learners do not reach tutor operations; user tokens do not reach /internal")
    void roles() throws Exception {
        mvc.perform(get("/api/v1/students").with(learner(student))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/tutor-profile").with(learner(student))).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/invitations").with(learner(student)).header("Idempotency-Key", UUID.randomUUID()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/enrollments").with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isForbidden());
        mvc.perform(put("/internal/v1/tutors/" + tutor + "/workspace")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"state\":\"ACTIVE\",\"seatLimit\":30}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/internal/v1/users/" + student + "/export").with(learner(student)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/students")).andExpect(status().isUnauthorized());
    }

    // ---- helpers ----

    /** The tutor has a workspace and an invitation; the learner joined. Returns a submission version id. */
    // ---- producer contracts (ADR-0031) ----

    static final Path CONTRACTS = Path.of("src/test/resources/contracts");

    @Value("${toefly.events.registry-url}")
    String registryUrl;

    @TestFactory
    @DisplayName("ADR-0031: classroom events fulfil the contracts of notification-service")
    Stream<DynamicTest> eventContracts() {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        return ContractTests.messages(CONTRACTS, this, receiver).onClose(receiver::close);
    }

    @Test
    @DisplayName("docs/11 §8.5: every classroom topic has a message contract")
    void contractsCoverTopics() {
        ContractCoverage.assertMessagesCover(CONTRACTS, List.of(ENROLLED, UNENROLLED, COMMENT_ADDED));
    }

    void studentEnrolled() throws Exception {
        tutor = UUID.randomUUID();
        student = UUID.randomUUID();
        join();
    }

    void studentUnenrolled() throws Exception {
        studentEnrolled();
        String enrollmentId = body(mvc.perform(get("/api/v1/enrollments").with(learner(student))))
                .path("items")
                .get(0)
                .path("enrollmentId")
                .asString();
        mvc.perform(delete("/api/v1/enrollments/" + enrollmentId).with(user(tutor, "Anna K.", "TUTOR")))
                .andExpect(status().isNoContent());
    }

    void commentAdded() throws Exception {
        studentEnrolled();
        mvc.perform(post("/api/v1/comment-threads")
                        .with(user(tutor, "Anna K.", "TUTOR"))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(threadRequest(UUID.randomUUID(), student)))
                .andExpect(status().isCreated());
    }

    UUID join() throws Exception {
        activate(tutor, 10);
        accept(student, invite(tutor, UUID.randomUUID(), null).path("code").asString(), false)
                .andExpect(status().isCreated());
        return UUID.randomUUID();
    }

    void activate(UUID tutorId, int seats) throws Exception {
        mvc.perform(put("/internal/v1/tutors/" + tutorId + "/workspace")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"state\":\"ACTIVE\",\"seatLimit\":" + seats + ",\"planTierCode\":\"TUTOR\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.seatLimit").value(seats));
    }

    JsonNode invite(UUID tutorId, UUID key, Integer maxUses) throws Exception {
        var request = post("/api/v1/invitations")
                .with(user(tutorId, "Anna K.", "TUTOR"))
                .header("Idempotency-Key", key);
        if (maxUses != null) {
            request.contentType(MediaType.APPLICATION_JSON).content("{\"maxUses\":" + maxUses + "}");
        }
        return body(mvc.perform(request).andExpect(status().isCreated()));
    }

    ResultActions accept(UUID learner, String code, boolean replace, String... roles) throws Exception {
        String[] granted = roles.length == 0 ? new String[] {"STUDENT"} : roles;
        return mvc.perform(post("/api/v1/invitations/" + code + "/acceptance")
                .with(user(learner, "Maria P.", granted))
                .header("Idempotency-Key", UUID.randomUUID())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"replaceCurrentTutor\":" + replace + "}"));
    }

    static String threadRequest(UUID target, UUID studentId) {
        var request = new java.util.LinkedHashMap<String, Object>();
        request.put("targetType", "SUBMISSION_VERSION");
        request.put("targetId", target.toString());
        if (studentId != null) {
            request.put("studentId", studentId.toString());
        }
        request.put("body", "Check this paragraph.");
        return JSON.writeValueAsString(request);
    }

    static JwtRequestPostProcessor learner(UUID id) {
        return user(id, "Maria P.", "STUDENT");
    }

    /** A Keycloak-shaped token with the name and email claims the other side sees. */
    static JwtRequestPostProcessor user(UUID id, String name, String... roles) {
        Instant issued = Instant.parse("2026-12-01T09:00:00Z");
        Jwt token = Jwt.withTokenValue("test-token-" + id)
                .header("alg", "RS256")
                .issuer(JwtFixtures.ISSUER)
                .subject(id.toString())
                .issuedAt(issued)
                .expiresAt(issued.plusSeconds(900))
                .claim("name", name)
                .claim("email", "maria@example.com")
                .claim("realm_access", Map.of("roles", List.of(roles)))
                .build();
        return jwt().jwt(token)
                .authorities(Arrays.stream(roles)
                        .<GrantedAuthority>map(role -> new SimpleGrantedAuthority("ROLE_" + role))
                        .toList());
    }

    static JsonNode body(ResultActions result) throws Exception {
        return JSON.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
