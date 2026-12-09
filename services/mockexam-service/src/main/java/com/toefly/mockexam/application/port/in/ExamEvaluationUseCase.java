package com.toefly.mockexam.application.port.in;

import java.time.Instant;
import java.util.UUID;

/** Writing and Speaking scores of exam submissions (assessment.submission-evaluated with an examSessionId). */
public interface ExamEvaluationUseCase {

    /** Stores the score (0–5) and settles the session when it was the last one missing (INV-EXM-06). */
    void submissionEvaluated(
            UUID examSessionId,
            UUID userId,
            UUID submissionId,
            UUID itemSetId,
            String taskType,
            double score,
            Instant evaluatedAt);
}
