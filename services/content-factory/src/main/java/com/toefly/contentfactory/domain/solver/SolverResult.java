package com.toefly.contentfactory.domain.solver;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One line of {@code ValidationReport.solver[]} (docs/08 §8.6).
 *
 * @param agreed the first solver gave the keyed answer
 */
public record SolverResult(
        int itemOrdinal,
        String model,
        String answer,
        double confidence,
        List<String> otherPlausible,
        boolean agreed,
        @Nullable String secondModel,
        @Nullable String secondAnswer,
        SolverVerdict verdict) {

    public SolverResult {
        otherPlausible = List.copyOf(otherPlausible);
    }
}
