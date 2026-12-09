package com.toefly.content.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Learner answers for the difficulty of items (docs/08 §9.4). */
public interface CalibrationUseCase {

    record Answer(UUID itemId, boolean correct) {}

    /**
     * An attempt of {@code attempt-scored}.
     *
     * @param thetaBefore ability of the section before the attempt
     * @param unaided no hint or AI answer was used
     */
    record ScoredAttempt(
            UUID userId, UUID itemSetId, double thetaBefore, boolean unaided, List<Answer> answers, Instant scoredAt) {

        public ScoredAttempt {
            answers = List.copyOf(answers);
        }
    }

    void record(ScoredAttempt attempt);

    /** One run of {@code ItemRecalibrationJob}; the number of sets whose difficulty was published. */
    int recalibrate();

    /** GDPR: the answers of a deleted account leave the calibration data. */
    void forget(UUID userId);
}
