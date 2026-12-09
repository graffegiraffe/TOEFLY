package com.toefly.notification.application.service;

import com.toefly.notification.application.port.out.LearningRepository;
import com.toefly.notification.application.port.out.ReminderRepository;
import com.toefly.notification.domain.goal.DailyGoal;
import com.toefly.notification.domain.goal.DayPlan;
import com.toefly.notification.domain.notification.NotificationPayload;
import com.toefly.notification.domain.reminder.ReminderKind;
import com.toefly.notification.domain.reminder.ReminderSchedule;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * Fires due reminders (US-19.03, US-19.04): the daily reminder only when the goal of the day is not met and the day
 * has open tasks (INV-NTF-04), the streak saver only with a streak of at least one day and the goal not met.
 */
@Component
class ReminderFirer {

    private final ReminderRepository reminders;
    private final LearningRepository learning;
    private final Notifier notifier;
    private final NotificationSettings settings;
    private final Clock clock;

    ReminderFirer(
            ReminderRepository reminders,
            LearningRepository learning,
            Notifier notifier,
            NotificationSettings settings,
            Clock clock) {
        this.reminders = reminders;
        this.learning = learning;
        this.notifier = notifier;
        this.settings = settings;
        this.clock = clock;
    }

    int fire() {
        Instant now = clock.instant();
        int fired = 0;
        for (ReminderSchedule schedule : reminders.lockDue(now, settings.batch())) {
            LocalDate day = schedule.localDate(now);
            Optional<DailyGoal> goal = learning.goal(schedule.userId());
            DayPlan plan = new DayPlan(learning.tasksOn(schedule.userId(), day));
            boolean met = goal.map(state -> state.metOn(day)).orElse(false) || plan.allDone();
            String source = "reminder:" + schedule.kind() + ":" + day;
            if (!met && schedule.kind() == ReminderKind.DAILY_REMINDER && plan.openCount() > 0) {
                fired += notifier.notify(
                                        source,
                                        schedule.kind().type(),
                                        schedule.userId(),
                                        NotificationPayload.of(
                                                Map.of(
                                                        "taskCount",
                                                        Integer.toString(plan.openCount()),
                                                        "tasks",
                                                        EventNotificationService.tasks(plan.openCount()),
                                                        "minutes",
                                                        Integer.toString(plan.openMinutes()),
                                                        "day",
                                                        day.toString()),
                                                "/today",
                                                Map.of()),
                                        now)
                                > 0
                        ? 1
                        : 0;
            }
            int streak = goal.map(state -> state.on(day).streak()).orElse(0);
            if (!met && schedule.kind() == ReminderKind.STREAK_SAVER && streak >= 1) {
                String link = plan.shortestOpen()
                        .map(task -> "/tasks/" + task.weekTaskId())
                        .orElse("/today");
                fired += notifier.notify(
                                        source,
                                        schedule.kind().type(),
                                        schedule.userId(),
                                        NotificationPayload.of(
                                                Map.of("streak", Integer.toString(streak), "day", day.toString()),
                                                link,
                                                Map.of()),
                                        now)
                                > 0
                        ? 1
                        : 0;
            }
            reminders.save(schedule.fired(now));
        }
        return fired;
    }
}
