package com.toefly.planning.application.port.in;

import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.domain.week.TaskType;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Attempts of practice-service move the tasks of the week (docs/03-domain-model.md §10.8). */
public interface TrackAttemptUseCase {

    void attemptStarted(UUID userId, @Nullable UUID weekTaskId, UUID attemptId, boolean retry, Instant startedAt);

    void attemptScored(
            UUID userId,
            @Nullable UUID weekTaskId,
            UUID attemptId,
            TaskType taskType,
            int correct,
            int total,
            boolean practice,
            Instant scoredAt,
            Cause cause);

    /**
     * A completed mock exam closes its {@code MOCK_EXAM} task of the week (docs/04 §5.6, docs/12 phase 7
     * decision 6); a session without a task or with a task of another kind changes nothing.
     */
    void examCompleted(UUID userId, @Nullable UUID weekTaskId, UUID sessionId, Instant completedAt, Cause cause);
}
