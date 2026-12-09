package com.toefly.contentfactory.domain.solver;

import java.util.List;

/** Verdicts of all items; the set takes the worst one, the agreement is the share of items solved as keyed. */
public record SolverReport(List<SolverResult> results) {

    public SolverReport {
        results = List.copyOf(results);
    }

    public SolverVerdict verdict() {
        return results.stream().map(SolverResult::verdict).reduce(SolverVerdict.PASS, SolverVerdict::worse);
    }

    public double agreement() {
        if (results.isEmpty()) {
            return 0;
        }
        long agreed = results.stream().filter(SolverResult::agreed).count();
        return Math.round(1000.0 * agreed / results.size()) / 1000.0;
    }
}
