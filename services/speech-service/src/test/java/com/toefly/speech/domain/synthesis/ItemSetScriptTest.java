package com.toefly.speech.domain.synthesis;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ItemSetScriptTest {

    @Test
    void skipsHostedAndAlreadySpokenClips() {
        UUID id = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "stimulus",
                Map.of(
                        "scenario",
                        "Welcome",
                        "scenarioAudio",
                        Map.of("origin", "TTS", "accent", "US", "durationSeconds", 1, "url", "http://done")),
                "items",
                List.of(Map.of(
                        "text",
                        "Say this",
                        "audio",
                        Map.of("origin", "HOSTED_MP3", "accent", "UK", "durationSeconds", 2))));
        assertThat(ItemSetScript.of(id, "LISTEN_AND_REPEAT", payload)).isEmpty();
    }

    @Test
    void collectsInterviewModelAnswersWithoutAudio() {
        UUID id = UUID.fromString("22222222-2222-4222-8222-222222222222");
        Map<String, Object> payload = Map.of(
                "stimulus",
                Map.of("scenario", "Office"),
                "items",
                List.of(Map.of(
                        "text",
                        "Tell me about yourself",
                        "audio",
                        Map.of("origin", "TTS", "accent", "US", "durationSeconds", 3),
                        "modelAnswer",
                        Map.of("text", "I am a student", "source", "BOOK"))));
        var clips = ItemSetScript.of(id, "TAKE_AN_INTERVIEW", payload);
        assertThat(clips)
                .extracting(ItemSetScript.Clip::payloadPath)
                .containsExactly("/items/0/audio", "/items/0/modelAnswer/audio");
        assertThat(clips.getFirst().purpose()).isEqualTo(AudioPurpose.INTERVIEWER);
        assertThat(clips.get(1).purpose()).isEqualTo(AudioPurpose.ITEM);
    }

    // ---- Listening of generated sets (docs/12 stage 9, decision 11) ----

    private static Map<String, Object> tts(String accent, String voiceId) {
        Map<String, Object> audio = new java.util.HashMap<>(
                Map.of("origin", "TTS", "accent", accent, "durationSeconds", 4.0, "durationEstimated", true));
        if (voiceId != null) {
            audio.put("voiceId", voiceId);
        }
        return audio;
    }

    @Test
    void speaksEveryResponseOfChooseAResponseInItsVoice() {
        Map<String, Object> payload = Map.of(
                "stimulus",
                Map.of("contextLine", "Listen to a person speaking."),
                "items",
                List.of(
                        Map.of(
                                "transcript",
                                "Could you help me with the printer?",
                                "audio",
                                tts("UK", "en-GB-RyanNeural")),
                        Map.of("transcript", "Is the library open late?", "audio", tts("UK", "Bogus<voice>"))));
        var clips = ItemSetScript.of(UUID.randomUUID(), "LISTEN_CHOOSE_RESPONSE", payload);
        assertThat(clips)
                .extracting(ItemSetScript.Clip::payloadPath)
                .containsExactly("/items/0/audio", "/items/1/audio");
        assertThat(clips.getFirst().utterance().voice()).isEqualTo("en-GB-RyanNeural");
        // A voice that is not an Azure English voice falls back to the accent.
        assertThat(clips.get(1).utterance().voice()).isEqualTo("en-GB-SoniaNeural");
        assertThat(clips.get(1).purpose()).isEqualTo(AudioPurpose.ITEM);
    }

    @Test
    void aConversationIsOneClipWithAVoicePerSpeaker() {
        Map<String, Object> payload = Map.of(
                "stimulus",
                Map.of(
                        "audio",
                        tts("AU", null),
                        "speakers",
                        List.of(
                                Map.of("id", "W", "role", "Woman", "accent", "AU"),
                                Map.of("id", "M", "role", "Man", "accent", "AU")),
                        "transcript",
                        List.of(
                                Map.of("speaker", "W", "text", "Did you finish the lab report?"),
                                Map.of("speaker", "M", "text", "Almost. I still need the graphs & the summary."),
                                Map.of("speaker", "W", "text", " "))),
                "items",
                List.of());
        var clips = ItemSetScript.of(UUID.randomUUID(), "LISTEN_CONVERSATION", payload);
        assertThat(clips).singleElement().satisfies(clip -> {
            assertThat(clip.payloadPath()).isEqualTo("/stimulus/audio");
            assertThat(clip.utterance().turns())
                    .extracting(Utterance.Turn::voice)
                    .containsExactly("en-AU-NatashaNeural", "en-AU-WilliamNeural");
            assertThat(clip.utterance().voice()).isEqualTo("en-AU-NatashaNeural");
            assertThat(clip.utterance().ssml())
                    .contains("<voice name=\"en-AU-NatashaNeural\"><prosody rate=\"-5%\">Did you finish")
                    .contains(
                            "<voice name=\"en-AU-WilliamNeural\"><prosody rate=\"-5%\">Almost. I still need the graphs &amp; the summary.")
                    .startsWith("<speak version=\"1.0\"")
                    .endsWith("</voice></speak>");
        });
    }

    @Test
    void twoWomenInAConversationDoNotShareAVoice() {
        Map<String, String> voices = ItemSetScript.speakerVoices(
                List.of(
                        Map.of("id", "A", "role", "Woman", "accent", "US"),
                        Map.of("id", "B", "role", "Woman", "accent", "US")),
                tts("US", null));
        assertThat(voices.get("A")).isEqualTo("en-US-JennyNeural");
        assertThat(voices.get("B")).isNotEqualTo("en-US-JennyNeural");
        assertThat(Voices.woman(voices.get("B"))).isTrue();
    }

    @Test
    void aTalkIsReadByTheVoiceOfItsRef() {
        Map<String, Object> payload = Map.of(
                "stimulus",
                Map.of(
                        "audio",
                        tts("CA", "en-CA-LiamNeural"),
                        "speakers",
                        List.of(Map.of("id", "P", "role", "PROFESSOR", "accent", "CA")),
                        "transcript",
                        List.of(
                                Map.of("speaker", "P", "text", "Today we look at why some birds sing at dawn."),
                                Map.of("speaker", "P", "text", "The air is still, so sound carries further."))),
                "items",
                List.of());
        var clip = ItemSetScript.of(UUID.randomUUID(), "LISTEN_ACADEMIC_TALK", payload)
                .getFirst();
        assertThat(clip.utterance().turns()).isEmpty();
        assertThat(clip.utterance().voice()).isEqualTo("en-CA-LiamNeural");
        assertThat(clip.utterance().text())
                .isEqualTo(
                        "Today we look at why some birds sing at dawn.\nThe air is still, so sound carries further.");
    }

    @Test
    void aStudentInATalkAnswersInTheOtherGender() {
        Map<String, String> voices = ItemSetScript.speakerVoices(
                List.of(Map.of("id", "P", "role", "PROFESSOR"), Map.of("id", "S", "role", "STUDENT")),
                tts("UK", "en-GB-SoniaNeural"));
        assertThat(voices).containsExactly(Map.entry("P", "en-GB-SoniaNeural"), Map.entry("S", "en-GB-RyanNeural"));
    }

    @Test
    void bookAudioAndSynthesizedStimuliAreLeftAlone() {
        Map<String, Object> hosted = Map.of(
                "stimulus",
                Map.of(
                        "audio",
                        Map.of("origin", "HOSTED_MP3", "url", "https://cdn/a.mp3", "durationSeconds", 90),
                        "transcript",
                        List.of(Map.of("speaker", "P", "text", "Hello"))));
        assertThat(ItemSetScript.of(UUID.randomUUID(), "LISTEN_ANNOUNCEMENT", hosted))
                .isEmpty();
        Map<String, Object> silent = Map.of("stimulus", Map.of("audio", tts("US", null), "transcript", List.of()));
        assertThat(ItemSetScript.of(UUID.randomUUID(), "LISTEN_ANNOUNCEMENT", silent))
                .isEmpty();
    }
}
