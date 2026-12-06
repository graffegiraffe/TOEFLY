package com.toefly.assessment.evals;

import com.toefly.assessment.application.port.out.AiGradingPort;
import com.toefly.assessment.application.port.out.GradingRequest;
import com.toefly.assessment.application.port.out.MeaningCheckRequest;
import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.application.service.GradingResult;
import com.toefly.assessment.application.service.SpeakingGrader;
import com.toefly.assessment.application.service.SpeakingGradingInput;
import com.toefly.assessment.domain.evaluation.CriterionScore;
import com.toefly.assessment.domain.evaluation.InlineAnnotation;
import com.toefly.assessment.domain.evaluation.MistakeCategory;
import com.toefly.assessment.domain.evaluation.PassRecord;
import com.toefly.assessment.domain.evaluation.Severity;
import com.toefly.assessment.domain.grading.PassOutput;
import com.toefly.assessment.domain.grading.RawComment;
import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.AssessedWord;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import com.toefly.assessment.domain.submission.TaskType;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Runs SpeakingGrader over synthetic fixtures; Listen and Repeat is offline, Interview uses scripted passes. */
public final class SpeakingEvalRunner {

    static final UUID EVAL_USER = UUID.fromString("00000000-0000-4000-8000-0000000e0a16");

    private final SpeakingThresholds thresholds;
    private final Function<SpeakingEvalCase, AiGradingPort> ai;
    final List<String> errors = new ArrayList<>();

    /** Offline: scripted meaning checks and content passes from the fixtures. */
    public SpeakingEvalRunner(SpeakingThresholds thresholds) {
        this(thresholds, SpeakingEvalRunner::scriptedFor);
    }

    /** Live: the content passes and meaning checks come from {@code ai} (ai-gateway). */
    public SpeakingEvalRunner(SpeakingThresholds thresholds, Function<SpeakingEvalCase, AiGradingPort> ai) {
        this.thresholds = thresholds;
        this.ai = ai;
    }

    public List<CaseResult> run(List<SpeakingEvalCase> cases) {
        List<CaseResult> results = new ArrayList<>();
        for (SpeakingEvalCase c : cases) {
            try {
                results.add(run(c));
            } catch (RuntimeException failure) {
                errors.add(c.id() + ": " + failure.getMessage());
                System.err.println("speaking eval case " + c.id() + " failed: " + failure.getMessage());
            }
        }
        return results;
    }

    CaseResult run(SpeakingEvalCase c) {
        TaskType type = TaskType.valueOf(c.taskType());
        List<TaskContent.Item> taskItems = new ArrayList<>();
        for (SpeakingEvalCase.Item item : c.items()) {
            UUID itemId = UUID.nameUUIDFromBytes(
                    (c.id() + ":" + item.ordinal()).getBytes(StandardCharsets.UTF_8));
            taskItems.add(new TaskContent.Item(itemId, item.ordinal(), item.referenceOrQuestion(), null));
        }
        String prompt = c.taskPrompt() == null ? c.topic() : c.taskPrompt();
        TaskContent task = new TaskContent(
                UUID.nameUUIDFromBytes(c.topic().getBytes(StandardCharsets.UTF_8)),
                1,
                type,
                prompt,
                List.of(prompt),
                List.of(),
                0,
                0,
                type.timeLimitSeconds(),
                null,
                null,
                taskItems);
        UUID submissionId = UUID.nameUUIDFromBytes(c.id().getBytes(StandardCharsets.UTF_8));
        List<SpeechPartialResult> recordings = new ArrayList<>();
        for (SpeakingEvalCase.Item item : c.items()) {
            UUID recordingId = UUID.nameUUIDFromBytes(
                    (c.id() + ":rec:" + item.ordinal()).getBytes(StandardCharsets.UTF_8));
            recordings.add(recording(submissionId, recordingId, item));
        }
        SpeakingGrader grader = new SpeakingGrader(ai.apply(c), thresholds);
        GradingResult result = grader.grade(
                new SpeakingGradingInput(submissionId, Math.max(1, c.version()), EVAL_USER, type, task, recordings));
        return new CaseResult(
                c.id(),
                c.split(),
                c.gold(),
                result.finalScore(),
                result.passes().stream().map(PassRecord::score).toList(),
                result.integrityFlags(),
                c.distortionOf(),
                0,
                0,
                result.annotations().size(),
                (int) result.annotations().stream().filter(InlineAnnotation::anchored).count());
    }

