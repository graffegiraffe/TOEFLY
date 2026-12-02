package com.toefly.tutoragent.domain.interview;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One Practice Take an Interview run for a learner (docs/05 §6.x, docs/06 §5.9). */
public record InterviewSession(
        UUID id,
        UUID userId,
        UUID itemSetId,
        @Nullable UUID weekTaskId,
        InterviewScript script,
        @Nullable UUID submissionId,
        Instant createdAt) {

    public InterviewSession withSubmission(UUID submissionId) {
        return new InterviewSession(id, userId, itemSetId, weekTaskId, script, submissionId, createdAt);
    }
}
