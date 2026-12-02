package com.toefly.speech.domain.synthesis;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The clips of a published Speaking item set (ADR-0036): the scenario, every item and, for an interview, every model
 * answer. Only {@code origin: TTS} fields without a {@code url} are synthesized; {@code payloadPath} is the JSON
 * Pointer content-service fills in.
 */
public final class ItemSetScript {

    public static final Set<String> TASK_TYPES = Set.of("LISTEN_AND_REPEAT", "TAKE_AN_INTERVIEW");

    public record Clip(String payloadPath, Utterance utterance, AudioPurpose purpose) {}

    private ItemSetScript() {}

    public static List<Clip> of(UUID itemSetId, String taskType, Map<String, Object> payload) {
        if (!TASK_TYPES.contains(taskType)) {
            return List.of();
        }
        boolean interview = "TAKE_AN_INTERVIEW".equals(taskType);
        List<Map<String, Object>> items = maps(payload.get("items"));
        String interviewer = Voices.interviewer(itemSetId);
        String narrator = interview ? interviewer : Voices.forAccent(items.isEmpty() ? null : accent(items.getFirst()));
        AudioPurpose spoken = interview ? AudioPurpose.INTERVIEWER : AudioPurpose.ITEM;
        List<Clip> clips = new ArrayList<>();
        Map<String, Object> stimulus = map(payload.get("stimulus"));
        String scenario = text(stimulus, "scenario");
        if (scenario != null && needsSynthesis(map(stimulus.get("scenarioAudio")))) {
            clips.add(new Clip("/stimulus/scenarioAudio", new Utterance(narrator, scenario), spoken));
        }
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = items.get(i);
            String spokenText = text(item, "text");
            if (spokenText != null && needsSynthesis(map(item.get("audio")))) {
                String voice = interview ? interviewer : Voices.forAccent(accent(item));
                clips.add(new Clip("/items/" + i + "/audio", new Utterance(voice, spokenText), spoken));
            }
            Map<String, Object> modelAnswer = map(item.get("modelAnswer"));
            String answer = text(modelAnswer, "text");
            if (interview && answer != null && needsSynthesis(map(modelAnswer.get("audio")), true)) {
                clips.add(new Clip(
                        "/items/" + i + "/modelAnswer/audio",
                        new Utterance(Voices.modelAnswer(itemSetId), answer),
                        AudioPurpose.ITEM));
            }
        }
        return clips;
    }

    /** Missing audio on a model answer still needs a clip; elsewhere an empty ref is left alone. */
    static boolean needsSynthesis(Map<String, Object> audio) {
        return needsSynthesis(audio, false);
    }

    static boolean needsSynthesis(Map<String, Object> audio, boolean synthesizeWhenMissing) {
        if (audio.isEmpty()) {
            return synthesizeWhenMissing;
        }
        if (audio.get("url") instanceof String url && !url.isBlank()) {
            return false;
        }
        return "TTS".equals(audio.get("origin"));
    }

    private static @Nullable String accent(Map<String, Object> item) {
        return text(map(item.get("audio")), "accent");
    }

    private static @Nullable String text(Map<String, Object> map, String field) {
        return map.get(field) instanceof String value && !value.isBlank() ? value : null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(@Nullable Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private static List<Map<String, Object>> maps(@Nullable Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().map(ItemSetScript::map).toList();
    }
}
