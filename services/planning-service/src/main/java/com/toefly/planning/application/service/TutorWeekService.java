package com.toefly.planning.application.service;

import com.toefly.planning.application.port.in.PlanQueryUseCase.WeekSlot;
import com.toefly.planning.application.port.in.PlanQueryUseCase.WeekView;
import com.toefly.planning.application.port.in.TutorWeekUseCase;
import com.toefly.planning.application.port.in.VersionMismatchException;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.ItemSetCatalogPort;
import com.toefly.planning.application.port.out.ItemSetCatalogPort.CatalogEntry;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.TutorLinkPort;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.composition.UnitRef;
import com.toefly.planning.domain.plan.LearnerCalendar;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.TaskOrigin;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekRuleException;
import com.toefly.planning.domain.week.WeekSection;
import com.toefly.planning.domain.week.WeekTask;
import com.toefly.planning.domain.week.WeekTaskKind;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The tutor on the weeks of the learners linked to them (AC-04.08.2, AC-22.03.2): reads, the approval of a draft and
 * the edits of a draft or an open week. Without an active link every call is 403, also right after the learner left.
 */
@Service
@Transactional
public class TutorWeekService implements TutorWeekUseCase {

    private static final Logger security = LoggerFactory.getLogger("SECURITY");

    private final TutorLinkPort links;
    private final StudyPlanRepository plans;
    private final WeekRepository weeks;
    private final ItemSetCatalogPort catalog;
    private final WeekPlanner planner;
    private final WeekLifecycle lifecycle;
    private final Clock clock;

