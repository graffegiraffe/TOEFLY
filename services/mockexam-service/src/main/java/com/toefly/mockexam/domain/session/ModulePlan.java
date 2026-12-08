package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.form.AssembledModule;
import com.toefly.mockexam.domain.form.ItemRef;
import java.util.List;

/** What a module contains: the sets, the time limit of the form and the audio of the module. */
public record ModulePlan(List<ItemRef> refs, int timeLimitSeconds, double audioSeconds) {

    public ModulePlan {
        refs = List.copyOf(refs);
    }

    public static ModulePlan of(AssembledModule module) {
        return new ModulePlan(module.refs(), module.definition().timeLimitSeconds(), module.audioSeconds());
    }

    public int itemCount() {
        return refs.stream().mapToInt(ItemRef::itemCount).sum();
    }

    /**
     * Server time of the module: the limit plus the audio of its sets (docs/12 phase 7 decision 7), scaled by
     * {@code toefly.mockexam.timer-scale}.
     */
    public int effectiveSeconds(double timerScale) {
        return (int) Math.max(1, Math.ceil((timeLimitSeconds + audioSeconds) * timerScale));
    }
}
