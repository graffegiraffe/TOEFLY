package com.toefly.assessment.application.service;

import com.toefly.assessment.application.port.out.AiGradingPort;
import com.toefly.assessment.application.port.out.AiUnavailableException;
import com.toefly.assessment.application.port.out.GradingRequest;
import com.toefly.assessment.application.port.out.MeaningCheckRequest;
import com.toefly.assessment.application.port.out.TaskContent;
import com.toefly.assessment.domain.evaluation.CriterionScore;
import com.toefly.assessment.domain.evaluation.InlineAnnotation;
import com.toefly.assessment.domain.evaluation.PassRecord;
import com.toefly.assessment.domain.grading.CommentMerger;
import com.toefly.assessment.domain.grading.Consensus;
import com.toefly.assessment.domain.grading.PassOutput;
import com.toefly.assessment.domain.grading.Scores;
import com.toefly.assessment.domain.speaking.InterviewDelivery;
import com.toefly.assessment.domain.speaking.ListenAndRepeatScorer;
import com.toefly.assessment.domain.speaking.ListenAndRepeatScorer.ItemScore;
import com.toefly.assessment.domain.speaking.RepeatAlignment;
import com.toefly.assessment.domain.speaking.SpeakingThresholds;
import com.toefly.assessment.domain.speaking.SpeechPartialResult;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.submission.TaskType;
import io.micrometer.observation.annotation.Observed;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.springframework.stereotype.Component;

/**
 * SpeakingGrader (docs/06 §5.5): Listen and Repeat is deterministic alignment + Azure scores; Take an Interview uses
 * Delivery from pronunciation and Language use / Topic development via {@code SPEAKING_CONTENT_GRADING}.
 */
@Component
public class SpeakingGrader {

    private final AiGradingPort ai;
    private final SpeakingThresholds thresholds;

    public SpeakingGrader(AiGradingPort ai, SpeakingThresholds thresholds) {
        this.ai = ai;
        this.thresholds = thresholds;
    }

    @Observed(name = "toefly.assessment.speaking.grading")
    public GradingResult grade(SpeakingGradingInput input) {
        return input.taskType() == TaskType.LISTEN_AND_REPEAT ? listenAndRepeat(input) : interview(input);
    }

    private GradingResult listenAndRepeat(SpeakingGradingInput input) {
        List<ItemScore> items = new ArrayList<>();
        boolean degraded = false;
        for (SpeechPartialResult recording : sorted(input.recordings())) {
            String reference = reference(input.task(), recording);
            TranscriptPart transcript = recording.transcript();
            PronunciationPart pronunciation = recording.pronunciation();
            if (transcript == null || pronunciation == null) {
                throw new IllegalStateException("recording not ready: " + recording.recordingId());
            }
            Boolean meaning = meaningPreserved(input, recording, reference, transcript, pronunciation);
            ItemScore item = ListenAndRepeatScorer.score(
                    reference, transcript, pronunciation, thresholds.listenAndRepeat(), meaning);
            items.add(item);
            degraded |= item.degraded();
        }
        double mean = items.stream().mapToInt(ItemScore::score).average().orElse(0);
        double finalScore = Scores.roundHalf(mean);
        double accuracyMean =
                items.stream().mapToInt(ItemScore::score).average().orElse(0);
        double pronunciationMean = items.stream()
                .mapToDouble(i -> Math.min(5, Math.round(i.accuracy() / 20.0)))
                .average()
                .orElse(0);
        List<CriterionScore> criteria = List.of(
                new CriterionScore(
                        "accuracy",
                        clamp(accuracyMean),
                        items.isEmpty() ? "No items." : items.getFirst().accuracyNote()),
                new CriterionScore(
                        "pronunciation",
                        clamp(pronunciationMean),
                        items.isEmpty() ? "No items." : items.getFirst().pronunciationNote()));
        List<String> priorities = new ArrayList<>();
        if (finalScore < 4) {
            priorities.add("Match every content word of the reference sentence.");
        }
        if (degraded) {
            priorities.add("Pronunciation was estimated without phoneme analysis.");
        }
        return new GradingResult(
                finalScore,
                null,
                false,
                criteria,
                finalScore >= 4 ? List.of("Clear repetition of the reference.") : List.of(),
                priorities,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "speaking.repeat.rules",
                thresholds.version(),
                null,
                degraded);
    }

