package com.toefly.speech.domain.synthesis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class VoicesTest {

    @Test
    void interviewerAndModelAnswerDiffer() {
        UUID set = UUID.fromString("11111111-1111-4111-8111-111111111111");
        assertThat(Voices.interviewer(set)).isIn(Voices.POOL);
        assertThat(Voices.modelAnswer(set)).isIn(Voices.POOL).isNotEqualTo(Voices.interviewer(set));
    }

    @Test
    void resolvesLocaleAndPoolVoice() {
        assertThat(Voices.resolve("en-GB")).isEqualTo("en-GB-SoniaNeural");
        assertThat(Voices.resolve("en-US-JennyNeural")).isEqualTo("en-US-JennyNeural");
        assertThatThrownBy(() -> Voices.resolve("en-IN")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void accentDefaultsToUs() {
        assertThat(Voices.forAccent("AU")).isEqualTo("en-AU-NatashaNeural");
        assertThat(Voices.forAccent(null)).isEqualTo("en-US-JennyNeural");
    }
}
