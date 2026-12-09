package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.Section;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** A module of a form: section, level ({@code null} for linear sections), composition, items and time limit. */
public record FormModule(
        Section section, @Nullable ModuleLevel level, List<Slot> composition, int itemCount, int timeLimitSeconds) {

    public FormModule {
        composition = List.copyOf(composition);
        if (timeLimitSeconds < 1 || itemCount < 1) {
            throw new IllegalArgumentException("A module needs items and time");
        }
    }

    public ModuleStage stage() {
        return ModuleStage.of(level);
    }
}
