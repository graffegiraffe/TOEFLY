package com.toefly.notification.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toefly.common.events.CloudEventHeaders;
import com.toefly.common.events.EventPayloadSerializer;
import com.toefly.common.test.ApicurioTestcontainersConfiguration;
import com.toefly.common.test.JwtFixtures;
import com.toefly.common.test.KafkaTestcontainersConfiguration;
import com.toefly.common.test.PostgresTestcontainersConfiguration;
import com.toefly.common.test.ToeflyTestImages;
import com.toefly.common.test.contract.Contract;
import com.toefly.common.test.contract.Contracts;
import com.toefly.events.assessment.SubmissionEvaluatedV1;
import com.toefly.events.billing.PaymentFailedV1;
import com.toefly.events.billing.PaymentSucceededV1;
import com.toefly.events.billing.TrialEndingV1;
import com.toefly.events.classroom.CommentAddedV1;
import com.toefly.events.classroom.CommentAuthorRole;
import com.toefly.events.classroom.CommentTargetType;
import com.toefly.events.classroom.EnrollmentEndedBy;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import com.toefly.events.common.PaymentProviderCode;
import com.toefly.events.common.PlanTierCode;
import com.toefly.events.common.Role;
import com.toefly.events.common.Section;
import com.toefly.events.common.SubmissionStatus;
import com.toefly.events.common.TaskType;
import com.toefly.events.common.WeekSection;
import com.toefly.events.common.WeekStatus;
import com.toefly.events.common.WeekTaskKind;
import com.toefly.events.mockexam.ExamCompletedV1;
import com.toefly.events.mockexam.ExamKind;
import com.toefly.events.planning.PublishedWeekTaskV1;
import com.toefly.events.planning.WeekDraftGeneratedV1;
import com.toefly.events.planning.WeekPublishedV1;
import com.toefly.events.planning.WeekRebalancedV1;
import com.toefly.events.planning.WeekTaskCompletedV1;
import com.toefly.events.practice.TimeTrackedV1;
import com.toefly.events.profile.AccountDeletionRequestedV1;
import com.toefly.events.profile.ConsentChangedV1;
import com.toefly.events.profile.OnboardingCompletedV1;
import com.toefly.events.profile.PreferencesUpdatedV1;
import com.toefly.events.profile.ProfileCreatedV1;
import com.toefly.events.tutoragent.ReengagementMessageCreatedV1;
import com.toefly.events.tutoragent.ReengagementSituation;
import com.toefly.events.tutoragent.WeeklyReviewGeneratedV1;
import com.toefly.notification.application.port.in.DeliveryJobsUseCase;
import com.toefly.notification.application.port.out.ContactPort;
import com.toefly.notification.application.port.out.DeliveryUnavailableException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Stream;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * notification-service against PostgreSQL, Kafka with Apicurio and a real Mailpit behind the SMTP adapter;
 * profile-service is a fake of {@link ContactPort} (the HTTP adapter has its own contract test). The clock is moved by
 * hand and the jobs are driven by the test. Covers the DoD of phase 11b: events become in-app notifications and
 * emails, preferences and unsubscribe are respected, quiet hours hold in the zone of the learner.
 */
@SpringBootTest(
        properties = {
            "toefly.notification.jobs.enabled=false",
            "toefly.notification.unsubscribe-secret=component-test-secret-0123456789"
        })
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    NotificationComponentIT.Fakes.class
})
class NotificationComponentIT {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Duration WAIT = Duration.ofSeconds(60);
    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    static final ZoneId TOKYO = ZoneId.of("Asia/Tokyo");
    static final Path APNS = createApnsDir();

    /** Every consumed topic: created before the listeners start, with retry and dead-letter topics. */
    static final List<String> CONSUMED = List.of(
            "toefly.profile.profile-created.v1",
            "toefly.profile.onboarding-completed.v1",
            "toefly.profile.preferences-updated.v1",
            "toefly.profile.consent-changed.v1",
            "toefly.profile.account-deletion-requested.v1",
            "toefly.planning.week-published.v1",
            "toefly.planning.week-draft-generated.v1",
            "toefly.planning.week-rebalanced.v1",
            "toefly.planning.week-task-completed.v1",
            "toefly.practice.time-tracked.v1",
            "toefly.tutor-agent.weekly-review-generated.v1",
            "toefly.tutor-agent.reengagement-message-created.v1",
            "toefly.assessment.submission-evaluated.v1",
            "toefly.mockexam.exam-completed.v1",
            "toefly.classroom.student-enrolled.v1",
            "toefly.classroom.student-unenrolled.v1",
            "toefly.classroom.comment-added.v1",
            "toefly.billing.payment-failed.v1",
            "toefly.billing.payment-succeeded.v1",
            "toefly.billing.trial-ending.v1");

    /** Topics with a contract for notification-service that it does not consume (docs/03 §6.14). */
    static final Set<String> NOT_CONSUMED =
            Set.of("toefly.billing.subscription-activated.v1", "toefly.billing.subscription-canceled.v1");

    static final GenericContainer<?> MAILPIT =
            new GenericContainer<>(ToeflyTestImages.MAILPIT).withExposedPorts(1025, 8025);

    static {
        MAILPIT.start();
    }

    @DynamicPropertySource
    static void mail(DynamicPropertyRegistry registry) {
        registry.add("spring.mail.host", MAILPIT::getHost);
        registry.add("spring.mail.port", () -> MAILPIT.getMappedPort(1025));
        registry.add("toefly.notification.push.apns-dir", APNS::toString);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        static final TestClock CLOCK = new TestClock();
        static final FakeContacts CONTACTS = new FakeContacts();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        @Primary
        ContactPort fakeContacts() {
            return CONTACTS;
        }

        @Bean
        KafkaAdmin.NewTopics consumedTopics() {
            return new KafkaAdmin.NewTopics(CONSUMED.stream()
                    .flatMap(topic -> Stream.of(topic, topic + ".retry", topic + ".dlq"))
                    .map(topic ->
                            TopicBuilder.name(topic).partitions(3).replicas(1).build())
                    .toArray(NewTopic[]::new));
        }
    }

