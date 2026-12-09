package com.toefly.contentfactory.domain.difficulty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.toefly.contentfactory.Drafts;
import com.toefly.contentfactory.adapter.out.profile.ClasspathProfileAdapter;
import com.toefly.contentfactory.domain.draft.PayloadAssembler;
import com.toefly.contentfactory.domain.rules.FeatureStats;
import com.toefly.contentfactory.domain.rules.Features;
import com.toefly.contentfactory.domain.rules.TaskProfile;
import com.toefly.contentfactory.domain.task.Cefr;
import com.toefly.contentfactory.domain.task.TaskType;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/08 §9.1 on the bank scale of docs/03 §7.5 (docs/12, stage 9, decision 4). */
class DifficultyEstimatorTest {

    static final ClasspathProfileAdapter PROFILES = new ClasspathProfileAdapter();

    @Test
    @DisplayName("bTarget = 3·(2d − 1); without d the level of the target CEFR")
    void target() {
        assertThat(DifficultyEstimator.bTarget(0.4, Cefr.B2)).isEqualTo(-0.6);
        assertThat(DifficultyEstimator.bTarget(null, Cefr.C1)).isEqualTo(1.5);
        assertThat(DifficultyEstimator.bTarget(1.7, Cefr.B2)).isEqualTo(3.0);
        assertThat(DifficultyEstimator.difficultyOf(-0.6)).isEqualTo(0.4);
        assertThat(DifficultyEstimator.difficultyOf(9)).isEqualTo(1.0);
    }

    @Test
    void cefrScale() {
        assertThat(Cefr.nearest(0.4)).isEqualTo(Cefr.B2);
        assertThat(Cefr.nearest(-0.1)).isEqualTo(Cefr.B1);
        assertThat(Cefr.C2.stepsFrom(Cefr.B2)).isEqualTo(2);
    }

    @Test
    @DisplayName("item b = 0.5·bTarget + 0.5·bText + δ(subskill); open tasks keep bText")
    void itemDifficulty() {
        var set =
                PayloadAssembler.assemble(TaskType.READ_ACADEMIC_PASSAGE, Drafts.of(TaskType.READ_ACADEMIC_PASSAGE), 1);
        DifficultyEstimate estimate =
                DifficultyEstimator.estimate(set, PROFILES.profile(TaskType.READ_ACADEMIC_PASSAGE), Cefr.B2, 0.5);

        assertThat(estimate.bText()).isBetween(-0.3, 1.3);
        assertThat(estimate.itemB()).hasSize(5);
        // Item 3 is INFERENCE: +0.2 over a FACTUAL item.
        assertThat(estimate.itemB().get(3) - estimate.itemB().get(1)).isCloseTo(0.2, within(0.011));
        assertThat(estimate.meanB())
                .isCloseTo(
                        estimate.itemB().values().stream()
                                .mapToDouble(Double::doubleValue)
                                .average()
                                .orElseThrow(),
                        within(0.01));

        var email = PayloadAssembler.assemble(TaskType.WRITE_EMAIL, Drafts.of(TaskType.WRITE_EMAIL), 1);
        DifficultyEstimate open =
                DifficultyEstimator.estimate(email, PROFILES.profile(TaskType.WRITE_EMAIL), Cefr.B1, -0.5);
        assertThat(open.itemB()).isEmpty();
        assertThat(open.meanB()).isEqualTo(open.bText());
    }

    @Test
    @DisplayName("a text far harder than the real sets moves bText by at most 0.8 but the CEFR estimate further")
    void clampedShift() {
        var set = PayloadAssembler.assemble(TaskType.READ_DAILY_LIFE, Drafts.of(TaskType.READ_DAILY_LIFE), 1);
        Map<String, Double> real = Features.of(TaskType.READ_DAILY_LIFE, set.payload());
        TaskProfile easyBank = new TaskProfile(
                TaskType.READ_DAILY_LIFE,
                20,
                false,
                "test",
                Map.of(
                        Features.FKGL, new FeatureStats(20, 1, 3, 1, 2, 3, real.get(Features.FKGL) - 6, 1),
                        Features.LONG_WORD_SHARE, new FeatureStats(20, 0, 0.1, 0, 0.05, 0.1, 0.0, 0.02),
                        Features.WORD_COUNT, new FeatureStats(20, 40, 60, 40, 50, 60, 50, 5)));

        DifficultyEstimate estimate = DifficultyEstimator.estimate(set, easyBank, Cefr.B1, -0.5);

        assertThat(estimate.bText()).isCloseTo(Cefr.B1.b() + 0.8, within(0.001));
        assertThat(estimate.cefrEstimate().stepsFrom(Cefr.B1)).isGreaterThanOrEqualTo(2);
        assertThat(DifficultyEstimator.estimate(set, TaskProfile.empty(TaskType.READ_DAILY_LIFE), Cefr.B1, -0.5)
                        .bText())
                .isEqualTo(Cefr.B1.b());
    }
}
