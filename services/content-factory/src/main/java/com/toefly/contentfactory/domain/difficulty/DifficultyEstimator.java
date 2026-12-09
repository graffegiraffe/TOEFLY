package com.toefly.contentfactory.domain.difficulty;

import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.rules.Features;
import com.toefly.contentfactory.domain.rules.TaskProfile;
import com.toefly.contentfactory.domain.task.Cefr;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * {@code b_text = b_cefr(targetCefr) + clamp(0.30·z(FKGL) + 0.25·z(longWordShare) + 0.10·z(ln wordCount), ±0.8)},
 * item {@code b = 0.5·bTarget + 0.5·b_text + δ(subskill)} (docs/12, stage 9, decision 4). The weights are the
 * starting hypothesis of docs/08 §9.1; learner answers replace the result through content-service (§9.4).
 */
public final class DifficultyEstimator {

    static final double W_FKGL = 0.30;
    static final double W_LONG = 0.25;
    static final double W_LENGTH = 0.10;
    static final double MAX_SHIFT = 0.8;

    private DifficultyEstimator() {}

    /** {@code bTarget = 3·(2·d − 1)} for a difficulty {@code d ∈ [0, 1]} (docs/08 §9.1). */
    public static double bTarget(@Nullable Double targetDifficulty, Cefr targetCefr) {
        if (targetDifficulty == null) {
            return targetCefr.b();
        }
        double d = Math.max(0, Math.min(1, targetDifficulty));
        return round(3 * (2 * d - 1));
    }

    /** Difficulty in {@code [0, 1]} of a target {@code b}: the inverse of {@link #bTarget}. */
    public static double difficultyOf(double b) {
        return round(Math.max(0, Math.min(1, (b / 3 + 1) / 2)));
    }

    public static DifficultyEstimate estimate(AssembledSet set, TaskProfile profile, Cefr targetCefr, double bTarget) {
        Map<String, Double> features = Features.of(set.taskType(), set.payload());
        double shift = W_FKGL * z(profile, Features.FKGL, features.get(Features.FKGL))
                + W_LONG * z(profile, Features.LONG_WORD_SHARE, features.get(Features.LONG_WORD_SHARE))
                + W_LENGTH * zLog(profile, features.get(Features.WORD_COUNT));
        double bText = round(targetCefr.b() + Math.max(-MAX_SHIFT, Math.min(MAX_SHIFT, shift)));
        Cefr estimate = Cefr.nearest(targetCefr.b() + shift);
        Map<Integer, Double> items = new LinkedHashMap<>();
        double sum = 0;
        int closed = 0;
        for (AssembledSet.ItemMeta item : set.items()) {
            if (!item.scored()) {
                continue;
            }
            double b = round(clamp(0.5 * bTarget + 0.5 * bText + delta(item.subskill())));
            items.put(item.ordinal(), b);
            sum += b;
            closed++;
        }
        double mean = closed == 0 ? bText : round(sum / closed);
        return new DifficultyEstimate(bTarget, bText, items, mean, estimate);
    }

    /** {@code δ(subskill)} of docs/03 §7.5. */
    static double delta(@Nullable String subskill) {
        if (subskill == null) {
            return 0;
        }
        return switch (subskill) {
            case "INFERENCE", "INSERT_SENTENCE" -> 0.2;
            case "RHETORICAL_PURPOSE" -> 0.15;
            case "DETAIL", "MAIN_IDEA" -> -0.1;
            default -> 0;
        };
    }

    private static double z(TaskProfile profile, String feature, @Nullable Double value) {
        if (value == null) {
            return 0;
        }
        return profile.feature(feature).map(stats -> stats.z(value)).orElse(0.0);
    }

    /** z of {@code ln wordCount}: the profile keeps raw counts, so the log scale uses mean and sd around the mean. */
    private static double zLog(TaskProfile profile, @Nullable Double words) {
        if (words == null || words <= 0) {
            return 0;
        }
        return profile.feature(Features.WORD_COUNT)
                .filter(stats -> stats.mean() > 0 && stats.sd() > 0 && stats.mean() > stats.sd())
                .map(stats -> {
                    double sdLog = (Math.log(stats.mean() + stats.sd()) - Math.log(stats.mean() - stats.sd())) / 2;
                    return sdLog <= 0 ? 0 : (Math.log(words) - Math.log(stats.mean())) / sdLog;
                })
                .orElse(0.0);
    }

    static double clamp(double b) {
        return Math.max(-4, Math.min(4, b));
    }

    static double round(double value) {
        return Math.round(value * 100) / 100.0;
    }
}
