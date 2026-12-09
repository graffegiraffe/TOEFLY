package com.toefly.content.adapter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.toefly.common.test.contract.MockMvcExchanger;
import com.toefly.common.test.contract.OutboxMessageReceiver;
import com.toefly.content.application.port.in.ImportReport;
import com.toefly.content.application.port.in.ImportSeedUseCase;
import com.toefly.events.speech.AudioPurpose;
import com.toefly.events.speech.AudioSynthesizedV1;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/** Seed import, keyless delivery, search and moderation on a synthetic bundle with our own texts. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    ContentComponentIT.Topics.class
})
class ContentComponentIT {

    /** The consumed topic exists before the listener subscribes; a topic created later is seen only on a metadata refresh. */
    static final String AUDIO_SYNTHESIZED = "toefly.speech.audio-synthesized.v1";

    static final String GENERATED = "toefly.content-factory.item-set-generated.v1";
    static final String ATTEMPT_SCORED = "toefly.practice.attempt-scored.v1";
    static final String ACCOUNT_DELETION = "toefly.profile.account-deletion-requested.v1";
    static final String PUBLISHED = "toefly.content.item-set-published.v1";
    static final String RECALIBRATED = "toefly.content.item-difficulty-recalibrated.v1";

    @TestConfiguration(proxyBeanMethods = false)
    static class Topics {
        @Bean
        KafkaAdmin.NewTopics consumedTopics() {
            return new KafkaAdmin.NewTopics(Stream.of(AUDIO_SYNTHESIZED, GENERATED, ATTEMPT_SCORED, ACCOUNT_DELETION)
                    .flatMap(topic -> Stream.of(topic, topic + ".retry", topic + ".dlq"))
                    .map(topic ->
                            TopicBuilder.name(topic).partitions(3).replicas(1).build())
                    .toArray(NewTopic[]::new));
        }
    }

    static final Path SEED = createSeed();

    @DynamicPropertySource
    static void seed(DynamicPropertyRegistry registry) {
        registry.add("toefly.content.seed.location", () -> "dir:" + SEED);
        registry.add("toefly.content.embeddings.url", () -> "http://localhost:1");
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    ImportSeedUseCase importer;

    @MockitoBean
    JwtDecoder jwtDecoder;

    static String itemSetId;

    @Test
    @Order(1)
    @DisplayName("US-28.01: the first import creates the sets and publishes item-set-published once per set")
    void firstImport() {
        ImportReport report = importer.run(Optional.empty(), false);

        assertThat(report.sources())
                .filteredOn(s -> s.sourceCode().equals("demo-reading"))
                .singleElement()
                .satisfies(s -> {
                    assertThat(s.status()).isEqualTo("DONE");
                    assertThat(s.created()).isEqualTo(4);
                });
        // a source whose file does not match its manifest hash fails alone and does not block the others
        assertThat(report.sources())
                .filteredOn(s -> s.sourceCode().equals("broken-source"))
                .singleElement()
                .satisfies(s -> assertThat(s.status()).isEqualTo("FAILED"));
        assertThat(OutboxAssertions.published(jdbc, "toefly.content.item-set-published.v1"))
                .hasSize(2);
        itemSetId = jdbc.sql("SELECT id::text FROM item_set WHERE seed_id = 'demo-reading/climate-001'")
                .query(String.class)
                .single();
    }

    @Test
    @Order(2)
    @DisplayName("a repeated import changes nothing (idempotent by bundle hash)")
    void secondImportIsSkipped() {
        ImportReport report = importer.run(Optional.empty(), false);

        assertThat(report.sources())
                .filteredOn(s -> s.sourceCode().equals("demo-reading"))
                .singleElement()
                .satisfies(s -> assertThat(s.status()).isEqualTo("SKIPPED"));
        assertThat(jdbc.sql("SELECT count(*) FROM item_set")
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
        assertThat(OutboxAssertions.published(jdbc, "toefly.content.item-set-published.v1"))
                .hasSize(2);
    }

    @Test
    @Order(3)
    @DisplayName("the administrator sees the extraction warnings of a set, a student does not")
    void extractionWarnings() throws Exception {
        String library = jdbc.sql("SELECT id::text FROM item_set WHERE seed_id = 'demo-reading/library-002'")
                .query(String.class)
                .single();
        mvc.perform(get("/api/v1/admin/item-sets/" + library).with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.extraction.method").value("TEXT_LAYER"))
                .andExpect(jsonPath("$.extraction.warnings[0]").value("library-002: option B has no explanation"));
        mvc.perform(get("/api/v1/admin/item-sets")
                        .param("sourceCode", "demo-reading")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(jsonPath("$.items[?(@.id == '%s')].extractionWarnings".formatted(library))
                        .value(1));
        mvc.perform(get("/api/v1/item-sets/" + library).with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(jsonPath("$.extraction").doesNotExist());
    }

    @Test
    @Order(3)
    @DisplayName("a student sees the source and no answer keys")
    void studentGetsKeylessSet() throws Exception {
        mvc.perform(get("/api/v1/item-sets/" + itemSetId).with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source.attribution").value("Synthetic fixture, written for the tests"))
                .andExpect(jsonPath("$.payload.items[0].prompt").exists())
                .andExpect(jsonPath("$.payload.items[0].answerKey").doesNotExist())
                .andExpect(jsonPath("$.payload.items[0].explanation").doesNotExist());
    }

    @Test
    @Order(4)
    @DisplayName("full-text search finds a set by a word of its text and reports the mode")
    void searchFindsByKeyword() throws Exception {
        mvc.perform(get("/api/v1/item-sets/search")
                        .param("q", "photosynthesis")
                        .with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("FULL_TEXT"))
                .andExpect(jsonPath("$.hits[0].itemSet.id").value(itemSetId));
    }

    @Test
    @Order(5)
    @DisplayName("the catalog filters by legacy and paginates by cursor")
    void catalogFilters() throws Exception {
        mvc.perform(get("/api/v1/item-sets").param("limit", "1").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.page.hasMore").value(true))
                .andExpect(jsonPath("$.page.nextCursor").isNotEmpty());
        mvc.perform(get("/api/v1/item-sets").param("legacy", "true").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/item-sets").param("cursor", "garbage").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    @Test
    @Order(6)
    @DisplayName("a student cannot reach the admin API")
    void studentIsForbidden() throws Exception {
        mvc.perform(get("/api/v1/admin/item-sets").with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(7)
    @DisplayName("US-28.01: a hidden set is not given to students and item-set-hidden is published")
    void hideSet() throws Exception {
        mvc.perform(patch("/api/v1/admin/item-sets/" + itemSetId)
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"HIDDEN\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("HIDDEN"));

        mvc.perform(get("/api/v1/item-sets/" + itemSetId).with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ITEM_SET_UNAVAILABLE"));
        mvc.perform(get("/api/v1/item-sets/search")
                        .param("q", "photosynthesis")
                        .with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(jsonPath("$.hits.length()").value(0));
        assertThat(OutboxAssertions.published(jdbc, "toefly.content.item-set-hidden.v1"))
                .hasSize(1);
    }

    @Test
    @Order(8)
    @DisplayName("a changed seed file updates content and leaves the administrator's HIDDEN status alone")
    void reimportKeepsAdminStatus() throws Exception {
        rewriteClimateTopic("Climate and plants, revised");
        importer.run(Optional.empty(), false);

        assertThat(jdbc.sql("SELECT status FROM item_set WHERE id = CAST(:id AS uuid)")
                        .param("id", itemSetId)
                        .query(String.class)
                        .single())
                .isEqualTo("HIDDEN");
        assertThat(jdbc.sql("SELECT version FROM item_set WHERE id = CAST(:id AS uuid)")
                        .param("id", itemSetId)
                        .query(Integer.class)
                        .single())
                .isEqualTo(2);
        assertThat(jdbc.sql("SELECT count(*) FROM item_set_revision WHERE item_set_id = CAST(:id AS uuid)")
                        .param("id", itemSetId)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    @Test
    @Order(9)
    @DisplayName("a report is accepted once and an administrator can close it")
    void reports() throws Exception {
        UUID student = UUID.randomUUID();
        String body = "{\"itemSetId\":\"" + itemSetId + "\",\"reason\":\"TYPO\",\"itemOrdinal\":1}";
        String created = mvc.perform(post("/api/v1/item-reports")
                        .with(JwtFixtures.student(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse()
                .getContentAsString();
        mvc.perform(post("/api/v1/item-reports")
                        .with(JwtFixtures.student(student))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isConflict());

        String reportId = tools.jackson.databind.json.JsonMapper.builder()
                .build()
                .readTree(created)
                .get("id")
                .asString();
        mvc.perform(patch("/api/v1/admin/item-reports/" + reportId)
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"DISMISSED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DISMISSED"));
    }

    @Test
    @Order(9)
    @DisplayName("unknown ids answer 404 Problem Details")
    void notFound() throws Exception {
        UUID unknown = UUID.randomUUID();
        mvc.perform(get("/api/v1/item-sets/" + unknown).with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(post("/api/v1/item-reports")
                        .with(JwtFixtures.student(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemSetId\":\"" + unknown + "\",\"reason\":\"TYPO\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/admin/sources/nope/hide").with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(patch("/api/v1/admin/item-reports/" + unknown)
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"outcome\":\"RESOLVED\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(10)
    @DisplayName("US-28.01: hiding a source hides all of its approved sets")
    void takedown() throws Exception {
        mvc.perform(post("/api/v1/admin/sources/demo-reading/hide").with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hidden").value(1));
    }

    @Test
    @Order(11)
    @DisplayName("units: an unreviewed one waits for approval, a reviewed one is served at once")
    void units() throws Exception {
        UUID student = UUID.randomUUID();
        mvc.perform(get("/api/v1/vocabulary-units").with(JwtFixtures.student(student)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].words[0].word").value("mural"));
        mvc.perform(get("/api/v1/grammar-units").with(JwtFixtures.student(student)))
                .andExpect(jsonPath("$.items.length()").value(0));
        mvc.perform(get("/api/v1/admin/grammar-units").with(JwtFixtures.student(student)))
                .andExpect(status().isForbidden());

        String id = jdbc.sql("SELECT id::text FROM grammar_unit")
                .query(String.class)
                .single();
        mvc.perform(get("/api/v1/grammar-units/" + id).with(JwtFixtures.student(student)))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/admin/grammar-units").with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(jsonPath("$.items[0].status").value("IN_REVIEW"))
                .andExpect(jsonPath("$.items[0].extraction.method").value("OCR_LLM"))
                .andExpect(jsonPath("$.items[0].extraction.warnings[0]")
                        .value("grammar-u01: exercise B: 2 of 9 items skipped"));
        mvc.perform(post("/api/v1/admin/grammar-units/" + id + "/approval").with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("APPROVED"));
        mvc.perform(get("/api/v1/grammar-units")
                        .param("framework", "ROUND_UP_5")
                        .with(JwtFixtures.student(student)))
                .andExpect(jsonPath("$.items[0].title").value("Present forms"))
                .andExpect(jsonPath("$.items[0].extraction").doesNotExist());
        mvc.perform(post("/api/v1/admin/vocabulary-units/" + UUID.randomUUID() + "/approval")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    @Order(12)
    @DisplayName("a repeated import keeps units unchanged")
    void unitsAreIdempotent() {
        importer.run(Optional.empty(), false);
        assertThat(jdbc.sql("SELECT count(*) FROM grammar_unit")
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM vocabulary_unit")
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
    }

    // Contracts of the consumers of content events (ADR-0031, docs/11-quality-testing.md section 8.4).

    static final Path CONTRACTS = Path.of("src/test/resources/contracts");

    @Value("${toefly.events.registry-url}")
    String registryUrl;

    @TestFactory
    @Order(20)
    @DisplayName("ADR-0031 content events fulfil the contracts of their consumers")
    Stream<DynamicTest> eventContracts() {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        return ContractTests.messages(CONTRACTS, this, receiver).onClose(receiver::close);
    }

    @Test
    @Order(21)
    @DisplayName("docs/11 section 8.5: every published content topic has a message contract")
    void contractsCoverTopics() {
        ContractCoverage.assertMessagesCover(
                CONTRACTS,
                List.of("toefly.content.item-set-published.v1", "toefly.content.item-set-hidden.v1", RECALIBRATED));
    }

    @TestFactory
    @Order(22)
    @DisplayName("ADR-0031 the unit lists fulfil the contracts of planning-service (docs/12 phase 4, decision 10)")
    Stream<DynamicTest> restContracts() {
        return ContractTests.rest(
                CONTRACTS.resolve("planning-service"),
                MockMvcExchanger.of(mvc, JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")));
    }

    // ---- searches of the tutor agent (docs/12 phase 5c, decision 2) ----

    static final String EMAIL_JOB = "7a000000-0000-4000-8000-000000000001";
    static final String EMAIL_LIBRARY = "7a000000-0000-4000-8000-000000000002";
    static final String EMAIL_EASY = "7a000000-0000-4000-8000-000000000003";
    static final String EMAIL_RESERVED = "7a000000-0000-4000-8000-000000000004";
    static final String EMAIL_HIDDEN = "7a000000-0000-4000-8000-000000000005";
    static final String EMAIL_HARD = "7a000000-0000-4000-8000-000000000006";

    @TestFactory
    @Order(23)
    @DisplayName("ADR-0031 the searches fulfil the contracts of tutor-agent-service")
    Stream<DynamicTest> tutorAgentContracts() {
        prepareTutorSearchData();
        return ContractTests.rest(
                CONTRACTS.resolve("tutor-agent-service"),
                MockMvcExchanger.of(mvc, JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")));
    }

    @Test
    @Order(24)
    @DisplayName("searchItemSetsInternal: difficulty band, skill, topic; never hidden or exam-reserved sets")
    void searchItemSetsInternal() throws Exception {
        prepareTutorSearchData();
        search("{\"taskType\":\"WRITE_EMAIL\",\"referenceB\":0.1,\"limit\":5}")
                .andExpect(jsonPath("$.items[*].itemSetId")
                        .value(org.hamcrest.Matchers.contains(EMAIL_JOB, EMAIL_LIBRARY)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"difficulty\":\"EASIER\",\"referenceB\":0.1}")
                .andExpect(jsonPath("$.items[*].itemSetId").value(org.hamcrest.Matchers.contains(EMAIL_EASY)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"difficulty\":\"HARDER\",\"referenceB\":0.1}")
                .andExpect(jsonPath("$.items[*].itemSetId").value(org.hamcrest.Matchers.contains(EMAIL_HARD)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"skillFocus\":\"WRITING.REQUEST\"}")
                .andExpect(jsonPath("$.items[*].itemSetId").value(org.hamcrest.Matchers.contains(EMAIL_HARD)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"skillFocus\":\"Writing.Email\"}")
                .andExpect(jsonPath("$.items[*].itemSetId").value(org.hamcrest.Matchers.contains(EMAIL_JOB)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"topic\":\"library\"}")
                .andExpect(jsonPath("$.items[*].itemSetId").value(org.hamcrest.Matchers.contains(EMAIL_LIBRARY)));
        search("{\"taskType\":\"WRITE_EMAIL\",\"excludeItemSetIds\":[\"" + EMAIL_JOB + "\",\"" + EMAIL_EASY + "\"]}")
                .andExpect(jsonPath("$.items[*].itemSetId")
                        .value(org.hamcrest.Matchers.contains(EMAIL_LIBRARY, EMAIL_HARD)));
        mvc.perform(post("/internal/v1/item-sets/search")
                        .with(JwtFixtures.student(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"WRITE_EMAIL\",\"limit\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));
        mvc.perform(post("/internal/v1/item-sets/search")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"WRITE_EMAIL\",\"limit\":9}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/v1/item-sets/search")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"limit\":1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/internal/v1/item-sets/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"WRITE_EMAIL\"}"))
                .andExpect(status().isUnauthorized());
        // the rest of /internal stays for the service token only
        mvc.perform(get("/internal/v1/item-sets/" + EMAIL_JOB).with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(25)
    @DisplayName("searchGrammarUnitsInternal: a subcategory through the taxonomy, a topic by the words of titles")
    void searchGrammarUnitsInternal() throws Exception {
        prepareTutorSearchData();
        mvc.perform(get("/internal/v1/grammar-units/search")
                        .param("subcategory", "GRAMMAR.VERB_TENSES")
                        .with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.units[0].code").value("ROUNDUP5.U01"))
                .andExpect(jsonPath("$.units[0].source").value("Demo reading"));
        mvc.perform(get("/internal/v1/grammar-units/search")
                        .param("topic", "present perfect vs past simple")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.units[0].title").value("Present forms"));
        mvc.perform(get("/internal/v1/grammar-units/search")
                        .param("subcategory", "GRAMMAR.ARTICLES")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.units").isEmpty());
        mvc.perform(get("/internal/v1/grammar-units/search").param("topic", "present"))
                .andExpect(status().isUnauthorized());
    }

    private org.springframework.test.web.servlet.ResultActions search(String body) throws Exception {
        return mvc.perform(post("/internal/v1/item-sets/search")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk());
    }

    /** Six Write an Email sets of our own around b = 0.1 and the approved Round-Up unit 1 of the bundle. */
    // ---- content-factory: few-shot examples, duplicates, generated sets (docs/12 stage 9) ----

    static final String DAILY_NEAR = "7b000000-0000-4000-8000-000000000001";

    static final String DAILY_FAR = "7b000000-0000-4000-8000-000000000002";
    static final String DAILY_MID = "7b000000-0000-4000-8000-000000000003";
    static final String COPIED_TEXT = "The campus shuttle leaves the main gate every twenty minutes and stops at the"
            + " science library before it returns.";

    @Autowired
    com.toefly.content.application.port.in.CalibrationUseCase calibration;

    @Test
    @Order(60)
    @DisplayName("docs/08 §8.5: few-shot examples are real approved sets nearest to the target, keys included")
    void examplesForFewShot() throws Exception {
        prepareDailyLifeBank();

        mvc.perform(get("/internal/v1/item-sets/examples")
                        .param("taskType", "READ_DAILY_LIFE")
                        .param("targetB", "0.4")
                        .param("limit", "2")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].itemSetId").value(DAILY_NEAR))
                .andExpect(jsonPath("$.items[0].payload.items[0].answerKey").value("A"))
                .andExpect(jsonPath("$.items[?(@.itemSetId == '" + GENERATED_DAILY + "')]")
                        .isEmpty());
        mvc.perform(get("/internal/v1/item-sets/examples")
                        .param("taskType", "READ_DAILY_LIFE")
                        .param("exclude", DAILY_NEAR)
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.itemSetId == '" + DAILY_NEAR + "')]")
                        .isEmpty());
        mvc.perform(get("/internal/v1/item-sets/examples")
                        .param("taskType", "READ_DAILY_LIFE")
                        .with(JwtFixtures.student(UUID.randomUUID())))
                .andExpect(status().isForbidden());
    }

    @Test
    @Order(61)
    @DisplayName("docs/08 §8.7: a copied run of words is measured; without embeddings the cosine is unknown")
    void similarityCheck() throws Exception {
        prepareDailyLifeBank();
        String copy = "Students should know that " + COPIED_TEXT + " Please plan ahead.";

        mvc.perform(post("/internal/v1/item-sets/similarity-check")
                        .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskType\":\"READ_DAILY_LIFE\",\"text\":\"" + copy + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxCosine").doesNotExist())
                .andExpect(jsonPath("$.longestCommonRunWords").value(19))
                .andExpect(jsonPath("$.maxNgramOverlap").value(org.hamcrest.Matchers.greaterThan(0.3)));
        mvc.perform(
                        post("/internal/v1/item-sets/similarity-check")
                                .with(JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"taskType\":\"READ_DAILY_LIFE\",\"text\":\"An entirely fresh text about ferries.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.maxNgramOverlap").value(0.0));
    }

    static final String GENERATED_DAILY = "7c000000-0000-4000-8000-000000000001";
    static final String GENERATED_APPROVED = "7c000000-0000-4000-8000-000000000002";
    static final UUID GENERATION_REQUEST = UUID.fromString("7d000000-0000-4000-8000-000000000001");

    @Test
    @Order(62)
    @DisplayName("docs/08 §8.8: a generated set is stored IN_REVIEW with its generation block, once")
    void generatedSetStored() throws Exception {
        sendGenerated(GENERATED_DAILY, "IN_REVIEW");
        awaitSet(GENERATED_DAILY);
        sendGenerated(GENERATED_DAILY, "IN_REVIEW");
        Thread.sleep(1_000);

        assertThat(jdbc.sql("SELECT status || ' ' || provenance FROM item_set WHERE id = CAST(:id AS uuid)")
                        .param("id", GENERATED_DAILY)
                        .query(String.class)
                        .single())
                .isEqualTo("IN_REVIEW GENERATED");
        assertThat(jdbc.sql("SELECT count(*) FROM item_set_generation WHERE item_set_id = CAST(:id AS uuid)")
                        .param("id", GENERATED_DAILY)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);
        assertThat(OutboxAssertions.published(jdbc, PUBLISHED).stream()
                        .noneMatch(e -> ("item-sets/" + GENERATED_DAILY).equals(e.subject())))
                .isTrue();
        mvc.perform(get("/api/v1/admin/item-sets/" + GENERATED_DAILY).with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.provenance").value("GENERATED"))
                .andExpect(jsonPath("$.generation.trust").value("CANARY"))
                .andExpect(jsonPath("$.source.title").value("Generated for TOEFLY"));
        mvc.perform(get("/api/v1/admin/item-sets")
                        .param("provenance", "GENERATED")
                        .param("status", "IN_REVIEW")
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[?(@.id == '" + GENERATED_DAILY + "')]")
                        .isNotEmpty());
    }

    @Test
    @Order(63)
    @DisplayName("approving a generated set publishes it with its provenance and generation request")
    void approvingAGeneratedSet() throws Exception {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        Object mark = receiver.mark(PUBLISHED);

        mvc.perform(patch("/api/v1/admin/item-sets/" + GENERATED_DAILY)
                        .with(JwtFixtures.admin(UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"APPROVED\"}"))
                .andExpect(status().isOk());

        @SuppressWarnings("unchecked")
        java.util.Map<String, Object> body = (java.util.Map<String, Object>)
                receiver.receive(PUBLISHED, mark).body();
        assertThat(body)
                .containsEntry("itemSetId", GENERATED_DAILY)
                .containsEntry("provenance", "GENERATED")
                .containsEntry("generationRequestId", GENERATION_REQUEST.toString());
        receiver.close();
    }

    @Test
    @Order(64)
    @DisplayName("an APPROVED recommendation is published at once")
    void approvedRecommendation() throws Exception {
        sendGenerated(GENERATED_APPROVED, "APPROVED");
        awaitSet(GENERATED_APPROVED);
        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(20))
                .until(() -> OutboxAssertions.published(jdbc, PUBLISHED).stream()
                        .anyMatch(e -> ("item-sets/" + GENERATED_APPROVED).equals(e.subject())));
    }

    @Test
    @Order(65)
    @DisplayName("docs/08 §9.4: first unaided answers of 30 learners move b by at most 0.5 and publish the change")
    void recalibration() throws Exception {
        UUID item = itemOf(GENERATED_APPROVED, 1);
        double before = itemB(item);
        UUID first = UUID.randomUUID();
        // Strong learners keep missing the item: it is harder than estimated.
        answer(first, GENERATED_APPROVED, item, 1.5, false, true);
        answer(first, GENERATED_APPROVED, item, 1.5, true, true);
        answer(UUID.randomUUID(), GENERATED_APPROVED, item, 1.5, true, false);
        for (int i = 0; i < 34; i++) {
            answer(UUID.randomUUID(), GENERATED_APPROVED, item, 1.5, i % 6 == 0, true);
        }
        sendScored(UUID.randomUUID(), UUID.fromString(GENERATED_APPROVED), item, false);
        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(20))
                .until(() -> responses(item) == 36);

        // Sets of the contract triggers may move again too: each run moves an item at most 0.5.
        assertThat(calibration.recalibrate()).isPositive();

        double after = itemB(item);
        assertThat(after - before).isGreaterThan(0.15).isLessThanOrEqualTo(0.5);
        assertThat(jdbc.sql("SELECT b_basis FROM item WHERE id = :id")
                        .param("id", item)
                        .query(String.class)
                        .single())
                .isEqualTo("CALIBRATED");
        assertThat(OutboxAssertions.published(jdbc, RECALIBRATED)).isNotEmpty();
    }

    @Test
    @Order(66)
    @DisplayName("docs/03 §14.1: deleting an account deletes its calibration answers")
    void deletionForgetsAnswers() throws Exception {
        UUID learner = UUID.randomUUID();
        UUID item = itemOf(GENERATED_APPROVED, 2);
        answer(learner, GENERATED_APPROVED, item, 0.2, true, true);
        assertThat(responses(item)).isEqualTo(1);

        sendDeletion(learner);

        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(20))
                .until(() -> responses(item) == 0);
    }

    @TestFactory
    @Order(67)
    @DisplayName("ADR-0031: examples and the similarity check fulfil the contracts of content-factory")
    Stream<DynamicTest> contentFactoryContracts() {
        prepareDailyLifeBank();
        return ContractTests.rest(
                CONTRACTS.resolve("content-factory"),
                MockMvcExchanger.of(mvc, JwtFixtures.withRoles(UUID.randomUUID(), "SERVICE")));
    }

    /** Trigger of {@code planning-service/item_set_published_generated.yml}. */
    void generatedSetPublished() throws Exception {
        String id = UUID.randomUUID().toString();
        sendGenerated(id, "APPROVED");
        awaitSet(id);
        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(20))
                .until(() -> OutboxAssertions.published(jdbc, PUBLISHED).stream()
                        .anyMatch(e -> ("item-sets/" + id).equals(e.subject())));
    }

    /** Trigger of {@code {planning,mockexam}-service/item_difficulty_recalibrated.yml}. */
    void itemDifficultyRecalibrated() throws Exception {
        String id = UUID.randomUUID().toString();
        sendGenerated(id, "APPROVED");
        awaitSet(id);
        UUID item = itemOf(id, 1);
        for (int i = 0; i < 32; i++) {
            answer(UUID.randomUUID(), id, item, 1.5, false, true);
        }
        calibration.recalibrate();
    }

    private void prepareDailyLifeBank() {
        if (jdbc.sql("SELECT count(*) FROM item_set WHERE id = CAST(:id AS uuid)")
                        .param("id", DAILY_NEAR)
                        .query(Integer.class)
                        .single()
                > 0) {
            return;
        }
        String source = jdbc.sql("SELECT id::text FROM source WHERE code = 'demo-reading'")
                .query(String.class)
                .single();
        dailySet(DAILY_NEAR, source, "campus shuttle", 0.45, COPIED_TEXT);
        dailySet(DAILY_FAR, source, "dining hall menu", 1.9, "Lunch is served from noon until two in the hall.");
        dailySet(DAILY_MID, source, "gym hours", 0.9, "The gym is closed on Sunday for cleaning work.");
    }

    private void dailySet(String id, String source, String topic, double b, String body) {
        String payload = """
                {"stimulus":{"genre":"NOTICE","title":"%s","body":"%s","wordCount":20},
                 "items":[{"ordinal":1,"subskill":"DETAIL","prompt":"What is true?",
                   "options":[{"key":"A","text":"Yes","rationale":"It is stated."},{"key":"B","text":"No","rationale":"Not stated."}],
                   "answerKey":"A","explanation":{"summary":"Stated."}}]}
                """.formatted(topic, body);
        jdbc.sql("""
                        INSERT INTO item_set (id, version, section, task_type, exam_format, cefr, topic, skills,
                            source_id, provenance, status, b_mean, ets_norm_seconds, estimated_minutes, item_count,
                            payload, content_hash, search_text, created_at, updated_at)
                        VALUES (CAST(:id AS uuid), 1, 'READING', 'READ_DAILY_LIFE', 'TOEFL_2026', 'B2', :topic,
                            '{reading.detail}', CAST(:source AS uuid), 'EXTRACTED', 'APPROVED', :b, 60, 1, 1,
                            CAST(:payload AS jsonb), repeat('b', 64), :text, now(), now())
                        """)
                .param("id", id)
                .param("topic", topic)
                .param("source", source)
                .param("b", b)
                .param("payload", payload)
                .param("text", topic + " " + body)
                .update();
    }

    private void sendGenerated(String itemSetId, String status) throws Exception {
        String payload = """
                {"stimulus":{"genre":"NOTICE","title":"Library printers","body":"The printers on the second floor are out of order until Friday.","wordCount":12},
                 "items":[{"ordinal":1,"subskill":"DETAIL","prompt":"When will the printers work again?",
                   "options":[{"key":"A","text":"After Friday","rationale":"The notice says until Friday."},{"key":"B","text":"Today","rationale":"Not stated."},
                              {"key":"C","text":"Next month","rationale":"Not stated."},{"key":"D","text":"Never","rationale":"Not stated."}],
                   "answerKey":"A","explanation":{"summary":"Out of order until Friday."}},
                  {"ordinal":2,"subskill":"INFERENCE","prompt":"Where can students print today?",
                   "options":[{"key":"A","text":"On another floor","rationale":"Only the second floor is affected."},{"key":"B","text":"Nowhere","rationale":"Too strong."},
                              {"key":"C","text":"At home only","rationale":"Not stated."},{"key":"D","text":"In class","rationale":"Not stated."}],
                   "answerKey":"A","explanation":{"summary":"Only one floor is affected."}}]}
                """;
        var event = com.toefly.events.contentfactory.ItemSetGeneratedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(java.time.Instant.now())
                .setRequestId(GENERATION_REQUEST)
                .setJobId(UUID.randomUUID())
                .setSlot(1)
                .setOrigin(com.toefly.events.contentfactory.GenerationOrigin.PLANNING)
                .setItemSetId(UUID.fromString(itemSetId))
                .setTaskType("READ_DAILY_LIFE")
                .setSection("READING")
                .setExamFormat("TOEFL_2026")
                .setCefr("B2")
                .setTopic("Library printers out of order")
                .setSkills(List.of("reading.detail", "reading.inference"))
                .setPayload(payload)
                .setItems(List.of(
                        com.toefly.events.contentfactory.GeneratedItem.newBuilder()
                                .setOrdinal(1)
                                .setSubskill("DETAIL")
                                .setB(0.35)
                                .build(),
                        com.toefly.events.contentfactory.GeneratedItem.newBuilder()
                                .setOrdinal(2)
                                .setSubskill("INFERENCE")
                                .setB(0.65)
                                .build()))
                .setDifficultyB(0.5)
                .setRecommendedStatus(status)
                .setPromptVersion("factory.generate.READ_DAILY_LIFE@1")
                .setModelId("openai/gpt-oss-120b")
                .setGeneration("{\"trust\":\"CANARY\",\"reasons\":[\"trust: new prompt version (CANARY)\"]}")
                .build();
        send(GENERATED, GENERATION_REQUEST.toString(), event.getEventId(), event);
    }

    private void sendScored(UUID user, UUID set, UUID item, boolean correct) throws Exception {
        var event = com.toefly.events.practice.AttemptScoredV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(java.time.Instant.now())
                .setUserId(user)
                .setAttemptId(UUID.randomUUID())
                .setItemSetId(set)
                .setTaskType(com.toefly.events.common.TaskType.READ_DAILY_LIFE)
                .setMode(com.toefly.events.common.AttemptMode.PRACTICE)
                .setScoredAt(java.time.Instant.now())
                .setCorrectCount(correct ? 1 : 0)
                .setTotalCount(1)
                .setUnansweredCount(0)
                .setActiveSeconds(40)
                .setEstimatedSeconds(60)
                .setThetaBefore(1.5)
                .setUnaided(true)
                .setItems(List.of(com.toefly.events.practice.ItemResultV1.newBuilder()
                        .setItemId(item)
                        .setOrdinal(1)
                        .setScore(correct ? 1 : 0)
                        .setMaxScore(1)
                        .setB(0.35)
                        .setCorrect(correct)
                        .setAnswered(true)
                        .build()))
                .build();
        send(ATTEMPT_SCORED, user.toString(), event.getEventId(), event);
    }

    private void sendDeletion(UUID user) throws Exception {
        var event = com.toefly.events.profile.AccountDeletionRequestedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(java.time.Instant.now())
                .setUserId(user)
                .setDeletionId(UUID.randomUUID())
                .setRequestedAt(java.time.Instant.now())
                .setLegalDeadlineAt(java.time.Instant.now().plus(java.time.Duration.ofDays(30)))
                .setRoles(List.of(com.toefly.events.common.Role.STUDENT))
                .build();
        send(ACCOUNT_DELETION, user.toString(), event.getEventId(), event);
    }

    private void send(String topic, String key, UUID eventId, org.apache.avro.specific.SpecificRecord event)
            throws Exception {
        EventPayloadSerializer.SerializedPayload serialized = serializer.serialize(topic, event);
        java.util.Properties properties = new java.util.Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(topic, key, serialized.bytes());
            record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("ce_type", topic.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        }
    }

    private void answer(UUID user, String set, UUID item, double theta, boolean correct, boolean unaided) {
        calibration.record(new com.toefly.content.application.port.in.CalibrationUseCase.ScoredAttempt(
                user,
                UUID.fromString(set),
                theta,
                unaided,
                List.of(new com.toefly.content.application.port.in.CalibrationUseCase.Answer(item, correct)),
                java.time.Instant.now()));
    }

    private void awaitSet(String id) {
        org.awaitility.Awaitility.await()
                .atMost(java.time.Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT count(*) FROM item_set WHERE id = CAST(:id AS uuid)")
                                .param("id", id)
                                .query(Integer.class)
                                .single()
                        == 1);
    }

    private UUID itemOf(String set, int ordinal) {
        return jdbc.sql("SELECT id FROM item WHERE item_set_id = CAST(:s AS uuid) AND ordinal = :o")
                .param("s", set)
                .param("o", ordinal)
                .query(UUID.class)
                .single();
    }

    private double itemB(UUID item) {
        return jdbc.sql("SELECT b FROM item WHERE id = :id")
                .param("id", item)
                .query(Double.class)
                .single();
    }

    private int responses(UUID item) {
        return jdbc.sql("SELECT count(*) FROM item_response WHERE item_id = :id")
                .param("id", item)
                .query(Integer.class)
                .single();
    }

    private void prepareTutorSearchData() {
        jdbc.sql("UPDATE grammar_unit SET status = 'APPROVED' WHERE framework = 'ROUND_UP_5' AND unit_no = 1")
                .update();
        if (jdbc.sql("SELECT count(*) FROM item_set WHERE task_type = 'WRITE_EMAIL'")
                        .query(Integer.class)
                        .single()
                > 0) {
            return;
        }
        String source = jdbc.sql("SELECT id::text FROM source WHERE code = 'demo-reading'")
                .query(String.class)
                .single();
        emailSet(EMAIL_JOB, source, "job interview", "Asking to move an interview", 0.0, "{writing.email}", "APPROVED");
        emailSet(EMAIL_LIBRARY, source, "library card", "A lost library card", 0.3, "{}", "APPROVED");
        emailSet(EMAIL_EASY, source, "class schedule", "A question about a class", -1.0, "{}", "APPROVED");
        emailSet(EMAIL_RESERVED, source, "job offer", "Accepting an offer", 0.1, "{exam-reserved}", "APPROVED");
        emailSet(EMAIL_HIDDEN, source, "job fair", "A job fair", 0.0, "{}", "HIDDEN");
        emailSet(EMAIL_HARD, source, "lease renewal", "Renewing a lease", 1.2, "{}", "APPROVED");
        jdbc.sql("""
                        INSERT INTO item (id, item_set_id, ordinal, subskill)
                        VALUES (gen_random_uuid(), CAST(:set AS uuid), 1, 'REQUEST')
                        """).param("set", EMAIL_HARD).update();
    }

    private void emailSet(
            String id, String source, String topic, String title, double b, String skills, String status) {
        jdbc.sql("""
                        INSERT INTO item_set (id, version, section, task_type, exam_format, cefr, topic, skills,
                            source_id, provenance, status, b_mean, ets_norm_seconds, estimated_minutes, item_count,
                            payload, content_hash, created_at, updated_at)
                        VALUES (CAST(:id AS uuid), 1, 'WRITING', 'WRITE_EMAIL', 'TOEFL_2026', 'B2', :topic,
                            CAST(:skills AS text[]), CAST(:source AS uuid), 'GENERATED', :status, :b, 420, 7, 1,
                            CAST(:payload AS jsonb), repeat('a', 64), now(), now())
                        """)
                .param("id", id)
                .param("topic", topic)
                .param("skills", skills)
                .param("source", source)
                .param("status", status)
                .param("b", b)
                .param("payload", "{\"stimulus\":{\"title\":\"" + title + "\"},\"items\":[]}")
                .update();
    }

    void itemSetPublished() throws Exception {
        String id = librarySetId();
        setStatus(id, "HIDDEN");
        setStatus(id, "APPROVED");
    }

    void itemSetHidden() throws Exception {
        String id = librarySetId();
        setStatus(id, "APPROVED");
        setStatus(id, "HIDDEN");
    }

    private String librarySetId() {
        return jdbc.sql("SELECT id::text FROM item_set WHERE seed_id = 'demo-reading/library-002'")
                .query(String.class)
                .single();
    }

    /** Moves the set to the status; a set that is already there stays unchanged. */
    private void setStatus(String id, String status) throws Exception {
        String current = jdbc.sql("SELECT status FROM item_set WHERE id = CAST(:id AS uuid)")
                .param("id", id)
                .query(String.class)
                .single();
        if (!current.equals(status)) {
            mvc.perform(patch("/api/v1/admin/item-sets/" + id)
                            .with(JwtFixtures.admin(UUID.randomUUID()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"" + status + "\"}"))
                    .andExpect(status().isOk());
        }
    }

    // ---- synthetic bundle ----

    private static Path createSeed() {
        try {
            Path root = Files.createTempDirectory("toefly-seed-test");
            Path dir = Files.createDirectories(root.resolve("demo-reading/item-sets"));
            Files.writeString(root.resolve("demo-reading/source.json"), """
                    {"sourceCode":"demo-reading","title":"Demo reading","publisher":"TOEFLY tests","year":2026,
                     "url":"https://example.test/demo","examFormat":"TOEFL_2026",
                     "attributionText":"Synthetic fixture, written for the tests","extra":{}}
                    """);
            Files.writeString(dir.resolve("climate-001.json"), climate("Climate and plants"));
            Files.writeString(dir.resolve("library-002.json"), library());
            Files.createDirectories(root.resolve("demo-reading/grammar-units"));
            Files.createDirectories(root.resolve("demo-reading/vocabulary-units"));
            Files.writeString(root.resolve("demo-reading/grammar-units/grammar-u01.json"), """
                    {"schemaVersion":"1.0","kind":"GRAMMAR_UNIT","seedId":"demo-reading/grammar-u01",
                     "sourceCode":"demo-reading","extraction":{"method":"OCR_LLM","reviewed":false,
                       "warnings":["grammar-u01: exercise B: 2 of 9 items skipped"]},
                     "unit":{"framework":"ROUND_UP_5","unitNo":1,"title":"Present forms","topicCodes":["present-forms"],
                             "ruleCard":null,"progressCheckNo":null,"exercises":[]}}
                    """);
            Files.writeString(root.resolve("demo-reading/vocabulary-units/vocab-u01.json"), """
                    {"schemaVersion":"1.0","kind":"VOCABULARY_UNIT","seedId":"demo-reading/vocab-u01",
                     "sourceCode":"demo-reading","extraction":{"method":"TEXT_LAYER","reviewed":true},
                     "unit":{"unitNo":1,"theme":"ARTS","title":"Visual art","exercises":[],
                             "words":[{"word":"mural","pos":"n","definition":"a painting on a wall",
                                       "example":"The mural covers the whole library wall."}]}}
                    """);
            Files.createDirectories(root.resolve("broken-source/item-sets"));
            Files.writeString(root.resolve("broken-source/source.json"), """
                    {"sourceCode":"broken-source","title":"Broken","publisher":"TOEFLY tests","year":2026,
                     "examFormat":"TOEFL_2026","attributionText":"Synthetic fixture","extra":{}}
                    """);
            Files.writeString(root.resolve("broken-source/item-sets/x-001.json"), "{}");
            writeManifest(root);
            return root;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void rewriteClimateTopic(String topic) throws IOException {
        Files.writeString(SEED.resolve("demo-reading/item-sets/climate-001.json"), climate(topic));
        Files.writeString(
                SEED.resolve("demo-reading/item-sets/climate-001.json"),
                climate(topic).replace("Plants turn light into food", "Plants turn sunlight into sugar"));
        writeManifest(SEED);
    }

    private static void writeManifest(Path root) throws IOException {
        StringBuilder files = new StringBuilder();
        StringBuilder bundle = new StringBuilder();
        String[][] entries = {
            {"item-sets", "climate-001", "ITEM_SET"},
            {"item-sets", "library-002", "ITEM_SET"},
            {"grammar-units", "grammar-u01", "GRAMMAR_UNIT"},
            {"vocabulary-units", "vocab-u01", "VOCABULARY_UNIT"}
        };
        for (String[] entry : entries) {
            String name = entry[1];
            Path f = root.resolve("demo-reading/" + entry[0] + "/" + name + ".json");
            String sha = "sha256:" + sha256(Files.readAllBytes(f));
            bundle.append(name).append(sha);
            files.append(files.isEmpty() ? "" : ",")
                    .append("{\"path\":\"demo-reading/")
                    .append(entry[0])
                    .append("/")
                    .append(name)
                    .append(".json\",\"seedId\":\"demo-reading/")
                    .append(name)
                    .append("\",\"kind\":\"")
                    .append(entry[2])
                    .append("\",\"sha256\":\"")
                    .append(sha)
                    .append("\"}");
        }
        Files.writeString(
                root.resolve("manifest.json"),
                "{\"manifestVersion\":1,\"sources\":[{\"sourceCode\":\"demo-reading\",\"bundleSha256\":\"sha256:"
                        + sha256(bundle.toString().getBytes(StandardCharsets.UTF_8)) + "\",\"files\":[" + files
                        + "]},"
                        + "{\"sourceCode\":\"broken-source\",\"bundleSha256\":\"sha256:0\",\"files\":["
                        + "{\"path\":\"broken-source/item-sets/x-001.json\",\"seedId\":\"broken-source/x-001\","
                        + "\"kind\":\"ITEM_SET\",\"sha256\":\"sha256:wrong\"}]}]}");
    }

    private static String climate(String topic) {
        return """
                {"schemaVersion":"1.0","kind":"ITEM_SET","seedId":"demo-reading/climate-001","sourceCode":"demo-reading",
                 "locator":{"pages":[3,3],"questionNumbers":[1]},"extraction":{"method":"TEXT_LAYER","reviewed":true},
                 "itemSet":{"taskType":"READ_ACADEMIC_PASSAGE","examFormat":"TOEFL_2026","section":"READING",
                  "provenance":"EXTRACTED","cefr":"B2","topic":"%s","skills":["reading.detail"],
                  "payload":{"stimulus":{"title":"Plants and light",
                    "paragraphs":["Plants turn light into food by photosynthesis, a process that needs water."]},
                   "items":[{"ordinal":1,"subskill":"DETAIL","prompt":"What do plants need besides light?",
                     "options":[{"key":"A","text":"Water","rationale":"The passage says the process needs water."},
                                {"key":"B","text":"Sand","rationale":"Sand is never mentioned."}],
                     "answerKey":"A","explanation":{"summary":"The last clause names water."}}]}}}
                """.formatted(topic);
    }

    private static String library() {
        return """
                {"schemaVersion":"1.0","kind":"ITEM_SET","seedId":"demo-reading/library-002","sourceCode":"demo-reading",
                 "locator":{"pages":[4,4],"questionNumbers":[2]},"extraction":{"method":"TEXT_LAYER","reviewed":true,
                  "warnings":["library-002: option B has no explanation"]},
                 "itemSet":{"taskType":"READ_DAILY_LIFE","examFormat":"TOEFL_2026","section":"READING",
                  "provenance":"EXTRACTED","cefr":"B1","topic":"campus library","skills":["reading.detail"],
                  "payload":{"stimulus":{"genre":"NOTICE","title":"Opening hours",
                    "body":"The library opens at nine and closes at six on weekdays."},
                   "items":[{"ordinal":1,"subskill":"FACTUAL","prompt":"When does the library close?",
                     "options":[{"key":"A","text":"At six","rationale":"Stated in the notice."},
                                {"key":"B","text":"At nine","rationale":"That is the opening time."}],
                     "answerKey":"A","explanation":{"summary":"Closing time is six."}}]}}}
                """;
    }

    // ---- Speaking audio from speech-service (ADR-0036) ----

    @Autowired
    EventPayloadSerializer serializer;

    @Autowired
    KafkaContainer kafka;

    @Test
    @Order(40)
    @DisplayName("ADR-0036: audio-synthesized fills every TTS AudioRef without a new version, then the set is READY")
    void synthesizedAudioFillsThePayload() throws Exception {
        UUID set = UUID.randomUUID();
        StringBuilder items = new StringBuilder();
        for (int i = 1; i <= 7; i++) {
            items.append(i > 1 ? "," : "")
                    .append("{\"ordinal\":")
                    .append(i)
                    .append(",\"text\":\"The library opens at nine today.\",\"wordCount\":6,")
                    .append("\"audio\":{\"origin\":\"TTS\",\"accent\":\"US\",\"durationSeconds\":3,")
                    .append("\"durationEstimated\":true}}");
        }
        String payload = "{\"stimulus\":{\"scenario\":\"Campus tour\",\"scenarioAudio\":{\"origin\":\"TTS\","
                + "\"accent\":\"US\",\"durationSeconds\":4,\"durationEstimated\":true}},\"items\":[" + items + "]}";
        jdbc.sql("""
                        INSERT INTO item_set (id, seed_id, version, section, task_type, exam_format, cefr, topic, skills,
                            source_id, provenance, status, ets_norm_seconds, estimated_minutes, item_count, payload,
                            audio_state, content_hash, published_at, created_at, updated_at)
                        SELECT :id, 'demo-reading/speaking-repeat', 1, 'SPEAKING', 'LISTEN_AND_REPEAT', exam_format,
                            cefr, 'campus tour', '{}', source_id, provenance, status, 90, 2.0, 7,
                            CAST(:payload AS jsonb), 'UNCHECKED', content_hash, now(), now(), now()
                        FROM item_set WHERE seed_id = 'demo-reading/climate-001'
                        """).param("id", set).param("payload", payload).update();

        List<String> paths = new java.util.ArrayList<>(List.of("/stimulus/scenarioAudio"));
        for (int i = 0; i < 7; i++) {
            paths.add("/items/" + i + "/audio");
        }
        for (int i = 0; i < paths.size(); i++) {
            sendAudio(set, paths.get(i), "https://cdn.example/tts/" + i + ".wav");
            if (i == 0) {
                Awaitility.await()
                        .atMost(java.time.Duration.ofSeconds(60))
                        .until(() -> payload(set).contains("https://cdn.example/tts/0.wav"));
                assertThat(audioState(set)).isEqualTo("UNCHECKED");
            }
        }
        Awaitility.await().atMost(java.time.Duration.ofSeconds(60)).until(() -> "READY".equals(audioState(set)));
        assertThat(payload(set))
                .contains("https://cdn.example/tts/7.wav", "\"voiceId\": \"en-US-AvaMultilingualNeural\"");
        assertThat(jdbc.sql("SELECT version FROM item_set WHERE id = :id")
                        .param("id", set)
                        .query(Integer.class)
                        .single())
                .isEqualTo(1);

        // a duplicate event changes nothing; an event for an older version is skipped
        sendAudio(set, "/items/0/audio", "https://cdn.example/tts/dup.wav", 0);
        Thread.sleep(2000);
        assertThat(payload(set)).doesNotContain("dup.wav");
    }

    private String payload(UUID set) {
        return jdbc.sql("SELECT payload::text FROM item_set WHERE id = :id")
                .param("id", set)
                .query(String.class)
                .single();
    }

    private String audioState(UUID set) {
        return jdbc.sql("SELECT audio_state FROM item_set WHERE id = :id")
                .param("id", set)
                .query(String.class)
                .single();
    }

    private void sendAudio(UUID set, String path, String url) throws Exception {
        sendAudio(set, path, url, 1);
    }

    private void sendAudio(UUID set, String path, String url, int version) throws Exception {
        String topic = AUDIO_SYNTHESIZED;
        UUID eventId = UUID.randomUUID();
        AudioSynthesizedV1 event = AudioSynthesizedV1.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(java.time.Instant.now())
                .setUserId(null)
                .setCorrelationId(null)
                .setCausationId(null)
                .setRequestId(UUID.randomUUID())
                .setKey("tts:" + path)
                .setAudioUrl(url)
                .setDurationMs(2500)
                .setVoice("en-US-AvaMultilingualNeural")
                .setPurpose(AudioPurpose.ITEM)
                .setCached(false)
                .setItemSetId(set)
                .setItemSetVersion(version)
                .setPayloadPath(path)
                .build();
        EventPayloadSerializer.SerializedPayload serialized = serializer.serialize(topic, event);
        java.util.Properties properties = new java.util.Properties();
        properties.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        try (var producer = new KafkaProducer<>(properties, new StringSerializer(), new ByteArraySerializer())) {
            ProducerRecord<String, byte[]> record = new ProducerRecord<>(topic, set.toString(), serialized.bytes());
            record.headers().add(CloudEventHeaders.ID, eventId.toString().getBytes(StandardCharsets.UTF_8));
            record.headers().add("ce_type", topic.getBytes(StandardCharsets.UTF_8));
            producer.send(record).get();
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
