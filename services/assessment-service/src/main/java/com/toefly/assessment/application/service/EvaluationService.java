package com.toefly.assessment.application.service;

import com.toefly.assessment.application.port.in.EvaluateSubmissionUseCase;
import com.toefly.assessment.application.port.out.AiUnavailableException;
import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.application.port.out.DependencyUnavailableException;
import com.toefly.assessment.application.port.out.SubmissionRepository;
import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.application.port.out.TaskContentPort;
import com.toefly.assessment.domain.evaluation.Evaluation;
import com.toefly.assessment.domain.evaluation.InlineAnnotation;
import com.toefly.assessment.domain.evaluation.Severity;
import com.toefly.assessment.domain.submission.ModelAnswer;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionVersion;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Worker of {@code evaluation-requested} for Writing (docs/06-ai-agent.md §9.2): grades a version outside any
 * transaction, then stores the evaluation through {@link EvaluationCompletion}. Speaking is assembled from speech
 * events instead.
 */
@Service
class EvaluationService implements EvaluateSubmissionUseCase {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);

    private final SubmissionRepository submissions;
    private final TaskContentPort content;
    private final WritingGrader grader;
    private final EvaluationCompletion completion;

    EvaluationService(
            SubmissionRepository submissions,
            TaskContentPort content,
            WritingGrader grader,
            EvaluationCompletion completion) {
        this.submissions = submissions;
        this.content = content;
        this.grader = grader;
        this.completion = completion;
    }

    @Override
    public void evaluate(UUID submissionId, int versionNo, Cause cause, Predicate<Runnable> commitOnce) {
        Optional<Submission> found = submissions.find(submissionId);
        if (found.isEmpty()
                || !found.get().awaitsEvaluation(versionNo)
                || found.get().taskType().speaking()) {
            commitOnce.test(() -> {});
            return;
        }
        Submission submission = found.get();
        GradingResult result;
        ModelAnswer model;
        try {
            TaskContent task = content.load(submission.itemSetId())
                    .orElseThrow(() -> new AiUnavailableException("item set is gone", null, true));
            model = task.model();
            result = grader.grade(input(submission, versionNo, task));
        } catch (AiUnavailableException | DependencyUnavailableException failure) {
            Duration retryAfter = failure instanceof AiUnavailableException ai ? ai.retryAfter() : null;
            log.warn("Evaluation of {} v{} deferred: {}", submissionId, versionNo, failure.getMessage());
            commitOnce.test(() -> completion.defer(submissionId, versionNo, retryAfter, failure.getMessage()));
            return;
        }
        ModelAnswer answer = model;
        GradingResult graded = result;
        commitOnce.test(() -> completion.complete(submissionId, versionNo, graded, answer, cause));
    }

    private GradingInput input(Submission submission, int versionNo, TaskContent task) {
        SubmissionVersion version = submission.version(versionNo);
        GradingInput.Previous previous = null;
        SubmissionVersion before = submission.previous(versionNo);
        if (before != null) {
            Evaluation evaluation = Evaluation.effective(ofVersion(submission.id(), before.versionNo()));
            if (evaluation != null) {
                previous =
                        new GradingInput.Previous(before.versionNo(), evaluation.finalScore(), mainIssues(evaluation));
            }
        }
        return new GradingInput(
                submission.id(),
                versionNo,
                submission.userId(),
                task,
                version.text(),
                version.wordCount(),
                version.activeSeconds() + version.overtimeSeconds(),
                previous);
    }

    private List<Evaluation> ofVersion(UUID submissionId, int versionNo) {
        return submissions.evaluations(submissionId).stream()
                .filter(e -> e.versionNo() == versionNo)
                .toList();
    }

    /** Subcategories of the strongest comments, for the previous-version block of the prompt. */
    static List<String> mainIssues(Evaluation evaluation) {
        return evaluation.annotations().stream()
                .sorted(Comparator.comparing((InlineAnnotation a) -> a.severity() != Severity.CRITICAL)
                        .thenComparing(a -> a.severity() != Severity.MAJOR))
                .map(InlineAnnotation::subcategory)
                .distinct()
                .limit(5)
                .toList();
    }
}
