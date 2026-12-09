package com.toefly.mockexam.domain.form;

import java.util.List;

/** A module of the form with the sets picked for it. */
public record AssembledModule(FormModule definition, List<ItemRef> refs) {

    public AssembledModule {
        refs = List.copyOf(refs);
    }

    public int itemCount() {
        return refs.stream().mapToInt(ItemRef::itemCount).sum();
    }

    public double audioSeconds() {
        return refs.stream().mapToDouble(ItemRef::audioSeconds).sum();
    }
}
