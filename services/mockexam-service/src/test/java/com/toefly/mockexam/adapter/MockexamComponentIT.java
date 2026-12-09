package com.toefly.mockexam.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.toefly.common.events.CloudEventHeaders;
import com.toefly.common.events.EventPayloadSerializer;
import com.toefly.common.test.ApicurioTestcontainersConfiguration;
import com.toefly.common.test.JwtFixtures;
import com.toefly.common.test.KafkaTestcontainersConfiguration;
import com.toefly.common.test.OutboxAssertions;
import com.toefly.common.test.PostgresTestcontainersConfiguration;
import com.toefly.common.test.contract.ContractCoverage;
import com.toefly.common.test.contract.ContractTests;
import com.toefly.common.test.contract.OutboxMessageReceiver;
import com.toefly.events.assessment.SubmissionEvaluatedV1;
import com.toefly.events.billing.EntitlementsChangedV1;
import com.toefly.events.common.Entitlement;
import com.toefly.events.common.PlanTierCode;
import com.toefly.events.common.Section;
import com.toefly.events.common.SubmissionStatus;
import com.toefly.events.common.TaskType;
import com.toefly.events.content.ItemSetHiddenV1;
import com.toefly.events.content.ItemSetPublishedV1;
import com.toefly.events.content.PublishedItem;
import com.toefly.mockexam.application.port.in.ExamJobsUseCase;
import com.toefly.mockexam.application.port.out.ItemPoolRepository;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort;
import com.toefly.mockexam.domain.form.PoolFixtures;
import com.toefly.mockexam.domain.form.PoolItem;
import com.toefly.mockexam.domain.form.PoolSet;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.avro.specific.SpecificRecord;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.jspecify.annotations.Nullable;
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
import org.springframework.kafka.config.KafkaListenerEndpointRegistry;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.kafka.listener.MessageListenerContainer;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.JwtRequestPostProcessor;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * mockexam-service against PostgreSQL, Kafka and Apicurio; practice-service is a fake of its port (the HTTP adapter
 * has its own WireMock test). Covers the demo DoD of stage 7: both forms module by module, the router, server-side
 * deadlines with auto-submit, session recovery, pending Writing/Speaking scores, the rights guard and the contracts.
 */
@SpringBootTest(properties = "toefly.mockexam.jobs.enabled=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    MockexamComponentIT.Topics.class,
    MockexamComponentIT.Fakes.class
})
class MockexamComponentIT {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final java.nio.file.Path CONTRACTS = java.nio.file.Path.of("src/test/resources/contracts");
    static final String PUBLISHED = "toefly.content.item-set-published.v1";
    static final String HIDDEN = "toefly.content.item-set-hidden.v1";
    static final String ENTITLEMENTS = "toefly.billing.entitlements-changed.v1";
    static final String EVALUATED = "toefly.assessment.submission-evaluated.v1";
    static final String COMPLETED = "toefly.mockexam.exam-completed.v1";
    static final String RECALIBRATED = "toefly.content.item-difficulty-recalibrated.v1";
    static final List<String> CONSUMED = List.of(PUBLISHED, HIDDEN, ENTITLEMENTS, EVALUATED, RECALIBRATED);

    @TestConfiguration(proxyBeanMethods = false)
    static class Topics {
        @Bean
        KafkaAdmin.NewTopics consumedTopics() {
            return new KafkaAdmin.NewTopics(CONSUMED.stream()
                    .flatMap(topic -> Stream.of(topic, topic + ".retry", topic + ".dlq"))
                    .map(topic ->
                            TopicBuilder.name(topic).partitions(3).replicas(1).build())
                    .toArray(NewTopic[]::new));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Fakes {
        static final MovableClock CLOCK = new MovableClock();
        static final FakePractice PRACTICE = new FakePractice();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        @Primary
        PracticeAttemptPort fakePractice() {
            return PRACTICE;
        }
    }

    /** System time that a test can move forward. */
    static final class MovableClock extends Clock {
        volatile Duration offset = Duration.ZERO;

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
            return Instant.now().plus(offset);
        }
    }

