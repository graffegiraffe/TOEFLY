package com.toefly.notification.application.port.out;

import com.toefly.notification.domain.goal.DailyGoal;
import com.toefly.notification.domain.goal.PlannedTask;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Local projections of planning and practice events: the goal of the day and the planned tasks. */
public interface LearningRepository {

    Optional<DailyGoal> goal(UUID userId);

    void saveGoal(DailyGoal goal);

    /** Inserts or replaces the tasks of a published week. */
    void saveTasks(Collection<PlannedTask> tasks);

    Optional<PlannedTask> task(UUID weekTaskId);

    void markDone(UUID weekTaskId);

    void markSkipped(Collection<UUID> weekTaskIds);

    void move(UUID weekTaskId, LocalDate day);

    List<PlannedTask> tasksOn(UUID userId, LocalDate day);

    void deleteByUser(UUID userId);
}
