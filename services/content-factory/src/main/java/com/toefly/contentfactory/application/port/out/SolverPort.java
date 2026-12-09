package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.solver.SolverAnswer;
import com.toefly.contentfactory.domain.solver.SolverTask;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Blind {@code Solver}: prompt {@code factory.solve}, use case {@code ITEM_SOLVING}. */
public interface SolverPort {

    record Solved(List<SolverAnswer> answers, String model) {

        public Solved {
            answers = List.copyOf(answers);
        }
    }

    /**
     * @param generatorModel the model that wrote the set; the gateway does not let it solve (06 §2.4)
     * @param modelOverride the second solver, or {@code null} for the route order
     */
    Solved solve(SolverTask task, String generatorModel, @Nullable String modelOverride);
}
