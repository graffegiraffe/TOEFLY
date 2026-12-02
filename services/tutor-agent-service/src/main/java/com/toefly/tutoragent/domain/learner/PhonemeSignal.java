package com.toefly.tutoragent.domain.learner;

/**
 * EWMA accuracy of one IPA phoneme for the learner (docs/06 §6.1–6.2). {@code group} is the
 * {@code PRONUNCIATION.*} subcategory used for mistake records.
 */
public record PhonemeSignal(String phoneme, String group, double avgAccuracy, int samples, MistakeTrend trend) {

    static final double ALPHA = 0.2;

    public PhonemeSignal {
        if (phoneme == null || phoneme.isBlank()) {
            throw new IllegalArgumentException("phoneme is required");
        }
        if (group == null || !group.startsWith("PRONUNCIATION.")) {
            throw new IllegalArgumentException("group must be a PRONUNCIATION subcategory: " + group);
        }
        if (samples < 1) {
            throw new IllegalArgumentException("samples must be ≥ 1");
        }
    }

    /** First sample of a phoneme. */
    public static PhonemeSignal first(String phoneme, String group, double accuracy) {
        return new PhonemeSignal(phoneme, group, clamp(accuracy), 1, MistakeTrend.STABLE);
    }

    /** Next sample with EWMA α = 0.2 (docs/06 §6.2). */
    public PhonemeSignal absorb(double accuracy) {
        double next = ALPHA * clamp(accuracy) + (1 - ALPHA) * avgAccuracy;
        MistakeTrend trend = next < avgAccuracy * 0.9
                ? MistakeTrend.WORSENING
                : next > avgAccuracy * 1.1 ? MistakeTrend.IMPROVING : MistakeTrend.STABLE;
        return new PhonemeSignal(phoneme, group, next, samples + 1, trend);
    }

    private static double clamp(double accuracy) {
        return Math.max(0, Math.min(100, accuracy));
    }
}
