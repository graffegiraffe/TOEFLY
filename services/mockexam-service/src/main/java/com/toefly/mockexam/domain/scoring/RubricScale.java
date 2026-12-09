package com.toefly.mockexam.domain.scoring;

/** {@code band-scale-v1.rubric}: share of the maximum of Writing or Speaking → band (docs/03 §8.3). */
public final class RubricScale {

    /** Lower bounds of the shares for bands 1.0, 1.5 … 6.0. */
    static final double[] SHARE = {0, 0.10, 0.20, 0.30, 0.40, 0.50, 0.60, 0.70, 0.78, 0.86, 0.94};

    private static final double EPSILON = 1e-9;

    private RubricScale() {}

    /** Band of a share: the highest band whose lower bound the share reaches. */
    public static double band(double share) {
        int k = 0;
        for (int i = 1; i < SHARE.length; i++) {
            if (share + EPSILON >= SHARE[i]) {
                k = i;
            }
        }
        return 1.0 + 0.5 * k;
    }
}
