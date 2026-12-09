package com.toefly.contentfactory.domain.rules;

import static com.toefly.contentfactory.domain.draft.Tree.maps;
import static com.toefly.contentfactory.domain.draft.Tree.text;

import com.toefly.contentfactory.domain.draft.Tree;
import com.toefly.contentfactory.domain.metrics.TextMetrics;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Features of a payload that profiles and rules compare (docs/08 §8.2). The same code measures the EXTRACTED sets
 * for the profile and the generated sets, so both stand on one scale.
 */
public final class Features {

    public static final String WORD_COUNT = "wordCount";
    public static final String SENTENCE_LENGTH = "meanSentenceLength";
    public static final String FKGL = "fkgl";
    public static final String LONG_WORD_SHARE = "longWordShare";
    public static final String ITEM_COUNT = "itemCount";
    public static final String OPTION_DEVIATION = "optionLengthDeviation";
    public static final String KEY_LONGEST = "keyLongestShare";
    public static final String HIDDEN_SHARE = "hiddenShare";
    public static final String TURNS = "turns";
    public static final String CHUNKS = "chunksPerItem";
    public static final String SENTENCE_WORDS = "sentenceWords";
    public static final String QUESTION_WORDS = "questionWords";
    public static final String MODEL_ANSWER_WORDS = "modelAnswerWords";

    private Features() {}

    /** The text a learner reads or hears in the set (for metrics and duplicate checks). */
    public static String stimulusText(TaskType type, Map<String, Object> payload) {
        Map<String, Object> stimulus = Tree.map(payload, "stimulus");
        List<Map<String, Object>> items = maps(payload, "items");
        List<String> parts = new ArrayList<>();
        switch (type) {
            case COMPLETE_THE_WORDS ->
                parts.add(text(stimulus, "markup").replace("{", "").replace("}", ""));
            case READ_DAILY_LIFE -> {
                parts.add(text(stimulus, "body"));
                maps(stimulus, "messages").forEach(m -> parts.add(text(m, "text")));
            }
            case READ_ACADEMIC_PASSAGE -> parts.addAll(Tree.texts(stimulus, "paragraphs"));
            case LISTEN_CHOOSE_RESPONSE -> items.forEach(i -> parts.add(text(i, "transcript")));
            case LISTEN_CONVERSATION, LISTEN_ANNOUNCEMENT, LISTEN_ACADEMIC_TALK ->
                maps(stimulus, "transcript").forEach(line -> parts.add(text(line, "text")));
            case BUILD_A_SENTENCE -> items.forEach(i -> parts.add(text(i, "sentence")));
            case WRITE_EMAIL -> {
                parts.add(text(stimulus, "scenario"));
                maps(stimulus, "bullets").forEach(b -> parts.add(text(b, "text")));
            }
            case WRITE_ACADEMIC_DISCUSSION -> {
                parts.add(text(Tree.map(stimulus, "professor"), "post"));
                maps(stimulus, "students").forEach(s -> parts.add(text(s, "post")));
            }
            case LISTEN_AND_REPEAT, TAKE_AN_INTERVIEW -> items.forEach(i -> parts.add(text(i, "text")));
        }
        return String.join("\n", parts.stream().filter(p -> !p.isBlank()).toList());
    }

