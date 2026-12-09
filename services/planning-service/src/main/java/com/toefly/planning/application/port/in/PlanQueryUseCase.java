package com.toefly.planning.application.port.in;

import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekTask;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface PlanQueryUseCase {

    Optional<StudyPlan> plan(UUID userId);

    /** All weeks of the plan, composed or not (AC-04.01.3). */
    List<WeekSlot> weeks(UUID userId);

    /** A week the learner may see; empty for drafts and other users (AC-04.02.4). */
    Optional<WeekView> week(UUID userId, UUID weekId);

    Optional<WeekView> weekById(UUID weekId);

    /** The week of a task of the learner; 404 for another learner's task. */
    WeekView weekOfTask(UUID userId, UUID taskId);

    Optional<WeekView> currentWeek(UUID userId);

    Today today(UUID userId, @Nullable LocalDate date);

    Optional<UserData> export(UUID userId);

    /** A week with the plan it belongs to and the learner's today. */
    /**
     * A week for its page.
     *
     * @param provenance provenance of the catalog sets of the week by ref id ({@code GENERATED} for sets
     *     content-factory wrote, docs/12 stage 9, decision 13)
     */
    record WeekView(Week week, StudyPlan plan, LocalDate today, java.util.Map<String, String> provenance) {

        public WeekView {
            provenance = java.util.Map.copyOf(provenance);
        }

        public WeekView(Week week, StudyPlan plan, LocalDate today) {
            this(week, plan, today, java.util.Map.of());
        }
    }

    /** A slot of the gallery: the composed week or only its number and dates. */
    record WeekSlot(
            int weekNo,
            LocalDate startDate,
            LocalDate endDate,
            boolean mockExam,
            @Nullable Week week) {}

    /** {@code waitingForTutor}: no week is open and the next one waits for the approval of the tutor. */
    record Today(
            LocalDate date,
            @Nullable Week week,
            List<WeekTask> overdue,
            List<WeekTask> today,
            List<WeekTask> getAhead,
            int minutesPerDay,
            boolean waitingForTutor) {}

    record UserData(StudyPlan plan, List<WeekView> weeks) {}
}
