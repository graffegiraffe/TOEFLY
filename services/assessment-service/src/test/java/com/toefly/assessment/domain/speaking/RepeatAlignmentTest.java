package com.toefly.assessment.domain.speaking;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RepeatAlignment word accuracy")
class RepeatAlignmentTest {

    @Test
    @DisplayName("identical sentences match fully")
    void identical() {
        RepeatAlignment alignment = RepeatAlignment.align("The books are on the table.", "The books are on the table.");
        assertThat(alignment.wordAccuracy()).isEqualTo(1.0);
        assertThat(alignment.insertions()).isZero();
    }

    @Test
    @DisplayName("form-only change is not a content substitution")
    void formChange() {
        RepeatAlignment alignment = RepeatAlignment.align("The books are ready.", "The book is ready.");
        assertThat(alignment.contentSubstitutions()).isZero();
        assertThat(alignment.onlyFormOrFunctionChanges()).isTrue();
    }
}
