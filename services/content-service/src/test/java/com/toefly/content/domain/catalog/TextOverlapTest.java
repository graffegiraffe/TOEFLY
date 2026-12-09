package com.toefly.content.domain.catalog;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class TextOverlapTest {

    @Test
    void wordsGramsAndRuns() {
        List<String> a = TextOverlap.words("The library’s printers are out of order until Friday.");
        List<String> b = TextOverlap.words("Printers are out of order until Friday, says the library.");

        assertThat(a).startsWith("the", "library's", "printers");
        assertThat(TextOverlap.longestRun(a, b)).isEqualTo(7);
        assertThat(TextOverlap.grams(a, 6)).hasSize(4);
        assertThat(TextOverlap.gramSet(b, 6)).contains("printers are out of order until");
        assertThat(TextOverlap.longestRun(a, List.of())).isZero();
    }
}