    private static AiGradingPort scriptedFor(SpeakingEvalCase c) {
        Map<Integer, Boolean> meaning = new HashMap<>();
        Map<Integer, SpeakingEvalCase.MockPass> passes = new HashMap<>();
        for (SpeakingEvalCase.Item item : c.items()) {
            if (item.meaningPreserved() != null) {
                meaning.put(item.ordinal(), item.meaningPreserved());
            }
            if (item.mockPass() != null) {
                passes.put(item.ordinal(), item.mockPass());
            }
        }
        return new AiGradingPort() {
            @Override
            public PassOutput grade(GradingRequest request) {
                Object ordinal = request.variables().get("questionOrdinal");
                int itemOrdinal = ordinal instanceof Number n ? n.intValue() : 1;
                SpeakingEvalCase.MockPass mock = passes.get(itemOrdinal);
                if (mock == null) {
                    throw new IllegalStateException("no mock pass for " + c.id() + " item " + itemOrdinal);
                }
                int languageUse = mock.languageUse();
                int topicDevelopment = mock.topicDevelopment();
                int score = mock.score() == null
                        ? (int) Math.round((languageUse + topicDevelopment) / 2.0)
                        : mock.score();
                List<String> flags = new ArrayList<>();
                if ("NO".equalsIgnoreCase(mock.answeredQuestion())) {
                    flags.add("ANSWERED_NO");
                } else if ("PARTIAL".equalsIgnoreCase(mock.answeredQuestion())) {
                    flags.add("ANSWERED_PARTIAL");
                }
                List<RawComment> comments = mock.comments().stream()
                        .map(comment -> new RawComment(
                                comment.quote(),
                                1,
                                MistakeCategory.valueOf(comment.category()),
                                comment.subcategory(),
                                Severity.valueOf(comment.severity()),
                                comment.comment(),
                                null))
                        .toList();
                return new PassOutput(
                        request.passTag(),
                        score,
                        List.of(
                                new CriterionScore("languageUse", languageUse, "scripted"),
                                new CriterionScore("topicDevelopment", topicDevelopment, "scripted")),
                        List.of(),
                        comments,
                        mock.strengths(),
                        mock.priorities(),
                        flags,
                        "answeredQuestion=" + mock.answeredQuestion(),
                        "speaking.interview.content",
                        1,
                        "EVAL",
                        "scripted",
                        false);
            }

            @Override
            public Optional<Boolean> checkMeaning(MeaningCheckRequest request) {
                for (SpeakingEvalCase.Item item : c.items()) {
                    String hyp = item.transcript() == null || item.transcript().isBlank()
                            ? item.recognizedText()
                            : item.transcript();
                    if (hyp != null
                            && hyp.equals(request.hypothesisText())
                            && item.meaningPreserved() != null) {
                        return Optional.of(item.meaningPreserved());
                    }
                }
                if (meaning.size() == 1) {
                    return Optional.of(meaning.values().iterator().next());
                }
                return Optional.empty();
            }
        };
    }

    private static SpeechPartialResult recording(
            UUID submissionId, UUID recordingId, SpeakingEvalCase.Item item) {
        List<WordTiming> timings = timings(item);
        TranscriptPart transcript =
                new TranscriptPart(true, item.transcript(), timings, item.durationMs(), false, null);
        String recognized = item.recognizedText() == null ? item.transcript() : item.recognizedText();
        List<AssessedWord> assessed = timings.stream()
                .map(w -> new AssessedWord(
                        w.word(),
                        item.accuracy() == null ? 0 : item.accuracy(),
                        "None",
                        w.startMs(),
                        Math.max(1, w.endMs() - w.startMs()),
                        List.of()))
                .toList();
        PronunciationPart pronunciation = new PronunciationPart(
                false,
                item.assessed() ? "ASSESSED" : "UNAVAILABLE",
                item.referenceOrQuestion(),
                recognized,
                item.accuracy(),
                item.fluency(),
                100.0,
                item.prosody(),
                item.accuracy(),
                assessed,
                null);
        return new SpeechPartialResult(
                submissionId,
                1,
                recordingId,
                item.ordinal(),
                transcript,
                pronunciation,
                Instant.parse("2026-12-01T00:00:00Z"));
    }

    private static List<WordTiming> timings(SpeakingEvalCase.Item item) {
        if (!item.words().isEmpty()) {
            return item.words().stream()
                    .map(w -> new WordTiming(w.word(), w.startMs(), w.endMs(), w.confidence()))
                    .toList();
        }
        String text = item.transcript() == null ? "" : item.transcript().replaceAll("[.,!?;:]", "");
        if (text.isBlank()) {
            return List.of();
        }
        String[] parts = text.trim().split("\\s+");
        List<WordTiming> words = new ArrayList<>();
        int span = Math.max(1, item.durationMs() / Math.max(1, parts.length));
        int t = 0;
        for (String part : parts) {
            words.add(new WordTiming(part, t, t + span - 1, 0.95));
            t += span;
        }
        return words;
    }
}
