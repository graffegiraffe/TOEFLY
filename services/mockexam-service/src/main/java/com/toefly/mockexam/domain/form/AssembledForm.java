package com.toefly.mockexam.domain.form;

import java.util.List;
import java.util.UUID;

/** Result of {@link FormAssembler}: the modules and the report (repeated sets, calibration warnings). */
public record AssembledForm(List<AssembledModule> modules, List<UUID> repeats, List<String> warnings) {

    public AssembledForm {
        modules = List.copyOf(modules);
        repeats = List.copyOf(repeats);
        warnings = List.copyOf(warnings);
    }
}
