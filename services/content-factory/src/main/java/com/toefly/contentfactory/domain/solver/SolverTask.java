package com.toefly.contentfactory.domain.solver;

import com.toefly.contentfactory.domain.task.SolveKind;
import java.util.List;

/** What the solver is given: the material (passage, transcript or context) and the questions. */
public record SolverTask(SolveKind kind, String material, List<SolverQuestion> questions) {

    public SolverTask {
        questions = List.copyOf(questions);
    }
}
