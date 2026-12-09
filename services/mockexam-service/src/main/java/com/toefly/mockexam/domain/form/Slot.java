package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.TaskType;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One line of the composition of a module (docs/03 §9.1).
 *
 * @param count number of sets; for types with independent items ({@code LISTEN_CHOOSE_RESPONSE}) — number of items
 * @param setSize preferred number of items of a set ({@code READ_DAILY_LIFE} with 2 or 3 questions)
 * @param ordinals the subset of items taken from each set; empty — the whole set
 */
public record Slot(TaskType taskType, int count, @Nullable Integer setSize, List<Integer> ordinals) {

    public Slot {
        if (count < 1) {
            throw new IllegalArgumentException("count must be positive");
        }
        ordinals = List.copyOf(ordinals);
    }

    public static Slot sets(TaskType taskType, int count) {
        return new Slot(taskType, count, null, List.of());
    }

    public static Slot setOf(TaskType taskType, int setSize) {
        return new Slot(taskType, 1, setSize, List.of());
    }

    public static Slot items(TaskType taskType, int count) {
        return new Slot(taskType, count, null, List.of());
    }

    public static Slot subset(TaskType taskType, Integer... ordinals) {
        return new Slot(taskType, 1, null, List.of(ordinals));
    }
}
