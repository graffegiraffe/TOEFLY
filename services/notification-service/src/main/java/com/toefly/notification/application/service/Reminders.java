package com.toefly.notification.application.service;

import com.toefly.notification.application.port.out.ReminderRepository;
import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.reminder.ReminderKind;
import com.toefly.notification.domain.reminder.ReminderSchedule;
import java.time.Clock;
import java.util.Arrays;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Keeps the reminder schedules of a learner in step with the settings (docs/12 phase 11b, decision 7). */
@Component
class Reminders {

    private final ReminderRepository reminders;
    private final Clock clock;

    Reminders(ReminderRepository reminders, Clock clock) {
        this.reminders = reminders;
        this.clock = clock;
    }

    /** A learner after onboarding gets both reminders; a kind with every channel off is disabled. */
    void reschedule(NotificationPreference preference) {
        for (ReminderKind kind : ReminderKind.values()) {
            UUID id = reminders
                    .find(preference.userId(), kind)
                    .map(ReminderSchedule::id)
                    .orElseGet(UUID::randomUUID);
            boolean wanted = preference.student()
                    && preference.onboarded()
                    && Arrays.stream(NotificationChannel.values())
                            .anyMatch(channel -> preference.enabled(kind.type(), channel));
            reminders.save(ReminderSchedule.of(id, kind, preference, wanted, clock.instant()));
        }
    }
}
