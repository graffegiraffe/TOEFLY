package com.toefly.mockexam.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.assessment.SubmissionEvaluatedV1;
import com.toefly.events.common.SubmissionStatus;
import com.toefly.mockexam.application.port.in.ExamEvaluationUseCase;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Writing and Speaking scores of exam works (assessment.submission-evaluated with an examSessionId). */
@Component
public class EvaluationListener {

    static final Set<SubmissionStatus> SCORED = Set.of(SubmissionStatus.EVALUATED, SubmissionStatus.TUTOR_REVIEWED);

    private final ProcessedEventGuard guard;
    private final ExamEvaluationUseCase evaluations;

    public EvaluationListener(ProcessedEventGuard guard, ExamEvaluationUseCase evaluations) {
        this.guard = guard;
        this.evaluations = evaluations;
    }

    @ToeflyListener(id = "mockexam-submission-evaluated", topics = "toefly.assessment.submission-evaluated.v1")
    void onEvaluated(ConsumerRecord<String, SubmissionEvaluatedV1> record) {
        SubmissionEvaluatedV1 event = record.value();
        if (event == null || !SCORED.contains(event.getStatus())) {
            return;
        }
        UUID examSessionId = event.getExamSessionId();
        if (examSessionId == null) {
            return;
        }
        double score = event.getFinalScore() == null ? event.getRubricScore() : event.getFinalScore();
        guard.runOnce(
                record,
                "EvaluationListener.submissionEvaluated",
                () -> evaluations.submissionEvaluated(
                        examSessionId,
                        event.getUserId(),
                        event.getSubmissionId(),
                        event.getItemSetId(),
                        event.getTaskType().name(),
                        score,
                        event.getEvaluatedAt()));
    }
}
