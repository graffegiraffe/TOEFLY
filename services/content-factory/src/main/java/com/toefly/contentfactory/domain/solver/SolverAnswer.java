package com.toefly.contentfactory.domain.solver;

import java.util.List;

/** The solver's answer to one question: option text, word or sentence, with its confidence. */
public record SolverAnswer(int ordinal, String answer, double confidence, List<String> otherPlausible) {

    public SolverAnswer {
        otherPlausible = List.copyOf(otherPlausible);
    }
}
