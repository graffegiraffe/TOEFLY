package com.toefly.notification.domain.reminder;

import com.toefly.notification.domain.notification.NotificationType;

/** Scheduled reminders of a learner (US-19.03, US-19.04). */
public enum ReminderKind {
    DAILY_REMINDER,
    STREAK_SAVER;

    public NotificationType type() {
        return NotificationType.valueOf(name());
    }
}