    /** practice-service EXAM attempts over the pool fixtures; the attempt id follows the idempotency key. */
    static final class FakePractice implements PracticeAttemptPort {
        final Map<UUID, PoolSet> sets = PoolFixtures.pool().stream()
                .collect(Collectors.toMap(PoolSet::itemSetId, set -> set, (a, b) -> a, ConcurrentHashMap::new));
        final Map<UUID, List<UUID>> itemsByAttempt = new ConcurrentHashMap<>();
        final Map<UUID, JsonNode> answers = new ConcurrentHashMap<>();
        volatile boolean down;
        volatile Predicate<UUID> correct = item -> true;

        @Override
        public JsonNode start(StartExamAttempt request, UUID idempotencyKey) {
            unavailable();
            UUID attemptId = UUID.nameUUIDFromBytes(idempotencyKey.toString().getBytes(StandardCharsets.UTF_8));
            PoolSet set = sets.get(request.itemSetId());
            ObjectNode attempt = JSON.createObjectNode()
                    .put("attemptId", attemptId.toString())
                    .put("itemSetId", request.itemSetId().toString())
                    .put("examSessionId", request.examSessionId().toString())
                    .put("mode", "EXAM")
                    .put("status", "IN_PROGRESS")
                    .put("deadlineAt", request.deadlineAt().toString());
            ArrayNode items = attempt.putArray("items");
            List<UUID> ids = new ArrayList<>();
            for (PoolItem item : set.items()) {
                if (!request.itemOrdinals().isEmpty() && !request.itemOrdinals().contains(item.ordinal())) {
                    continue;
                }
                ids.add(item.itemId());
                ObjectNode node = items.addObject()
                        .put("itemId", item.itemId().toString())
                        .put("ordinal", item.ordinal())
                        .putNull("answer");
                node.putObject("content").putArray("options").addObject().put("key", "A");
            }
            itemsByAttempt.put(attemptId, ids);
            return attempt;
        }

        @Override
        public boolean recordAnswer(UUID attemptId, UUID itemId, JsonNode answer, @Nullable Integer answeredInMs) {
            unavailable();
            answers.put(itemId, answer);
            return true;
        }

        @Override
        public ScoreSummary submit(UUID attemptId, UUID idempotencyKey) {
            unavailable();
            return new ScoreSummary(
                    attemptId,
                    itemsByAttempt.getOrDefault(attemptId, List.of()).stream()
                            .map(item -> new ItemScore(item, correct.test(item)))
                            .toList());
        }

        private void unavailable() {
            if (down) {
                throw new PracticeUnavailableException("practice-service is down", null);
            }
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventPayloadSerializer serializer;

    @Autowired
    KafkaContainer kafka;

    @Autowired
    KafkaListenerEndpointRegistry listeners;

    @Autowired
    ItemPoolRepository pool;

    @Autowired
    ExamJobsUseCase jobs;

    @Value("${toefly.events.registry-url}")
    String registryUrl;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void setUp() {
        Awaitility.await()
                .atMost(Duration.ofMinutes(3))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> {
                    List<MessageListenerContainer> running = listeners.getAllListenerContainers().stream()
                            .filter(MessageListenerContainer::isRunning)
                            .toList();
                    assertThat(running.stream()
                                    .flatMap(c ->
                                            Stream.of(c.getContainerProperties().getTopics()))
                                    .filter(topic -> !topic.endsWith(".retry") && !topic.endsWith(".dlq"))
                                    .distinct())
                            .as("consumed topics missing from CONSUMED")
                            .allMatch(CONSUMED::contains);
                    assertThat(running.stream()
                                    .filter(c -> c.getAssignedPartitions() == null
                                            || c.getAssignedPartitions().isEmpty())
                                    .map(MessageListenerContainer::getListenerId))
                            .as("listener containers without partitions")
                            .isEmpty();
                });
        Fakes.CLOCK.offset = Duration.ZERO;
        Fakes.PRACTICE.down = false;
        Fakes.PRACTICE.correct = item -> true;
        Fakes.PRACTICE.sets.values().forEach(set -> pool.publish(set, "B2"));
    }

    // ---- diagnostic ----

