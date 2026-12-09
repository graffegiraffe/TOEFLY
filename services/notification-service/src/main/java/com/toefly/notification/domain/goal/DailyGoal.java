package com.toefly.notification.domain.goal;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Goal of the day and streak of a learner (AC-19.01.1, AC-19.02.1; the rules of INV-ANL-03 kept locally for
 * INV-NTF-04). {@code streak} counts the days in a row with the goal met before {@code localDate}.
 */
public record DailyGoal(UUID userId, LocalDate localDate, int activeSeconds, boolean goalMet, int streak) {

    public static DailyGoal start(UUID userId, LocalDate day) {
        return new DailyGoal(userId, day, 0, false, 0);
    }

    /**
     * The state on {@code day}: a later day starts empty and keeps the streak only if the previous day met the goal.
     * An earlier day leaves the state as it is (the day is already counted).
     */
    public DailyGoal on(LocalDate day) {
        if (!day.isAfter(localDate)) {
            return this;
        }
        boolean continues = goalMet && day.equals(localDate.plusDays(1));
        return new DailyGoal(userId, day, 0, false, continues ? streak + 1 : 0);
    }

    /** Active time of {@code day}; the goal is met at {@code minutesPerDay}. Time of an earlier day is ignored. */
    public DailyGoal tracked(LocalDate day, int seconds, int minutesPerDay) {
        DailyGoal current = on(day);
        if (!current.localDate.equals(day)) {
            return current;
        }
        int total = current.activeSeconds + Math.max(0, seconds);
        boolean met = current.goalMet || total >= minutesPerDay * 60;
        return new DailyGoal(userId, day, total, met, current.streak);
    }

    /** Every task of {@code day} is done (AC-19.02.1). */
    public DailyGoal allTasksDone(LocalDate day) {
        DailyGoal current = on(day);
        if (!current.localDate.equals(day)) {
            return current;
        }
        return new DailyGoal(userId, day, current.activeSeconds, true, current.streak);
    }

    /** The streak shown on {@code day}: the days before it plus today once the goal is met. */
    public int currentStreak(LocalDate day) {
        DailyGoal current = on(day);
        if (!current.localDate.equals(day)) {
            return 0;
        }
        return current.streak + (current.goalMet ? 1 : 0);
    }

    public boolean metOn(LocalDate day) {
        DailyGoal current = on(day);
        return current.localDate.equals(day) && current.goalMet;
    }
}
