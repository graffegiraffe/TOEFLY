package com.toefly.speech.adapter;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathMatching;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.toefly.common.events.CloudEventHeaders;
import com.toefly.common.events.EventPayloadSerializer;
import com.toefly.common.test.ApicurioTestcontainersConfiguration;
import com.toefly.common.test.JwtFixtures;
import com.toefly.common.test.KafkaTestcontainersConfiguration;
import com.toefly.common.test.OutboxAssertions;
import com.toefly.common.test.PostgresTestcontainersConfiguration;
import com.toefly.common.test.ToeflyTestImages;
import com.toefly.common.test.contract.ContractCoverage;
import com.toefly.common.test.contract.ContractMessage;
import com.toefly.common.test.contract.ContractTests;
import com.toefly.common.test.contract.OutboxMessageReceiver;
import com.toefly.events.assessment.EvaluationRequestedV1;
import com.toefly.events.billing.EntitlementsChangedV1;
import com.toefly.events.common.AttemptMode;
import com.toefly.events.common.ConsentType;
import com.toefly.events.common.Entitlement;
import com.toefly.events.common.PlanTierCode;
import com.toefly.events.common.TaskType;
import com.toefly.events.content.ItemSetPublishedV1;
import com.toefly.events.profile.ConsentChangedV1;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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
import java.util.stream.Stream;
import org.apache.avro.specific.SpecificRecord;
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
import org.springframework.context.ApplicationContext;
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
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * speech-service against PostgreSQL, Kafka, Apicurio and SeaweedFS (the S3 of the local stack); ai-gateway, content-
 * service and the Keycloak token endpoint answer from WireMock. Covers the DoD of phase 6 for speech-service: the
 * recording upload with its consent and entitlement guards, STT and pronunciation of a Speaking submission, the Azure
 * quota fallback, the 90-day retention with a substituted clock, synthesis on publish and the message contracts.
 */
