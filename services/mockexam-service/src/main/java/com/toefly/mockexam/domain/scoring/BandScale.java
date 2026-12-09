package com.toefly.mockexam.domain.scoring;

/** {@code band-scale-v1}: θ → band of Reading and Listening (docs/03 §8.1). */
public final class BandScale {

    /** Lower θ bounds of bands 1.0, 1.5 … 6.0. */
    static final double[] THETA = {-4.50, -3.40, -3.01, -2.46, -1.71, -0.58, 0.47, 1.16, 1.71, 2.46, 3.96};

    private BandScale() {}

    /** Continuous {@code B(θ)}: piecewise linear between the nodes; 1.0 below −4.5 and 6.0 from 3.96. */
    public static double continuous(double theta) {
        if (theta <= THETA[0]) {
            return 1.0;
        }
        if (theta >= THETA[THETA.length - 1]) {
            return 6.0;
        }
        int k = 0;
        while (theta >= THETA[k + 1]) {
            k++;
        }
        return 1.0 + 0.5 * k + 0.5 * (theta - THETA[k]) / (THETA[k + 1] - THETA[k]);
    }

    /** Point band {@code roundHalf(B(θ))}. */
    public static double band(double theta) {
        return Bands.roundHalf(continuous(theta));
    }
}
