package com.toefly.notification.adapter.out.persistence;

import com.toefly.notification.application.port.out.LearningRepository;
import com.toefly.notification.domain.goal.DailyGoal;
import com.toefly.notification.domain.goal.PlannedTask;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcLearningAdapter implements LearningRepository {

    private final JdbcClient jdbc;

    public JdbcLearningAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DailyGoal> goal(UUID userId) {
        return jdbc.sql("SELECT * FROM daily_goal_state WHERE user_id = :user")
                .param("user", userId)
                .query((rs, row) -> new DailyGoal(
                        rs.getObject("user_id", UUID.class),
                        rs.getObject("local_date", LocalDate.class),
                        rs.getInt("active_seconds"),
                        rs.getBoolean("goal_met"),
                        rs.getInt("streak")))
                .optional();
    }

    @Override
    public void saveGoal(DailyGoal goal) {
        jdbc.sql("""
                        INSERT INTO daily_goal_state (user_id, local_date, active_seconds, goal_met, streak)
                        VALUES (:user, :day, :seconds, :met, :streak)
                        ON CONFLICT (user_id) DO UPDATE SET local_date = EXCLUDED.local_date,
                            active_seconds = EXCLUDED.active_seconds, goal_met = EXCLUDED.goal_met,
                            streak = EXCLUDED.streak
                        """)
                .param("user", goal.userId())
                .param("day", goal.localDate())
                .param("seconds", goal.activeSeconds())
                .param("met", goal.goalMet())
                .param("streak", goal.streak())
                .update();
    }

    @Override
    public void saveTasks(Collection<PlannedTask> tasks) {
        for (PlannedTask task : tasks) {
            jdbc.sql("""
                            INSERT INTO planned_task (week_task_id, user_id, week_id, week_no, local_date,
                                estimated_minutes, done, skipped)
                            VALUES (:id, :user, :week, :weekNo, :day, :minutes, :done, :skipped)
                            ON CONFLICT (week_task_id) DO UPDATE SET local_date = EXCLUDED.local_date,
                                estimated_minutes = EXCLUDED.estimated_minutes
                            """)
                    .param("id", task.weekTaskId())
                    .param("user", task.userId())
                    .param("week", task.weekId())
                    .param("weekNo", task.weekNo())
                    .param("day", task.localDate())
                    .param("minutes", task.estimatedMinutes())
                    .param("done", task.done())
                    .param("skipped", task.skipped())
                    .update();
        }
    }

    @Override
    public Optional<PlannedTask> task(UUID weekTaskId) {
        return jdbc.sql("SELECT * FROM planned_task WHERE week_task_id = :id")
                .param("id", weekTaskId)
                .query(this::map)
                .optional();
    }

    @Override
    public void markDone(UUID weekTaskId) {
        jdbc.sql("UPDATE planned_task SET done = true WHERE week_task_id = :id")
                .param("id", weekTaskId)
                .update();
    }

    @Override
    public void markSkipped(Collection<UUID> weekTaskIds) {
        if (weekTaskIds.isEmpty()) {
            return;
        }
        jdbc.sql("UPDATE planned_task SET skipped = true WHERE week_task_id IN (:ids)")
                .param("ids", List.copyOf(weekTaskIds))
                .update();
    }

    @Override
    public void move(UUID weekTaskId, LocalDate day) {
        jdbc.sql("UPDATE planned_task SET local_date = :day WHERE week_task_id = :id")
                .param("id", weekTaskId)
                .param("day", day)
                .update();
    }

    @Override
    public List<PlannedTask> tasksOn(UUID userId, LocalDate day) {
        return jdbc.sql("SELECT * FROM planned_task WHERE user_id = :user AND local_date = :day")
                .param("user", userId)
                .param("day", day)
                .query(this::map)
                .list();
    }

    @Override
    public void deleteByUser(UUID userId) {
        jdbc.sql("DELETE FROM planned_task WHERE user_id = :user")
                .param("user", userId)
                .update();
        jdbc.sql("DELETE FROM daily_goal_state WHERE user_id = :user")
                .param("user", userId)
                .update();
    }

    private PlannedTask map(ResultSet rs, int row) throws SQLException {
        return new PlannedTask(
                rs.getObject("week_task_id", UUID.class),
                rs.getObject("user_id", UUID.class),
                rs.getObject("week_id", UUID.class),
                rs.getInt("week_no"),
                rs.getObject("local_date", LocalDate.class),
                rs.getDouble("estimated_minutes"),
                rs.getBoolean("done"),
                rs.getBoolean("skipped"));
    }
}