@SpringBootTest(properties = {"toefly.speech.retention.interval=PT24H", "toefly.speech.s3.region=us-east-1"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
@Import({
    PostgresTestcontainersConfiguration.class,
    KafkaTestcontainersConfiguration.class,
    ApicurioTestcontainersConfiguration.class,
    SpeechComponentIT.Topics.class,
    SpeechComponentIT.TestClock.class
})
class SpeechComponentIT {

    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Path CONTRACTS = Path.of("src/test/resources/contracts");
    static final String REQUESTED = "toefly.assessment.evaluation-requested.v1";
    static final String PUBLISHED = "toefly.content.item-set-published.v1";
    static final String CONSENT = "toefly.profile.consent-changed.v1";
    static final String ENTITLEMENTS = "toefly.billing.entitlements-changed.v1";
    static final String TRANSCRIBED = "toefly.speech.transcription-completed.v1";
    static final String ASSESSED = "toefly.speech.pronunciation-assessed.v1";
    static final String SYNTHESIZED = "toefly.speech.audio-synthesized.v1";
    static final String RECORDINGS_BUCKET = "toefly-recordings";
    static final String AUDIO_BUCKET = "toefly-audio";
    static final String REFERENCE = "The library opens at nine.";

    /** Topics the listeners consume; Topics creates them with their retry and dead-letter topics. */
    static final List<String> CONSUMED =
            List.of(REQUESTED, ENTITLEMENTS, PUBLISHED, "toefly.profile.account-deletion-requested.v1", CONSENT);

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
    static class TestClock {
        static final MovableClock CLOCK = new MovableClock();

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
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

    @Container
    static final GenericContainer<?> SEAWEED = new GenericContainer<>(ToeflyTestImages.SEAWEEDFS)
            .withCommand("server", "-dir=/data", "-s3", "-s3.port=8333")
            .withExposedPorts(8333)
            .waitingFor(Wait.forHttp("/").forPort(8333).forStatusCodeMatching(c -> c < 500))
            .withStartupTimeout(Duration.ofMinutes(2));

    // Test-only values: SeaweedFS runs without identities and accepts any signature.
    static final String S3_KEY = "test-access-key";
    static final String S3_SECRET = "test-secret-key";

    static final WireMockServer DEPENDENCIES = new WireMockServer(options().dynamicPort());
    static final HttpClient HTTP = HttpClient.newHttpClient();
    static S3Client s3;

    static {
        DEPENDENCIES.start();
    }

    @DynamicPropertySource
    static void dependencies(DynamicPropertyRegistry registry) {
        registry.add("toefly.speech.ai-gateway-url", DEPENDENCIES::baseUrl);
        registry.add("toefly.speech.content-url", DEPENDENCIES::baseUrl);
        registry.add(
                "spring.security.oauth2.client.provider.keycloak.token-uri", () -> DEPENDENCIES.baseUrl() + "/token");
        registry.add("toefly.speech.s3.endpoint", SpeechComponentIT::s3Endpoint);
        registry.add("toefly.speech.s3.access-key", () -> S3_KEY);
        registry.add("toefly.speech.s3.secret-key", () -> S3_SECRET);
        registry.add("toefly.speech.s3.public-audio-base-url", () -> s3Endpoint() + "/" + AUDIO_BUCKET);
    }

    static String s3Endpoint() {
        return "http://" + SEAWEED.getHost() + ":" + SEAWEED.getMappedPort(8333);
    }

    @AfterAll
    static void stop() {
        DEPENDENCIES.stop();
        if (s3 != null) {
            s3.close();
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
    ApplicationContext context;

    @Value("${toefly.events.registry-url}")
    String registryUrl;

    @MockitoBean
    JwtDecoder jwtDecoder;

    @BeforeEach
    void stubs() {
        buckets();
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
        TestClock.CLOCK.offset = Duration.ZERO;
        DEPENDENCIES.resetAll();
        DEPENDENCIES.stubFor(WireMock.post(urlPathEqualTo("/token"))
                .willReturn(okJson("{\"access_token\":\"svc\",\"token_type\":\"Bearer\",\"expires_in\":300}")));
        DEPENDENCIES.stubFor(
                WireMock.post(urlPathEqualTo("/internal/v1/ai/transcriptions")).willReturn(okJson("""
                        {"text":"The library opens at nine.","durationSec":0.5,
                         "words":[{"w":"The","start":0.0,"end":0.1,"p":0.98},
                                  {"w":"library","start":0.1,"end":0.3,"p":0.91}],
                         "aiStamp":{"provider":"GROQ","model":"whisper-large-v3-turbo"}}
                        """)));
        DEPENDENCIES.stubFor(WireMock.post(urlPathEqualTo("/internal/v1/ai/pronunciation-assessments"))
                .willReturn(okJson("""
                        {"accuracy":82.0,"fluency":75.0,"completeness":100.0,"prosody":70.0,"pronScore":78.5,
                         "recognizedText":"the library opens at nine",
                         "words":[{"word":"library","accuracy":64.0,"errorType":"Mispronunciation","offsetMs":100,
                                   "durationMs":200,"phonemes":[{"p":"l","accuracy":90.0},{"p":"ay","accuracy":40.0}]}]}
                        """)));
        DEPENDENCIES.stubFor(WireMock.post(urlPathEqualTo("/internal/v1/ai/speech-syntheses"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "audio/mpeg")
                        .withBody(new byte[3_000])));
        DEPENDENCIES.stubFor(WireMock.get(urlPathMatching("/internal/v1/item-sets/.*"))
                .atPriority(10)
                .willReturn(aResponse().withStatus(404)));
    }

    // ---- recordings ----

    @Test
    @DisplayName("AC-10.01.5, ADR-0035: create → presigned PUT → upload-completion checks the WAV; owner reads it back")
    void uploadFlow() throws Exception {
        UUID user = UUID.randomUUID();
        allow(user);
        byte[] wav = wav(500);

        UUID idempotencyKey = UUID.randomUUID();
        JsonNode ticket = create(user, idempotencyKey, wav.length);
        UUID id = UUID.fromString(ticket.path("recordingId").asString());
        assertThat(ticket.path("uploadHeaders").path("Content-Type").asString()).isEqualTo("audio/wav");
        JsonNode again = create(user, idempotencyKey, wav.length);
        assertThat(again.path("recordingId").asString())
                .as("the same Idempotency-Key returns the same recording")
                .isEqualTo(id.toString());

        mvc.perform(post("/api/v1/recordings/" + id + "/upload-completion").with(student(user)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RECORDING_NOT_UPLOADED"));

        upload(ticket, wav);
        mvc.perform(post("/api/v1/recordings/" + id + "/upload-completion").with(student(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/recordings/" + id + "/upload-completion").with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UPLOADED"))
                .andExpect(jsonPath("$.durationMs").value(500))
                .andExpect(jsonPath("$.sizeBytes").value(wav.length))
                .andExpect(jsonPath("$.audioDeleted").value(false));

        mvc.perform(get("/api/v1/recordings/" + id).with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recordingId").value(id.toString()))
                .andExpect(jsonPath("$.status").value("UPLOADED"))
                .andExpect(jsonPath("$.audioUrl").isNotEmpty())
                .andExpect(jsonPath("$.audioUrlExpiresAt").isNotEmpty());
        mvc.perform(get("/api/v1/recordings/" + id).with(student(UUID.randomUUID())))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/recordings/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/recordings/" + id + "/transcriptions/latest").with(student(user)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("ADR-0035, T-F4-01: a non-WAV object is rejected with 415 and removed from storage")
    void rejectsNonWav() throws Exception {
        UUID user = UUID.randomUUID();
        allow(user);
        byte[] mp3 = new byte[2_000];
        mp3[0] = 'I';
        mp3[1] = 'D';
        mp3[2] = '3';
        JsonNode ticket = create(user, UUID.randomUUID(), mp3.length);
        UUID id = UUID.fromString(ticket.path("recordingId").asString());
        upload(ticket, mp3);

        mvc.perform(post("/api/v1/recordings/" + id + "/upload-completion").with(student(user)))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("UNSUPPORTED_AUDIO"));
        assertThat(exists(objectKey(user, id))).isFalse();
    }

    @Test
    @DisplayName("AC-31.01.4: without VOICE_RECORDINGS consent or the SPEAKING entitlement no recording is created")
    void consentAndEntitlementGuards() throws Exception {
        UUID user = UUID.randomUUID();
        mvc.perform(createRequest(user, UUID.randomUUID(), 16_044))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        consent(user, true);
        // no entitlement row yet: STUDENT_FREE applies, and it includes SPEAKING (docs/12 phase 6, decision 10)
        mvc.perform(createRequest(user, UUID.randomUUID(), 16_044)).andExpect(status().isCreated());

        entitlements(user, 1, List.of(Entitlement.AI_SPEAKING_CHECK));
        mvc.perform(createRequest(user, UUID.randomUUID(), 16_044))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ENTITLEMENT_REQUIRED"));

        entitlements(user, 2, List.of(Entitlement.SPEAKING, Entitlement.AI_SPEAKING_CHECK));
        mvc.perform(createRequest(user, UUID.randomUUID(), 16_044)).andExpect(status().isCreated());

        consent(user, false);
        mvc.perform(createRequest(user, UUID.randomUUID(), 16_044))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        mvc.perform(post("/api/v1/recordings")
                        .with(student(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentType\":\"audio/wav\",\"sizeBytes\":16044,\"durationMs\":500}"))
                .andExpect(status().isPreconditionRequired())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    // ---- evaluation ----

    @Test
    @DisplayName("AC-10.01.5: evaluation-requested (Listen and Repeat) → STT and scripted pronunciation → both events")
    void evaluationProcessing() throws Exception {
        UUID user = UUID.randomUUID();
        UUID recording = uploadedRecording(user);
        UUID submission = UUID.randomUUID();
        Map<String, Object> marks = marks(TRANSCRIBED, ASSESSED);

        evaluate(user, submission, recording);

        JsonNode transcript = await(TRANSCRIBED, marks, recording);
        assertThat(transcript.path("submissionId").asString()).isEqualTo(submission.toString());
        assertThat(transcript.path("itemOrdinal").asInt()).isEqualTo(1);
        assertThat(transcript.path("available").asBoolean()).isTrue();
        assertThat(transcript.path("text").asString()).isEqualTo(REFERENCE);
        assertThat(transcript.path("words")).hasSize(2);
        assertThat(transcript.path("words").path(1).path("startMs").asInt()).isEqualTo(100);
        JsonNode pronunciation = await(ASSESSED, marks, recording);
        assertThat(pronunciation.path("mode").asString()).isEqualTo("SCRIPTED");
        assertThat(pronunciation.path("status").asString()).isEqualTo("ASSESSED");
        assertThat(pronunciation.path("quotaExhausted").asBoolean()).isFalse();
        assertThat(pronunciation.path("referenceText").asString()).isEqualTo(REFERENCE);
        assertThat(pronunciation.path("pronScore").asDouble()).isEqualTo(78.5);
        assertThat(pronunciation
                        .path("words")
                        .path(0)
                        .path("phonemes")
                        .path(1)
                        .path("ipa")
                        .asString())
                .isEqualTo("aɪ");
        DEPENDENCIES.verify(WireMock.postRequestedFor(urlPathEqualTo("/internal/v1/ai/pronunciation-assessments"))
                .withRequestBody(matchingJsonPath("$.referenceText", WireMock.equalTo(REFERENCE)))
                .withRequestBody(matchingJsonPath("$.mode", WireMock.equalTo("SCRIPTED"))));

        mvc.perform(get("/api/v1/recordings/" + recording).with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));
        mvc.perform(get("/api/v1/recordings/" + recording + "/transcriptions/latest")
                        .with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.text").value(REFERENCE))
                .andExpect(jsonPath("$.provider").value("GROQ"));
        mvc.perform(get("/api/v1/recordings/" + recording + "/pronunciation-assessments/latest")
                        .with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ASSESSED"))
                .andExpect(jsonPath("$.words[0].phonemes[1].ipa").value("aɪ"));
    }

    @Test
    @DisplayName("AC-29.03.2, phase 6 decision 5: Azure quota exhausted → pronunciation UNAVAILABLE, quotaExhausted")
    void quotaExhausted() throws Exception {
        DEPENDENCIES.stubFor(WireMock.post(urlPathEqualTo("/internal/v1/ai/pronunciation-assessments"))
                .atPriority(1)
                .willReturn(aResponse()
                        .withStatus(429)
                        .withHeader("Content-Type", "application/problem+json")
                        .withHeader("Retry-After", "3600")
                        .withBody("{\"type\":\"https://toefly.app/problems/ai-quota-exhausted\",\"title\":"
                                + "\"Ai quota exhausted\",\"status\":429,\"code\":\"AI_QUOTA_EXHAUSTED\"}")));
        UUID user = UUID.randomUUID();
        UUID recording = uploadedRecording(user);
        Map<String, Object> marks = marks(TRANSCRIBED, ASSESSED);

        evaluate(user, UUID.randomUUID(), recording);

        JsonNode pronunciation = await(ASSESSED, marks, recording);
        assertThat(pronunciation.path("status").asString()).isEqualTo("UNAVAILABLE");
        assertThat(pronunciation.path("quotaExhausted").asBoolean()).isTrue();
        assertThat(pronunciation.path("retryAfterSeconds").asInt()).isEqualTo(3600);
        assertThat(pronunciation.path("pronScore").isNull()).isTrue();
        JsonNode transcript = await(TRANSCRIBED, marks, recording);
        assertThat(transcript.path("available").asBoolean())
                .as("Whisper still transcribes")
                .isTrue();
        mvc.perform(get("/api/v1/recordings/" + recording + "/pronunciation-assessments/latest")
                        .with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.quotaExhausted").value(true));
    }

    // ---- retention ----

    @Test
    @DisplayName("AC-31.05.1, AC-31.05.2: after 90 days the job deletes the audio, keeps the row; the URL is 410")
    void retention() throws Exception {
        UUID user = UUID.randomUUID();
        UUID recording = uploadedRecording(user);
        String key = objectKey(user, recording);
        assertThat(exists(key)).isTrue();

        TestClock.CLOCK.offset = Duration.ofDays(89);
        runRetention();
        assertThat(exists(key)).as("still within 90 days").isTrue();

        TestClock.CLOCK.offset = Duration.ofDays(91);
        runRetention();

        assertThat(exists(key)).as("object removed from storage").isFalse();
        var row = jdbc.sql("SELECT status, audio_deleted FROM recording WHERE id = :id")
                .param("id", recording)
                .query((rs, n) -> Map.of("status", rs.getString("status"), "deleted", rs.getBoolean("audio_deleted")))
                .single();
        assertThat(row).containsEntry("status", "EXPIRED").containsEntry("deleted", true);
        mvc.perform(get("/api/v1/recordings/" + recording).with(student(user)))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("RECORDING_DELETED"));
    }

    /** The scheduled method itself, without the ShedLock proxy (its lock may still be held by the startup run). */
    private void runRetention() {
        Object jobs = AopTestUtils.getUltimateTargetObject(context.getBean("speechJobs"));
        ReflectionTestUtils.invokeMethod(jobs, "expire");
    }

    // ---- synthesis ----

    @Test
    @DisplayName("ADR-0036: item-set-published (Speaking) → TTS into toefly-audio → audio-synthesized per clip")
    void synthesisOnPublish() throws Exception {
        UUID itemSet = UUID.randomUUID();
        String first = "Please return the books by Friday " + itemSet + ".";
        stubItemSet(itemSet, first);
        Object mark;
        try (OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl)) {
            mark = receiver.mark(SYNTHESIZED);
        }

        publish(itemSet);

        List<JsonNode> clips = awaitClips(itemSet, mark, 2);
        assertThat(clips)
                .extracting(c -> c.path("payloadPath").asString())
                .containsExactlyInAnyOrder("/items/0/audio", "/items/1/audio");
        for (JsonNode clip : clips) {
            assertThat(clip.path("itemSetVersion").asInt()).isEqualTo(1);
            assertThat(clip.path("purpose").asString()).isEqualTo("ITEM");
            assertThat(clip.path("durationMs").asInt()).isEqualTo(500);
            assertThat(clip.path("audioUrl").asString()).startsWith(s3Endpoint() + "/" + AUDIO_BUCKET + "/tts/");
            String key = clip.path("audioUrl").asString().substring((s3Endpoint() + "/" + AUDIO_BUCKET + "/").length());
            assertThat(s3.headObject(r -> r.bucket(AUDIO_BUCKET).key(key)).contentLength())
                    .isEqualTo(3_000L);
        }
        assertThat(clips.stream()
                        .filter(c -> c.path("payloadPath").asString().equals("/items/1/audio"))
                        .findFirst()
                        .orElseThrow()
                        .path("voice")
                        .asString())
                .isEqualTo("en-GB-SoniaNeural");

        mvc.perform(post("/api/v1/admin/speech-syntheses/item-sets/" + itemSet).with(student(UUID.randomUUID())))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/admin/speech-syntheses/item-sets/" + itemSet)
                        .with(JwtFixtures.admin(UUID.randomUUID())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.clips").value(2));
        DEPENDENCIES.verify(2, WireMock.postRequestedFor(urlPathEqualTo("/internal/v1/ai/speech-syntheses")));
    }

    // ---- contracts (ADR-0031) ----

    @TestFactory
    @DisplayName("ADR-0031: speech events fulfil the contracts of their consumers")
    Stream<DynamicTest> eventContracts() {
        OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl);
        return ContractTests.messages(CONTRACTS, this, receiver).onClose(receiver::close);
    }

    @Test
    @DisplayName("docs/11 §8.5: every speech topic has a message contract")
    void contractsCoverTopics() {
        ContractCoverage.assertMessagesCover(CONTRACTS, List.of(TRANSCRIBED, ASSESSED, SYNTHESIZED));
    }

    void transcriptionCompleted() throws Exception {
        evaluatedRecording();
    }

    void pronunciationAssessed() throws Exception {
        evaluatedRecording();
    }

    void audioSynthesized() throws Exception {
        UUID itemSet = UUID.randomUUID();
        // One clip, so the last outbox row of the topic is the one the contract describes.
        DEPENDENCIES.stubFor(WireMock.get(urlPathEqualTo("/internal/v1/item-sets/" + itemSet))
                .willReturn(okJson("""
                        {"id":"%s","version":1,"taskType":"LISTEN_AND_REPEAT",
                         "payload":{"items":[{"ordinal":1,"text":"The cafe closes early on Sundays %s.",
                                              "audio":{"origin":"TTS","accent":"UK"}}]}}
                        """.formatted(itemSet, itemSet))));
        int before = OutboxAssertions.published(jdbc, SYNTHESIZED).size();
        publish(itemSet);
        Awaitility.await()
                .atMost(Duration.ofSeconds(60))
                .until(() -> OutboxAssertions.published(jdbc, SYNTHESIZED).size() > before);
    }

    private void evaluatedRecording() throws Exception {
        UUID user = UUID.randomUUID();
        UUID recording = uploadedRecording(user);
        evaluate(user, UUID.randomUUID(), recording);
        Awaitility.await()
                .atMost(Duration.ofSeconds(60))
                .until(() -> OutboxAssertions.published(jdbc, ASSESSED).stream()
                                .anyMatch(e -> ("recordings/" + recording).equals(e.subject()))
                        && OutboxAssertions.published(jdbc, TRANSCRIBED).stream()
                                .anyMatch(e -> ("recordings/" + recording).equals(e.subject())));
    }

    // ---- helpers ----

    private static synchronized void buckets() {
        if (s3 != null) {
            return;
        }
        s3 = S3Client.builder()
                .httpClient(UrlConnectionHttpClient.create())
                .endpointOverride(URI.create(s3Endpoint()))
                .region(Region.US_EAST_1)
                .forcePathStyle(true)
                .credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create(S3_KEY, S3_SECRET)))
                .build();
        s3.createBucket(r -> r.bucket(RECORDINGS_BUCKET));
        s3.createBucket(r -> r.bucket(AUDIO_BUCKET));
    }

    private static boolean exists(String key) {
        try {
            s3.headObject(r -> r.bucket(RECORDINGS_BUCKET).key(key));
            return true;
        } catch (NoSuchKeyException missing) {
            return false;
        } catch (S3Exception failure) {
            if (failure.statusCode() == 404) {
                return false;
            }
            throw failure;
        }
    }

    private static String objectKey(UUID user, UUID recording) {
        return "users/" + user + "/recordings/" + recording + ".wav";
    }

    /** Consent and the SPEAKING entitlement through the projections, as profile and billing publish them. */
    private void allow(UUID user) throws Exception {
        consent(user, true);
        entitlements(user, 1, List.of(Entitlement.SPEAKING, Entitlement.AI_SPEAKING_CHECK));
    }

    private void consent(UUID user, boolean granted) throws Exception {
        ConsentChangedV1 event = ConsentChangedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setUserId(user)
                .setConsentType(ConsentType.VOICE_RECORDINGS)
                .setGranted(granted)
                .setPolicyVersion("2026-01")
                .build();
        send(CONSENT, user, event.getEventId(), event);
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT granted FROM consent_view WHERE user_id = :id")
                        .param("id", user)
                        .query(Boolean.class)
                        .optional()
                        .filter(value -> value == granted)
                        .isPresent());
    }

    private void entitlements(UUID user, long version, List<Entitlement> granted) throws Exception {
        EntitlementsChangedV1 event = EntitlementsChangedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setUserId(user)
                .setEntitlementsVersion(version)
                .setPlanTierCode(PlanTierCode.STUDENT_PRO)
                .setEntitlements(granted)
                .setChangedAt(Instant.now())
                .build();
        send(ENTITLEMENTS, user, event.getEventId(), event);
        Awaitility.await()
                .atMost(Duration.ofSeconds(30))
                .until(() -> jdbc.sql("SELECT version FROM entitlement_view WHERE user_id = :id")
                        .param("id", user)
                        .query(Long.class)
                        .optional()
                        .filter(value -> value == version)
                        .isPresent());
    }

    private org.springframework.test.web.servlet.RequestBuilder createRequest(
            UUID user, UUID idempotencyKey, int sizeBytes) {
        return post("/api/v1/recordings")
                .with(student(user))
                .header("Idempotency-Key", idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"contentType\":\"audio/wav\",\"sizeBytes\":" + sizeBytes + ",\"durationMs\":500}");
    }

    private JsonNode create(UUID user, UUID idempotencyKey, int sizeBytes) throws Exception {
        return body(mvc.perform(createRequest(user, idempotencyKey, sizeBytes))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.uploadUrl").isNotEmpty())
                .andReturn());
    }

    /** What the client does with the ticket: a PUT of the bytes to the presigned URL. */
    private static void upload(JsonNode ticket, byte[] bytes) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                        URI.create(ticket.path("uploadUrl").asString()))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(bytes));
        ticket.path("uploadHeaders").properties().forEach(header -> {
            if (!header.getKey().equalsIgnoreCase("Content-Length")) {
                request.header(header.getKey(), header.getValue().asString());
            }
        });
        HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode())
                .as("presigned PUT: %s", response.body())
                .isBetween(200, 299);
    }

    private UUID uploadedRecording(UUID user) throws Exception {
        allow(user);
        byte[] wav = wav(500);
        JsonNode ticket = create(user, UUID.randomUUID(), wav.length);
        UUID id = UUID.fromString(ticket.path("recordingId").asString());
        upload(ticket, wav);
        mvc.perform(post("/api/v1/recordings/" + id + "/upload-completion").with(student(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UPLOADED"));
        return id;
    }

    /** RIFF/WAVE, PCM 16 bit, 16 kHz, mono, silent. */
    static byte[] wav(int durationMs) {
        int data = 16_000 * 2 * durationMs / 1000;
        ByteBuffer buffer = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN);
        buffer.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + data);
        buffer.put("WAVE".getBytes(StandardCharsets.US_ASCII));
        buffer.put("fmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        buffer.putShort((short) 1).putShort((short) 1).putInt(16_000).putInt(32_000);
        buffer.putShort((short) 2).putShort((short) 16);
        buffer.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(data);
        return buffer.array();
    }

    /** What Debezium does for assessment-service: the Speaking command reaches Kafka. */
    private void evaluate(UUID user, UUID submission, UUID recording) throws Exception {
        EvaluationRequestedV1 event = EvaluationRequestedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setUserId(user)
                .setSubmissionId(submission)
                .setVersionNo(1)
                .setTaskType(TaskType.LISTEN_AND_REPEAT)
                .setRubricId("ETS_LISTEN_REPEAT_V1")
                .setMode(AttemptMode.PRACTICE)
                .setAttemptNo(1)
                .setRecordingIds(List.of(recording))
                .setItemOrdinals(List.of(1))
                .setReferenceTexts(List.of(REFERENCE))
                .build();
        send(REQUESTED, user, event.getEventId(), event);
    }

    private void stubItemSet(UUID itemSet, String first) {
        DEPENDENCIES.stubFor(WireMock.get(urlPathEqualTo("/internal/v1/item-sets/" + itemSet))
                .willReturn(okJson("""
                        {"id":"%s","version":1,"taskType":"LISTEN_AND_REPEAT",
                         "payload":{"stimulus":{"instructions":"Listen and repeat."},
                          "items":[{"ordinal":1,"text":"%s","audio":{"origin":"TTS","accent":"US"}},
                                   {"ordinal":2,"text":"The cafe closes early on Sundays %s.",
                                    "audio":{"origin":"TTS","accent":"UK"}}]}}
                        """.formatted(itemSet, first, itemSet))));
    }

    private void publish(UUID itemSet) throws Exception {
        ItemSetPublishedV1 event = ItemSetPublishedV1.newBuilder()
                .setEventId(UUID.randomUUID())
                .setOccurredAt(Instant.now())
                .setItemSetId(itemSet)
                .setVersion(1)
                .setTaskType("LISTEN_AND_REPEAT")
                .setSection("SPEAKING")
                .setExamFormat("TOEFL_2026")
                .setCefr("B1")
                .setDifficultyB(0.0)
                .setItemCount(2)
                .setEstimatedMinutes(3.0)
                .setTopic("campus")
                .setSkills(List.of())
                .setItems(List.of())
                .build();
        send(PUBLISHED, itemSet, event.getEventId(), event);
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

    /** Outbox ids per topic before the action; the payloads after it are decoded through Apicurio. */
    private Map<String, Object> marks(String... topics) {
        try (OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl)) {
            Map<String, Object> marks = new java.util.HashMap<>();
            for (String topic : topics) {
                marks.put(topic, receiver.mark(topic));
            }
            return marks;
        }
    }

    private JsonNode await(String topic, Map<String, Object> marks, UUID recording) {
        Awaitility.await()
                .atMost(Duration.ofSeconds(60))
                .pollInterval(Duration.ofMillis(300))
                .until(() -> OutboxAssertions.published(jdbc, topic).stream()
                        .anyMatch(e -> ("recordings/" + recording).equals(e.subject())));
        try (OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl)) {
            ContractMessage message = receiver.receive(topic, marks.get(topic));
            assertThat(message.key()).isNotBlank();
            assertThat(message.headers()).containsEntry("ce_subject", "recordings/" + recording);
            return JSON.valueToTree(message.body());
        }
    }

    @SuppressWarnings("unchecked")
    private List<JsonNode> awaitClips(UUID itemSet, Object mark, int count) {
        List<JsonNode> clips = new ArrayList<>();
        Awaitility.await()
                .atMost(Duration.ofSeconds(60))
                .pollInterval(Duration.ofMillis(300))
                .untilAsserted(() -> {
                    clips.clear();
                    var before = (java.util.Set<UUID>) mark;
                    try (OutboxMessageReceiver receiver = new OutboxMessageReceiver(jdbc, registryUrl)) {
                        for (var event : OutboxAssertions.published(jdbc, SYNTHESIZED)) {
                            if (before.contains(event.id())) {
                                continue;
                            }
                            java.util.Set<UUID> others = new java.util.HashSet<>(before);
                            for (var other : OutboxAssertions.published(jdbc, SYNTHESIZED)) {
                                if (!other.id().equals(event.id())) {
                                    others.add(other.id());
                                }
                            }
                            JsonNode body = JSON.valueToTree(
                                    receiver.receive(SYNTHESIZED, others).body());
                            if (body.path("itemSetId").asString().equals(itemSet.toString())) {
                                clips.add(body);
                            }
                        }
                    }
                    assertThat(clips).hasSize(count);
                });
        return clips;
    }

    private static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                    .JwtRequestPostProcessor
            student(UUID user) {
        return JwtFixtures.student(user);
    }

    private static JsonNode body(MvcResult result) throws Exception {
        return JSON.readTree(result.getResponse().getContentAsString());
    }
}
