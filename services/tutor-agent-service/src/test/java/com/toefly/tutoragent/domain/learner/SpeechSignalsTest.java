package com.toefly.tutoragent.domain.learner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class SpeechSignalsTest {

    @Test
    @DisplayName("EWMA α=0.2 updates phoneme accuracy and marks a weak group after 5 samples")
    void ewmaAndWeakGroups() {
        SpeechSignals.Update first =
                SpeechSignals.absorb(List.of(), null, List.of(new SpeechSignals.AssessedPhoneme("θ", 40)), 70.0, 1.0);
        assertThat(first.phonemes()).hasSize(1);
        assertThat(first.phonemes().getFirst().avgAccuracy()).isEqualTo(40);
        assertThat(first.weakGroups()).isEmpty();
        assertThat(first.fluency().avgAzureFluency()).isEqualTo(70.0);

        List<PhonemeSignal> current = first.phonemes();
        FluencySignals fluency = first.fluency();
        SpeechSignals.Update last = null;
        for (int i = 0; i < 4; i++) {
            last = SpeechSignals.absorb(
                    current, fluency, List.of(new SpeechSignals.AssessedPhoneme("θ", 40)), 70.0, 1.0);
            current = last.phonemes();
            fluency = last.fluency();
        }
        assertThat(last.phonemes().getFirst().samples()).isEqualTo(5);
        assertThat(last.phonemes().getFirst().avgAccuracy()).isCloseTo(40.0, within(0.01));
        assertThat(last.weakGroups()).containsExactly("PRONUNCIATION.TH");
        assertThat(last.fluency().samples()).isEqualTo(5);
    }

    @Test
    @DisplayName("long pauses over 0.7 s are counted per minute of speech")
    void longPauses() {
        Double rate = SpeechSignals.longPausesPerMinute(List.of(
                new SpeechSignals.WordTiming(0, 200),
                new SpeechSignals.WordTiming(1000, 200),
                new SpeechSignals.WordTiming(2000, 200)));
        assertThat(rate).isCloseTo(2 * 60_000.0 / 2200, within(0.01));
    }
}
