package com.toefly.contentfactory.adapter;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.stubbing.Scenario;
import com.toefly.common.events.CloudEventHeaders;
import com.toefly.common.events.EventPayloadSerializer;
import com.toefly.common.test.ApicurioTestcontainersConfiguration;
import com.toefly.common.test.JwtFixtures;
import com.toefly.common.test.KafkaTestcontainersConfiguration;
import com.toefly.common.test.OutboxAssertions;
import com.toefly.common.test.PostgresTestcontainersConfiguration;
import com.toefly.common.test.contract.ContractCoverage;
import com.toefly.common.test.contract.ContractMessage;
import com.toefly.common.test.contract.ContractTests;
import com.toefly.common.test.contract.OutboxMessageReceiver;
import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.application.port.in.RunGenerationUseCase;
import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.task.TaskType;
import com.toefly.events.contentfactory.GenerationOrigin;
import com.toefly.events.contentfactory.GenerationRequestedV1;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * content-factory against PostgreSQL, Kafka and Apicurio; ai-gateway and content-service are WireMock stubs that
 * answer with the recorded drafts (no model is called). Covers the stage DoD: the command is idempotent by
 * {@code requestId}, a set passes the stages of docs/08 §8.3 and is published through the outbox, failed attempts
 * return their violations to the generator, three failures fail the slot, a key two solvers disagree with is
 * rejected, an unavailable AI postpones the job, and the admin API with its contracts.
 */
@SpringBootTest(properties = {"toefly.factory.jobs.enabled=false", "toefly.factory.retry-delay=PT5M"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    ContentFactoryComponentIT.Setup.class
})
class ContentFactoryComponentIT {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path CONTRACTS = Path.of("src/test/resources/contracts");
    static final String REQUESTED = "toefly.content-factory.generation-requested.v1";
    static final String GENERATED = "toefly.content-factory.item-set-generated.v1";
    static final String COMPLETIONS = "/internal/v1/ai/chat/completions";
    static final String GENERATOR_MODEL = "openai/gpt-oss-120b";
    static final WireMockServer DEPENDENCIES = new WireMockServer(options().dynamicPort());

    static {
        DEPENDENCIES.start();
    }

    @DynamicPropertySource
    static void dependencies(DynamicPropertyRegistry registry) {
        registry.add("toefly.factory.ai-gateway-url", DEPENDENCIES::baseUrl);
        registry.add("toefly.factory.content-url", DEPENDENCIES::baseUrl);
        registry.add(
                "spring.security.oauth2.client.provider.keycloak.token-uri", () -> DEPENDENCIES.baseUrl() + "/token");
    }

