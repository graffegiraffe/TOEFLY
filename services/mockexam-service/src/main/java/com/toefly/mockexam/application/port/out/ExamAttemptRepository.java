package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.exam.TaskType;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Practice EXAM attempts of the closed sets of a module as practice returned them at the start, and the answers
 * accepted since then. practice-service has no internal read of an attempt, so the current module is rebuilt from
 * these rows (session recovery, docs/03 §6.10).
 */
public interface ExamAttemptRepository {

    void save(StoredAttempt attempt);

    List<StoredAttempt> forModule(UUID moduleId);

    void recordAnswer(StoredAnswer answer);

    List<StoredAnswer> answers(Collection<UUID> attemptIds);

    record StoredAttempt(
            UUID attemptId, UUID moduleId, UUID itemSetId, TaskType taskType, JsonNode attempt, Instant createdAt) {}

    record StoredAnswer(
            UUID attemptId,
            UUID itemId,
            JsonNode answer,
            @Nullable Integer answeredInMs,
            Instant recordedAt) {}
}
