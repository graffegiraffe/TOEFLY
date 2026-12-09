package com.toefly.mockexam.application.port.in;

import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Page;
import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.session.ExamResult;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Results of the student's sessions (docs/05 §6.9). */
public interface ExamResultUseCase {

    ResultView result(UUID userId, UUID sessionId);

    Page<ResultView> list(UUID userId, @Nullable ExamKind kind, @Nullable String cursor, int limit);

    record ResultView(
            ExamResult result,
            ExamSessionStatus status,
            Instant startedAt,
            @Nullable Instant completedAt) {}
}