    public TutorWeekService(
            TutorLinkPort links,
            StudyPlanRepository plans,
            WeekRepository weeks,
            ItemSetCatalogPort catalog,
            WeekPlanner planner,
            WeekLifecycle lifecycle,
            Clock clock) {
        this.links = links;
        this.plans = plans;
        this.weeks = weeks;
        this.catalog = catalog;
        this.planner = planner;
        this.lifecycle = lifecycle;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public StudyPlan plan(UUID tutorId, UUID studentId) {
        requireLinked(tutorId, studentId);
        return plans.findByUser(studentId)
                .orElseThrow(() -> new WeekRuleException("not-found", "The student has no study plan"));
    }

    @Override
    @Transactional(readOnly = true)
    public List<WeekSlot> weeks(UUID tutorId, UUID studentId) {
        StudyPlan plan = plan(tutorId, studentId);
        return PlanQueryService.slots(plan, weeks.findByPlan(plan.id()), true);
    }

    @Override
    @Transactional(readOnly = true)
    public WeekView week(UUID tutorId, UUID weekId) {
        Week week = linkedWeek(tutorId, weekId);
        StudyPlan plan = plans.findById(week.planId()).orElseThrow();
        return new WeekView(week, plan, today(plan));
    }

    @Override
    @Transactional(readOnly = true)
    public List<Week> pendingApprovals(UUID tutorId) {
        return weeks.awaitingOf(links.studentsOf(tutorId));
    }

    @Override
    public Week approve(UUID tutorId, UUID weekId, @Nullable String note) {
        Week week = linkedWeek(tutorId, weekId);
        if (!week.awaitingTutor()) {
            throw new WeekRuleException("week-not-editable", "Week " + week.weekNo() + " is " + week.status());
        }
        return lifecycle.publishDraft(week, false, blankToNull(note), clock.instant(), Cause.none());
    }

    @Override
    public WeekTask addTask(UUID tutorId, UUID weekId, int ifMatch, NewTask request) {
        Week week = editable(tutorId, weekId, ifMatch);
        WeekTask task =
                switch (request.kind()) {
                    case ITEM_SET -> itemSet(week, request);
                    case GRAMMAR_UNIT, VOCABULARY_UNIT -> unit(request);
                    case EXTERNAL_RESOURCE -> resource(request);
                    default ->
                        throw new WeekRuleException(
                                "validation-failed", "A tutor cannot add a task of kind " + request.kind());
                };
        week.addTutorTask(task, request.dayIndex());
        if (request.note() != null && !request.note().isBlank()) {
            week.tutorPatch(task.id(), null, request.note(), null);
        }
        weeks.update(week);
        return week.task(task.id());
    }

    @Override
    public void deleteTask(UUID tutorId, UUID weekId, UUID taskId, int ifMatch) {
        Week week = editable(tutorId, weekId, ifMatch);
        week.removeByTutor(taskId);
        weeks.update(week);
    }

    @Override
    public WeekTask patchTask(
            UUID tutorId,
            UUID weekId,
            UUID taskId,
            int ifMatch,
            @Nullable Integer dayIndex,
            @Nullable String note,
            @Nullable String resourceUrl) {
        Week week = editable(tutorId, weekId, ifMatch);
        WeekTask task = week.tutorPatch(taskId, dayIndex, note, resourceUrl);
        weeks.update(week);
        return task;
    }

    @Override
    public LocalDate today(StudyPlan plan) {
        return LearnerCalendar.today(clock.instant(), plan.timezone());
    }

    // ---- tasks of the tutor ----

    private WeekTask itemSet(Week week, NewTask request) {
        UUID setId = required(request.refId(), "itemSetId");
        CatalogEntry set = catalog.find(setId)
                .orElseThrow(() -> new WeekRuleException("not-found", "No approved item set " + setId));
        boolean repeat = weeks.doneItemSets(week.userId())
                .getOrDefault(set.taskType(), List.of())
                .contains(setId);
        return WeekTask.pending(
                WeekTaskKind.ITEM_SET,
                set.taskType().section(),
                set.taskType(),
                setId.toString(),
                CatalogSetSupply.title(set),
                set.estimatedMinutes(),
                TaskOrigin.TUTOR,
                null,
                repeat);
    }

    private WeekTask unit(NewTask request) {
        UUID unitId = required(request.refId(), "unitId");
        UnitRef unit = planner.unit(request.kind(), unitId)
                .orElseThrow(() -> new WeekRuleException("not-found", "No approved unit " + unitId));
        WeekSection section =
                request.kind() == WeekTaskKind.VOCABULARY_UNIT ? WeekSection.VOCABULARY : WeekSection.GRAMMAR;
        return WeekTask.pending(
                request.kind(),
                section,
                null,
                unitId.toString(),
                unit.title(),
                planner.unitMinutes(),
                TaskOrigin.TUTOR,
                null,
                false);
    }

    private static WeekTask resource(NewTask request) {
        String url = required(request.resourceUrl(), "resourceUrl");
        String title = required(request.title(), "title");
        int minutes = Objects.requireNonNullElse(request.estimatedMinutes(), 15);
        return WeekTask.pending(
                WeekTaskKind.EXTERNAL_RESOURCE,
                request.section(),
                null,
                url,
                title,
                minutes,
                TaskOrigin.TUTOR,
                null,
                false);
    }

    // ---- access ----

    private Week editable(UUID tutorId, UUID weekId, int ifMatch) {
        Week week = linkedWeek(tutorId, weekId);
        if (week.version() != ifMatch) {
            throw new VersionMismatchException(week.version());
        }
        return week;
    }

    private Week linkedWeek(UUID tutorId, UUID weekId) {
        Week week = weeks.findById(weekId).orElseThrow(() -> new WeekRuleException("not-found", "No week " + weekId));
        requireLinked(tutorId, week.userId());
        return week;
    }

    private void requireLinked(UUID tutorId, UUID studentId) {
        if (!links.linked(tutorId, studentId)) {
            security.warn("Tutor {} denied: no active link to student {}", tutorId, studentId);
            throw new WeekRuleException("forbidden", "Not your student");
        }
    }

    private static <T> T required(@Nullable T value, String field) {
        if (value == null) {
            throw new WeekRuleException("validation-failed", field + " is required");
        }
        return value;
    }

    private static @Nullable String blankToNull(@Nullable String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
