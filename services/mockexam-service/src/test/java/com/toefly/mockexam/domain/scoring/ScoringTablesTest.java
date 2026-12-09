package com.toefly.mockexam.domain.scoring;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.Section;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** Table tests on every boundary of the routing and conversion tables (docs/03 §8, §9.3–9.4). */
class ScoringTablesTest {

    private static final BigDecimal THRESHOLD = new BigDecimal("0.60");

    @ParameterizedTest
    @CsvSource({
        "3, 5, UPPER",
        "2, 5, LOWER",
        "6, 10, UPPER",
        "5, 10, LOWER",
        "9, 15, UPPER",
        "8, 15, LOWER",
        "15, 15, UPPER",
        "0, 15, LOWER",
        "0, 0, LOWER"
    })
    @DisplayName("AC-12.02.2 a router share of at least 60% leads to UPPER, below it to LOWER")
    void router(int correct, int items, ModuleLevel level) {
        assertThat(Router.route(correct, items, THRESHOLD)).isEqualTo(level);
    }

    @ParameterizedTest
    @CsvSource({
        "-9.00, 1.0",
        "-4.50, 1.0",
        "-3.40, 1.5",
        "-3.01, 2.0",
        "-2.46, 2.5",
        "-1.71, 3.0",
        "-0.58, 3.5",
        "0.47, 4.0",
        "1.16, 4.5",
        "1.71, 5.0",
        "2.46, 5.5",
        "3.96, 6.0",
        "9.00, 6.0"
    })
    @DisplayName("band-scale-v1 maps every θ node to its band (docs/03 §8.1)")
    void bandScaleNodes(double theta, double band) {
        assertThat(BandScale.continuous(theta)).isCloseTo(band, within(1e-9));
        assertThat(BandScale.band(theta)).isEqualTo(band);
    }

    @Test
    void bandScaleIsLinearBetweenNodes() {
        assertThat(BandScale.continuous((0.47 + 1.16) / 2)).isCloseTo(4.25, within(1e-9));
        assertThat(BandScale.band(0.90)).isEqualTo(4.5);
        assertThat(BandScale.band(0.70)).isEqualTo(4.0);
    }

    @ParameterizedTest
    @CsvSource({
        "0.00, 1.0", "0.0999, 1.0",
        "0.10, 1.5", "0.1999, 1.5",
        "0.20, 2.0", "0.2999, 2.0",
        "0.30, 2.5", "0.3999, 2.5",
        "0.40, 3.0", "0.4999, 3.0",
        "0.50, 3.5", "0.5999, 3.5",
        "0.60, 4.0", "0.6999, 4.0",
        "0.70, 4.5", "0.7799, 4.5",
        "0.78, 5.0", "0.8599, 5.0",
        "0.86, 5.5", "0.9399, 5.5",
        "0.94, 6.0", "1.00, 6.0"
    })
    @DisplayName("band-scale-v1.rubric maps every share boundary to its band (docs/03 §8.3)")
    void rubricBoundaries(double share, double band) {
        assertThat(RubricScale.band(share)).isEqualTo(band);
    }

    @Test
    void rubricReferencePoints() {
        assertThat(RubricScale.band(0.65)).isEqualTo(4.0);
        assertThat(RubricScale.band(0.825)).isEqualTo(5.0);
    }

    @ParameterizedTest
    @CsvSource({
        "6.0, C2, 114",
        "5.5, C1, 105",
        "5.0, C1, 95",
        "4.5, B2, 84",
        "4.0, B2, 72",
        "3.5, B1, 58",
        "3.0, B1, 44",
        "2.5, A2, 33",
        "2.0, A2, 22",
        "1.5, A1, 11",
        "1.0, A1, 0"
    })
    @DisplayName("AC-12.03.2 every band has its CEFR level and the comparable 0–120 lower bound")
    void cefrAndComparable(double band, String cefr, int comparable) {
        assertThat(Bands.cefr(band)).isEqualTo(cefr);
        assertThat(Bands.comparable0to120(band)).isEqualTo(comparable);
    }

    @ParameterizedTest
    @CsvSource({
        "4.0, 4.0, 4.5, 4.5, 4.5",
        "3.5, 4.0, 4.0, 4.0, 4.0",
        "6.0, 6.0, 6.0, 5.5, 6.0",
        "1.0, 1.0, 1.0, 1.5, 1.0",
        "3.0, 3.5, 4.0, 5.0, 4.0"
    })
    @DisplayName("AC-12.03.1 the overall result is the mean of the section bands rounded to 0.5")
    void overall(double reading, double listening, double writing, double speaking, double overall) {
        assertThat(Bands.overall(List.of(reading, listening, writing, speaking)))
                .isEqualTo(overall);
    }