    @Test
    @DisplayName("AC-03.01: the diagnostic runs module by module; Speaking can be skipped; exam-completed is published")
    void diagnosticRunsModuleByModule() throws Exception {
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        JsonNode session = start(user, "DIAGNOSTIC", null, key);
        UUID id = uuid(session, "sessionId");
        assertThat(session.path("status").asString()).isEqualTo("IN_PROGRESS");
        assertThat(session.path("currentSection").asString()).isEqualTo("READING");
        assertThat(session.path("modules")).hasSize(4);
        assertThat(session.path("modules").get(0).path("deadlineAt").asString()).isNotBlank();

        assertThat(uuid(start(user, "DIAGNOSTIC", null, key), "sessionId"))
                .as("the same Idempotency-Key returns the same session")
                .isEqualTo(id);
        startRequest(user, "DIAGNOSTIC", null, UUID.randomUUID())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_SESSION_ACTIVE"))
                .andExpect(jsonPath("$.sessionId").value(id.toString()));
        mvc.perform(get("/api/v1/exam-sessions/" + id).with(student(UUID.randomUUID())))
                .andExpect(status().isNotFound());

        int modules = 0;
        JsonNode module = current(user, id);
        while (module != null) {
            answerAll(user, id, module);
            boolean speaking = "SPEAKING".equals(module.path("section").asString());
            JsonNode transition = submit(user, id, module, List.of(), speaking);
            modules++;
            module = transition.path("nextModule").isObject() ? transition.path("nextModule") : null;
        }
        assertThat(modules).isEqualTo(4);

        JsonNode result = result(user, id);
        assertThat(result.path("status").asString()).isEqualTo("COMPLETED");
        assertThat(result.path("provisional").asBoolean()).isFalse();
        assertThat(section(result, "READING").path("status").asString()).isEqualTo("SCORED");
        assertThat(section(result, "READING").path("band").asDouble())
                .as("all answers right give a high band from θ (docs/03 §8.1)")
                .isGreaterThanOrEqualTo(5.0);
        assertThat(section(result, "SPEAKING").path("status").asString()).isEqualTo("SKIPPED");
        assertThat(OutboxAssertions.published(jdbc, COMPLETED))
                .anyMatch(event -> ("exam-sessions/" + id).equals(event.subject()));

        mvc.perform(get("/api/v1/exam-results").with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sessionId").value(id.toString()));
    }

    @Test
    @DisplayName("DoD stage 7: a reloaded module brings back the saved answers and the server deadline")
    void sessionRecovery() throws Exception {
        UUID user = UUID.randomUUID();
        UUID id = uuid(start(user, "DIAGNOSTIC", null, UUID.randomUUID()), "sessionId");
        JsonNode module = current(user, id);
        JsonNode item =
                module.path("attempts").get(0).path("attempt").path("items").get(0);
        String itemId = item.path("itemId").asString();
        assertThat(item.path("answer").isNull()).isTrue();

        mvc.perform(put("/api/v1/exam-sessions/" + id + "/modules/"
                                + module.path("moduleId").asString() + "/answers/" + itemId)
                        .with(student(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]},\"answeredInMs\":900}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answered").value(true))
                .andExpect(
                        jsonPath("$.deadlineAt").value(module.path("deadlineAt").asString()));

        JsonNode reloaded = current(user, id);
        assertThat(reloaded.path("deadlineAt").asString())
                .isEqualTo(module.path("deadlineAt").asString());
        JsonNode saved =
                reloaded.path("attempts").get(0).path("attempt").path("items").get(0);
        assertThat(saved.path("answer").path("optionIds").get(0).asString()).isEqualTo("A");
        assertThat(Fakes.PRACTICE.answers).containsKey(UUID.fromString(itemId));

        String pending = moduleId(user, id, 1);
        mvc.perform(put("/api/v1/exam-sessions/" + id + "/modules/" + pending + "/answers/" + itemId)
                        .with(student(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_MODULE_LOCKED"));
    }

    // ---- mock exam ----

    @Test
    @DisplayName("AC-12.01: MOCK_EXAM needs the MOCK_EXAM right, which comes from billing.entitlements-changed")
    void mockExamNeedsTheEntitlement() throws Exception {
        UUID user = UUID.randomUUID();
        startRequest(user, "MOCK_EXAM", null, UUID.randomUUID())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ENTITLEMENT_REQUIRED"))
                .andExpect(jsonPath("$.requiredEntitlement").value("MOCK_EXAM"));

        entitlements(user, List.of(Entitlement.MOCK_EXAM));
        assertThat(start(user, "MOCK_EXAM", null, UUID.randomUUID())
                        .path("status")
                        .asString())
                .isEqualTo("IN_PROGRESS");
    }

    @Test
    @DisplayName("AC-12.02.2: a strong router leads to UPPER, a weak one to LOWER; the level shows only in the result")
    void routerPicksTheSecondStage() throws Exception {
        UUID strong = UUID.randomUUID();
        JsonNode upper = finishMockExam(strong, item -> true);
        assertThat(section(upper, "READING").path("level").asString()).isEqualTo("UPPER");
        assertThat(section(upper, "LISTENING").path("level").asString()).isEqualTo("UPPER");
        assertThat(section(upper, "READING").path("band").asDouble()).isEqualTo(6.0);

        UUID weak = UUID.randomUUID();
        JsonNode lower = finishMockExam(weak, item -> false);
        assertThat(section(lower, "READING").path("level").asString()).isEqualTo("LOWER");
        assertThat(section(lower, "READING").path("band").asDouble()).isEqualTo(1.0);
        assertThat(lower.path("overall").asDouble()).isEqualTo(1.0);
        assertThat(lower.path("cefr").asString()).isEqualTo("A1");
    }

    @Test
    @DisplayName("AC-12.03.3: Writing waits for its scores; the last score completes the session and publishes it")
    void productionScoresSettleTheSession() throws Exception {
        UUID user = UUID.randomUUID();
        entitlements(user, List.of(Entitlement.MOCK_EXAM));
        UUID id = uuid(start(user, "MOCK_EXAM", null, UUID.randomUUID()), "sessionId");
        Map<UUID, String> works = new java.util.LinkedHashMap<>();
        JsonNode module = current(user, id);
        while (module != null) {
            List<UUID> submissions = new ArrayList<>();
            if ("WRITING".equals(module.path("section").asString())) {
                for (JsonNode task : module.path("productions")) {
                    UUID submission = UUID.randomUUID();
                    submissions.add(submission);
                    works.put(
                            submission,
                            task.path("itemSetId").asString() + "|"
                                    + task.path("taskType").asString());
                }
            }
            JsonNode transition = submit(user, id, module, submissions, false);
            module = transition.path("nextModule").isObject() ? transition.path("nextModule") : null;
        }
        JsonNode provisional = result(user, id);
        assertThat(provisional.path("status").asString()).isEqualTo("AWAITING_EVALUATION");
        assertThat(provisional.path("provisional").asBoolean()).isTrue();
        assertThat(section(provisional, "WRITING").path("status").asString()).isEqualTo("PENDING");
        assertThat(provisional.path("overall").isNull()).isTrue();

        for (Map.Entry<UUID, String> work : works.entrySet()) {
            String[] parts = work.getValue().split("\\|");
            evaluated(user, id, work.getKey(), UUID.fromString(parts[0]), TaskType.valueOf(parts[1]), 4);
        }
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> "COMPLETED".equals(result(user, id).path("status").asString()));
        JsonNode completed = result(user, id);
        assertThat(section(completed, "WRITING").path("status").asString()).isEqualTo("SCORED");
        assertThat(completed.path("overall").isNumber()).isTrue();
        assertThat(OutboxAssertions.published(jdbc, COMPLETED))
                .anyMatch(event -> ("exam-sessions/" + id).equals(event.subject()));
    }

    // ---- timers and exits ----

    @Test
    @DisplayName("INV-EXM-02: after the deadline answers are refused and the job submits the module")
    void expiredModuleIsSubmittedByTheJob() throws Exception {
        UUID user = UUID.randomUUID();
        UUID id = uuid(start(user, "DIAGNOSTIC", null, UUID.randomUUID()), "sessionId");
        JsonNode module = current(user, id);
        String itemId = module.path("attempts")
                .get(0)
                .path("attempt")
                .path("items")
                .get(0)
                .path("itemId")
                .asString();
        Fakes.CLOCK.offset = Duration.ofHours(1);

        mvc.perform(put("/api/v1/exam-sessions/" + id + "/modules/"
                                + module.path("moduleId").asString() + "/answers/" + itemId)
                        .with(student(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"answer\":{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]}}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ATTEMPT_TIME_EXPIRED"));

        assertThat(jobs.submitExpiredModules()).isGreaterThanOrEqualTo(1);
        JsonNode session = session(user, id);
        assertThat(session.path("modules").get(0).path("status").asString()).isEqualTo("SUBMITTED");
        assertThat(session.path("currentSection").asString()).isEqualTo("LISTENING");
    }

    @Test
    @DisplayName("AC-12.02.5: Exit exam abandons the session; a session left for 24 hours is abandoned by the job")
    void abandonment() throws Exception {
        UUID user = UUID.randomUUID();
        UUID id = uuid(start(user, "DIAGNOSTIC", null, UUID.randomUUID()), "sessionId");
        mvc.perform(post("/api/v1/exam-sessions/" + id + "/abandonment").with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ABANDONED"));
        mvc.perform(get("/api/v1/exam-sessions/" + id + "/current-module").with(student(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_SESSION_CLOSED"));
        mvc.perform(get("/api/v1/exam-sessions/" + id + "/result").with(student(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EXAM_RESULT_NOT_READY"));

        UUID stale = uuid(start(user, "DIAGNOSTIC", null, UUID.randomUUID()), "sessionId");
        Fakes.CLOCK.offset = Duration.ofHours(25);
        assertThat(jobs.abandonStaleSessions()).isGreaterThanOrEqualTo(1);
        assertThat(session(user, stale).path("status").asString()).isEqualTo("ABANDONED");
    }

    @Test
    @DisplayName("docs/04 §3.11: practice-service down gives 503 and a retry with the same key starts the session")
    void practiceUnavailable() throws Exception {
        UUID user = UUID.randomUUID();
        UUID key = UUID.randomUUID();
        Fakes.PRACTICE.down = true;
        startRequest(user, "DIAGNOSTIC", null, key)
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));
        Fakes.PRACTICE.down = false;
        assertThat(start(user, "DIAGNOSTIC", null, key).path("status").asString())
                .isEqualTo("IN_PROGRESS");
    }

    // ---- projections ----

    @Test
    @DisplayName("INV-EXM-04: the pool takes published TOEFL_2026 sets without a tutor and drops hidden ones")
    void poolFollowsTheBank() throws Exception {
        UUID set = UUID.randomUUID();
        UUID tutorSet = UUID.randomUUID();
        UUID legacy = UUID.randomUUID();
        publish(set, "TOEFL_2026", null);
        publish(tutorSet, "TOEFL_2026", UUID.randomUUID());
        publish(legacy, "LEGACY_2020", null);
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> inPool(set));
        assertThat(inPool(tutorSet)).isFalse();
        assertThat(inPool(legacy)).isFalse();

        ItemSetHiddenV1 hidden = ItemSetHiddenV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setItemSetId(set)
                .setReason("RIGHTS_HOLDER_REQUEST")
                .build();
        send(HIDDEN, set, hidden.getEventId(), hidden);
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> !inPool(set));
    }

    // ---- contracts (ADR-0031) ----

    @TestFactory
    @DisplayName("ADR-0031: mockexam events fulfil the contracts of their consumers")
    Stream<DynamicTest> eventContracts() {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        return ContractTests.messages(CONTRACTS, this, receiver).onClose(receiver::close);
    }

    @Test
    @DisplayName("docs/11 §8.5: every mockexam topic has a message contract")
    void contractsCoverTopics() {
        ContractCoverage.assertMessagesCover(CONTRACTS, List.of(COMPLETED));
    }

    void examCompleted() throws Exception {
        UUID user = UUID.randomUUID();
        entitlements(user, List.of(Entitlement.MOCK_EXAM));
        UUID id = uuid(start(user, "MOCK_EXAM", UUID.randomUUID(), UUID.randomUUID()), "sessionId");
        JsonNode module = current(user, id);
        while (module != null) {
            JsonNode transition = submit(user, id, module, List.of(), false);
            module = transition.path("nextModule").isObject() ? transition.path("nextModule") : null;
        }
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> OutboxAssertions.published(jdbc, COMPLETED).stream()
                        .anyMatch(event -> ("exam-sessions/" + id).equals(event.subject())));
    }

    // ---- helpers ----

    private JsonNode finishMockExam(UUID user, Predicate<UUID> correct) throws Exception {
        entitlements(user, List.of(Entitlement.MOCK_EXAM));
        Fakes.PRACTICE.correct = correct;
        UUID id = uuid(start(user, "MOCK_EXAM", null, UUID.randomUUID()), "sessionId");
        JsonNode module = current(user, id);
        List<String> stages = new ArrayList<>();
        while (module != null) {
            stages.add(module.path("section").asString() + "/"
                    + module.path("stage").asString());
            assertThat(module.has("level"))
                    .as("the level stays hidden during the exam")
                    .isFalse();
            JsonNode transition = submit(user, id, module, List.of(), false);
            module = transition.path("nextModule").isObject() ? transition.path("nextModule") : null;
        }
        assertThat(stages)
                .containsExactly(
                        "READING/ROUTER",
                        "READING/ADAPTIVE",
                        "LISTENING/ROUTER",
                        "LISTENING/ADAPTIVE",
                        "WRITING/LINEAR",
                        "SPEAKING/LINEAR");
        return result(user, id);
    }

    private JsonNode start(UUID user, String kind, @Nullable UUID weekTaskId, UUID key) throws Exception {
        return body(startRequest(user, kind, weekTaskId, key)
                .andExpect(status().isCreated())
                .andReturn());
    }

    private ResultActions startRequest(UUID user, String kind, @Nullable UUID weekTaskId, UUID key) throws Exception {
        String week = weekTaskId == null ? "null" : "\"" + weekTaskId + "\"";
        return mvc.perform(post("/api/v1/exam-sessions")
                .with(student(user))
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"" + kind + "\",\"weekTaskId\":" + week + "}"));
    }

    private JsonNode current(UUID user, UUID id) throws Exception {
        return body(mvc.perform(
                        get("/api/v1/exam-sessions/" + id + "/current-module").with(student(user)))
                .andExpect(status().isOk())
                .andReturn());
    }

    private JsonNode session(UUID user, UUID id) throws Exception {
        return body(mvc.perform(get("/api/v1/exam-sessions/" + id).with(student(user)))
                .andExpect(status().isOk())
                .andReturn());
    }

    private String moduleId(UUID user, UUID id, int position) throws Exception {
        return session(user, id).path("modules").get(position).path("moduleId").asString();
    }

    private JsonNode result(UUID user, UUID id) throws Exception {
        return body(mvc.perform(get("/api/v1/exam-sessions/" + id + "/result").with(student(user)))
                .andExpect(status().isOk())
                .andReturn());
    }

    private void answerAll(UUID user, UUID id, JsonNode module) throws Exception {
        for (JsonNode attempt : module.path("attempts")) {
            for (JsonNode item : attempt.path("attempt").path("items")) {
                mvc.perform(put("/api/v1/exam-sessions/" + id + "/modules/"
                                        + module.path("moduleId").asString() + "/answers/"
                                        + item.path("itemId").asString())
                                .with(student(user))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"answer\":{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]}}"))
                        .andExpect(status().isOk());
            }
        }
    }

    private JsonNode submit(UUID user, UUID id, JsonNode module, List<UUID> submissions, boolean skipSpeaking)
            throws Exception {
        UUID key = UUID.randomUUID();
        String moduleId = module.path("moduleId").asString();
        String content = JSON.writeValueAsString(Map.of("submissionIds", submissions, "speakingSkipped", skipSpeaking));
        JsonNode transition =
                body(mvc.perform(post("/api/v1/exam-sessions/" + id + "/modules/" + moduleId + "/submission")
                                .with(student(user))
                                .header("Idempotency-Key", key.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(content))
                        .andExpect(status().isOk())
                        .andReturn());
        JsonNode replay = body(mvc.perform(post("/api/v1/exam-sessions/" + id + "/modules/" + moduleId + "/submission")
                        .with(student(user))
                        .header("Idempotency-Key", key.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(content))
                .andExpect(status().isOk())
                .andReturn());
        assertThat(replay.path("session").path("currentModuleId").asString())
                .as("a repeated submission returns the same transition")
                .isEqualTo(transition.path("session").path("currentModuleId").asString());
        return transition;
    }

    private static JsonNode section(JsonNode result, String section) {
        for (JsonNode node : result.path("sections")) {
            if (section.equals(node.path("section").asString())) {
                return node;
            }
        }
        throw new AssertionError("No section " + section + " in " + result);
    }

    private boolean inPool(UUID set) {
        return jdbc.sql("SELECT count(*) FROM item_pool WHERE item_set_id = :id AND NOT hidden")
                        .param("id", set)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Test
    @DisplayName("docs/12 stage 9: a recalibrated difficulty replaces the starting one in the item pool")
    void recalibratedDifficulty() throws Exception {
        UUID set = UUID.randomUUID();
        publish(set, "TOEFL_2026", null);
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT count(*) FROM item_pool WHERE item_set_id = :id")
                                .param("id", set)
                                .query(Integer.class)
                                .single()
                        == 1);
        UUID item = UUID.fromString(jdbc.sql("SELECT items->0->>'itemId' FROM item_pool WHERE item_set_id = :id")
                .param("id", set)
                .query(String.class)
                .single());
        var event = com.toefly.events.content.ItemDifficultyRecalibratedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setItemSetId(set)
                .setVersion(1)
                .setTaskType("READ_DAILY_LIFE")
                .setDifficultyB(0.65)
                .setItems(List.of(com.toefly.events.content.RecalibratedItem.newBuilder()
                        .setItemId(item)
                        .setOrdinal(1)
                        .setBOld(0.2)
                        .setBNew(0.65)
                        .setSampleSize(40)
                        .build()))
                .build();

        send(RECALIBRATED, set, event.getEventId(), event);

        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT (items->0->>'b')::float8 FROM item_pool WHERE item_set_id = :id")
                                .param("id", set)
                                .query(Double.class)
                                .single()
                        == 0.65);
        assertThat(jdbc.sql("SELECT b_mean FROM item_pool WHERE item_set_id = :id")
                        .param("id", set)
                        .query(Double.class)
                        .single())
                .isEqualTo(0.65);
        // The real set leaves the pool again: exam forms of other tests take sets of the fake practice only.
        ItemSetHiddenV1 hidden = ItemSetHiddenV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setItemSetId(set)
                .setReason("ADMIN")
                .build();
        send(HIDDEN, set, hidden.getEventId(), hidden);
        Awaitility.await().atMost(Duration.ofSeconds(30)).until(() -> !inPool(set));
    }

    private void publish(UUID set, String format, @Nullable UUID tutor) throws Exception {
        ItemSetPublishedV1 event = ItemSetPublishedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setItemSetId(set)
                .setVersion(1)
                .setTaskType("READ_DAILY_LIFE")
                .setSection("READING")
                .setExamFormat(format)
                .setCefr("B1")
                .setDifficultyB(0.3)
                .setItemCount(2)
                .setEstimatedMinutes(2.0)
                .setTopic("campus notice " + set)
                .setSkills(List.of())
                .setOwnerTutorId(tutor)
                .setItems(List.of(
                        PublishedItem.newBuilder()
                                .setItemId(UUID.randomUUID())
                                .setOrdinal(1)
                                .setB(0.2)
                                .build(),
                        PublishedItem.newBuilder()
                                .setItemId(UUID.randomUUID())
                                .setOrdinal(2)
                                .setB(null)
                                .build()))
                .build();
        send(PUBLISHED, set, event.getEventId(), event);
    }

    private void entitlements(UUID user, List<Entitlement> granted) throws Exception {
        EntitlementsChangedV1 event = EntitlementsChangedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setUserId(user)
                .setEntitlementsVersion(1)
                .setPlanTierCode(PlanTierCode.STUDENT_PRO)
                .setEntitlements(granted)
                .setChangedAt(Instant.now())
                .build();
        send(ENTITLEMENTS, user, event.getEventId(), event);
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT count(*) FROM entitlement_view WHERE user_id = :id")
                                .param("id", user)
                                .query(Long.class)
                                .single()
                        > 0);
    }

    private void evaluated(UUID user, UUID session, UUID submission, UUID itemSet, TaskType type, int score)
            throws Exception {
        SubmissionEvaluatedV1 event = SubmissionEvaluatedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setUserId(user)
                .setSubmissionId(submission)
                .setVersionNo(1)
                .setEvaluationId(UUID.randomUUID())
                .setItemSetId(itemSet)
                .setTaskType(type)
                .setSection(Section.WRITING)
                .setStatus(SubmissionStatus.EVALUATED)
                .setExamSessionId(session)
                .setEvaluatedAt(Instant.now())
                .setRubricScore(score)
                .setCriteria(List.of())
                .setMistakes(List.of())
                .setPromptKey("writing.grade.email")
                .setPromptVersion(1)
                .build();
        send(EVALUATED, user, event.getEventId(), event);
    }

    private void send(String topic, UUID key, UUID eventId, SpecificRecord event) throws Exception {
        EventPayloadSerializer.SerializedPayload payload = serializer.serialize(topic, event);
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(topic, key.toString(), payload.bytes());
            record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("ce_type", topic.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        }
    }

    private static UUID uuid(JsonNode node, String field) {
        return UUID.fromString(node.path(field).asString());
    }

    private static JsonNode body(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private static JwtRequestPostProcessor student(UUID user) {
        return JwtFixtures.student(user);
    }
}
