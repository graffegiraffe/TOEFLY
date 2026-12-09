package com.toefly.planning.application.port.out;

import com.toefly.planning.domain.week.TaskType;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** {@code pending_generation}: sets a week waits for from content-factory (docs/03 §6.8, docs/12 stage 9). */
public interface PendingGenerationPort {

    enum Status {
        OPEN,
        FILLED,
        EXPIRED
    }

    record PendingGeneration(
            UUID requestId,
            UUID weekId,
            UUID userId,
            TaskType taskType,
            int needed,
            int filled,
            Status status,
            Instant createdAt,
            Instant updatedAt) {

        public PendingGeneration filledOne(Instant now) {
            int next = filled + 1;
            return new PendingGeneration(
                    requestId,
                    weekId,
                    userId,
                    taskType,
                    needed,
                    next,
                    next >= needed ? Status.FILLED : Status.OPEN,
                    createdAt,
                    now);
        }

        public PendingGeneration expired(Instant now) {
            return new PendingGeneration(
                    requestId, weekId, userId, taskType, needed, filled, Status.EXPIRED, createdAt, now);
        }
    }

    boolean openExists(UUID weekId, TaskType type);

    /** Requests made since the moment (the daily limit). */
    int createdSince(Instant since);

    void insert(PendingGeneration pending);

    Optional<PendingGeneration> findOpen(UUID requestId);

    void save(PendingGeneration pending);

    void deleteByUser(UUID userId);
}