    /** A clock the test moves. */
    static final class TestClock extends Clock {
        volatile Instant now = Instant.parse("2026-12-10T11:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** profile-service: every user has {@code <id>@example.com}; a name if the test gave one; or the service is down. */
    static final class FakeContacts implements ContactPort {
        final Map<UUID, String> names = new ConcurrentHashMap<>();
        volatile boolean down;

        @Override
        public Optional<Contact> contact(UUID userId) {
            if (down) {
                throw new DeliveryUnavailableException("profile-service down", new IllegalStateException());
            }
            return Optional.of(new Contact(userId + "@example.com", names.get(userId), "en"));
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    DeliveryJobsUseCase jobs;

    @Autowired
    EventPayloadSerializer serializer;

    @Autowired
    KafkaContainer kafka;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    @MockitoBean
    JwtDecoder jwtDecoder;

    final HttpClient http = HttpClient.newHttpClient();

    UUID learner;

    @BeforeEach
    void setUp() throws Exception {
        Fakes.CLOCK.now = Instant.parse("2026-12-10T11:00:00Z");
        Fakes.CONTACTS.down = false;
        learner = UUID.randomUUID();
        // Earlier tests leave due rows behind; deliver them before the clock of this test.
        jobs.dispatchDue();
    }

    // ---- events to notifications ----

    @Test
    @DisplayName("AC-19.05.1, AC-19.05.2, AC-19.07.4: week-published gives one in-app notification and one email with "
            + "one-click unsubscribe, also when the event is redelivered")
    void weekPublishedNotifiesOnce() throws Exception {
        Fakes.CONTACTS.names.put(learner, "Maria P.");
        onboard(learner, WARSAW, 30, "19:00");
        WeekPublishedV1 event = weekPublished(learner, 2, LocalDate.of(2026, 12, 10), 12.0, 9.5);
        send("toefly.planning.week-published.v1", event);
        send("toefly.planning.week-published.v1", event);
        awaitProcessed(event.getEventId());

        assertThat(rows(learner, "WEEK_PUBLISHED")).hasSize(2);
        assertThat(jobs.dispatchDue()).isGreaterThanOrEqualTo(2);

        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unreadCount").value(1))
                .andExpect(jsonPath("$.items[0].type").value("WEEK_PUBLISHED"))
                .andExpect(jsonPath("$.items[0].title").value("Week 2 is ready"))
                .andExpect(jsonPath("$.items[0].body").value("2 tasks, about 22 min in total."))
                .andExpect(jsonPath("$.items[0].link").value("/weeks/2"))
                .andExpect(jsonPath("$.items[0].read").value(false));

        JsonNode email = onlyEmail(learner);
        assertThat(email.path("Subject").asString()).isEqualTo("Week 2 is ready");
        JsonNode message = mailpit("/api/v1/message/" + email.path("ID").asString());
        assertThat(message.path("To").get(0).path("Name").asString()).isEqualTo("Maria P.");
        assertThat(message.path("Text").asString())
                .contains("Hi Maria P.,")
                .contains("2 tasks, about 22 min")
                .contains("http://app.toefly.localhost:5173/weeks/2");
        assertThat(message.path("HTML").asString()).contains("TOE<span style=\"color:#04AC6A\">FLY</span>");
        JsonNode headers = mailpit("/api/v1/message/" + email.path("ID").asString() + "/headers");
        assertThat(headers.path("List-Unsubscribe-Post").get(0).asString()).isEqualTo("List-Unsubscribe=One-Click");
        assertThat(headers.path("List-Unsubscribe").get(0).asString())
                .startsWith("<http://api.toefly.localhost:8080/api/v1/notification-unsubscriptions/");
        assertThat(jdbc.sql("SELECT count(*) FROM planned_task WHERE user_id = :user")
                        .param("user", learner)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    @DisplayName(
            "INV-NTF-08: an event older than a day (a replay from the start of the topic) only updates projections")
    void staleEventsDoNotNotify() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        WeekPublishedV1 old = WeekPublishedV1.newBuilder(weekPublished(learner, 1, LocalDate.of(2026, 12, 1), 10, 5))
                .setOccurredAt(Fakes.CLOCK.now.minus(Duration.ofDays(2)))
                .build();
        awaitProcessed(send("toefly.planning.week-published.v1", old));
        assertThat(rows(learner, "WEEK_PUBLISHED")).isEmpty();
        assertThat(jdbc.sql("SELECT count(*) FROM planned_task WHERE user_id = :user")
                        .param("user", learner)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("AC-19.07.2, DoD 11b: quiet hours hold in the zone of the learner; the email waits, in-app does not")
    void quietHoursInTheZoneOfTheLearner() throws Exception {
        onboard(learner, TOKYO, 30, "19:00");
        // 23:30 in Tokyo.
        Fakes.CLOCK.now = Instant.parse("2026-12-10T14:30:00Z");
        UUID eventId = sendEvaluation(learner, UUID.randomUUID());
        awaitProcessed(eventId);
        jobs.dispatchDue();

        assertThat(statusOf(learner, "EVALUATION_READY", "IN_APP")).isEqualTo("SENT");
        assertThat(statusOf(learner, "EVALUATION_READY", "EMAIL")).isEqualTo("DEFERRED");
        assertThat(emails(learner)).isEmpty();
        assertThat(scheduled(learner, "EVALUATION_READY", "EMAIL")).isEqualTo(Instant.parse("2026-12-10T23:00:00Z"));

        Fakes.CLOCK.now = Instant.parse("2026-12-10T22:59:00Z");
        jobs.dispatchDue();
        assertThat(emails(learner)).isEmpty();

        Fakes.CLOCK.now = Instant.parse("2026-12-10T23:00:30Z");
        jobs.dispatchDue();
        assertThat(onlyEmail(learner).path("Subject").asString()).isEqualTo("Your email was checked: 4/5");
    }

    @Test
    @DisplayName("AC-19.07.3: the fourth immediate email of the day goes only in-app; comments come as one summary")
    void dailyLimitAndCommentSummary() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        for (int i = 0; i < 4; i++) {
            awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
        }
        jobs.dispatchDue();
        assertThat(emails(learner)).hasSize(3);
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM notification
                        WHERE user_id = :user AND channel = 'EMAIL' AND status = 'SUPPRESSED' AND reason = 'DAILY_LIMIT'
                        """).param("user", learner).query(Integer.class).single())
                .isEqualTo(1);
        assertThat(count(learner, "EVALUATION_READY", "IN_APP", "SENT")).isEqualTo(4);

        UUID student = UUID.randomUUID();
        UUID tutor = UUID.randomUUID();
        Fakes.CONTACTS.names.put(tutor, "Anna K.");
        onboard(student, WARSAW, 30, "19:00");
        UUID essay = UUID.randomUUID();
        awaitProcessed(sendComment(tutor, student, essay));
        jobs.dispatchDue();
        assertThat(onlyEmail(student).path("Subject").asString()).isEqualTo("Anna K. commented on the essay");

        Fakes.CLOCK.now = Fakes.CLOCK.now.plus(Duration.ofMinutes(10));
        awaitProcessed(sendComment(tutor, student, essay));
        Fakes.CLOCK.now = Fakes.CLOCK.now.plus(Duration.ofMinutes(10));
        awaitProcessed(sendComment(tutor, student, essay));
        jobs.dispatchDue();
        assertThat(emails(student)).hasSize(1);
        assertThat(count(student, "COMMENT_ADDED", "IN_APP", "SENT")).isEqualTo(3);

        Fakes.CLOCK.now = Fakes.CLOCK.now.plus(Duration.ofMinutes(45));
        jobs.dispatchDue();
        assertThat(emails(student))
                .extracting(email -> email.path("Subject").asString())
                .contains("2 new comments, the latest from Anna K.");
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(student)))
                .andExpect(jsonPath("$.items[0].title").value("Anna K. commented"))
                .andExpect(jsonPath("$.items[0].link").value("/review/submissions/" + essay));
    }

    @Test
    @DisplayName("AC-19.03.1, INV-NTF-04: the daily reminder lists the open tasks of today; a met goal stops it")
    void dailyReminder() throws Exception {
        onboard(learner, WARSAW, 20, "19:00");
        LocalDate today = LocalDate.of(2026, 12, 10);
        awaitProcessed(send("toefly.planning.week-published.v1", weekPublished(learner, 1, today, 15.0, 10.0)));
        assertThat(jdbc.sql(
                                "SELECT local_time FROM reminder_schedule WHERE user_id = :user AND kind = 'DAILY_REMINDER'")
                        .param("user", learner)
                        .query(LocalTime.class)
                        .single())
                .isEqualTo(LocalTime.of(19, 0));

        Fakes.CLOCK.now = Instant.parse("2026-12-10T18:00:30Z");
        jobs.fireReminders();
        jobs.dispatchDue();
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.items[?(@.type == 'DAILY_REMINDER')].body")
                        .value("Your plan for today: 2 tasks, about 25 min."));
        assertThat(emails(learner))
                .extracting(email -> email.path("Subject").asString())
                .contains("Your plan for today: 2 tasks");

        // Next day the goal is met before 19:00: no reminder (INV-NTF-04).
        LocalDate tomorrow = today.plusDays(1);
        awaitProcessed(send("toefly.planning.week-published.v1", weekPublished(learner, 2, tomorrow, 15.0, 10.0)));
        awaitProcessed(sendTime(learner, tomorrow, 1300));
        Fakes.CLOCK.now = Instant.parse("2026-12-11T18:00:30Z");
        jobs.fireReminders();
        assertThat(count(learner, "DAILY_REMINDER", "IN_APP", null)).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-19.04.1: a streak at risk gets the streak saver at 22:00 with the shortest task of the day")
    void streakSaver() throws Exception {
        onboard(learner, WARSAW, 20, "19:00");
        LocalDate yesterday = LocalDate.of(2026, 12, 9);
        LocalDate today = LocalDate.of(2026, 12, 10);
        awaitProcessed(sendTime(learner, yesterday, 1500));
        WeekPublishedV1 week = weekPublished(learner, 1, today, 15.0, 6.0);
        awaitProcessed(send("toefly.planning.week-published.v1", week));
        Fakes.CLOCK.now = Instant.parse("2026-12-10T21:00:10Z");
        jobs.fireReminders();
        jobs.dispatchDue();
        UUID shortest = week.getTasks().get(1).getWeekTaskId();
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.items[?(@.type == 'STREAK_SAVER')].title")
                        .value("Your 1-day streak ends at midnight"))
                .andExpect(jsonPath("$.items[?(@.type == 'STREAK_SAVER')].link").value("/tasks/" + shortest));
    }

    @Test
    @DisplayName("AC-19.05.1, INV-NTF-07: the tutor gets enrollment, the draft to approve with a reminder 12 hours "
            + "before auto-publication, and the auto-publication; the learner the end of tutoring")
    void tutorNotifications() throws Exception {
        UUID tutor = UUID.randomUUID();
        Fakes.CONTACTS.names.put(learner, "Maria P.");
        UUID enrollment = UUID.randomUUID();
        awaitProcessed(send(
                "toefly.classroom.student-enrolled.v1",
                StudentEnrolledV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setEnrollmentId(enrollment)
                        .setTutorId(tutor)
                        .setStudentId(learner)
                        .setScopes(List.of())
                        .setEnrolledAt(Fakes.CLOCK.now)
                        .build()));
        UUID weekId = UUID.randomUUID();
        // The repeat 12 hours before lands at 15:00 UTC, outside the quiet hours of the tutor (UTC by default).
        Instant deadline = Fakes.CLOCK.now.plus(Duration.ofHours(40));
        awaitProcessed(send(
                "toefly.planning.week-draft-generated.v1",
                WeekDraftGeneratedV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setWeekId(weekId)
                        .setPlanId(UUID.randomUUID())
                        .setWeekNo(3)
                        .setStatus(WeekStatus.AWAITING_TUTOR_APPROVAL)
                        .setApprovalDeadline(deadline)
                        .setWeakTaskTypes(List.of())
                        .setTaskCount(12)
                        .setEstimatedMinutes(240)
                        .build()));
        assertThat(jdbc.sql("""
                        SELECT count(*) FROM notification
                        WHERE user_id = :tutor AND type = 'WEEK_AWAITING_APPROVAL' AND scheduled_at = :repeat
                        """)
                        .param("tutor", tutor)
                        .param("repeat", java.sql.Timestamp.from(deadline.minus(Duration.ofHours(12))))
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
        jobs.dispatchDue();
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.tutor(tutor)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[?(@.type == 'WEEK_AWAITING_APPROVAL')].title")
                        .value("Week 3 of Maria P. awaits approval"))
                .andExpect(jsonPath("$.items[?(@.type == 'STUDENT_ENROLLED')].title")
                        .value("Maria P. joined your classroom"));

        WeekPublishedV1 published = WeekPublishedV1.newBuilder(
                        weekPublished(learner, 3, LocalDate.of(2026, 12, 12), 10, 5))
                .setWeekId(weekId)
                .setAutoPublished(true)
                .build();
        awaitProcessed(send("toefly.planning.week-published.v1", published));
        assertThat(count(tutor, "WEEK_AWAITING_APPROVAL", null, "SUPPRESSED")).isEqualTo(2);
        jobs.dispatchDue();
        assertThat(count(tutor, "WEEK_AUTO_PUBLISHED", "IN_APP", "SENT")).isEqualTo(1);

        awaitProcessed(send(
                "toefly.classroom.student-unenrolled.v1",
                StudentUnenrolledV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setEnrollmentId(enrollment)
                        .setTutorId(tutor)
                        .setStudentId(learner)
                        .setEndedBy(EnrollmentEndedBy.TUTOR)
                        .setEndedAt(Fakes.CLOCK.now)
                        .build()));
        Fakes.CONTACTS.names.put(tutor, "Anna K.");
        jobs.dispatchDue();
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(
                        jsonPath("$.items[?(@.type == 'STUDENT_LEFT')].title").value("Tutoring with Anna K. has ended"))
                .andExpect(jsonPath("$.items[?(@.type == 'STUDENT_LEFT')].body").value("Your progress is saved."));
        assertThat(jdbc.sql("SELECT count(*) FROM tutor_link WHERE student_id = :user")
                        .param("user", learner)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    @Test
    @DisplayName("AC-27.06.1, AC-27.07.1: payment emails are transactional: no unsubscribe link, even in quiet hours")
    void paymentEmails() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        Fakes.CLOCK.now = Instant.parse("2026-12-10T23:30:00Z");
        awaitProcessed(send(
                "toefly.billing.payment-failed.v1",
                PaymentFailedV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setPlanTierCode(PlanTierCode.STUDENT_PRO)
                        .setProvider(PaymentProviderCode.STRIPE)
                        .setReason("generic_decline")
                        .setMessage("Your card was declined.")
                        .build()));
        jobs.dispatchDue();
        JsonNode email = onlyEmail(learner);
        assertThat(email.path("Subject").asString()).isEqualTo("Payment failed");
        JsonNode headers = mailpit("/api/v1/message/" + email.path("ID").asString() + "/headers");
        assertThat(headers.has("List-Unsubscribe")).isFalse();
        mvc.perform(get("/api/v1/notification-preferences").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.types[?(@.type == 'PAYMENT_FAILED')]").isEmpty());
    }

    // ---- REST ----

    @Test
    @DisplayName("US-19.08, AC-19.08.1: the feed pages newest first, marks one and all as read, hides others' items")
    void feed() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        for (int i = 0; i < 3; i++) {
            Fakes.CLOCK.now = Fakes.CLOCK.now.plusSeconds(60);
            awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
            jobs.dispatchDue();
        }
        JsonNode first = body(
                mvc.perform(get("/api/v1/notifications").param("limit", "2").with(JwtFixtures.student(learner)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(2))
                        .andExpect(jsonPath("$.unreadCount").value(3))
                        .andExpect(jsonPath("$.page.hasMore").value(true))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        String cursor = first.path("page").path("nextCursor").asString();
        mvc.perform(get("/api/v1/notifications")
                        .param("limit", "2")
                        .param("cursor", cursor)
                        .with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page.hasMore").value(false));
        mvc.perform(get("/api/v1/notifications").param("cursor", "bogus").with(JwtFixtures.student(learner)))
                .andExpect(status().isBadRequest());

        String id = first.path("items").get(0).path("notificationId").asString();
        mvc.perform(post("/api/v1/notifications/" + id + "/read").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/notifications/" + id + "/read").with(JwtFixtures.student(learner)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/notifications").param("unreadOnly", "true").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.unreadCount").value(2));
        mvc.perform(post("/api/v1/notifications/read-all").with(JwtFixtures.student(learner)))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.unreadCount").value(0))
                .andExpect(jsonPath("$.items[0].read").value(true))
                .andExpect(jsonPath("$.items[0].readAt").isNotEmpty());
        mvc.perform(get("/api/v1/notifications")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("AC-19.07.1: settings list the types of the roles; a change needs If-Match, switches the email off "
            + "and moves the reminder")
    void preferences() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        JsonNode settings =
                body(mvc.perform(get("/api/v1/notification-preferences").with(JwtFixtures.student(learner)))
                        .andExpect(status().isOk())
                        .andExpect(header().string("ETag", "\"0\""))
                        .andExpect(jsonPath("$.reminderTime").value("19:00"))
                        .andExpect(jsonPath("$.quietHours.start").value("23:00"))
                        .andExpect(jsonPath("$.quietHours.end").value("08:00"))
                        .andExpect(jsonPath("$.timezone").value("Europe/Warsaw"))
                        .andExpect(jsonPath("$.hasPushDevice").value(false))
                        .andExpect(jsonPath("$.types[?(@.type == 'WEEK_AWAITING_APPROVAL')]")
                                .isEmpty())
                        .andExpect(jsonPath("$.types[?(@.type == 'DAILY_REMINDER')].channels.email")
                                .value(true))
                        .andReturn()
                        .getResponse()
                        .getContentAsString());
        mvc.perform(get("/api/v1/notification-preferences").with(JwtFixtures.withRoles(learner, "STUDENT", "TUTOR")))
                .andExpect(jsonPath("$.types[?(@.type == 'WEEK_AWAITING_APPROVAL')]")
                        .isNotEmpty());

        String change = """
                {"types":[{"type":"WEEK_PUBLISHED","channels":{"email":false,"push":true,"inApp":true}}],
                 "reminderTime":"07:30","quietHours":{"start":"22:00","end":"07:00"}}
                """;
        mvc.perform(put("/api/v1/notification-preferences")
                        .with(JwtFixtures.student(learner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(change))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(put("/api/v1/notification-preferences")
                        .with(JwtFixtures.student(learner))
                        .header("If-Match", "\"7\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(change))
                .andExpect(status().isPreconditionFailed());
        mvc.perform(put("/api/v1/notification-preferences")
                        .with(JwtFixtures.student(learner))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(change.replace("07:30", "7.30")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/notification-preferences")
                        .with(JwtFixtures.student(learner))
                        .header("If-Match", "\"0\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(change))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(jsonPath("$.reminderTime").value("07:30"))
                .andExpect(jsonPath("$.quietHours.start").value("22:00"))
                .andExpect(jsonPath("$.types[?(@.type == 'WEEK_PUBLISHED')].channels.email")
                        .value(false));
        assertThat(settings.path("types").size()).isGreaterThan(5);
        assertThat(jdbc.sql("""
                        SELECT next_fire_at FROM reminder_schedule WHERE user_id = :user AND kind = 'DAILY_REMINDER'
                        """).param("user", learner).query(Instant.class).single())
                .isEqualTo(Instant.parse("2026-12-11T06:30:00Z"));

        awaitProcessed(
                send("toefly.planning.week-published.v1", weekPublished(learner, 4, LocalDate.of(2026, 12, 10), 5, 5)));
        jobs.dispatchDue();
        assertThat(statusOf(learner, "WEEK_PUBLISHED", "EMAIL")).isEqualTo("SUPPRESSED");
        assertThat(statusOf(learner, "WEEK_PUBLISHED", "IN_APP")).isEqualTo("SENT");
        assertThat(emails(learner)).isEmpty();
    }

    @Test
    @DisplayName("AC-19.07.4, INV-NTF-05: the unsubscribe link of an email works without signing in")
    void unsubscribe() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
        jobs.dispatchDue();
        JsonNode headers =
                mailpit("/api/v1/message/" + onlyEmail(learner).path("ID").asString() + "/headers");
        String url = headers.path("List-Unsubscribe").get(0).asString();
        String token = url.substring(url.lastIndexOf('/') + 1, url.length() - 1);

        mvc.perform(get("/api/v1/notification-unsubscriptions/" + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.type").value("EVALUATION_READY"))
                .andExpect(jsonPath("$.unsubscribed").value(false));
        mvc.perform(post("/api/v1/notification-unsubscriptions/" + token)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .content("List-Unsubscribe=One-Click"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.unsubscribed").value(true));
        mvc.perform(get("/api/v1/notification-unsubscriptions/" + token))
                .andExpect(jsonPath("$.unsubscribed").value(true));
        mvc.perform(post("/api/v1/notification-unsubscriptions/" + token.substring(0, token.length() - 2) + "xx"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/notification-preferences").with(JwtFixtures.student(learner)))
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(jsonPath("$.types[?(@.type == 'EVALUATION_READY')].channels.email")
                        .value(false))
                .andExpect(jsonPath("$.types[?(@.type == 'EVALUATION_READY')].channels.inApp")
                        .value(true));

        awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
        jobs.dispatchDue();
        assertThat(emails(learner)).hasSize(1);
    }

    @Test
    @DisplayName("docs/12 11b decision 6: with a device the notification goes as a push (.apns file) instead of email")
    void pushToDevice() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        String token = "a1b2c3d4e5f60718293a4b5c6d7e8f90" + learner.toString().substring(0, 8);
        mvc.perform(post("/api/v1/devices")
                        .with(JwtFixtures.student(learner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"" + token + "\",\"platform\":\"IOS\",\"environment\":\"SANDBOX\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value(token))
                .andExpect(jsonPath("$.environment").value("SANDBOX"));
        mvc.perform(get("/api/v1/notification-preferences").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.hasPushDevice").value(true));
        awaitProcessed(send(
                "toefly.tutor-agent.reengagement-message-created.v1",
                ReengagementMessageCreatedV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setMessageId(UUID.randomUUID())
                        .setSituation(ReengagementSituation.AWAY_2_DAYS)
                        .setTitle("We miss you")
                        .setBody("A 10-minute Reading task is waiting.")
                        .setCtaLabel("Start a 10-minute task")
                        .setDeepLink("toefly://today")
                        .setLanguage("en")
                        .setAiFallback(false)
                        .build()));
        jobs.dispatchDue();
        assertThat(statusOf(learner, "REENGAGEMENT", "PUSH")).isEqualTo("SENT");
        assertThat(emails(learner)).isEmpty();
        String file;
        try (Stream<Path> files = Files.list(APNS)) {
            file = files.filter(path -> path.getFileName().toString().contains("REENGAGEMENT"))
                    .map(path -> {
                        try {
                            return Files.readString(path);
                        } catch (java.io.IOException e) {
                            throw new IllegalStateException(e);
                        }
                    })
                    .filter(content -> content.contains(token))
                    .findFirst()
                    .orElseThrow();
        }
        JsonNode apns = JSON.readTree(file);
        assertThat(apns.path("Simulator Target Bundle").asString()).isEqualTo("app.toefly.ios");
        assertThat(apns.path("aps").path("alert").path("title").asString()).isEqualTo("We miss you");
        assertThat(apns.path("deepLink").asString()).isEqualTo("/today");

        mvc.perform(delete("/api/v1/devices/" + token).with(JwtFixtures.student(learner)))
                .andExpect(status().isNoContent());
        mvc.perform(delete("/api/v1/devices/" + token).with(JwtFixtures.student(learner)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("docs/05 §6.13: admins edit templates with If-Match; the next delivery uses the new text")
    void templates() throws Exception {
        UUID admin = UUID.randomUUID();
        mvc.perform(get("/api/v1/admin/notification-templates").with(JwtFixtures.student(learner)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/admin/notification-templates").with(JwtFixtures.admin(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.templateKey == 'TRIAL_ENDING.IN_APP.en')].version")
                        .isNotEmpty());
        String body = "{\"subject\":\"Pro ends {{endsOn}}\",\"body\":\"Pick a plan before it ends.\"}";
        mvc.perform(put("/api/v1/admin/notification-templates/TRIAL_ENDING.IN_APP.en")
                        .with(JwtFixtures.admin(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPreconditionFailed());
        String version = jdbc.sql("""
                        SELECT version FROM template WHERE type = 'TRIAL_ENDING' AND channel = 'IN_APP' AND language = 'en'
                        """).query(Integer.class).single().toString();
        mvc.perform(put("/api/v1/admin/notification-templates/TRIAL_ENDING.IN_APP.en")
                        .with(JwtFixtures.admin(admin))
                        .header("If-Match", "\"" + version + "\"")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subject").value("Pro ends {{endsOn}}"));
        mvc.perform(put("/api/v1/admin/notification-templates/TRIAL_ENDING.IN_APP.de")
                        .with(JwtFixtures.admin(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"body\":\" \"}"))
                .andExpect(status().isUnprocessableContent());
        mvc.perform(put("/api/v1/admin/notification-templates/NOPE.IN_APP.en")
                        .with(JwtFixtures.admin(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isNotFound());

        onboard(learner, WARSAW, 30, "19:00");
        awaitProcessed(send(
                "toefly.billing.trial-ending.v1",
                TrialEndingV1.newBuilder()
                        .setEventId(UUID.randomUUID())
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setSubscriptionId(UUID.randomUUID())
                        .setTrialEndsAt(Instant.parse("2026-12-12T11:00:00Z"))
                        .build()));
        jobs.dispatchDue();
        mvc.perform(get("/api/v1/notifications").with(JwtFixtures.student(learner)))
                .andExpect(jsonPath("$.items[0].title").value("Pro ends on Sat, Dec 12"));
        mvc.perform(
                        put("/api/v1/admin/notification-templates/TRIAL_ENDING.IN_APP.en")
                                .with(JwtFixtures.admin(admin))
                                .header("If-Match", "\"" + (Integer.parseInt(version) + 1) + "\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"subject\":\"Your Pro trial ends {{endsOn}}\",\"body\":\"Choose a plan to keep Pro after the trial.\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("docs/04 §3.15: profile-service down keeps the email pending with backoff; in-app is delivered")
    void contactOutage() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        Fakes.CONTACTS.down = true;
        awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
        jobs.dispatchDue();
        assertThat(statusOf(learner, "EVALUATION_READY", "IN_APP")).isEqualTo("SENT");
        assertThat(statusOf(learner, "EVALUATION_READY", "EMAIL")).isEqualTo("PENDING");
        assertThat(scheduled(learner, "EVALUATION_READY", "EMAIL")).isEqualTo(Fakes.CLOCK.now.plusSeconds(60));
        Fakes.CONTACTS.down = false;
        Fakes.CLOCK.now = Fakes.CLOCK.now.plusSeconds(61);
        jobs.dispatchDue();
        assertThat(statusOf(learner, "EVALUATION_READY", "EMAIL")).isEqualTo("SENT");
        assertThat(emails(learner)).hasSize(1);
    }

    @Test
    @DisplayName("docs/10 §9: account-deletion-requested removes every row of the user; old notifications expire")
    void erasureAndRetention() throws Exception {
        onboard(learner, WARSAW, 30, "19:00");
        awaitProcessed(sendEvaluation(learner, UUID.randomUUID()));
        awaitProcessed(sendTime(learner, LocalDate.of(2026, 12, 10), 60));
        UUID eventId = UUID.randomUUID();
        awaitProcessed(send(
                "toefly.profile.account-deletion-requested.v1",
                AccountDeletionRequestedV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(Fakes.CLOCK.now)
                        .setUserId(learner)
                        .setDeletionId(UUID.randomUUID())
                        .setRequestedAt(Fakes.CLOCK.now)
                        .setLegalDeadlineAt(Fakes.CLOCK.now.plus(Duration.ofDays(30)))
                        .setRoles(List.of(Role.STUDENT))
                        .build()));
        for (String table :
                List.of("notification", "reminder_schedule", "daily_goal_state", "notification_preference")) {
            assertThat(jdbc.sql("SELECT count(*) FROM " + table + " WHERE user_id = :user")
                            .param("user", learner)
                            .query(Integer.class)
                            .single())
                    .as(table)
                    .isZero();
        }

        UUID other = UUID.randomUUID();
        awaitProcessed(sendEvaluation(other, UUID.randomUUID()));
        Fakes.CLOCK.now = Fakes.CLOCK.now.plus(Duration.ofDays(91));
        assertThat(jobs.purgeExpired()).isGreaterThanOrEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM notification WHERE user_id = :user")
                        .param("user", other)
                        .query(Integer.class)
                        .single())
                .isZero();
    }

    // ---- consumer contracts (ADR-0031) ----

    /** Producers' contracts written for this consumer. */
    static final List<Path> CONTRACTS = List.of(
            Path.of("../planning-service/src/test/resources/contracts/notification-service"),
            Path.of("../practice-service/src/test/resources/contracts/notification-service"),
            Path.of("../profile-service/src/test/resources/contracts/notification-service"),
            Path.of("../assessment-service/src/test/resources/contracts/notification-service"),
            Path.of("../mockexam-service/src/test/resources/contracts/notification-service"),
            Path.of("../tutor-agent-service/src/test/resources/contracts/notification-service"),
            Path.of("../classroom-service/src/test/resources/contracts/notification-service"),
            Path.of("../billing-service/src/test/resources/contracts/notification-service"));

    record Consumed(SpecificRecord event, UUID user, String type) {}

    @TestFactory
    @DisplayName("ADR-0031: what producers promise notification-service is consumed once, also when redelivered")
    Stream<DynamicTest> consumerContracts() throws Exception {
        Map<String, Function<Map<String, Object>, Consumed>> consumers = new LinkedHashMap<>();
        consumers.put("week_published", this::weekPublishedContract);
        consumers.put("week_draft_generated", this::weekDraftContract);
        consumers.put("week_rebalanced", this::weekRebalancedContract);
        consumers.put("week_task_completed", this::weekTaskCompletedContract);
        consumers.put("time_tracked", this::timeTrackedContract);
        consumers.put("profile_created", this::profileCreatedContract);
        consumers.put("onboarding_completed", this::onboardingContract);
        consumers.put("preferences_updated", this::preferencesContract);
        consumers.put("consent_changed", this::consentContract);
        consumers.put("account_deletion_requested", this::deletionContract);
        consumers.put("submission_evaluated", this::evaluatedContract);
        consumers.put("exam_completed", this::examContract);
        consumers.put("weekly_review_generated", this::weeklyReviewContract);
        consumers.put("reengagement_message_created", this::reengagementContract);
        consumers.put("student_enrolled", this::enrolledContract);
        consumers.put("student_unenrolled", this::unenrolledContract);
        consumers.put("comment_added", this::commentContract);
        consumers.put("payment_failed", this::paymentFailedContract);
        consumers.put("payment_succeeded", this::paymentSucceededContract);
        consumers.put("trial_ending", this::trialEndingContract);
        List<Contract> contracts = new ArrayList<>();
        for (Path directory : CONTRACTS) {
            Contracts.load(directory).stream().filter(Contract::isMessage).forEach(contracts::add);
        }
        Set<String> subscribed = new java.util.HashSet<>();
        listeners.getListenerContainers().forEach(container -> {
            String[] topics = container.getContainerProperties().getTopics();
            if (topics != null) {
                Stream.of(topics)
                        .filter(topic -> !topic.endsWith(".retry") && !topic.endsWith(".dlq"))
                        .forEach(subscribed::add);
            }
        });
        assertThat(subscribed).containsExactlyInAnyOrderElementsOf(CONSUMED);
        List<DynamicTest> tests = new ArrayList<>();
        for (Contract contract : contracts) {
            String topic = contract.outputMessage().sentTo();
            if (NOT_CONSUMED.contains(topic)) {
                tests.add(DynamicTest.dynamicTest(
                        contract.name() + " (not consumed)",
                        () -> assertThat(subscribed).doesNotContain(topic)));
                continue;
            }
            assertThat(consumers).as("consumer of contract " + contract.name()).containsKey(contract.name());
            tests.add(DynamicTest.dynamicTest(contract.name(), () -> {
                @SuppressWarnings("unchecked")
                Map<String, Object> body =
                        (Map<String, Object>) contract.outputMessage().body();
                Consumed consumed = consumers.get(contract.name()).apply(body);
                UUID eventId = (UUID) consumed.event()
                        .get(consumed.event().getSchema().getField("eventId").pos());
                send(topic, consumed.event());
                send(topic, consumed.event());
                awaitProcessed(eventId);
                assertThat(jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id")
                                .param("id", eventId)
                                .query(Integer.class)
                                .single())
                        .isEqualTo(1);
                if (consumed.type() != null) {
                    assertThat(jdbc.sql("""
                                    SELECT count(*) FROM notification
                                    WHERE user_id = :user AND type = :type AND dedupe_key LIKE :source
                                    """)
                                    .param("user", consumed.user())
                                    .param("type", consumed.type())
                                    .param("source", eventId + "%")
                                    .query(Integer.class)
                                    .single())
                            .as("notifications of " + contract.name())
                            .isEqualTo(2);
                }
            }));
        }
        assertThat(tests).hasSizeGreaterThanOrEqualTo(consumers.size());
        return tests.stream();
    }

    private Consumed weekPublishedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        WeekPublishedV1 event = WeekPublishedV1.newBuilder(
                        weekPublished(user, (Integer) body.get("weekNo"), LocalDate.now(), 10, 5))
                .setAutoPublished((Boolean) body.get("autoPublished"))
                .build();
        return new Consumed(event, user, "WEEK_PUBLISHED");
    }

    private Consumed weekDraftContract(Map<String, Object> body) {
        UUID student = UUID.randomUUID();
        UUID tutor = UUID.randomUUID();
        jdbc.sql("INSERT INTO tutor_link (student_id, tutor_id, enrollment_id) VALUES (:s, :t, :e)")
                .param("s", student)
                .param("t", tutor)
                .param("e", UUID.randomUUID())
                .update();
        WeekDraftGeneratedV1 event = WeekDraftGeneratedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(student)
                .setWeekId(UUID.randomUUID())
                .setPlanId(UUID.randomUUID())
                .setWeekNo((Integer) body.get("weekNo"))
                .setStatus(WeekStatus.valueOf((String) body.get("status")))
                .setApprovalDeadline(null)
                .setWeakTaskTypes(List.of())
                .setTaskCount(10)
                .setEstimatedMinutes(200)
                .build();
        return new Consumed(event, tutor, "WEEK_AWAITING_APPROVAL");
    }

    private Consumed weekRebalancedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        WeekRebalancedV1 event = WeekRebalancedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setWeekId(UUID.randomUUID())
                .setWeekNo((Integer) body.get("weekNo"))
                .setLagDays(2.0)
                .setSkipped(List.of(UUID.randomUUID()))
                .setRedistributedTo(List.of())
                .setManual((Boolean) body.get("manual"))
                .build();
        return new Consumed(event, user, "WEEK_REBALANCED");
    }

    private Consumed weekTaskCompletedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        WeekTaskCompletedV1 event = WeekTaskCompletedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setWeekId(UUID.randomUUID())
                .setWeekTaskId(UUID.randomUUID())
                .setWeekNo((Integer) body.get("weekNo"))
                .setKind(WeekTaskKind.valueOf((String) body.get("kind")))
                .setTaskType(null)
                .setWeekSection(WeekSection.valueOf((String) body.get("weekSection")))
                .setEstimatedMinutes(5)
                .setLocalDate(LocalDate.now())
                .setAttemptId(null)
                .setProgressPercent(10)
                .build();
        return new Consumed(event, user, null);
    }

    private Consumed timeTrackedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        return new Consumed(
                timeTracked(user, LocalDate.now(), 120, TaskType.valueOf((String) body.get("taskType"))), user, null);
    }

    private Consumed profileCreatedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        @SuppressWarnings("unchecked")
        List<String> roles = (List<String>) body.get("roles");
        ProfileCreatedV1 event = ProfileCreatedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setRoles(roles.stream().map(Role::valueOf).toList())
                .setEmailVerified((Boolean) body.get("emailVerified"))
                .build();
        return new Consumed(event, user, null);
    }

    private Consumed onboardingContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        return new Consumed(
                onboarding(user, ZoneId.of((String) body.get("timezone")), (Integer) body.get("minutesPerDay"), (String)
                        body.get("preferredStudyTime")),
                user,
                null);
    }

    private Consumed preferencesContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        PreferencesUpdatedV1 event = PreferencesUpdatedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setTimezone((String) body.get("timezone"))
                .setExplanationLanguage((String) body.get("explanationLanguage"))
                .setMinutesPerDay((Integer) body.get("minutesPerDay"))
                .setPreferredStudyTime((String) body.get("preferredStudyTime"))
                .build();
        return new Consumed(event, user, null);
    }

    private Consumed consentContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        ConsentChangedV1 event = ConsentChangedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setConsentType(com.toefly.events.common.ConsentType.valueOf((String) body.get("consentType")))
                .setGranted((Boolean) body.get("granted"))
                .setPolicyVersion((String) body.getOrDefault("policyVersion", "2026-11-01"))
                .build();
        return new Consumed(event, user, null);
    }

    private Consumed deletionContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        AccountDeletionRequestedV1 event = AccountDeletionRequestedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setDeletionId(UUID.randomUUID())
                .setRequestedAt(Fakes.CLOCK.now)
                .setLegalDeadlineAt(Fakes.CLOCK.now.plus(Duration.ofDays(30)))
                .setRoles(List.of(Role.STUDENT))
                .build();
        return new Consumed(event, user, null);
    }

    private Consumed evaluatedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        SubmissionEvaluatedV1 event = SubmissionEvaluatedV1.newBuilder(evaluation(user, UUID.randomUUID()))
                .setTaskType(TaskType.valueOf((String) body.get("taskType")))
                .setStatus(SubmissionStatus.valueOf((String) body.get("status")))
                .build();
        return new Consumed(event, user, "EVALUATION_READY");
    }

    private Consumed examContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        ExamCompletedV1 event = ExamCompletedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setSessionId(UUID.randomUUID())
                .setKind(ExamKind.valueOf((String) body.get("kind")))
                .setWeekTaskId(null)
                .setSections(List.of())
                .setOverall(4.5)
                .setCefr("B2")
                .setComparable0to120(94)
                .setWeakTaskTypes(List.of())
                .setStartedAt(Fakes.CLOCK.now.minus(Duration.ofHours(2)))
                .setCompletedAt(Fakes.CLOCK.now)
                .build();
        return new Consumed(event, user, "MOCK_EXAM_RESULT");
    }

    private Consumed weeklyReviewContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        WeeklyReviewGeneratedV1 event = WeeklyReviewGeneratedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setReviewId(UUID.randomUUID())
                .setWeekId(UUID.randomUUID())
                .setWeekNo(((Number) body.getOrDefault("weekNo", 1)).intValue())
                .setGeneratedAt(Fakes.CLOCK.now)
                .setLanguage("en")
                .setAiFallback(false)
                .setLowActivity(false)
                .setTopMistakes(List.of())
                .setNextWeekFocus(List.of())
                .build();
        return new Consumed(event, user, "WEEKLY_REVIEW_READY");
    }

    private Consumed reengagementContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        ReengagementMessageCreatedV1 event = ReengagementMessageCreatedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setMessageId(UUID.randomUUID())
                .setSituation(ReengagementSituation.valueOf((String) body.getOrDefault("situation", "AWAY_2_DAYS")))
                .setTitle("Welcome back")
                .setBody("A short task is waiting.")
                .setCtaLabel("Start")
                .setDeepLink("/today")
                .setLanguage("en")
                .setAiFallback(false)
                .build();
        return new Consumed(event, user, "REENGAGEMENT");
    }

    private Consumed enrolledContract(Map<String, Object> body) {
        UUID tutor = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        StudentEnrolledV1 event = StudentEnrolledV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(student)
                .setEnrollmentId(UUID.randomUUID())
                .setTutorId(tutor)
                .setStudentId(student)
                .setScopes(List.of())
                .setEnrolledAt(Fakes.CLOCK.now)
                .build();
        return new Consumed(event, tutor, "STUDENT_ENROLLED");
    }

    private Consumed unenrolledContract(Map<String, Object> body) {
        UUID tutor = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        EnrollmentEndedBy endedBy = EnrollmentEndedBy.valueOf((String) body.getOrDefault("endedBy", "TUTOR"));
        StudentUnenrolledV1 event = StudentUnenrolledV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(student)
                .setEnrollmentId(UUID.randomUUID())
                .setTutorId(tutor)
                .setStudentId(student)
                .setEndedBy(endedBy)
                .setEndedAt(Fakes.CLOCK.now)
                .build();
        return new Consumed(event, endedBy == EnrollmentEndedBy.STUDENT ? tutor : student, "STUDENT_LEFT");
    }

    private Consumed commentContract(Map<String, Object> body) {
        UUID tutor = UUID.randomUUID();
        UUID student = UUID.randomUUID();
        CommentAddedV1 event = comment(
                tutor,
                student,
                UUID.randomUUID(),
                CommentAuthorRole.valueOf((String) body.getOrDefault("authorRole", "TUTOR")),
                CommentTargetType.valueOf((String) body.getOrDefault("targetType", "SUBMISSION_VERSION")));
        return new Consumed(event, student, "COMMENT_ADDED");
    }

    private Consumed paymentFailedContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        PaymentFailedV1 event = PaymentFailedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setPlanTierCode(PlanTierCode.valueOf((String) body.get("planTierCode")))
                .setProvider(PaymentProviderCode.valueOf((String) body.get("provider")))
                .setReason((String) body.get("reason"))
                .setMessage((String) body.get("message"))
                .build();
        return new Consumed(event, user, "PAYMENT_FAILED");
    }

    private Consumed paymentSucceededContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        PaymentSucceededV1 event = PaymentSucceededV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setPaymentId(UUID.randomUUID())
                .setSubscriptionId(UUID.randomUUID())
                .setPlanTierCode(PlanTierCode.valueOf((String) body.get("planTierCode")))
                .setProvider(PaymentProviderCode.valueOf((String) body.get("provider")))
                .setAmountMinor((Integer) body.get("amountMinor"))
                .setCurrency((String) body.get("currency"))
                .setPaidAt(Fakes.CLOCK.now)
                .setPeriodStart(Fakes.CLOCK.now)
                .setPeriodEnd(Fakes.CLOCK.now.plus(Duration.ofDays(30)))
                .setReceiptUrl(null)
                .setRenewal((Boolean) body.get("renewal"))
                .setTestMode((Boolean) body.get("testMode"))
                .build();
        return new Consumed(event, user, "PAYMENT_RECEIPT");
    }

    private Consumed trialEndingContract(Map<String, Object> body) {
        UUID user = UUID.randomUUID();
        TrialEndingV1 event = TrialEndingV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setSubscriptionId(UUID.randomUUID())
                .setTrialEndsAt(Fakes.CLOCK.now.plus(Duration.ofDays(2)))
                .build();
        return new Consumed(event, user, "TRIAL_ENDING");
    }

    // ---- helpers ----

    private void onboard(UUID user, ZoneId zone, int minutesPerDay, String studyTime) throws Exception {
        awaitProcessed(
                send("toefly.profile.onboarding-completed.v1", onboarding(user, zone, minutesPerDay, studyTime)));
    }

    private OnboardingCompletedV1 onboarding(UUID user, ZoneId zone, int minutesPerDay, String studyTime) {
        return OnboardingCompletedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setRevision(1)
                .setOverallTarget(5.0)
                .setExamBooked(false)
                .setExamDate(null)
                .setTimezone(zone.getId())
                .setExplanationLanguage("en")
                .setMinutesPerDay(minutesPerDay)
                .setPreferredStudyTime(studyTime)
                .build();
    }

    private WeekPublishedV1 weekPublished(UUID user, int weekNo, LocalDate day, double first, double second) {
        return WeekPublishedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setWeekId(UUID.randomUUID())
                .setPlanId(UUID.randomUUID())
                .setWeekNo(weekNo)
                .setDay1(day)
                .setAutoPublished(false)
                .setLockedByEntitlement(false)
                .setTasks(List.of(task(day, first), task(day, second)))
                .build();
    }

    private PublishedWeekTaskV1 task(LocalDate day, double minutes) {
        return PublishedWeekTaskV1.newBuilder()
                .setWeekTaskId(UUID.randomUUID())
                .setKind(WeekTaskKind.ITEM_SET)
                .setWeekSection(WeekSection.READING)
                .setTaskType(TaskType.READ_DAILY_LIFE)
                .setRefId(UUID.randomUUID())
                .setLocalDate(day)
                .setEstimatedMinutes(minutes)
                .setIsRepeat(false)
                .build();
    }

    private UUID sendEvaluation(UUID user, UUID submission) throws Exception {
        return send("toefly.assessment.submission-evaluated.v1", evaluation(user, submission));
    }

    private SubmissionEvaluatedV1 evaluation(UUID user, UUID submission) {
        return SubmissionEvaluatedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setSubmissionId(submission)
                .setVersionNo(1)
                .setEvaluationId(UUID.randomUUID())
                .setItemSetId(UUID.randomUUID())
                .setTaskType(TaskType.WRITE_EMAIL)
                .setSection(Section.WRITING)
                .setStatus(SubmissionStatus.EVALUATED)
                .setWeekTaskId(null)
                .setExamSessionId(null)
                .setInterviewSessionId(null)
                .setEvaluatedAt(Fakes.CLOCK.now)
                .setRubricScore(4)
                .setCriteria(List.of())
                .setMistakes(List.of())
                .setWordCount(120)
                .setPromptKey("writing.grade.email")
                .setPromptVersion(1)
                .setFinalScore(4.0)
                .build();
    }

    private UUID sendTime(UUID user, LocalDate day, int seconds) throws Exception {
        return send("toefly.practice.time-tracked.v1", timeTracked(user, day, seconds, TaskType.READ_DAILY_LIFE));
    }

    private TimeTrackedV1 timeTracked(UUID user, LocalDate day, int seconds, TaskType type) {
        return TimeTrackedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(user)
                .setAttemptId(UUID.randomUUID())
                .setTaskType(type)
                .setSection(Section.READING)
                .setWeekSection("READING")
                .setLocalDate(day)
                .setActiveSeconds(seconds)
                .setItemCount(2)
                .setSuspicious(false)
                .build();
    }

    private UUID sendComment(UUID tutor, UUID student, UUID essay) throws Exception {
        return send(
                "toefly.classroom.comment-added.v1",
                comment(tutor, student, essay, CommentAuthorRole.TUTOR, CommentTargetType.SUBMISSION_VERSION));
    }

    private CommentAddedV1 comment(
            UUID tutor, UUID student, UUID target, CommentAuthorRole role, CommentTargetType targetType) {
        boolean byTutor = role == CommentAuthorRole.TUTOR;
        return CommentAddedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Fakes.CLOCK.now)
                .setUserId(byTutor ? student : tutor)
                .setThreadId(UUID.randomUUID())
                .setCommentId(UUID.randomUUID())
                .setTutorId(tutor)
                .setAuthorId(byTutor ? tutor : student)
                .setAuthorRole(role)
                .setRecipients(List.of(byTutor ? student : tutor))
                .setTargetType(targetType)
                .setTargetId(target)
                .setFirstInThread(true)
                .build();
    }

    private UUID send(String topic, SpecificRecord event) throws Exception {
        UUID eventId = (UUID) event.get(event.getSchema().getField("eventId").pos());
        UUID userId = (UUID) event.get(event.getSchema().getField("userId").pos());
        EventPayloadSerializer.SerializedPayload payload = serializer.serialize(topic, event);
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(topic, userId.toString(), payload.bytes());
            record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("ce_type", topic.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        }
        return eventId;
    }

    private void awaitProcessed(UUID eventId) {
        Awaitility.await()
                .atMost(WAIT)
                .until(() -> jdbc.sql("SELECT count(*) FROM processed_events WHERE event_id = :id")
                                .param("id", eventId)
                                .query(Integer.class)
                                .single()
                        > 0);
    }

    private List<Map<String, Object>> rows(UUID user, String type) {
        return jdbc.sql("SELECT * FROM notification WHERE user_id = :user AND type = :type")
                .param("user", user)
                .param("type", type)
                .query()
                .listOfRows();
    }

    private String statusOf(UUID user, String type, String channel) {
        return jdbc.sql("SELECT status FROM notification WHERE user_id = :user AND type = :type AND channel = :channel "
                        + "ORDER BY created_at DESC LIMIT 1")
                .param("user", user)
                .param("type", type)
                .param("channel", channel)
                .query(String.class)
                .single();
    }

    private Instant scheduled(UUID user, String type, String channel) {
        return jdbc.sql("SELECT scheduled_at FROM notification WHERE user_id = :user AND type = :type "
                        + "AND channel = :channel ORDER BY created_at DESC LIMIT 1")
                .param("user", user)
                .param("type", type)
                .param("channel", channel)
                .query(Instant.class)
                .single();
    }

    private int count(UUID user, String type, String channel, String status) {
        return jdbc.sql("""
                        SELECT count(*) FROM notification
                        WHERE user_id = :user AND type = :type
                          AND (CAST(:channel AS varchar) IS NULL OR channel = :channel)
                          AND (CAST(:status AS varchar) IS NULL OR status = :status)
                        """)
                .param("user", user)
                .param("type", type)
                .param("channel", channel)
                .param("status", status)
                .query(Integer.class)
                .single();
    }

    private List<JsonNode> emails(UUID user) throws Exception {
        String address = user + "@example.com";
        List<JsonNode> found = new ArrayList<>();
        for (JsonNode message : mailpit("/api/v1/messages?limit=500").path("messages")) {
            for (JsonNode to : message.path("To")) {
                if (address.equals(to.path("Address").asString())) {
                    found.add(message);
                }
            }
        }
        return found;
    }

    private JsonNode onlyEmail(UUID user) throws Exception {
        List<JsonNode> found = emails(user);
        assertThat(found).hasSize(1);
        return found.getFirst();
    }

    private JsonNode mailpit(String path) throws Exception {
        HttpResponse<String> response = http.send(
                HttpRequest.newBuilder(
                                URI.create("http://" + MAILPIT.getHost() + ":" + MAILPIT.getMappedPort(8025) + path))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return JSON.readTree(response.body());
    }

    private static JsonNode body(String json) {
        return JSON.readTree(json);
    }

    private static Path createApnsDir() {
        try {
            return Files.createTempDirectory("toefly-apns");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
