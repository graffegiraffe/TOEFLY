package com.toefly.assessment.application.service;

import com.toefly.assessment.application.port.in.AssembleSpeakingEvaluationUseCase;
import com.toefly.assessment.application.port.out.AiUnavailableException;
import com.toefly.assessment.application.port.out.Cause;
import com.toefly.assessment.application.port.out.DependencyUnavailableException;
import com.toefly.assessment.application.port.out.SpeechPartialResultRepository;
import com.toefly.assessment.application.port.out.SubmissionRepository;
import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.application.port.out.TaskContentPort;
import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.submission.ModelAnswer;
import com.toefly.assessment.domain.submission.Submission;
import com.toefly.assessment.domain.submission.SubmissionResponse;
import com.toefly.assessment.domain.submission.SubmissionVersion;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * SpeakingEvaluationAssembler (docs/06 §5.5): stores each speech result; when every recording of the version has both
 * events (or UNAVAILABLE stubs), runs {@link SpeakingGrader}. Quota exhaustion, all-unavailable transcripts, and the
 * 5-minute wait defer the version.
 */
@Service
class SpeakingEvaluationAssembler implements AssembleSpeakingEvaluationUseCase {

    private static final Logger log = LoggerFactory.getLogger(SpeakingEvaluationAssembler.class);

    private final SubmissionRepository submissions;
    private final SpeechPartialResultRepository partials;
    private final TaskContentPort content;
    private final SpeakingGrader grader;
    private final EvaluationCompletion completion;
    private final SpeakingThresholds thresholds;
    private final Clock clock;

    SpeakingEvaluationAssembler(
            SubmissionRepository submissions,
            SpeechPartialResultRepository partials,
            TaskContentPort content,
            SpeakingGrader grader,
            EvaluationCompletion completion,
            SpeakingThresholds thresholds,
            Clock clock) {
        this.submissions = submissions;
        this.partials = partials;
        this.content = content;
        this.grader = grader;
        this.completion = completion;
        this.thresholds = thresholds;
        this.clock = clock;
    }

    @Override
    public void onTranscript(
            UUID submissionId,
            UUID recordingId,
            int itemOrdinal,
            TranscriptPart transcript,
            Cause cause,
            Predicate<Runnable> commitOnce) {
        accept(submissionId, recordingId, itemOrdinal, transcript, null, cause, commitOnce);
    }

    @Override
    public void onPronunciation(
            UUID submissionId,
            UUID recordingId,
            int itemOrdinal,
            PronunciationPart pronunciation,
            Cause cause,
            Predicate<Runnable> commitOnce) {
        accept(submissionId, recordingId, itemOrdinal, null, pronunciation, cause, commitOnce);
    }

    @Override
    public int expireTimedOut(Instant now) {
        Instant deadline = now.minus(thresholds.assemblerTimeout());
        int deferred = 0;
        for (var ref : partials.awaitingSinceBefore(deadline)) {
            if (expireOne(ref.submissionId(), ref.versionNo(), now)) {
                deferred++;
            }
        }
        return deferred;
    }

    private boolean expireOne(UUID submissionId, int versionNo, Instant now) {
        Optional<Submission> found = submissions.find(submissionId);
        if (found.isEmpty()
                || !found.get().awaitsEvaluation(versionNo)
                || !found.get().taskType().speaking()) {
            return false;
        }
        SubmissionVersion version = found.get().version(versionNo);
        Instant started = version.submittedAt() == null ? now : version.submittedAt();
        if (started.plus(thresholds.assemblerTimeout()).isAfter(now)) {
            return false;
        }
        List<UUID> expected = expectedRecordings(found.get(), versionNo);
        List<SpeechPartialResult> rows = partials.list(submissionId, versionNo);
        if (complete(expected, rows)) {
            return false;
        }
        log.warn(
                "Speaking evaluation of {} v{} timed out after {}",
                submissionId,
                versionNo,
                thresholds.assemblerTimeout());
        completion.defer(submissionId, versionNo, Duration.ofMinutes(5), "speech results timed out after 5 minutes");
        return true;
    }

    private void accept(
            UUID submissionId,
            UUID recordingId,
            int itemOrdinal,
            TranscriptPart transcript,
            PronunciationPart pronunciation,
            Cause cause,
            Predicate<Runnable> commitOnce) {
        Optional<Submission> found = submissions.find(submissionId);
        if (found.isEmpty() || !found.get().taskType().speaking()) {
            commitOnce.test(() -> {});
            return;
        }
        Submission submission = found.get();
        int versionNo = resolveVersion(submission, recordingId);
        if (versionNo < 1 || !submission.awaitsEvaluation(versionNo)) {
            commitOnce.test(() -> {});
            return;
        }
        Instant now = clock.instant();
        SpeechPartialResult merged =
                merge(submissionId, versionNo, recordingId, itemOrdinal, transcript, pronunciation, now);
        List<UUID> expected = expectedRecordings(submission, versionNo);
        List<SpeechPartialResult> after = replace(partials.list(submissionId, versionNo), merged);

        if (quotaExhausted(after)) {
            Duration retry = retryAfter(after);
            commitOnce.test(() -> {
                partials.upsert(merged);
                completion.defer(submissionId, versionNo, retry, "Azure pronunciation quota exhausted");
            });
            return;
        }

        Instant started = submission.version(versionNo).submittedAt() == null
                ? now
                : submission.version(versionNo).submittedAt();
        if (started.plus(thresholds.assemblerTimeout()).isBefore(now) && !complete(expected, after)) {
            commitOnce.test(() -> {
                partials.upsert(merged);
                completion.defer(
                        submissionId, versionNo, Duration.ofMinutes(5), "speech results timed out after 5 minutes");
            });
            return;
        }

        if (!complete(expected, after)) {
            commitOnce.test(() -> partials.upsert(merged));
            return;
        }

        if (allTranscriptsUnavailable(after)) {
            Duration retry = transcriptRetry(after);
            commitOnce.test(() -> {
                partials.upsert(merged);
                completion.defer(submissionId, versionNo, retry, "no transcript available for any recording");
            });
            return;
        }

        GradingResult result;
        ModelAnswer model;
        try {
            TaskContent task = content.load(submission.itemSetId())
                    .orElseThrow(() -> new AiUnavailableException("item set is gone", null, true));
            model = speakingModel(task);
            result = grader.grade(new SpeakingGradingInput(
                    submissionId, versionNo, submission.userId(), submission.taskType(), task, after));
        } catch (AiUnavailableException | DependencyUnavailableException failure) {
            Duration retryAfter = failure instanceof AiUnavailableException ai ? ai.retryAfter() : null;
            log.warn("Speaking evaluation of {} v{} deferred: {}", submissionId, versionNo, failure.getMessage());
            commitOnce.test(() -> {
                partials.upsert(merged);
                completion.defer(submissionId, versionNo, retryAfter, failure.getMessage());
            });
            return;
        }
        GradingResult graded = result;
        ModelAnswer answer = model;
        commitOnce.test(() -> {
            partials.upsert(merged);
            completion.complete(submissionId, versionNo, graded, answer, cause);
            partials.deleteAll(submissionId, versionNo);
        });
    }

