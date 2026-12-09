package com.toefly.notification.domain.reminder;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import com.toefly.notification.domain.preference.QuietHours;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ReminderScheduleTest {

    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    static NotificationPreference learner(LocalTime reminder) {
        return NotificationPreference.defaults(UUID.randomUUID(), Set.of("STUDENT"))
                .withProfile(WARSAW, 30, reminder, true);
    }

    @Test
    @DisplayName("AC-19.03.1 the daily reminder fires at its local time in the zone of the learner")
    void dailyReminder() {
        ReminderSchedule schedule = ReminderSchedule.of(
                UUID.randomUUID(), ReminderKind.DAILY_REMINDER, learner(LocalTime.of(19, 0)), true, NOW);
        assertThat(schedule.enabled()).isTrue();
        assertThat(schedule.nextFireAt()).isEqualTo(Instant.parse("2026-12-10T18:00:00Z"));
        assertThat(schedule.localDate(schedule.nextFireAt())).isEqualTo(LocalDate.of(2026, 12, 10));
        ReminderSchedule fired = schedule.fired(Instant.parse("2026-12-10T18:00:05Z"));
        assertThat(fired.nextFireAt()).isEqualTo(Instant.parse("2026-12-11T18:00:00Z"));
        assertThat(ReminderKind.DAILY_REMINDER.type()).isEqualTo(NotificationType.DAILY_REMINDER);
    }

    @Test
    @DisplayName("AC-19.04.1 the streak saver fires 2 hours before midnight; a reminder switched off has no firing")
    void streakSaver() {
        ReminderSchedule schedule = ReminderSchedule.of(
                UUID.randomUUID(), ReminderKind.STREAK_SAVER, learner(LocalTime.of(19, 0)), true, NOW);
        assertThat(schedule.localTime()).isEqualTo(LocalTime.of(22, 0));
        assertThat(schedule.nextFireAt()).isEqualTo(Instant.parse("2026-12-10T21:00:00Z"));
        ReminderSchedule off = ReminderSchedule.of(
                UUID.randomUUID(), ReminderKind.STREAK_SAVER, learner(LocalTime.of(19, 0)), false, NOW);
        assertThat(off.enabled()).isFalse();
        assertThat(off.nextFireAt()).isNull();
    }

    @Test
    @DisplayName("AC-19.04.2 quiet hours from 21:00 move the streak saver to 20:45 if that is after the last reminder")
    void streakSaverBeforeQuietHours() {
        QuietHours early = new QuietHours(LocalTime.of(21, 0), LocalTime.of(7, 0));
        assertThat(ReminderSchedule.streakSaverTime(early, LocalTime.of(19, 0))).contains(LocalTime.of(20, 45));
        assertThat(ReminderSchedule.streakSaverTime(early, LocalTime.of(20, 50)))
                .isEmpty();
        assertThat(ReminderSchedule.streakSaverTime(QuietHours.DEFAULT, LocalTime.of(19, 0)))
                .contains(LocalTime.of(22, 0));
    }

    @Test
    @DisplayName("US-19.03 a local time skipped by the switch to summer time fires an hour later")
    void daylightSaving() {
        // Warsaw skips 02:00-03:00 on 28 March 2027.
        Instant before = Instant.parse("2027-03-27T12:00:00Z");
        Instant next = ReminderSchedule.nextFire(LocalTime.of(2, 30), WARSAW, before);
        assertThat(next).isEqualTo(Instant.parse("2027-03-28T01:30:00Z"));
    }
}
