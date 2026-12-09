package com.toefly.planning.domain.composition;

import com.toefly.planning.domain.week.TaskType;
import java.util.Optional;

/** Hands out item sets of a type one by one, best fit first; never the same set twice in one week. */
public interface SetSupply {

    Optional<ItemSetCandidate> next(TaskType type);

    /** Fresh sets of the type the learner has not been given yet, before this week takes any (docs/03 §10.2). */
    int freshLeft(TaskType type);

    /** Returns a set that the composition dropped, so another slot can take it. */
    void giveBack(ItemSetCandidate candidate);

    /**
     * Slots of each type that got a repeat or nothing because the bank had no fresh set (docs/12 stage 9, decision
     * 12): content-factory is asked for that many sets.
     */
    default java.util.Map<TaskType, Integer> shortages() {
        return java.util.Map.of();
    }

    /** The target difficulty of the type for this learner ({@code b_target}, docs/03 §7.2). */
    default double target(TaskType type) {
        return 0;
    }
}
