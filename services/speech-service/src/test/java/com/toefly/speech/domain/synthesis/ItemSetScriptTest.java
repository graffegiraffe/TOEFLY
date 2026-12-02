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
}
