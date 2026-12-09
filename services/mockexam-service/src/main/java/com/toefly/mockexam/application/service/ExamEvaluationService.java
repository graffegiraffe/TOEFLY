package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.ExamEvaluationUseCase;
import com.toefly.mockexam.application.port.out.ExamEvaluationRepository;
import com.toefly.mockexam.application.port.out.ExamSessionRepository;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.session.Evaluation;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ExamEvaluationService implements ExamEvaluationUseCase {

    private final ExamEvaluationRepository evaluations;
    private final ExamSessionRepository sessions;
    private final ExamFlow flow;

    public ExamEvaluationService(ExamEvaluationRepository evaluations, ExamSessionRepository sessions, ExamFlow flow) {
        this.evaluations = evaluations;
        this.sessions = sessions;
        this.flow = flow;
    }

    /** Runs inside the transaction of the processed-event guard. */
    @Override
    public void submissionEvaluated(
            UUID examSessionId,
            UUID userId,
            UUID submissionId,
            UUID itemSetId,
            String taskType,
            double score,
            Instant evaluatedAt) {
        Optional<TaskType> type = TaskType.parse(taskType);
        if (type.isEmpty() || type.get().closed()) {
            return;
        }
        evaluations.save(
                examSessionId,
                userId,
                new Evaluation(submissionId, itemSetId, type.get(), Math.max(0, Math.min(5, score))),
                evaluatedAt);
        sessions.find(examSessionId)
                .filter(session -> session.userId().equals(userId) && session.allSubmitted())
                .ifPresent(session -> {
                    flow.settle(session);
                    sessions.save(session);
                });
    }
}
