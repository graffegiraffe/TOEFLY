package com.toefly.mockexam.adapter.out.client;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.absent;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.put;
import static com.github.tomakehurst.wiremock.client.WireMock.urlPathEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.PracticeUnavailableException;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.ScoreSummary;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.StartExamAttempt;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The calls of practice-service {@code /internal/v1/attempts} (docs/05 §6.4) against WireMock. */
class PracticeAttemptClientAdapterTest {

    static final WireMockServer PRACTICE = new WireMockServer(options().dynamicPort());
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final UUID ATTEMPT = UUID.fromString("3a4b5c6d-7e8f-4a1b-9c2d-3e4f5a6b7c8d");
    static final UUID ITEM = UUID.fromString("74a6ac38-e154-59a0-8649-485a50fb0f61");

    PracticeAttemptClientAdapter adapter;

    @BeforeAll
    static void startServer() {
        PRACTICE.start();
    }

    @AfterAll
    static void stopServer() {
        PRACTICE.stop();
    }

    @BeforeEach
    void setUp() {
        PRACTICE.resetAll();
        adapter = new PracticeAttemptClientAdapter(client(PRACTICE.baseUrl()));
    }

    @Test
    @DisplayName("start posts the EXAM attempt with the key and the subset of ordinals and returns the Attempt")
    void startsAnExamAttempt() {
        UUID key = UUID.randomUUID();
        UUID user = UUID.randomUUID();
        PRACTICE.stubFor(post(urlPathEqualTo("/internal/v1/attempts"))
                .withHeader("Idempotency-Key", equalTo(key.toString()))
                .withRequestBody(matchingJsonPath("$.userId", equalTo(user.toString())))
                .withRequestBody(matchingJsonPath("$.deadlineAt", equalTo("2030-01-01T00:00:00Z")))
                .withRequestBody(equalToJson("{\"itemOrdinals\":[1,2]}", true, true))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"attemptId\":\"" + ATTEMPT + "\",\"mode\":\"EXAM\",\"items\":[]}")));

        JsonNode attempt = adapter.start(
                new StartExamAttempt(
                        user,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Instant.parse("2030-01-01T00:00:00Z"),
                        List.of(1, 2)),
                key);

        assertThat(attempt.path("attemptId").asString()).isEqualTo(ATTEMPT.toString());
    }

    @Test
    @DisplayName("a whole set is started without itemOrdinals")
    void wholeSetSendsNoOrdinals() {
        PRACTICE.stubFor(post(urlPathEqualTo("/internal/v1/attempts"))
                .willReturn(aResponse()
                        .withStatus(201)
                        .withHeader("Content-Type", "application/json")
                        .withBody("{\"attemptId\":\"" + ATTEMPT + "\",\"items\":[]}")));

        adapter.start(
                new StartExamAttempt(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        Instant.now(),
                        List.of()),
                UUID.randomUUID());

        PRACTICE.verify(postRequestedFor(urlPathEqualTo("/internal/v1/attempts"))
                .withRequestBody(matchingJsonPath("$.itemOrdinals", absent())));
    }

    @Test
    @DisplayName("an answer is accepted on 200, refused on 409, rejected as malformed on 400")
    void recordsAnswers() {
        String path = "/internal/v1/attempts/" + ATTEMPT + "/answers/" + ITEM;
        JsonNode answer = JSON.readTree("{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]}");

        PRACTICE.stubFor(put(urlPathEqualTo(path))
                .withRequestBody(
                        equalToJson("{\"answer\":{\"type\":\"CHOICE\",\"optionIds\":[\"A\"]},\"answeredInMs\":900}"))
                .willReturn(okJson("{}")));
        assertThat(adapter.recordAnswer(ATTEMPT, ITEM, answer, 900)).isTrue();

        PRACTICE.stubFor(put(urlPathEqualTo(path)).willReturn(aResponse().withStatus(409)));
        assertThat(adapter.recordAnswer(ATTEMPT, ITEM, answer, null)).isFalse();

        PRACTICE.stubFor(put(urlPathEqualTo(path)).willReturn(aResponse().withStatus(400)));
        assertThatThrownBy(() -> adapter.recordAnswer(ATTEMPT, ITEM, answer, null))
                .isInstanceOf(IllegalArgumentException.class);

        PRACTICE.stubFor(put(urlPathEqualTo(path)).willReturn(aResponse().withStatus(503)));
        assertThatThrownBy(() -> adapter.recordAnswer(ATTEMPT, ITEM, answer, null))
                .isInstanceOf(PracticeUnavailableException.class);
    }

    @Test
    @DisplayName("submit returns the item scores of AttemptScoreSummary")
    void submitsTheAttempt() {
        UUID key = UUID.randomUUID();
        PRACTICE.stubFor(post(urlPathEqualTo("/internal/v1/attempts/" + ATTEMPT + "/submission"))
                .withHeader("Idempotency-Key", equalTo(key.toString()))
                .willReturn(okJson("""
                        {"attemptId":"%s","status":"SCORED","score":{"correct":1,"total":2,"unanswered":0},
                         "items":[{"itemId":"%s","correct":true},
                                  {"itemId":"959a99f9-9e9a-58aa-a453-e2184a6bf645","correct":false}]}
                        """.formatted(ATTEMPT, ITEM))));

        ScoreSummary summary = adapter.submit(ATTEMPT, key);

        assertThat(summary.items()).hasSize(2);
        assertThat(summary.items().getFirst().itemId()).isEqualTo(ITEM);
        assertThat(summary.items().getFirst().correct()).isTrue();
        assertThat(summary.items().get(1).correct()).isFalse();
    }

    @Test
    @DisplayName("a failing or unreachable practice-service is reported as unavailable")
    void unavailable() {
        PRACTICE.stubFor(post(urlPathEqualTo("/internal/v1/attempts/" + ATTEMPT + "/submission"))
                .willReturn(aResponse().withStatus(500)));
        assertThatThrownBy(() -> adapter.submit(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(PracticeUnavailableException.class);

        PracticeAttemptClientAdapter offline = new PracticeAttemptClientAdapter(client("http://localhost:1"));
        assertThatThrownBy(() -> offline.submit(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(PracticeUnavailableException.class);
    }

    /** The request factory of MockexamConfig (HTTP/1.1, as in the service). */
    private static RestClient client(String baseUrl) {
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(new SimpleClientHttpRequestFactory())
                .build();
    }
}
