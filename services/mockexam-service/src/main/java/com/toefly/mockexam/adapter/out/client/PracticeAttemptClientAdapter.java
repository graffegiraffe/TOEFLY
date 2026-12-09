package com.toefly.mockexam.adapter.out.client;

import com.toefly.mockexam.application.port.out.PracticeAttemptPort;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;

/** practice-service {@code /internal/v1/attempts} with the service token of svc-mockexam-service. */
@Component
public class PracticeAttemptClientAdapter implements PracticeAttemptPort {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";

    private final RestClient practice;

    public PracticeAttemptClientAdapter(RestClient practiceClient) {
        this.practice = practiceClient;
    }

    @Override
    public JsonNode start(StartExamAttempt request, UUID idempotencyKey) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("userId", request.userId());
        body.put("itemSetId", request.itemSetId());
        body.put("examSessionId", request.examSessionId());
        body.put("moduleId", request.moduleId());
        body.put("deadlineAt", request.deadlineAt().toString());
        if (!request.itemOrdinals().isEmpty()) {
            body.put("itemOrdinals", request.itemOrdinals());
        }
        JsonNode attempt = exchange(() -> practice.post()
                .uri("/internal/v1/attempts")
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(body)
                .retrieve()
                .body(JsonNode.class));
        if (attempt == null || !attempt.hasNonNull("attemptId")) {
            throw new PracticeUnavailableException("practice-service returned no attempt", null);
        }
        return attempt;
    }

    @Override
    public boolean recordAnswer(UUID attemptId, UUID itemId, JsonNode answer, @Nullable Integer answeredInMs) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answer", answer);
        if (answeredInMs != null) {
            body.put("answeredInMs", answeredInMs);
        }
        try {
            practice.put()
                    .uri("/internal/v1/attempts/{attemptId}/answers/{itemId}", attemptId, itemId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (HttpClientErrorException failure) {
            HttpStatusCode status = failure.getStatusCode();
            if (status == HttpStatus.CONFLICT || status == HttpStatus.GONE) {
                return false;
            }
            if (status == HttpStatus.BAD_REQUEST || status == HttpStatus.UNPROCESSABLE_CONTENT) {
                throw new IllegalArgumentException("practice-service refused the answer", failure);
            }
            throw new PracticeUnavailableException("practice-service refused the answer: " + status, failure);
        } catch (RestClientException failure) {
            throw new PracticeUnavailableException("practice-service is unreachable", failure);
        }
    }

    @Override
    public ScoreSummary submit(UUID attemptId, UUID idempotencyKey) {
        JsonNode summary = exchange(() -> practice.post()
                .uri("/internal/v1/attempts/{attemptId}/submission", attemptId)
                .header(IDEMPOTENCY_KEY, idempotencyKey.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("reason", "USER"))
                .retrieve()
                .body(JsonNode.class));
        if (summary == null) {
            throw new PracticeUnavailableException("practice-service returned no score", null);
        }
        List<ItemScore> items = new ArrayList<>();
        for (JsonNode item : summary.path("items")) {
            items.add(new ItemScore(
                    UUID.fromString(item.path("itemId").asString()),
                    item.path("correct").asBoolean(false)));
        }
        return new ScoreSummary(attemptId, items);
    }

    private static @Nullable JsonNode exchange(Call call) {
        try {
            return call.run();
        } catch (RestClientException failure) {
            throw new PracticeUnavailableException("practice-service call failed", failure);
        }
    }

    @FunctionalInterface
    private interface Call {
        @Nullable
        JsonNode run();
    }
}