    @Test
    void overallNeedsBands() {
        assertThatThrownBy(() -> Bands.overall(List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @CsvSource({
        "READING, UPPER, 35, 6.0",
        "READING, UPPER, 34, 6.0",
        "READING, UPPER, 33, 5.5",
        "READING, UPPER, 31, 5.5",
        "READING, UPPER, 30, 5.0",
        "READING, UPPER, 27, 5.0",
        "READING, UPPER, 26, 4.5",
        "READING, UPPER, 24, 4.5",
        "READING, UPPER, 23, 4.0",
        "READING, UPPER, 19, 4.0",
        "READING, UPPER, 18, 3.5",
        "READING, UPPER, 12, 3.5",
        "READING, UPPER, 11, 3.0",
        "READING, UPPER, 6, 3.0",
        "READING, UPPER, 5, 2.5",
        "READING, UPPER, 3, 2.5",
        "READING, UPPER, 2, 2.0",
        "READING, UPPER, 1, 1.0",
        "READING, UPPER, 0, 1.0",
        "READING, LOWER, 35, 5.0",
        "READING, LOWER, 30, 5.0",
        "READING, LOWER, 29, 4.5",
        "READING, LOWER, 28, 4.5",
        "READING, LOWER, 27, 4.0",
        "READING, LOWER, 24, 4.0",
        "READING, LOWER, 23, 3.5",
        "READING, LOWER, 16, 3.5",
        "READING, LOWER, 15, 3.0",
        "READING, LOWER, 9, 3.0",
        "READING, LOWER, 8, 2.5",
        "READING, LOWER, 5, 2.5",
        "READING, LOWER, 4, 2.0",
        "READING, LOWER, 3, 1.5",
        "READING, LOWER, 2, 1.0",
        "READING, LOWER, 0, 1.0",
        "LISTENING, UPPER, 35, 6.0",
        "LISTENING, UPPER, 34, 6.0",
        "LISTENING, UPPER, 33, 5.5",
        "LISTENING, UPPER, 31, 5.5",
        "LISTENING, UPPER, 30, 5.0",
        "LISTENING, UPPER, 28, 5.0",
        "LISTENING, UPPER, 27, 4.5",
        "LISTENING, UPPER, 24, 4.5",
        "LISTENING, UPPER, 23, 4.0",
        "LISTENING, UPPER, 19, 4.0",
        "LISTENING, UPPER, 18, 3.5",
        "LISTENING, UPPER, 12, 3.5",
        "LISTENING, UPPER, 11, 3.0",
        "LISTENING, UPPER, 6, 3.0",
        "LISTENING, UPPER, 5, 2.5",
        "LISTENING, UPPER, 3, 2.5",
        "LISTENING, UPPER, 2, 2.0",
        "LISTENING, UPPER, 1, 1.0",
        "LISTENING, UPPER, 0, 1.0",
        "LISTENING, LOWER, 35, 5.0",
        "LISTENING, LOWER, 30, 5.0",
        "LISTENING, LOWER, 29, 4.5",
        "LISTENING, LOWER, 27, 4.5",
        "LISTENING, LOWER, 26, 4.0",
        "LISTENING, LOWER, 23, 4.0",
        "LISTENING, LOWER, 22, 3.5",
        "LISTENING, LOWER, 16, 3.5",
        "LISTENING, LOWER, 15, 3.0",
        "LISTENING, LOWER, 8, 3.0",
        "LISTENING, LOWER, 7, 2.5",
        "LISTENING, LOWER, 5, 2.5",
        "LISTENING, LOWER, 4, 2.0",
        "LISTENING, LOWER, 3, 2.0",
        "LISTENING, LOWER, 2, 1.0",
        "LISTENING, LOWER, 0, 1.0"
    })
    @DisplayName("AC-12.03.1 score_conversion_table v1 on every boundary; the LOWER path stops at 5.0")
    void conversionBoundaries(Section section, ModuleLevel path, int raw, double band) {
        assertThat(ScoreConversionFixtures.v1().band(section, path, raw, 5.0)).isEqualTo(band);
    }

    @ParameterizedTest
    @CsvSource({"35, 35, 35", "30, 30, 35", "15, 30, 18", "0, 30, 0", "7, 0, 0", "20, 40, 18"})
    void rawScoreIsScaledToThe35PointPath(int raw, int max, int scaled) {
        assertThat(ScoreConversion.scaled(raw, max)).isEqualTo(scaled);
    }

    @Test
    void abilityEstimateFollowsTheAnswers() {
        List<AbilityEstimator.Response> allRight = List.of(
                new AbilityEstimator.Response(0, 1),
                new AbilityEstimator.Response(0.5, 1),
                new AbilityEstimator.Response(1, 1));
        List<AbilityEstimator.Response> allWrong = List.of(
                new AbilityEstimator.Response(0, 0),
                new AbilityEstimator.Response(-0.5, 0),
                new AbilityEstimator.Response(-1, 0));

        assertThat(AbilityEstimator.theta(List.of())).isZero();
        assertThat(AbilityEstimator.theta(allRight)).isPositive().isLessThanOrEqualTo(4);
        assertThat(AbilityEstimator.theta(allWrong)).isNegative().isGreaterThanOrEqualTo(-4);
    }
}
