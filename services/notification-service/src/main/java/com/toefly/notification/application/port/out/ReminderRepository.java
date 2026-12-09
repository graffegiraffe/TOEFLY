package com.toefly.notification.application.port.out;

import com.toefly.notification.domain.reminder.ReminderKind;
import com.toefly.notification.domain.reminder.ReminderSchedule;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReminderRepository {

    Optional<ReminderSchedule> find(UUID userId, ReminderKind kind);

    /** Inserts or replaces the schedule of the user and kind. */
    void save(ReminderSchedule schedule);

    /** Enabled schedules due at {@code now}, locked for this run. */
    List<ReminderSchedule> lockDue(Instant now, int limit);

    void deleteByUser(UUID userId);
}