    @AfterAll
    static void stop() {
        DEPENDENCIES.stop();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Setup {
        static final MovableClock CLOCK = new MovableClock();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        KafkaAdmin.NewTopics consumedTopics() {
            return new KafkaAdmin.NewTopics(Stream.of(REQUESTED, REQUESTED + ".retry", REQUESTED + ".dlq")
                    .map(topic ->
                            TopicBuilder.name(topic).partitions(3).replicas(1).build())
                    .toArray(NewTopic[]::new));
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

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    EventPayloadSerializer serializer;

    @Autowired
    KafkaContainer kafka;

    @Autowired
    KafkaListenerEndpointRegistry listenerRegistry;

    @Autowired
    RunGenerationUseCase worker;

    @Value("${toefly.events.registry-url}")
    String registryUrl;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void stubs() {
        Awaitility.await()
                .atMost(Duration.ofMinutes(3))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> listenerRegistry.getAllListenerContainers().stream()
                        .filter(MessageListenerContainer::isRunning)
                        .allMatch(c -> c.getAssignedPartitions() != null
                                && !c.getAssignedPartitions().isEmpty()));
        // Earlier tests may leave open jobs behind; only the jobs of this test run.
        jdbc.sql("UPDATE generation_job SET status = 'FAILED' WHERE status NOT IN ('COMPLETED', 'PARTIAL', 'FAILED')")
                .update();
        Setup.CLOCK.offset = Duration.ZERO;
        DEPENDENCIES.resetAll();
        DEPENDENCIES.stubFor(post(urlPathEqualTo("/token"))
                .willReturn(okJson("{\"access_token\":\"svc\",\"token_type\":\"Bearer\",\"expires_in\":300}")));
        DEPENDENCIES.stubFor(
                WireMock.get(urlPathEqualTo("/internal/v1/item-sets/examples")).willReturn(okJson(examples())));
        DEPENDENCIES.stubFor(
                post(urlPathEqualTo("/internal/v1/item-sets/similarity-check")).willReturn(okJson("""
                        {"maxCosine": 0.41, "nearest": [], "maxNgramOverlap": 0.0, "longestCommonRunWords": 3}
                        """)));
        stubSolver(correctAnswers(TaskType.LISTEN_ACADEMIC_TALK), "qwen/qwen3.8-27b");
        stubValidator("PASS");
    }

    @Test
    @DisplayName("docs/08 §8.3: a command becomes a validated set, published IN_REVIEW with its generation block")
    void commandToPublishedSet() throws Exception {
        stubGenerator(TaskType.LISTEN_ACADEMIC_TALK, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK));
        UUID requestId = UUID.randomUUID();
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        Object mark = receiver.mark(GENERATED);

        send(command(requestId, TaskType.LISTEN_ACADEMIC_TALK, 1, "Biology"));
        UUID jobId = awaitJob(requestId);
        runUntilDone(jobId);

        assertThat(jobStatus(jobId)).isEqualTo("COMPLETED");
        ContractMessage message = receiver.receive(GENERATED, mark);
        @SuppressWarnings("unchecked")
        Map<String, Object> body = (Map<String, Object>) message.body();
        assertThat(body)
                .containsEntry("requestId", requestId.toString())
                .containsEntry("taskType", "LISTEN_ACADEMIC_TALK")
                .containsEntry("recommendedStatus", "IN_REVIEW")
                .containsEntry("modelId", GENERATOR_MODEL);
        assertThat(message.key()).isEqualTo(requestId.toString());
        JsonNode payload = JSON.readTree((String) body.get("payload"));
        assertThat(payload.path("stimulus").path("audio").path("origin").asString())
                .isEqualTo("TTS");
        assertThat(payload.path("items")).hasSize(4);
        JsonNode generation = JSON.readTree((String) body.get("generation"));
        assertThat(generation.path("trust").asString()).isEqualTo("CANARY");
        assertThat(generation.path("solver").path("agreement").asString()).isEqualTo("PASS");
        assertThat(generation.path("reasons").toString()).contains("audio", "trust");
        assertThat(generation.path("fewShotItemSetIds")).hasSize(2);
        // The examples were asked with the target difficulty and the topic area (hybrid search, decision 5).
        DEPENDENCIES.verify(WireMock.getRequestedFor(urlPathEqualTo("/internal/v1/item-sets/examples"))
                .withQueryParam("taskType", equalTo("LISTEN_ACADEMIC_TALK"))
                .withQueryParam("topic", equalTo("Biology")));
        // The solver ran without the generator's model (06 §2.4).
        DEPENDENCIES.verify(postRequestedFor(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.solve")))
                .withRequestBody(matchingJsonPath("$.variables.generatorModel", equalTo(GENERATOR_MODEL))));
        mvc.perform(get("/api/v1/admin/generation-jobs/" + jobId).with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.published").value(1))
                .andExpect(jsonPath("$.slots[0].status").value("PUBLISHED"))
                .andExpect(jsonPath("$.slots[0].itemSetId").value(body.get("itemSetId")));
    }

    @Test
    @DisplayName("INV-FAC-02: the same requestId twice makes one job")
    void idempotentByRequestId() throws Exception {
        UUID requestId = UUID.randomUUID();
        GenerationRequestedV1 command = command(requestId, TaskType.READ_DAILY_LIFE, 2, null);

        send(command);
        send(GenerationRequestedV1.newBuilder(command)
                .setEventId(UUID.randomUUID())
                .build());
        awaitJob(requestId);
        Thread.sleep(1_000);

        assertThat(jdbc.sql("SELECT count(*) FROM generation_job WHERE request_id = :r")
                        .param("r", requestId)
                        .query(Long.class)
                        .single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM generation_slot s JOIN generation_job j ON j.id = s.job_id"
                                + " WHERE j.request_id = :r")
                        .param("r", requestId)
                        .query(Long.class)
                        .single())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("a broken attempt goes back to the generator with its violations; the next attempt passes")
    void regenerationWithFeedback() throws Exception {
        Map<String, Object> broken = Drafts.copy(Drafts.of(TaskType.LISTEN_ACADEMIC_TALK));
        @SuppressWarnings("unchecked")
        List<Object> questions = (List<Object>) broken.get("questions");
        questions.removeLast();
        stubGeneratorSequence(TaskType.LISTEN_ACADEMIC_TALK, broken, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK));
        UUID jobId = admin(TaskType.LISTEN_ACADEMIC_TALK, 1);

        runUntilDone(jobId);

        assertThat(jobStatus(jobId)).isEqualTo("COMPLETED");
        assertThat(slotAttempts(jobId)).isEqualTo(2);
        DEPENDENCIES.verify(postRequestedFor(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.generate.LISTEN_ACADEMIC_TALK")))
                .withRequestBody(matchingJsonPath("$.variables.feedback", WireMock.containing("exactly 4 questions"))));
        List<String> verdicts = jdbc.sql(
                        "SELECT verdict FROM validation_report WHERE generation_job_id = :j ORDER BY attempt")
                .param("j", jobId)
                .query(String.class)
                .list();
        assertThat(verdicts).containsExactly("FAIL", "WARN");
    }

    @Test
    @DisplayName("INV-FAC-03: three failed attempts fail the slot; the admin retries the job")
    void threeFailuresThenRetry() throws Exception {
        Map<String, Object> broken = Drafts.copy(Drafts.of(TaskType.READ_DAILY_LIFE));
        broken.put("genre", "POEM");
        stubGenerator(TaskType.READ_DAILY_LIFE, broken);
        UUID jobId = admin(TaskType.READ_DAILY_LIFE, 1);

        runUntilDone(jobId);

        assertThat(jobStatus(jobId)).isEqualTo("FAILED");
        assertThat(slotAttempts(jobId)).isEqualTo(3);
        mvc.perform(WireMockless.post("/api/v1/admin/generation-jobs/" + jobId + "/retry")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.slots[0].attempts").value(0));
        mvc.perform(WireMockless.post("/api/v1/admin/generation-jobs/" + UUID.randomUUID() + "/retry")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("docs/06 §5.8: two solvers agreeing against the key reject the attempt")
    void rejectedKey() throws Exception {
        stubGenerator(TaskType.LISTEN_ACADEMIC_TALK, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK));
        List<Map<String, Object>> wrong = correctAnswers(TaskType.LISTEN_ACADEMIC_TALK);
        wrong.get(1).put("answer", "Fewer birds are singing at once.");
        stubSolver(wrong, "qwen/qwen3.8-27b");
        UUID jobId = admin(TaskType.LISTEN_ACADEMIC_TALK, 1);

        worker.runNext();

        String stages = jdbc.sql("SELECT stages::text FROM validation_report WHERE generation_job_id = :j")
                .param("j", jobId)
                .query(String.class)
                .single();
        assertThat(stages).contains("REJECTED_KEY");
        assertThat(slotAttempts(jobId)).isEqualTo(1);
        DEPENDENCIES.verify(postRequestedFor(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.modelOverride", equalTo("GROQ:openai/gpt-oss-20b"))));
    }

    @Test
    @DisplayName("an unavailable AI postpones the job and spends no attempt; a day of outages fails it")
    void unavailableAiPostpones() throws Exception {
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.useCase", equalTo("ITEM_GENERATION")))
                .willReturn(aResponse().withStatus(503).withHeader("Retry-After", "120")));
        UUID jobId = admin(TaskType.WRITE_EMAIL, 1);

        worker.runNext();

        assertThat(slotAttempts(jobId)).isZero();
        Instant next = jdbc.sql("SELECT next_run_at FROM generation_job WHERE id = :j")
                .param("j", jobId)
                .query(java.sql.Timestamp.class)
                .single()
                .toInstant();
        assertThat(next).isAfter(Instant.now().plusSeconds(100));
        assertThat(worker.runNext()).as("nothing is due before Retry-After").isFalse();

        Setup.CLOCK.offset = Duration.ofHours(25);
        worker.runNext();

        assertThat(jobStatus(jobId)).isEqualTo("FAILED");
    }

    @Test
    @DisplayName("decision 1: a busy solver keeps the draft, and the next run goes on from it without generating again")
    void busySolverKeepsTheDraft() throws Exception {
        stubGenerator(TaskType.LISTEN_ACADEMIC_TALK, Drafts.of(TaskType.LISTEN_ACADEMIC_TALK));
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .inScenario("busy solver")
                .whenScenarioStateIs(Scenario.STARTED)
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.solve")))
                .willReturn(aResponse().withStatus(503).withHeader("Retry-After", "60"))
                .willSetStateTo("free"));
        UUID jobId = admin(TaskType.LISTEN_ACADEMIC_TALK, 1);

        worker.runNext();

        assertThat(slotAttempts(jobId)).isZero();
        assertThat(jdbc.sql("SELECT attempt FROM generation_draft WHERE generation_job_id = :j")
                        .param("j", jobId)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);

        Setup.CLOCK.offset = Duration.ofMinutes(2);
        runUntilDone(jobId);

        assertThat(jobStatus(jobId)).isEqualTo("COMPLETED");
        DEPENDENCIES.verify(
                1,
                postRequestedFor(urlPathEqualTo(COMPLETIONS))
                        .withRequestBody(
                                matchingJsonPath("$.promptKey", equalTo(TaskType.LISTEN_ACADEMIC_TALK.promptKey()))));
        assertThat(jdbc.sql("SELECT count(*) FROM generation_draft WHERE generation_job_id = :j")
                        .param("j", jobId)
                        .query(Integer.class)
                        .single())
                .as("a finished attempt drops its draft")
                .isZero();
    }

    @Test
    @DisplayName("docs/05 §6.3: only administrators see the jobs; the request is idempotent by its key")
    void adminApi() throws Exception {
        UUID key = UUID.randomUUID();
        String body = """
                {"taskType": "WRITE_EMAIL", "count": 2, "targetCefr": "B1", "topicArea": "Housing"}
                """;
        String first = mvc.perform(WireMockless.post("/api/v1/admin/generation-requests")
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.origin").value("ADMIN"))
                .andExpect(jsonPath("$.slots.length()").value(2))
                .andReturn()
                .getResponse()
                .getContentAsString();
        mvc.perform(WireMockless.post("/api/v1/admin/generation-requests")
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.jobId")
                        .value(JSON.readTree(first).path("jobId").asString()));
        mvc.perform(get("/api/v1/admin/generation-jobs")
                        .param("taskType", "WRITE_EMAIL")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].taskType").value("WRITE_EMAIL"));
        mvc.perform(get("/api/v1/admin/generation-jobs").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isForbidden());
        mvc.perform(WireMockless.post("/api/v1/admin/generation-requests")
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isPreconditionRequired());
        mvc.perform(get("/api/v1/admin/validation-reports/" + UUID.randomUUID())
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("the validation report of an attempt shows its stages, the draft and the payload")
    void validationReport() throws Exception {
        stubGenerator(TaskType.WRITE_EMAIL, Drafts.of(TaskType.WRITE_EMAIL));
        UUID jobId = admin(TaskType.WRITE_EMAIL, 1);
        runUntilDone(jobId);
        String reportId = jdbc.sql("SELECT report_id::text FROM generation_slot WHERE job_id = :j")
                .param("j", jobId)
                .query(String.class)
                .single();

        mvc.perform(get("/api/v1/admin/validation-reports/" + reportId).with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verdict").value("WARN"))
                .andExpect(jsonPath("$.recommendedStatus").value("IN_REVIEW"))
                .andExpect(
                        jsonPath("$.stages[?(@.stage == 'RULE_CHECK')].passed").value(true))
                .andExpect(jsonPath("$.payload.stimulus.timeLimitSeconds").value(420))
                .andExpect(jsonPath("$.draft.topic").value("Asking a landlord to fix a heater"));
        // Open tasks have no solver (decision 8).
        DEPENDENCIES.verify(
                0,
                postRequestedFor(urlPathEqualTo(COMPLETIONS))
                        .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.solve"))));
    }

    @TestFactory
    @DisplayName("ADR-0031: item-set-generated fulfils the contract of content-service")
    Stream<DynamicTest> messageContracts() {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        return ContractTests.messages(CONTRACTS, this, receiver).onClose(receiver::close);
    }

    @Test
    @DisplayName("docs/11 §8.5: every topic of content-factory has a message contract")
    void contractsCoverTopics() {
        ContractCoverage.assertMessagesCover(CONTRACTS, List.of(GENERATED));
    }

    /** Trigger of {@code item_set_generated.yml}. */
    void itemSetGenerated() throws Exception {
        stubs();
        stubGenerator(TaskType.READ_DAILY_LIFE, Drafts.of(TaskType.READ_DAILY_LIFE));
        stubSolver(correctAnswers(TaskType.READ_DAILY_LIFE), "qwen/qwen3.8-27b");
        UUID jobId = admin(TaskType.READ_DAILY_LIFE, 1);
        runUntilDone(jobId);
        assertThat(OutboxAssertions.published(jdbc, GENERATED)).isNotEmpty();
    }

    // ---- helpers ----

    /** MockMvc POST without a WireMock clash on the static import name. */
    static final class WireMockless {
        static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder post(String url) {
            return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url);
        }
    }

    private UUID admin(TaskType type, int count) throws Exception {
        String response = mvc.perform(WireMockless.post("/api/v1/admin/generation-requests")
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .header("Idempotency-Key", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                "{\"taskType\": \"" + type + "\", \"count\": " + count + ", \"priority\": \"URGENT\"}"))
                .andExpect(status().isAccepted())
                .andReturn()
                .getResponse()
                .getContentAsString();
        return UUID.fromString(JSON.readTree(response).path("jobId").asString());
    }

    private void runUntilDone(UUID jobId) {
        for (int i = 0; i < 12 && !List.of("COMPLETED", "PARTIAL", "FAILED").contains(jobStatus(jobId)); i++) {
            worker.runNext();
        }
    }

    private String jobStatus(UUID jobId) {
        return jdbc.sql("SELECT status FROM generation_job WHERE id = :j")
                .param("j", jobId)
                .query(String.class)
                .single();
    }

    private int slotAttempts(UUID jobId) {
        return jdbc.sql("SELECT attempts FROM generation_slot WHERE job_id = :j AND slot_no = 1")
                .param("j", jobId)
                .query(Integer.class)
                .single();
    }

    private UUID awaitJob(UUID requestId) {
        return Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(
                        () -> jdbc.sql("SELECT id FROM generation_job WHERE request_id = :r")
                                .param("r", requestId)
                                .query(UUID.class)
                                .optional()
                                .orElse(null),
                        id -> id != null);
    }

    static GenerationRequestedV1 command(UUID requestId, TaskType type, int count, String topicArea) {
        return GenerationRequestedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setRequestId(requestId)
                .setOrigin(GenerationOrigin.PLANNING)
                .setPriority("URGENT")
                .setTaskType(type.name())
                .setCount(count)
                .setTargetCefr("B2")
                .setTargetDifficulty(0.55)
                .setTopicArea(topicArea)
                .setRequestedBy("planning-service")
                .build();
    }

    private void send(GenerationRequestedV1 event) throws Exception {
        EventPayloadSerializer.SerializedPayload payload = serializer.serialize(REQUESTED, event);
        Properties properties = new Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record =
                    new ProducerRecord<>(REQUESTED, event.getRequestId().toString(), payload.bytes());
            record.headers()
                    .add(CloudEventHeaders.ID, event.getEventId().toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("ce_type", REQUESTED.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        }
    }

    static String examples() {
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 1; i <= 2; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("itemSetId", "5e2b0000-0000-4000-8000-00000000000" + i);
            item.put("taskType", "LISTEN_ACADEMIC_TALK");
            item.put("topic", "example " + i);
            item.put("difficultyB", 0.5);
            item.put("payload", Map.of("stimulus", Map.of("contextLine", "Listen to part of a lecture.")));
            items.add(item);
        }
        return JSON.writeValueAsString(Map.of("items", items));
    }

    static String completion(Map<String, Object> output, String model) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("output", output);
        response.put("text", null);
        response.put(
                "aiStamp",
                Map.of(
                        "aiCallId",
                        UUID.randomUUID().toString(),
                        "promptVersion",
                        1,
                        "provider",
                        "GROQ",
                        "model",
                        model,
                        "fallbackDepth",
                        0,
                        "degraded",
                        false,
                        "cacheHit",
                        false,
                        "createdAt",
                        Instant.now().toString()));
        response.put("usage", Map.of("inputTokens", 1000, "outputTokens", 800, "latencyMs", 900));
        response.put("integrityFlags", List.of());
        return JSON.writeValueAsString(response);
    }

    static void stubGenerator(TaskType type, Map<String, Object> draft) {
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo(type.promptKey())))
                .willReturn(okJson(completion(draft, GENERATOR_MODEL))));
    }

    static void stubGeneratorSequence(TaskType type, Map<String, Object> first, Map<String, Object> then) {
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .inScenario("regeneration")
                .whenScenarioStateIs(Scenario.STARTED)
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo(type.promptKey())))
                .willReturn(okJson(completion(first, GENERATOR_MODEL)))
                .willSetStateTo("second"));
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .inScenario("regeneration")
                .whenScenarioStateIs("second")
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo(type.promptKey())))
                .willReturn(okJson(completion(then, GENERATOR_MODEL))));
    }

    static void stubSolver(List<Map<String, Object>> answers, String model) {
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.solve")))
                .willReturn(okJson(completion(Map.of("answers", answers), model))));
    }

    static void stubValidator(String verdict) {
        DEPENDENCIES.stubFor(post(urlPathEqualTo(COMPLETIONS))
                .withRequestBody(matchingJsonPath("$.promptKey", equalTo("factory.validate")))
                .willReturn(okJson(completion(Map.of("issues", List.of(), "verdict", verdict), "openai/gpt-oss-20b"))));
    }

    /** The keyed option of every recorded question, as a confident solver would give it. */
    static List<Map<String, Object>> correctAnswers(TaskType type) {
        List<Map<String, Object>> answers = new ArrayList<>();
        List<Map<String, Object>> questions = Tree.maps(Drafts.of(type), "questions");
        for (int i = 0; i < questions.size(); i++) {
            Map<String, Object> answer = new LinkedHashMap<>();
            answer.put("ordinal", i + 1);
            answer.put("answer", Tree.text(Tree.map(questions.get(i), "correct"), "text"));
            answer.put("confidence", 0.92);
            answer.put("reasoning", "The talk states it.");
            answer.put("otherPlausible", List.of());
            answers.add(answer);
        }
        return answers;
    }
}
