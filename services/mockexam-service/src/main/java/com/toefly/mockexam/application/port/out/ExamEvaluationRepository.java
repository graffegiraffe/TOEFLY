package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.session.Evaluation;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Writing and Speaking scores of exam submissions (assessment.submission-evaluated with an examSessionId). */
public interface ExamEvaluationRepository {

    /** Keeps the latest score of the submission. */
    void save(UUID sessionId, UUID userId, Evaluation evaluation, Instant evaluatedAt);

    List<Evaluation> forSession(UUID sessionId);
}
