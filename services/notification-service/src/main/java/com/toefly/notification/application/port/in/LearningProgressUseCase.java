package com.toefly.notification.application.port.in;

import java.time.LocalDate;
import java.util.UUID;

/** The goal of the day from practice time and completed week tasks (INV-NTF-04). */
public interface LearningProgressUseCase {

    void timeTracked(UUID userId, LocalDate localDate, int activeSeconds);

    void taskCompleted(UUID userId, UUID weekTaskId, LocalDate localDate);
}
