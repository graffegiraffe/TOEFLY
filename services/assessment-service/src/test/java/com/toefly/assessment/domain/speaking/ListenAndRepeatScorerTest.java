package com.toefly.assessment.domain.speaking;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.assessment.domain.speaking.ListenAndRepeatScorer.ItemScore;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.PronunciationPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.TranscriptPart;
import com.toefly.assessment.domain.speaking.SpeechPartialResult.WordTiming;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ListenAndRepeatScorer basic rules")
class ListenAndRepeatScorerTest {

    private final SpeakingThresholds.ListenAndRepeat thresholds =
            SpeakingThresholds.defaults().listenAndRepeat();

    @Test
    @DisplayName("exact repeat with strong Azure scores is 5")
    void exactRepeatScoresFive() {
        String ref = "The books are on the table.";
        ItemScore score =
                ListenAndRepeatScorer.score(ref, transcript(ref, 1200), assessed(ref, 90, 80), thresholds, true);
        assertThat(score.score()).isEqualTo(5);
        assertThat(score.wordAccuracy()).isEqualTo(1.0);
    }

    @Test
    @DisplayName("empty speech scores 0")
    void emptySpeechScoresZero() {
        ItemScore score = ListenAndRepeatScorer.score(
                "The books are on the table.",
                new TranscriptPart(true, "", List.of(), 200, false, null),
                assessed("", 10, 10),
                thresholds,
                false);
        assertThat(score.score()).isZero();
    }

    @Test
    @DisplayName("partial content with mid accuracy lands on 2 or 3")
    void partialContentMidBand() {
        ItemScore score = ListenAndRepeatScorer.score(
                "The books are on the table.",
                transcript("The books are ready.", 1000),
                assessed("The books are ready.", 60, 60),
                thresholds,
                true);
        assertThat(score.score()).isBetween(2, 3);
    }

    private static TranscriptPart transcript(String text, int durationMs) {
        String[] parts = text.replace(".", "").split("\\s+");
        java.util.ArrayList<WordTiming> words = new java.util.ArrayList<>();
        int t = 0;
        for (String part : parts) {
            words.add(new WordTiming(part, t, t + 200, 0.95));
            t += 220;
        }
        return new TranscriptPart(true, text, words, durationMs, false, null);
    }

    private static PronunciationPart assessed(String text, double accuracy, double fluency) {
        return new PronunciationPart(
                false, "ASSESSED", text, text, accuracy, fluency, 100.0, 80.0, accuracy, List.of(), null);
    }
}