    private GradingResult interview(SpeakingGradingInput input) {
        List<Integer> itemScores = new ArrayList<>();
        List<Integer> deliveries = new ArrayList<>();
        List<Integer> languageUses = new ArrayList<>();
        List<Integer> topics = new ArrayList<>();
        List<PassRecord> passes = new ArrayList<>();
        Set<String> flags = new LinkedHashSet<>();
        List<InlineAnnotation> annotations = new ArrayList<>();
        List<String> strengths = new ArrayList<>();
        List<String> priorities = new ArrayList<>();
        boolean degraded = false;
        String promptKey = null;
        int promptVersion = 0;
        String modelId = null;
        Consensus lastConsensus = null;

        for (SpeechPartialResult recording : sorted(input.recordings())) {
            TranscriptPart transcript = recording.transcript();
            PronunciationPart pronunciation = recording.pronunciation();
            if (transcript == null || pronunciation == null) {
                throw new IllegalStateException("recording not ready: " + recording.recordingId());
            }
            InterviewDelivery.Metrics metrics = InterviewDelivery.metrics(transcript);
            if (metrics.speechSec() < thresholds.interview().minSpeechSecForScore()) {
                itemScores.add(0);
                deliveries.add(0);
                languageUses.add(0);
                topics.add(0);
                degraded |= !pronunciation.assessed();
                continue;
            }
            int delivery = InterviewDelivery.score(
                    pronunciation.accuracy(),
                    pronunciation.fluency(),
                    pronunciation.prosody(),
                    metrics,
                    thresholds.interview().delivery(),
                    pronunciation.assessed());
            degraded |= !pronunciation.assessed();
            String question = question(input.task(), recording);
            PassOutput a;
            PassOutput b;
            try (ExecutorService exec = io.micrometer.context.ContextExecutorService.wrap(
                    Executors.newVirtualThreadPerTaskExecutor(),
                    () -> io.micrometer.context.ContextSnapshotFactory.builder()
                            .build()
                            .captureAll())) {
                Future<PassOutput> fa = exec.submit(() -> interviewPass(input, recording, question, metrics, "A"));
                Future<PassOutput> fb = exec.submit(() -> interviewPass(input, recording, question, metrics, "B"));
                a = await(fa);
                b = await(fb);
            }
            PassOutput c = Consensus.needsThirdPass(a.score(), b.score())
                    ? interviewPass(input, recording, question, metrics, "C")
                    : null;
            Consensus consensus = Consensus.of(a.score(), b.score(), c == null ? null : c.score());
            lastConsensus = consensus;
            List<PassOutput> all = c == null ? List.of(a, b) : List.of(a, b, c);
            PassOutput primary = all.stream()
                    .min(Comparator.comparingDouble(p -> Math.abs(p.score() - consensus.finalScore())))
                    .orElseThrow();
            PassOutput secondary =
                    all.stream().filter(p -> p != primary).findFirst().orElse(primary);
            int languageUse = criterion(primary, "languageUse", primary.score());
            int topicDevelopment = criterion(primary, "topicDevelopment", primary.score());
            String answered = answeredQuestion(primary);
            int item = (int) Math.round(thresholds.interview().weights().delivery() * delivery
                    + thresholds.interview().weights().languageUse() * languageUse
                    + thresholds.interview().weights().topicDevelopment() * topicDevelopment);
            if ("NO".equalsIgnoreCase(answered)) {
                item = Math.min(item, thresholds.interview().unansweredMax());
            }
            itemScores.add(item);
            deliveries.add(delivery);
            languageUses.add(languageUse);
            topics.add(topicDevelopment);
            all.forEach(p -> {
                flags.addAll(p.integrityFlags());
                passes.add(new PassRecord(p.passTag(), p.score(), p.provider(), p.model(), p.degraded()));
            });
            annotations.addAll(
                    CommentMerger.merge(transcript.text(), primary.comments(), secondary.comments(), emptyTaxonomy()));
            strengths.addAll(primary.strengths());
            priorities.addAll(primary.priorities());
            promptKey = primary.promptKey();
            promptVersion = primary.promptVersion();
            modelId = primary.model();
            degraded |= all.stream().anyMatch(PassOutput::degraded);
        }

        double finalScore = Scores.roundHalf(
                itemScores.stream().mapToInt(Integer::intValue).average().orElse(0));
        List<CriterionScore> criteria = List.of(
                new CriterionScore("delivery", avgLevel(deliveries), "Fluency, pronunciation and prosody."),
                new CriterionScore("languageUse", avgLevel(languageUses), "Range and accuracy of language."),
                new CriterionScore("topicDevelopment", avgLevel(topics), "Relevance, development and coherence."));
        return new GradingResult(
                finalScore,
                lastConsensus == null ? null : lastConsensus.agreement(),
                lastConsensus != null && lastConsensus.needsHumanReview(),
                criteria,
                strengths.stream().distinct().limit(3).toList(),
                priorities.stream().distinct().limit(3).toList(),
                List.copyOf(annotations),
                passes,
                List.of(),
                List.copyOf(flags),
                promptKey,
                promptVersion,
                modelId,
                degraded);
    }

