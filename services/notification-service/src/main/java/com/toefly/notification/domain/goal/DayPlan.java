package com.toefly.notification.domain.goal;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/** The tasks of one local day of a learner. */
public record DayPlan(List<PlannedTask> tasks) {

    public DayPlan {
        tasks = List.copyOf(tasks);
    }

    public int openCount() {
        return (int) tasks.stream().filter(PlannedTask::open).count();
    }

    public int openMinutes() {
        return (int) Math.round(tasks.stream()
                .filter(PlannedTask::open)
                .mapToDouble(PlannedTask::estimatedMinutes)
                .sum());
    }

    /** All tasks of the day are done; skipped ones do not count, an empty day is never done (AC-19.02.1). */
    public boolean allDone() {
        return tasks.stream().anyMatch(PlannedTask::done) && tasks.stream().noneMatch(PlannedTask::open);
    }

    /** The shortest open task, for the link of the streak saver (AC-19.04.1). */
    public Optional<PlannedTask> shortestOpen() {
        return tasks.stream().filter(PlannedTask::open).min(Comparator.comparingDouble(PlannedTask::estimatedMinutes));
    }
}
