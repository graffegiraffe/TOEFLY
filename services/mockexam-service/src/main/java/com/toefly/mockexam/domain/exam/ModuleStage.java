package com.toefly.mockexam.domain.exam;

import org.jspecify.annotations.Nullable;

/** Stage the learner sees; {@code ADAPTIVE} hides whether the module is LOWER or UPPER (AC-12.02.2). */
public enum ModuleStage {
    ROUTER,
    ADAPTIVE,
    LINEAR;

    public static ModuleStage of(@Nullable ModuleLevel level) {
        if (level == null) {
            return LINEAR;
        }
        return level == ModuleLevel.ROUTER ? ROUTER : ADAPTIVE;
    }
}
