package com.toefly.assessment.evals;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * One Speaking eval case (docs/06-ai-agent.md §7.1): synthetic transcript + pronunciation fixtures. Texts stay
 * synthetic so the suite can live in Git; full TTS/TST audio stays offline (docs/12 phase 6 decision 15).
 */
public record SpeakingEvalCase(
        String id,
        String taskType,
        String topic,
        @Nullable String taskPrompt,
        int version,
        List<Item> items,
        Map<String, Double> goldScores,
        String split,
        @Nullable String goldSource,
        @Nullable String distortionOf,
        @Nullable String distortion) {

    public SpeakingEvalCase {
        items = List.copyOf(items);
        goldScores = Map.copyOf(goldScores);
    }

    public record Item(
            int ordinal,
            String referenceOrQuestion,
            String transcript,
            int durationMs,
            @Nullable Double accuracy,
            @Nullable Double fluency,
            @Nullable Double prosody,
            @Nullable String recognizedText,
            boolean assessed,
            @Nullable Boolean meaningPreserved,
            @Nullable MockPass mockPass,
            @Nullable List<Word> words) {

        public Item {
            words = words == null ? List.of() : List.copyOf(words);
        }
    }

    public record Word(String word, int startMs, int endMs, @Nullable Double confidence) {}

    /** Scripted Language use / Topic development for offline interview evals. */
    public record MockPass(
            int languageUse,
            int topicDevelopment,
            String answeredQuestion,
            @Nullable Integer score,
            List<String> strengths,
            List<String> priorities,
            List<MockComment> comments) {

        public MockPass {
            strengths = strengths == null ? List.of() : List.copyOf(strengths);
            priorities = priorities == null ? List.of() : List.copyOf(priorities);
            comments = comments == null ? List.of() : List.copyOf(comments);
            answeredQuestion = answeredQuestion == null || answeredQuestion.isBlank() ? "FULL" : answeredQuestion;
        }
    }

    public record MockComment(String quote, String category, String subcategory, String severity, String comment) {}

    public @Nullable Double gold() {
        if (goldScores.isEmpty()) {
            return null;
        }
        List<Double> scores = goldScores.values().stream().sorted().toList();
        int n = scores.size();
        return n % 2 == 1 ? scores.get(n / 2) : (scores.get(n / 2 - 1) + scores.get(n / 2)) / 2;
    }
}