    private Boolean meaningPreserved(
            SpeakingGradingInput input,
            SpeechPartialResult recording,
            String reference,
            TranscriptPart transcript,
            PronunciationPart pronunciation) {
        String hyp = transcript.available() ? transcript.text() : "";
        String azure = pronunciation.recognizedText() == null ? "" : pronunciation.recognizedText();
        RepeatAlignment alignment = RepeatAlignment.best(reference, hyp, azure);
        if (alignment.contentSubstitutions() <= 0
                || alignment.wordAccuracy() < thresholds.listenAndRepeat().meaningCheckMinWordAccuracy()) {
            return null;
        }
        String hypothesis = !hyp.isBlank() ? hyp : azure;
        return ai.checkMeaning(new MeaningCheckRequest(
                        input.userId(),
                        reference,
                        hypothesis,
                        "SpeakingMeaning:" + input.submissionId() + ":" + input.versionNo() + ":"
                                + recording.recordingId()))
                .orElse(null);
    }

    private PassOutput interviewPass(
            SpeakingGradingInput input,
            SpeechPartialResult recording,
            String question,
            InterviewDelivery.Metrics metrics,
            String passTag) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("explanationLanguage", "English");
        variables.put("questionText", question);
        variables.put("questionOrdinal", recording.itemOrdinal());
        variables.put("questionType", questionType(recording.itemOrdinal()));
        variables.put(
                "transcriptText",
                recording.transcript() == null ? "" : recording.transcript().text());
        variables.put("speechSec", metrics.speechSec());
        variables.put("wordsPerMinute", metrics.wordsPerMinute());
        variables.put("longPauses", metrics.longPauses());
        variables.put("wordCount", metrics.wordCount());
        variables.put("anchors", "");
        String key = "SpeakingGrader:" + input.submissionId() + ":" + input.versionNo() + ":" + recording.recordingId()
                + ":" + passTag;
        return ai.grade(new GradingRequest(
                TaskType.TAKE_AN_INTERVIEW, passTag, input.userId(), variables, List.of(), key, null));
    }

    private static List<SpeechPartialResult> sorted(List<SpeechPartialResult> recordings) {
        return recordings.stream()
                .sorted(Comparator.comparingInt(SpeechPartialResult::itemOrdinal))
                .toList();
    }

    private static String reference(TaskContent task, SpeechPartialResult recording) {
        if (recording.pronunciation() != null
                && recording.pronunciation().referenceText() != null
                && !recording.pronunciation().referenceText().isBlank()) {
            return recording.pronunciation().referenceText();
        }
        return task.items().stream()
                .filter(i -> i.ordinal() == recording.itemOrdinal())
                .map(TaskContent.Item::text)
                .findFirst()
                .orElse("");
    }

    private static String question(TaskContent task, SpeechPartialResult recording) {
        return task.items().stream()
                .filter(i -> i.ordinal() == recording.itemOrdinal())
                .map(TaskContent.Item::text)
                .findFirst()
                .orElse("");
    }

    private static String questionType(int ordinal) {
        return switch (ordinal) {
            case 1 -> "experience";
            case 2 -> "preference";
            case 3 -> "future_opinion";
            default -> "abstract_opinion";
        };
    }

    private static int criterion(PassOutput pass, String name, int fallback) {
        return pass.criteria().stream()
                .filter(c -> c.criterion().equals(name))
                .map(CriterionScore::level)
                .findFirst()
                .orElse(fallback);
    }

    private static String answeredQuestion(PassOutput pass) {
        Object value = null;
        // PassOutput has no free-form field; integrityFlags may carry ANSWERED_NO from the adapter.
        if (pass.integrityFlags().contains("ANSWERED_NO")) {
            return "NO";
        }
        if (pass.integrityFlags().contains("ANSWERED_PARTIAL")) {
            return "PARTIAL";
        }
        if (pass.rationale() != null && pass.rationale().startsWith("answeredQuestion=")) {
            return pass.rationale().substring("answeredQuestion=".length());
        }
        return value == null ? "FULL" : value.toString();
    }

    private static int avgLevel(List<Integer> levels) {
        if (levels.isEmpty()) {
            return 0;
        }
        return clamp(levels.stream().mapToInt(Integer::intValue).average().orElse(0));
    }

    private static int clamp(double value) {
        return Math.max(0, Math.min(5, (int) Math.round(value)));
    }

    private static com.toefly.assessment.domain.grading.Taxonomy emptyTaxonomy() {
        return new com.toefly.assessment.domain.grading.Taxonomy(Map.of());
    }

    private static PassOutput await(Future<PassOutput> future) {
        try {
            return future.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AiUnavailableException("grading interrupted", null, false, interrupted);
        } catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new AiUnavailableException("grading failed", null, false, failed);
        }
    }
}
