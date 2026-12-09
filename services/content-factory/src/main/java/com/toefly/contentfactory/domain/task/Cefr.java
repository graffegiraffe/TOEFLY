package com.toefly.contentfactory.domain.task;

import java.util.Arrays;
import java.util.Comparator;

/** CEFR levels with the difficulty of the bank scale {@code b_cefr} (docs/03-domain-model.md §7.5). */
public enum Cefr {
    A1(-2.5),
    A2(-1.5),
    B1(-0.5),
    B2(0.5),
    C1(1.5),
    C2(2.5);

    private final double b;

    Cefr(double b) {
        this.b = b;
    }

    public double b() {
        return b;
    }

    /** The level whose {@code b_cefr} is nearest; a tie goes to the lower level. */
    public static Cefr nearest(double b) {
        return Arrays.stream(values())
                .min(Comparator.comparingDouble((Cefr level) -> Math.abs(level.b - b)))
                .orElseThrow();
    }

    public int stepsFrom(Cefr other) {
        return Math.abs(ordinal() - other.ordinal());
    }
}
