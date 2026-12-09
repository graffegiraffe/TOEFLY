package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.session.ExamResult;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** One result per session (INV-EXM-06), updated while Writing and Speaking scores arrive. */
public interface ExamResultRepository {

    void save(ExamResult result, Instant at);

    Optional<StoredResult> find(UUID sessionId);

    List<StoredResult> list(UUID userId, @Nullable ExamKind kind, @Nullable Cursor after, int limit);

    record StoredResult(ExamResult result, Instant createdAt) {}

    record Cursor(Instant at, UUID sessionId) {}
}
