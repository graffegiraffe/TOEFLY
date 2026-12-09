package com.toefly.mockexam.application.port.in;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import com.toefly.mockexam.domain.session.SessionModule;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/** Diagnostic and mock exam sessions of the signed-in student (docs/05 §6.9). */
public interface ExamSessionUseCase {

    /** Assembles a form, opens the session and starts its first module; a repeated key returns the same session. */
    ExamSession start(UUID userId, ExamKind kind, @Nullable UUID weekTaskId, UUID idempotencyKey);

    Page<ExamSession> list(
            UUID userId,
            @Nullable ExamKind kind,
            @Nullable ExamSessionStatus status,
            @Nullable String cursor,
            int limit);

    ExamSession get(UUID userId, UUID sessionId);

    ModuleView currentModule(UUID userId, UUID sessionId);

    AnswerState recordAnswer(
            UUID userId, UUID sessionId, UUID moduleId, UUID itemId, JsonNode answer, @Nullable Integer answeredInMs);

    Transition submitModule(
            UUID userId,
            UUID sessionId,
            UUID moduleId,
            List<UUID> submissionIds,
            boolean speakingSkipped,
            UUID idempotencyKey);

    ExamSession abandon(UUID userId, UUID sessionId);

    /** The multiplier of module timers of a kind of exam, for the time limits of modules not started yet. */
    double timerScale(ExamKind kind);

    /** The module with its practice attempts (saved answers laid over) and its Writing/Speaking tasks. */
    record ModuleView(
            ExamSession session,
            SessionModule module,
            List<AttemptView> attempts,
            List<ProductionView> productions,
            Instant serverTime) {}

    record AttemptView(UUID attemptId, UUID itemSetId, TaskType taskType, JsonNode attempt) {}

    record ProductionView(UUID itemSetId, int itemSetVersion, TaskType taskType, List<Integer> itemOrdinals) {}

    record AnswerState(UUID itemId, boolean answered, Instant recordedAt, Instant deadlineAt) {}

    record Transition(ExamSession session, @Nullable ModuleView nextModule) {}

    record Page<T>(List<T> items, @Nullable String nextCursor) {}
}
