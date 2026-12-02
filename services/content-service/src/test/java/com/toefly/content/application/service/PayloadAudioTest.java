package com.toefly.content.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PayloadAudioTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesUrlOntoExistingAudioRef() {
        String payload = """
                {"stimulus":{"scenario":"Hi","scenarioAudio":{"origin":"TTS","accent":"US","durationSeconds":1.0,"durationEstimated":true}},"items":[]}
                """;
        String patched =
                PayloadAudio.write(payload, "/stimulus/scenarioAudio", "http://audio/a.mp3", 1.2, "en-US-JennyNeural");
        JsonNode audio = JSON.readTree(patched).path("stimulus").path("scenarioAudio");
        assertThat(audio.path("url").asString()).isEqualTo("http://audio/a.mp3");
        assertThat(audio.path("durationSeconds").asDouble()).isEqualTo(1.2);
        assertThat(audio.path("durationEstimated").isMissingNode()
                        || audio.path("durationEstimated").isNull())
                .isTrue();
        assertThat(PayloadAudio.allTtsReady(patched)).isTrue();
    }

    @Test
    void createsModelAnswerAudio() {
        String payload = """
                {"items":[{"modelAnswer":{"text":"Yes","source":"BOOK"}}]}
                """;
        String patched = PayloadAudio.write(
                payload, "/items/0/modelAnswer/audio", "http://audio/b.mp3", 2.0, "en-GB-SoniaNeural");
        JsonNode audio = JSON.readTree(patched).at("/items/0/modelAnswer/audio");
        assertThat(audio.path("url").asString()).isEqualTo("http://audio/b.mp3");
        assertThat(audio.path("accent").asString()).isEqualTo("UK");
        assertThat(audio.path("origin").asString()).isEqualTo("TTS");
    }
}
