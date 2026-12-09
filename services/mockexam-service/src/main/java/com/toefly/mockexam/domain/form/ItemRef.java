package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.TaskType;
import java.util.List;
import java.util.UUID;

/**
 * A set (or a subset of its items) assigned to a module: {@code item_refs} of docs/03 §6.10.
 *
 * @param ordinals subset of the set; empty — the whole set
 * @param items the items the module uses, with difficulties
 * @param audioSeconds audio of the used items, seconds (0 outside Listening)
 * @param repeat the learner has seen the set before; reused because the bank ran short (INV-EXM-04)
 */
public record ItemRef(
        UUID itemSetId,
        int version,
        TaskType taskType,
        List<Integer> ordinals,
        List<PoolItem> items,
        double bMean,
        double audioSeconds,
        boolean repeat) {

    public ItemRef {
        ordinals = List.copyOf(ordinals);
        items = List.copyOf(items);
    }

    public int itemCount() {
        return items.size();
    }
}