    public static Map<String, Double> of(TaskType type, Map<String, Object> payload) {
        Map<String, Double> out = new LinkedHashMap<>();
        String text = stimulusText(type, payload);
        TextMetrics metrics = TextMetrics.of(text);
        List<Map<String, Object>> items = maps(payload, "items");
        out.put(WORD_COUNT, (double) metrics.words());
        out.put(SENTENCE_LENGTH, metrics.meanSentenceLength());
        out.put(FKGL, metrics.fkgl());
        out.put(LONG_WORD_SHARE, metrics.longWordShare());
        out.put(ITEM_COUNT, (double) items.size());
        switch (type.solveKind()) {
            case CHOICE -> {
                out.put(OPTION_DEVIATION, optionDeviation(items));
                out.put(KEY_LONGEST, keyLongest(items));
            }
            case WORDS -> out.put(HIDDEN_SHARE, hiddenShare(items));
            case ORDER -> {
                out.put(
                        CHUNKS,
                        mean(items.stream()
                                .map(i -> (double) maps(i, "chunks").size())
                                .toList()));
                out.put(SENTENCE_WORDS, meanWords(items, "sentence"));
            }
            case NONE -> {
                // open tasks: features by type below
            }
        }
        switch (type) {
            case LISTEN_CONVERSATION ->
                out.put(TURNS, (double)
                        maps(Tree.map(payload, "stimulus"), "transcript").size());
            case LISTEN_AND_REPEAT -> out.put(SENTENCE_WORDS, meanWords(items, "text"));
            case TAKE_AN_INTERVIEW -> out.put(QUESTION_WORDS, meanWords(items, "text"));
            case WRITE_EMAIL, WRITE_ACADEMIC_DISCUSSION ->
                out.put(MODEL_ANSWER_WORDS, (double)
                        TextMetrics.words(modelAnswer(items)).size());
            default -> {
                // no type-specific feature
            }
        }
        return out;
    }

    static String modelAnswer(List<Map<String, Object>> items) {
        if (items.isEmpty()) {
            return "";
        }
        List<Map<String, Object>> answers = maps(items.getFirst(), "modelAnswers");
        return answers.isEmpty() ? "" : text(answers.getFirst(), "text");
    }

    static double meanWords(List<Map<String, Object>> items, String field) {
        return mean(items.stream()
                .map(i -> (double) TextMetrics.words(text(i, field)).size())
                .toList());
    }

    /** Mean over items of the largest relative distance of an option length (words) from the median. */
    static double optionDeviation(List<Map<String, Object>> items) {
        List<Double> deviations = new ArrayList<>();
        for (Map<String, Object> item : items) {
            List<Integer> lengths = new ArrayList<>();
            maps(item, "options")
                    .forEach(o -> lengths.add(TextMetrics.words(text(o, "text")).size()));
            if (lengths.size() < 2) {
                continue;
            }
            List<Integer> sorted = lengths.stream().sorted().toList();
            int mid = sorted.size() / 2;
            double median = sorted.size() % 2 == 0 ? (sorted.get(mid - 1) + sorted.get(mid)) / 2.0 : sorted.get(mid);
            double worst = 0;
            for (int length : lengths) {
                worst = Math.max(worst, Math.abs(length - median) / Math.max(1.0, median));
            }
            deviations.add(worst);
        }
        return mean(deviations);
    }

    /** Share of items whose key is strictly the longest option (docs/08 §8.4: not in more than 40% of sets). */
    static double keyLongest(List<Map<String, Object>> items) {
        List<Double> flags = new ArrayList<>();
        for (Map<String, Object> item : items) {
            String key = text(item, "answerKey");
            int keyLength = -1;
            int otherMax = -1;
            for (Map<String, Object> option : maps(item, "options")) {
                int length = text(option, "text").length();
                if (key.equals(text(option, "key"))) {
                    keyLength = length;
                } else {
                    otherMax = Math.max(otherMax, length);
                }
            }
            if (keyLength >= 0) {
                flags.add(keyLength > otherMax ? 1.0 : 0.0);
            }
        }
        return mean(flags);
    }

    static double hiddenShare(List<Map<String, Object>> items) {
        int hidden = 0;
        int letters = 0;
        for (Map<String, Object> item : items) {
            hidden += text(item, "suffix").length();
            letters += text(item, "fullWord").length();
        }
        return letters == 0 ? 0 : Math.round(100.0 * hidden / letters) / 100.0;
    }

    static double mean(List<Double> values) {
        return values.isEmpty()
                ? 0
                : Math.round(values.stream()
                                        .mapToDouble(Double::doubleValue)
                                        .average()
                                        .orElse(0)
                                * 100)
                        / 100.0;
    }
}
