package com.toefly.notification.domain.reminder;

import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.preference.QuietHours;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A reminder at a local time in the time zone of the learner (docs/03 §6.14). The daily reminder fires at the reminder
 * time; the streak saver 2 hours before midnight, or 15 minutes before quiet hours when they start earlier and that is
 * still after the daily reminder, otherwise never (AC-19.04.2).
 */
public record ReminderSchedule(
        UUID id,
        UUID userId,
        ReminderKind kind,
        LocalTime localTime,
        ZoneId zone,
        boolean enabled,
        @Nullable Instant nextFireAt) {

    public static final LocalTime STREAK_SAVER_TIME = LocalTime.of(22, 0);
    static final Duration BEFORE_QUIET = Duration.ofMinutes(15);

    /** The schedule of a kind for the settings of a learner; {@code now} sets the next firing. */
    public static ReminderSchedule of(
            UUID id, ReminderKind kind, NotificationPreference preference, boolean wanted, Instant now) {
        Optional<LocalTime> time = kind == ReminderKind.DAILY_REMINDER
                ? Optional.of(preference.reminderTime())
                : streakSaverTime(preference.quietHours(), preference.reminderTime());
        boolean enabled = wanted && time.isPresent();
        LocalTime at = time.orElse(STREAK_SAVER_TIME);
        return new ReminderSchedule(
                id,
                preference.userId(),
                kind,
                at,
                preference.zone(),
                enabled,
                enabled ? nextFire(at, preference.zone(), now) : null);
    }

    static Optional<LocalTime> streakSaverTime(QuietHours quiet, LocalTime dailyReminder) {
        if (!quiet.contains(STREAK_SAVER_TIME)) {
            return Optional.of(STREAK_SAVER_TIME);
        }
        LocalTime early = quiet.start().minus(BEFORE_QUIET);
        if (early.isAfter(dailyReminder) && !quiet.contains(early)) {
            return Optional.of(early);
        }
        return Optional.empty();
    }

    /** The first instant strictly after {@code after} with this local time; a time skipped by DST moves forward. */
    public static Instant nextFire(LocalTime time, ZoneId zone, Instant after) {
        ZonedDateTime local = after.atZone(zone);
        LocalDate day = local.toLocalDate();
        ZonedDateTime candidate = ZonedDateTime.of(day, time, zone);
        if (!candidate.toInstant().isAfter(after)) {
            candidate = ZonedDateTime.of(day.plusDays(1), time, zone);
        }
        return candidate.toInstant();
    }

    /** The local date of the firing at {@code at}. */
    public LocalDate localDate(Instant at) {
        return at.atZone(zone).toLocalDate();
    }

    public ReminderSchedule fired(Instant now) {
        return new ReminderSchedule(id, userId, kind, localTime, zone, enabled, nextFire(localTime, zone, now));
    }
}
