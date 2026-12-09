package com.toefly.content.domain.calibration;

import java.util.List;

/**
 * Item difficulty from learner answers (docs/08-content-pipeline.md §9.4, ADR-0014): a Bayesian Newton step of the
 * Rasch model with the abilities fixed and a normal prior around the starting {@code b0},
 * {@code b ← b + [Σ(p − x) − τ(b − b0)] / [Σ p(1 − p) + τ]}, τ = 1/σ0², σ0 = 1, until the change is below 0.01 or
 * after 20 steps. A run moves {@code b} at most 0.5; a change of 0.15 or more is published.
 */
public final class RaschCalibration {

    public static final int MIN_ANSWERS = 30;
    public static final int MIN_LEARNERS = 20;
    public static final double MAX_STEP = 0.5;
    public static final double PUBLISH_DELTA = 0.15;
    static final double TAU = 1.0;
    static final double TOLERANCE = 0.01;
    static final int MAX_ITERATIONS = 20;

    private RaschCalibration() {}

    /** Result of a run: the new difficulty and whether the change is worth an event. */
    public record Estimate(double b, double previous, int sampleSize, int iterations) {

        public boolean changed() {
            return Math.abs(b - previous) >= PUBLISH_DELTA;
        }
    }

    public static boolean eligible(int answers, int learners) {
        return answers >= MIN_ANSWERS && learners >= MIN_LEARNERS;
    }

    /**
     * @param b0 the starting difficulty (prior mean)
     * @param current the difficulty in use now; the run moves it by at most {@link #MAX_STEP}
     */
    public static Estimate estimate(List<Response> responses, double b0, double current) {
        double b = current;
        int iterations = 0;
        while (iterations < MAX_ITERATIONS) {
            double gradient = -TAU * (b - b0);
            double information = TAU;
            for (Response r : responses) {
                double p = 1 / (1 + Math.exp(-(r.theta() - b)));
                gradient += p - (r.correct() ? 1 : 0);
                information += p * (1 - p);
            }
            double step = gradient / information;
            b += step;
            iterations++;
            if (Math.abs(step) < TOLERANCE) {
                break;
            }
        }
        double limited = Math.max(current - MAX_STEP, Math.min(current + MAX_STEP, b));
        double bounded = Math.max(-4, Math.min(4, limited));
        return new Estimate(Math.round(bounded * 1000) / 1000.0, current, responses.size(), iterations);
    }
}
