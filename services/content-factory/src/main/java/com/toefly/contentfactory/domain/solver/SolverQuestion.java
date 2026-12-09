package com.toefly.contentfactory.domain.solver;

import java.util.List;

/**
 * One question as the solver sees it: options in their own seeded order, no key, no explanation.
 *
 * @param expected the text the solver should give: the correct option, the hidden word or the whole sentence
 */
public record SolverQuestion(int ordinal, String prompt, List<String> options, String expected) {

    public SolverQuestion {
        options = List.copyOf(options);
    }
}
