package com.toefly.notification.domain.goal;

import java.time.LocalDate;
import java.util.UUID;

/** A task of a published week, as notification-service needs it (docs/03 §6.14). */
public record PlannedTask(
        UUID weekTaskId,
        UUID userId,
        UUID weekId,
        int weekNo,
        LocalDate localDate,
        double estimatedMinutes,
        boolean done,
        boolean skipped) {

    public boolean open() {
        return !done && !skipped;
    }
}
