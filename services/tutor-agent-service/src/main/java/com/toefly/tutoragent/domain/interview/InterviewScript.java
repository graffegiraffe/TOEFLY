package com.toefly.tutoragent.domain.interview;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic Take an Interview script from a published ItemSet (docs/06 §5.9). Question text stays on the server;
 * clients play {@code audioUrl} only.
 */
public record InterviewScript(
        UUID itemSetId,
        String voice,
        String voiceLocale,
        String interviewerName,
        Scenario scenario,
        List<Question> questions,
        Timeline timeline) {

    public static final String TASK_TYPE = "TAKE_AN_INTERVIEW";

    public record Scenario(String text, @Nullable String audioUrl) {}

    public record Question(
            int ordinal, String kind, @Nullable String audioUrl, int responseSeconds) {}

    public record Timeline(int prepSec, boolean beepBeforeRecord, boolean autoAdvance, boolean allowReplay) {
        public static Timeline examLike() {
            return new Timeline(0, true, true, false);
        }
    }

    public InterviewScript {
        questions = List.copyOf(questions);
    }

    /** Builds the script or throws when the payload is not a ready interview set. */
    @SuppressWarnings("unchecked")
    public static InterviewScript from(UUID itemSetId, String taskType, Map<String, Object> payload) {
        if (!TASK_TYPE.equals(taskType)) {
            throw new IllegalArgumentException("item set is not TAKE_AN_INTERVIEW");
        }
        Map<String, Object> stimulus = map(payload.get("stimulus"));
        String scenarioText = text(stimulus, "scenario");
        if (scenarioText == null) {
            scenarioText = "";
        }
        String scenarioAudio = audioUrl(map(stimulus.get("scenarioAudio")));
        List<Map<String, Object>> items = maps(payload.get("items"));
        if (items.size() != 4) {
            throw new IllegalArgumentException("Take an Interview needs exactly 4 questions");
        }
        List<Question> questions = new ArrayList<>();
        for (Map<String, Object> item : items) {
            int ordinal = number(item.get("ordinal"), questions.size() + 1);
            String kind = text(item, "questionType");
            if (kind == null) {
                throw new IllegalArgumentException("questionType is required");
            }
            String audio = audioUrl(map(item.get("audio")));
            int responseSeconds = number(item.get("responseSeconds"), 45);
            questions.add(new Question(ordinal, kind, audio, responseSeconds));
        }
        questions.sort(Comparator.comparingInt(Question::ordinal));
        String voice = InterviewerVoices.of(itemSetId);
        return new InterviewScript(
                itemSetId,
                voice,
                InterviewerVoices.localeOf(voice),
                InterviewerVoices.displayName(voice),
                new Scenario(scenarioText, scenarioAudio),
                questions,
                Timeline.examLike());
    }

    /** True when every clip the client needs already has a URL. */
    public boolean audioReady() {
        if (scenario.audioUrl() == null || scenario.audioUrl().isBlank()) {
            return false;
        }
        return questions.stream()
                .allMatch(q -> q.audioUrl() != null && !q.audioUrl().isBlank());
    }

    private static @Nullable String audioUrl(Map<String, Object> audio) {
        return text(audio, "url");
    }

    private static @Nullable String text(Map<String, Object> map, String field) {
        return map.get(field) instanceof String value && !value.isBlank() ? value : null;
    }

    private static int number(@Nullable Object value, int fallback) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(@Nullable Object value) {
        return value instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static List<Map<String, Object>> maps(@Nullable Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(InterviewScript::map).toList();
    }
}
