package com.toefly.mockexam.domain.scoring;

import java.util.List;

/** Band arithmetic of docs/03 §8.5: rounding to 0.5, CEFR and the comparable 0–120 scale. */
public final class Bands {

    /** Lower bounds of the comparable scale for bands 1.0, 1.5 … 6.0 (§8.5). */
    static final int[] COMPARABLE = {0, 11, 22, 33, 44, 58, 72, 84, 95, 105, 114};

    private Bands() {}

    /** {@code roundHalf(x) = floor(2x + 0.5) / 2}, clamped to 1.0–6.0. */
    public static double roundHalf(double value) {
        double rounded = Math.floor(2 * value + 0.5 + 1e-9) / 2;
        return Math.max(1.0, Math.min(6.0, rounded));
    }

    /** Official overall result: mean of the four section bands rounded to 0.5 (AC-12.03.1). */
    public static double overall(List<Double> bands) {
        if (bands.isEmpty()) {
            throw new IllegalArgumentException("No bands");
        }
        return roundHalf(
                bands.stream().mapToDouble(Double::doubleValue).average().orElseThrow());
    }

    /** {@code Cefr.of(Band)}: 6 → C2, 5–5.5 → C1, 4–4.5 → B2, 3–3.5 → B1, 2–2.5 → A2, 1–1.5 → A1. */
    public static String cefr(double band) {
        int whole = (int) Math.floor(band + 1e-9);
        return switch (whole) {
            case 6 -> "C2";
            case 5 -> "C1";
            case 4 -> "B2";
            case 3 -> "B1";
            case 2 -> "A2";
            default -> "A1";
        };
    }

    /** Lower bound of the band on the comparable 0–120 scale (reference until January 2028). */
    public static int comparable0to120(double band) {
        int index = (int) Math.round((roundHalf(band) - 1.0) * 2);
        return COMPARABLE[index];
    }
}
