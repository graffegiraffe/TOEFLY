package com.toefly.contentfactory.domain.similarity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/08 §8.7: 6-gram overlap and the longest common run of words. */
class OverlapTest {

    @Test
    void copiedRunsAreFound() {
        String bank = "Cacti store water in thick stems that swell after a storm and shrink in dry months.";
        String copy = "Many plants store water. Cacti store water in thick stems that swell after a storm.";

        Overlap overlap = Overlap.of(copy, bank);

        assertThat(overlap.longestRun()).isEqualTo(11);
        assertThat(overlap.ngramShare()).isGreaterThan(0.3);
        // Only the word "and" is shared.
        assertThat(Overlap.of("A completely different sentence about trains and stations today.", bank))
                .isEqualTo(new Overlap(0.0, 1));
    }

    @Test
    @DisplayName("the worst of the bank and the job is kept")
    void worst() {
        Similarity bank = new Similarity(0.4, 0.0, 3);

        Similarity combined = bank.worst(new Overlap(0.05, 14));

        assertThat(combined.maxCosine()).isEqualTo(0.4);
        assertThat(combined.duplicate()).isTrue();
        assertThat(bank.clearlyNew()).isTrue();
    }
}
