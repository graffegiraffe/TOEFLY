package com.toefly.speech.domain.synthesis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The clips of a published item set (ADR-0036). Speaking: the scenario, every item and, for an interview, every model
 * answer. Listening (generated sets, docs/12 stage 9, decision 11): every response of Choose a Response, and the
 * stimulus of a conversation, announcement or talk — one voice per speaker, a conversation as one clip of several
 * voices. Only {@code origin: TTS} fields without a {@code url} are synthesized; {@code payloadPath} is the JSON
 * Pointer content-service fills in.
 */
public final class ItemSetScript {

    public static final Set<String> TASK_TYPES = Set.of(
            "LISTEN_AND_REPEAT",
            "TAKE_AN_INTERVIEW",
            "LISTEN_CHOOSE_RESPONSE",
            "LISTEN_CONVERSATION",
            "LISTEN_ANNOUNCEMENT",
            "LISTEN_ACADEMIC_TALK");

    private static final Set<String> STIMULUS_TYPES =
            Set.of("LISTEN_CONVERSATION", "LISTEN_ANNOUNCEMENT", "LISTEN_ACADEMIC_TALK");

    public record Clip(String payloadPath, Utterance utterance, AudioPurpose purpose) {}

    private ItemSetScript() {}

    public static List<Clip> of(UUID itemSetId, String taskType, Map<String, Object> payload) {
        if (!TASK_TYPES.contains(taskType)) {
            return List.of();
        }
        if ("LISTEN_CHOOSE_RESPONSE".equals(taskType)) {
            return responses(payload);
        }
        if (STIMULUS_TYPES.contains(taskType)) {
            return stimulus(payload);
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

    private static List<Clip> responses(Map<String, Object> payload) {
        List<Map<String, Object>> items = maps(payload.get("items"));
        List<Clip> clips = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = items.get(i);
            Map<String, Object> audio = map(item.get("audio"));
            String heard = text(item, "transcript");
            if (heard != null && needsSynthesis(audio)) {
                clips.add(new Clip("/items/" + i + "/audio", new Utterance(voiceOf(audio), heard), AudioPurpose.ITEM));
            }
        }
        return clips;
    }

    private static List<Clip> stimulus(Map<String, Object> payload) {
        Map<String, Object> stimulus = map(payload.get("stimulus"));
        Map<String, Object> audio = map(stimulus.get("audio"));
        List<Map<String, Object>> lines = maps(stimulus.get("transcript"));
        if (!needsSynthesis(audio) || lines.isEmpty()) {
            return List.of();
        }
        Map<String, String> voices = speakerVoices(maps(stimulus.get("speakers")), audio);
        String first = voiceOf(audio);
        List<Utterance.Turn> turns = new ArrayList<>();
        for (Map<String, Object> line : lines) {
            String said = text(line, "text");
            if (said != null) {
                String speaker = text(line, "speaker");
                turns.add(new Utterance.Turn(speaker == null ? first : voices.getOrDefault(speaker, first), said));
            }
        }
        if (turns.isEmpty()) {
            return List.of();
        }
        boolean oneVoice = turns.stream().map(Utterance.Turn::voice).distinct().count() == 1;
        Utterance utterance = oneVoice
                ? new Utterance(
                        turns.getFirst().voice(),
                        String.join(
                                "\n", turns.stream().map(Utterance.Turn::text).toList()))
                : Utterance.dialogue(turns);
        return List.of(new Clip("/stimulus/audio", utterance, AudioPurpose.ITEM));
    }

    /**
     * A voice per speaker id: the {@code voiceId} of the ref for the first speaker when it is set, a speaker with the
     * role Woman or Man gets a voice of that gender, and two speakers never share a voice.
     */
    static Map<String, String> speakerVoices(List<Map<String, Object>> speakers, Map<String, Object> audio) {
        Map<String, String> voices = new LinkedHashMap<>();
        String named = Voices.named(audio.get("voiceId"));
        String accent = text(audio, "accent");
        for (int i = 0; i < speakers.size(); i++) {
            Map<String, Object> speaker = speakers.get(i);
            String id = text(speaker, "id");
            if (id == null) {
                continue;
            }
            String role = text(speaker, "role");
            String own = text(speaker, "accent");
            String speakerAccent = own == null ? accent : own;
            String voice;
            if (i == 0 && named != null) {
                voice = named;
            } else if ("Woman".equalsIgnoreCase(role) || "Man".equalsIgnoreCase(role)) {
                voice = Voices.forSpeaker(speakerAccent, "Woman".equalsIgnoreCase(role));
            } else {
                // A second speaker of a talk (a student asking the professor) answers in the other gender.
                boolean woman = i == 0
                        || voices.isEmpty()
                        || !Voices.woman(voices.values().iterator().next());
                voice = Voices.forSpeaker(speakerAccent, woman);
            }
            if (voices.containsValue(voice) && !voices.containsValue(Voices.another(voice))) {
                voice = Voices.another(voice);
            }
            voices.put(id, voice);
        }
        return voices;
    }

    private static String voiceOf(Map<String, Object> audio) {
        String named = Voices.named(audio.get("voiceId"));
        return named != null ? named : Voices.forAccent(text(audio, "accent"));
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
