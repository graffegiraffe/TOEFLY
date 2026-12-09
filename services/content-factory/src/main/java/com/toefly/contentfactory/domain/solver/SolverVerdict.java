package com.toefly.contentfactory.domain.solver;

/** Outcome of the blind solver for an item or a set (docs/06-ai-agent.md §5.8), from best to worst. */
public enum SolverVerdict {
    PASS,
    AMBIGUOUS,
    REJECTED_KEY;

    public SolverVerdict worse(SolverVerdict other) {
        return other.ordinal() > ordinal() ? other : this;
    }
}
