package com.toefly.contentfactory.domain.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** docs/08 §9.2, §9.3: synthetic texts with a known syllable make-up (the book check needs the private seed). */
class TextMetricsTest {

    @ParameterizedTest
    @CsvSource({
        "cat,1", "the,1", "table,2", "water,2", "people,2", "beautiful,3", "university,5", "created,3",
        "jumped,1", "wanted,2", "boxes,2", "makes,1", "happy,2", "yes,1", "library,3", "photosynthesis,5",
        "readable,3", "idea,3", "science,2", "temperature,4"
    })
    void syllables(String word, int expected) {
        assertThat(SyllableCounter.count(word)).as(word).isEqualTo(expected);
    }

    @Test
    void emptyAndPunctuation() {
        assertThat(SyllableCounter.count("")).isZero();
        assertThat(SyllableCounter.count("don't")).isEqualTo(1);
        assertThat(TextMetrics.of("")).isEqualTo(new TextMetrics(0, 0, 0, 0, 0, 0));
    }

    @Test
    @DisplayName("FKGL = 0.39·words/sentences + 11.8·syllables/words − 15.59")
    void fleschKincaid() {
        TextMetrics m = TextMetrics.of("The cat sat on the mat. The dog ran to the park.");

        assertThat(m.words()).isEqualTo(12);
        assertThat(m.sentences()).isEqualTo(2);
        assertThat(m.syllables()).isEqualTo(12);
        assertThat(m.fkgl()).isCloseTo(0.39 * 6 + 11.8 - 15.59, within(0.01));
        assertThat(m.meanSentenceLength()).isEqualTo(6.0);
        assertThat(m.longWordShare()).isZero();
    }

    @Test
    void harderTextsScoreHigher() {
        TextMetrics easy = TextMetrics.of("We go to the shop. It is near. We buy milk and bread.");
        TextMetrics hard = TextMetrics.of("Photosynthetic organisms convert electromagnetic radiation into chemical "
                + "energy, sustaining heterotrophic communities throughout terrestrial ecosystems.");

        assertThat(hard.fkgl()).isGreaterThan(easy.fkgl() + 10);
        assertThat(hard.longWordShare()).isGreaterThan(0.5);
        assertThat(hard.meanWordLength()).isGreaterThan(easy.meanWordLength());
    }

    @Test
    @DisplayName("abbreviations do not end a sentence")
    void sentencesKeepAbbreviations() {
        assertThat(TextMetrics.sentences("Dr. Lee arrived at nine a.m. today. She left early!"))
                .containsExactly("Dr. Lee arrived at nine a.m. today.", "She left early!");
        assertThat(TextMetrics.sentences("No end mark here")).containsExactly("No end mark here");
    }
}
