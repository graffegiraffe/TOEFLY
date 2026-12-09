package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.TaskType;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Outcome of one closed item of a module, as practice-service scored it. */
public record ItemResult(
        UUID itemId,
        TaskType taskType,
        boolean correct,
        @Nullable Double b) {}
