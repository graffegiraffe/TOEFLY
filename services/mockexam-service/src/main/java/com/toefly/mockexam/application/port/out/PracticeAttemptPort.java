package com.toefly.mockexam.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * EXAM attempts in practice-service ({@code /internal/v1/attempts}, docs/05 §6.4). Every call is idempotent by its
 * key; an unreachable or failing practice-service throws {@link PracticeUnavailableException}.
 */
public interface PracticeAttemptPort {

    /** Starts the attempt and returns the {@code Attempt} JSON (stimulus and items without keys). */
    JsonNode start(StartExamAttempt request, UUID idempotencyKey);

    /**
     * Records the answer; false when practice refuses it (the attempt is closed or past its deadline). A malformed
     * answer throws {@link IllegalArgumentException}.
     */
    boolean recordAnswer(UUID attemptId, UUID itemId, JsonNode answer, @Nullable Integer answeredInMs);

    ScoreSummary submit(UUID attemptId, UUID idempotencyKey);

    record StartExamAttempt(
            UUID userId,
            UUID itemSetId,
            UUID examSessionId,
            UUID moduleId,
            Instant deadlineAt,
            List<Integer> itemOrdinals) {}

    record ScoreSummary(UUID attemptId, List<ItemScore> items) {}

    record ItemScore(UUID itemId, boolean correct) {}

    final class PracticeUnavailableException extends RuntimeException {

        public PracticeUnavailableException(String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }
}
