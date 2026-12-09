package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Exam sessions with their modules (docs/03 §6.10). */
public interface ExamSessionRepository {

    Optional<ExamSession> find(UUID sessionId);

    Optional<ExamSession> findByStartKey(UUID userId, UUID startKey);

    Optional<ExamSession> findActive(UUID userId);

    /** Inserts a new session or updates one whose stored version equals {@code session.version()}. */
    void save(ExamSession session);

    /** The student's sessions, newest first, after the keyset cursor (startedAt, id) when given. */
    List<ExamSession> list(
            UUID userId,
            @Nullable ExamKind kind,
            @Nullable ExamSessionStatus status,
            @Nullable Cursor after,
            int limit);

    /** In-progress sessions whose current module has passed its deadline. */
    List<UUID> withExpiredModule(Instant now, int limit);

    /** In-progress sessions started before {@code startedBefore}. */
    List<UUID> startedBefore(Instant startedBefore, int limit);

    record Cursor(Instant at, UUID id) {}
}
