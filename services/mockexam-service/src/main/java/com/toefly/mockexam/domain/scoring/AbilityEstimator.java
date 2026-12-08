package com.toefly.mockexam.domain.scoring;

import java.util.List;

/** MAP estimate of θ with the prior N(0, 1.5²) by Newton's method (docs/03 §7.3). */
public final class AbilityEstimator {

    static final double SIGMA0 = 1.5;
    static final int ITERATIONS = 20;

    private AbilityEstimator() {}

    /** A scored item: difficulty and the share of the maximum, 0–1. */
    public record Response(double b, double x) {}

    public static double theta(List<Response> responses) {
        double theta = 0;
        double prior = 1 / (SIGMA0 * SIGMA0);
        for (int i = 0; i < ITERATIONS; i++) {
            double gradient = -theta * prior;
            double information = prior;
            for (Response response : responses) {
                double p = 1 / (1 + Math.exp(-(theta - response.b())));
                gradient += response.x() - p;
                information += p * (1 - p);
            }
            double step = gradient / information;
            theta = Math.max(-4, Math.min(4, theta + step));
            if (Math.abs(step) < 0.001) {
                break;
            }
        }
        return theta;
    }
}