    private SpeechPartialResult merge(
            UUID submissionId,
            int versionNo,
            UUID recordingId,
            int itemOrdinal,
            TranscriptPart transcript,
            PronunciationPart pronunciation,
            Instant now) {
        SpeechPartialResult existing = partials.find(submissionId, versionNo, recordingId)
                .orElse(new SpeechPartialResult(submissionId, versionNo, recordingId, itemOrdinal, null, null, now));
        int ordinal = itemOrdinal > 0 ? itemOrdinal : existing.itemOrdinal();
        SpeechPartialResult base = new SpeechPartialResult(
                submissionId, versionNo, recordingId, ordinal, existing.transcript(), existing.pronunciation(), now);
        if (transcript != null) {
            base = base.withTranscript(transcript, now);
        }
        if (pronunciation != null) {
            base = base.withPronunciation(pronunciation, now);
        }
        return base;
    }

    private static List<SpeechPartialResult> replace(List<SpeechPartialResult> current, SpeechPartialResult next) {
        List<SpeechPartialResult> copy = new java.util.ArrayList<>(current.stream()
                .filter(r -> !r.recordingId().equals(next.recordingId()))
                .toList());
        copy.add(next);
        return copy;
    }

    private static List<UUID> expectedRecordings(Submission submission, int versionNo) {
        return submission.responsesOf(versionNo).stream()
                .map(SubmissionResponse::recordingId)
                .filter(Objects::nonNull)
                .sorted(Comparator.comparing(UUID::toString))
                .toList();
    }

    private static boolean complete(List<UUID> expected, List<SpeechPartialResult> rows) {
        if (expected.isEmpty()) {
            return false;
        }
        for (UUID recordingId : expected) {
            boolean ready = rows.stream()
                    .filter(r -> r.recordingId().equals(recordingId))
                    .anyMatch(SpeechPartialResult::ready);
            if (!ready) {
                return false;
            }
        }
        return true;
    }

    private static boolean quotaExhausted(List<SpeechPartialResult> rows) {
        return rows.stream()
                .map(SpeechPartialResult::pronunciation)
                .filter(Objects::nonNull)
                .anyMatch(PronunciationPart::quotaExhausted);
    }

    private static boolean allTranscriptsUnavailable(List<SpeechPartialResult> rows) {
        List<TranscriptPart> transcripts = rows.stream()
                .map(SpeechPartialResult::transcript)
                .filter(Objects::nonNull)
                .toList();
        return !transcripts.isEmpty() && transcripts.stream().noneMatch(TranscriptPart::available);
    }

    private static Duration retryAfter(List<SpeechPartialResult> rows) {
        return rows.stream()
                .map(SpeechPartialResult::pronunciation)
                .filter(Objects::nonNull)
                .map(PronunciationPart::retryAfterSeconds)
                .filter(Objects::nonNull)
                .map(Duration::ofSeconds)
                .max(Duration::compareTo)
                .orElse(Duration.ofHours(1));
    }

    private static Duration transcriptRetry(List<SpeechPartialResult> rows) {
        return rows.stream()
                .map(SpeechPartialResult::transcript)
                .filter(Objects::nonNull)
                .map(TranscriptPart::retryAfterSeconds)
                .filter(Objects::nonNull)
                .map(Duration::ofSeconds)
                .max(Duration::compareTo)
                .orElse(Duration.ofMinutes(5));
    }

    private static int resolveVersion(Submission submission, UUID recordingId) {
        return submission.responses().stream()
                .filter(r -> recordingId.equals(r.recordingId()))
                .map(SubmissionResponse::versionNo)
                .findFirst()
                .orElseGet(() -> submission.current().versionNo());
    }

    private static ModelAnswer speakingModel(TaskContent task) {
        return task.items().stream()
                .map(TaskContent.Item::modelAnswer)
                .filter(Objects::nonNull)
                .filter(text -> !text.isBlank())
                .findFirst()
                .map(text ->
                        new ModelAnswer(text, task.modelAnswerSource() == null ? "BOOK" : task.modelAnswerSource()))
                .orElse(null);
    }
}
