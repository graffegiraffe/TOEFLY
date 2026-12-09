package com.toefly.planning.application.port.in;

import com.toefly.planning.application.port.in.PlanQueryUseCase.WeekSlot;
import com.toefly.planning.application.port.in.PlanQueryUseCase.WeekView;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekSection;
import com.toefly.planning.domain.week.WeekTask;
import com.toefly.planning.domain.week.WeekTaskKind;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * The tutor reads and edits the weeks of the learners linked to them (AC-04.08.2, AC-22.03.2). Every call checks the
 * active link and fails with {@code forbidden} without it; {@code ifMatch} is the version of the week.
 */
public interface TutorWeekUseCase {

    StudyPlan plan(UUID tutorId, UUID studentId);

    /** The gallery of the learner, drafts for approval included. */
    List<WeekSlot> weeks(UUID tutorId, UUID studentId);

    /** A week of a linked learner, a draft included. */
    WeekView week(UUID tutorId, UUID weekId);

    /** Drafts of all learners of the tutor that wait for approval, the nearest deadline first. */
    List<Week> pendingApprovals(UUID tutorId);

    Week approve(UUID tutorId, UUID weekId, @Nullable String note);

    WeekTask addTask(UUID tutorId, UUID weekId, int ifMatch, NewTask task);

    void deleteTask(UUID tutorId, UUID weekId, UUID taskId, int ifMatch);

    WeekTask patchTask(
            UUID tutorId,
            UUID weekId,
            UUID taskId,
            int ifMatch,
            @Nullable Integer dayIndex,
            @Nullable String note,
            @Nullable String resourceUrl);

    /** The learner's local date, for the views. */
    LocalDate today(StudyPlan plan);

    /**
     * A task the tutor adds.
     *
     * @param refId the item set or the unit; null for an external resource
     */
    record NewTask(
            WeekTaskKind kind,
            WeekSection section,
            @Nullable UUID refId,
            @Nullable String resourceUrl,
            @Nullable String title,
            @Nullable Integer estimatedMinutes,
            int dayIndex,
            @Nullable String note) {}
}
