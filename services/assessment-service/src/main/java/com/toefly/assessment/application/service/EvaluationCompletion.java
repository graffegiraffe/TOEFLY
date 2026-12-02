package com.toefly.assessment.application.service;

import com.toefly.assessment.application.port.out.AssessmentEventPublisherPort;
import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.application.port.out.DeferredEvaluationRepository;
import com.toefly.assessment.application.port.out.SubmissionRepository;
import com.toefly.assessment.domain.evaluation.Evaluation;
import com.toefly.assessment.domain.evaluation.EvaluatorType;
import com.toefly.assessment.domain.evaluation.InlineAnnotation;
import com.toefly.assessment.domain.grading.AnnotationCarryOver;
import com.toefly.assessment.domain.submission.DeferredEvaluation;
import com.toefly.assessment.domain.submission.ModelAnswer;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionVersion;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Shared persist path after WritingGrader or SpeakingGrader succeeds or defers (docs/04 §5.4–5.5): evaluation row,
 * {@code submission-evaluated}, and band recompute.
 */
@Component
class EvaluationCompletion {

    private final SubmissionRepository submissions;
    private final DeferredEvaluationRepository deferred;
    private final AssessmentEventPublisherPort events;
    private final BandEstimateService estimates;
    private final Clock clock;
    private final MeterRegistry meters;

    EvaluationCompletion(
            SubmissionRepository submissions,
            DeferredEvaluationRepository deferred,
            AssessmentEventPublisherPort events,
            BandEstimateService estimates,
            Clock clock,
            MeterRegistry meters) {
        this.submissions = submissions;
        this.deferred = deferred;
        this.events = events;
        this.estimates = estimates;
        this.clock = clock;
        this.meters = meters;
    }

    void complete(UUID submissionId, int versionNo, GradingResult result, @Nullable ModelAnswer model, Cause cause) {
        Submission submission = submissions.find(submissionId).orElseThrow();
        if (!submission.awaitsEvaluation(versionNo)) {
            return;
        }
        if (model != null) {
            submissions.saveModelAnswer(submissionId, model);
        }
        int before = submission.version();
        Instant now = clock.instant();
        Evaluation evaluation = result.toEvaluation(
                submissionId, versionNo, submission.taskType().rubricId(), now);
        submissions.deleteAiEvaluation(submissionId, versionNo);
        submissions.saveEvaluation(evaluation);
        SubmissionVersion previous = submission.previous(versionNo);
        if (previous != null && previous.text() != null && !previous.text().isBlank()) {
            Evaluation old = ofVersion(submissionId, previous.versionNo()).stream()
                    .filter(e -> e.evaluator() == EvaluatorType.AI)
                    .findFirst()
                    .orElse(null);
            if (old != null) {
                List<InlineAnnotation> carried = AnnotationCarryOver.carry(
                        previous.text(),
                        submission.version(versionNo).text(),
                        old.annotations(),
                        evaluation.annotations());
                submissions.updateAnnotations(old.id(), carried);
            }
        }
        submission.evaluated(versionNo);
        submissions.update(submission, before);
        deferred.delete(submissionId, versionNo);
        events.submissionEvaluated(submission, evaluation, cause);
        SubmissionVersion version = submission.version(versionNo);
        if (version.submittedAt() != null) {
            Timer.builder("toefly.assessment.evaluation.duration")
                    .description("From submission to EVALUATED")
                    .tag("taskType", submission.taskType().name())
                    .publishPercentiles(0.95, 0.99)
                    .register(meters)
                    .record(Duration.between(version.submittedAt(), now));
        }
        if (version.countsForEstimate()) {
            estimates.recompute(submission.userId(), cause);
        }
    }

    void defer(UUID submissionId, int versionNo, @Nullable Duration retryAfter, @Nullable String error) {
        Submission submission = submissions.find(submissionId).orElseThrow();
        if (!submission.awaitsEvaluation(versionNo)) {
            return;
        }
        int before = submission.version();
        Instant now = clock.instant();
        String message = error == null ? "AI unavailable" : error.length() > 500 ? error.substring(0, 500) : error;
        DeferredEvaluation row = deferred.find(submissionId, versionNo)
                .map(existing -> existing.failedAgain(now, retryAfter, message))
                .orElseGet(() -> DeferredEvaluation.first(
                        submissionId, versionNo, submission.userId(), now, retryAfter, message));
        submission.defer(versionNo);
        submissions.update(submission, before);
        deferred.save(row);
        meters.counter("toefly.assessment.evaluation.deferred").increment();
    }

    private List<Evaluation> ofVersion(UUID submissionId, int versionNo) {
        return submissions.evaluations(submissionId).stream()
                .filter(e -> e.versionNo() == versionNo)
                .toList();
    }
}
