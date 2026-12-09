package com.toefly.contentfactory.domain.rules;

/** Distribution of one feature over the EXTRACTED sets of a task type (docs/08 §8.2). */
public record FeatureStats(int n, double min, double max, double p5, double p50, double p95, double mean, double sd) {

    /** Soft bounds: {@code [p5·0.9, p95·1.1]}, or {@code [min − 15%, max + 15%]} for fewer than 10 sets. */
    public double softLow() {
        return n >= 10 ? p5 * 0.9 : min * 0.85;
    }

    public double softHigh() {
        return n >= 10 ? p95 * 1.1 : max * 1.15;
    }

    /** Hard bounds {@code [min·0.7, max·1.3]}. */
    public double hardLow() {
        return min * 0.7;
    }

    public double hardHigh() {
        return max * 1.3;
    }

    public double z(double value) {
        return sd <= 1e-9 ? 0 : Math.round((value - mean) / sd * 100) / 100.0;
    }
}
