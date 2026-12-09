package com.toefly.notification.domain.goal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DailyGoalTest {

    static final UUID USER = UUID.randomUUID();
    static final LocalDate MONDAY = LocalDate.of(2026, 12, 7);

    @Test
    @DisplayName("AC-19.02.1 the goal is met at minutesPerDay of active time")
    void goalByTime() {
        DailyGoal goal = DailyGoal.start(USER, MONDAY).tracked(MONDAY, 600, 20);
        assertThat(goal.metOn(MONDAY)).isFalse();
        goal = goal.tracked(MONDAY, 600, 20);
        assertThat(goal.metOn(MONDAY)).isTrue();
        assertThat(goal.activeSeconds()).isEqualTo(1200);
        assertThat(goal.currentStreak(MONDAY)).isEqualTo(1);
    }

    @Test
    @DisplayName("AC-19.01.1 a met day continues the streak; a missed day resets it at midnight")
    void streak() {
        DailyGoal goal = DailyGoal.start(USER, MONDAY).tracked(MONDAY, 1800, 30);
        goal = goal.tracked(MONDAY.plusDays(1), 1800, 30);
        assertThat(goal.streak()).isEqualTo(1);
        assertThat(goal.currentStreak(MONDAY.plusDays(1))).isEqualTo(2);
        assertThat(goal.on(MONDAY.plusDays(2)).streak()).isEqualTo(2);
        assertThat(goal.on(MONDAY.plusDays(3)).streak()).isZero();
        DailyGoal missed = goal.on(MONDAY.plusDays(2)).on(MONDAY.plusDays(3));
        assertThat(missed.streak()).isZero();
    }

    @Test
    @DisplayName("AC-19.02.1 all tasks of the day done meet the goal; an earlier day changes nothing")
    void goalByTasks() {
        DailyGoal goal = DailyGoal.start(USER, MONDAY).allTasksDone(MONDAY);
        assertThat(goal.metOn(MONDAY)).isTrue();
        DailyGoal tomorrow = goal.tracked(MONDAY.plusDays(1), 60, 30);
        assertThat(tomorrow.tracked(MONDAY, 3000, 30)).isEqualTo(tomorrow);
        assertThat(tomorrow.allTasksDone(MONDAY)).isEqualTo(tomorrow);
        assertThat(tomorrow.metOn(MONDAY)).isFalse();
        assertThat(tomorrow.currentStreak(MONDAY)).isZero();
    }

    @Test
    @DisplayName("AC-19.03.1, AC-19.04.1 the day plan counts open tasks and minutes and finds the shortest one")
    void dayPlan() {
        UUID week = UUID.randomUUID();
        PlannedTask reading = new PlannedTask(UUID.randomUUID(), USER, week, 2, MONDAY, 12.4, false, false);
        PlannedTask vocabulary = new PlannedTask(UUID.randomUUID(), USER, week, 2, MONDAY, 5, false, false);
        PlannedTask skipped = new PlannedTask(UUID.randomUUID(), USER, week, 2, MONDAY, 3, false, true);
        PlannedTask done = new PlannedTask(UUID.randomUUID(), USER, week, 2, MONDAY, 8, true, false);
        DayPlan plan = new DayPlan(List.of(reading, vocabulary, skipped, done));
        assertThat(plan.openCount()).isEqualTo(2);
        assertThat(plan.openMinutes()).isEqualTo(17);
        assertThat(plan.shortestOpen()).contains(vocabulary);
        assertThat(plan.allDone()).isFalse();
        assertThat(new DayPlan(List.of(done, skipped)).allDone()).isTrue();
        assertThat(new DayPlan(List.of()).allDone()).isFalse();
        assertThat(new DayPlan(List.of(skipped)).allDone()).isFalse();
    }
}
