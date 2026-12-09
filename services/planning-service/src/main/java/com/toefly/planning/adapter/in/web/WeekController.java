package com.toefly.planning.adapter.in.web;

import com.toefly.planning.adapter.in.web.api.WeeksApi;
import com.toefly.planning.adapter.in.web.dto.AddExternalResourceTask;
import com.toefly.planning.adapter.in.web.dto.AddGrammarUnitTask;
import com.toefly.planning.adapter.in.web.dto.AddItemSetTask;
import com.toefly.planning.adapter.in.web.dto.AddVocabularyUnitTask;
import com.toefly.planning.adapter.in.web.dto.AddWeekTaskRequest;
import com.toefly.planning.adapter.in.web.dto.ApproveWeekRequest;
import com.toefly.planning.adapter.in.web.dto.RebalanceWeekRequest;
import com.toefly.planning.adapter.in.web.dto.ReorderWeekTasksRequest;
import com.toefly.planning.adapter.in.web.dto.Week;
import com.toefly.planning.adapter.in.web.dto.WeekTask;
import com.toefly.planning.adapter.in.web.dto.WeekTaskPatch;
import com.toefly.planning.application.port.in.Caller;
import com.toefly.planning.application.port.in.PlanQueryUseCase;
import com.toefly.planning.application.port.in.TutorWeekUseCase;
import com.toefly.planning.application.port.in.TutorWeekUseCase.NewTask;
import com.toefly.planning.application.port.in.WeekTaskUseCase;
import com.toefly.planning.domain.week.WeekRuleException;
import com.toefly.planning.domain.week.WeekSection;
import com.toefly.planning.domain.week.WeekTaskKind;
import java.net.URI;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/**
 * A week of the learner, and of a learner of the tutor: the tutor reads a draft, edits a draft or an open week and
 * approves a draft (AC-04.08.1, AC-23.01.1, AC-23.02.2). Materials and the order of tasks come after the show.
 */
@RestController
public class WeekController implements WeeksApi {

    private final PlanQueryUseCase queries;
    private final WeekTaskUseCase tasks;
    private final TutorWeekUseCase tutorWeeks;
    private final CurrentCaller caller;
    private final IdempotentExecution idempotent;

    public WeekController(
            PlanQueryUseCase queries,
            WeekTaskUseCase tasks,
            TutorWeekUseCase tutorWeeks,
            CurrentCaller caller,
            IdempotentExecution idempotent) {
        this.queries = queries;
        this.tasks = tasks;
        this.tutorWeeks = tutorWeeks;
        this.caller = caller;
        this.idempotent = idempotent;
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Week> getWeek(UUID weekId, @Nullable String ifNoneMatch) {
        // Every account has STUDENT (realm default role): a tutor reads their own weeks as a learner.
        Caller current = caller.get();
        var own = queries.week(current.userId(), weekId);
        var view = own.isEmpty() && current.is(Caller.Role.TUTOR)
                ? tutorWeeks.week(current.userId(), weekId)
                : own.orElseThrow(() -> new WeekRuleException("not-found", "No week " + weekId));
        int version = view.week().version();
        if (ETags.matches(ifNoneMatch, version)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(ETags.of(version))
                    .build();
        }
        return ResponseEntity.ok().eTag(ETags.of(version)).body(WeekDtoMapper.week(view));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<WeekTask> patchWeekTask(String ifMatch, UUID weekId, UUID taskId, WeekTaskPatch patch) {
        Caller current = caller.get();
        Integer version = ETags.version(ifMatch);
        if (current.is(Caller.Role.TUTOR)
                && queries.week(current.userId(), weekId).isEmpty()) {
            tutorWeeks.patchTask(
                    current.userId(),
                    weekId,
                    taskId,
                    version == null ? -1 : version,
                    patch.getDayIndex(),
                    patch.getNote(),
                    patch.getResourceUrl() == null
                            ? null
                            : patch.getResourceUrl().toString());
            return tutorTaskResponse(current.userId(), weekId, taskId);
        }
        if (patch.getDayIndex() == null || patch.getNote() != null || patch.getResourceUrl() != null) {
            throw new WeekRuleException("validation-failed", "A learner changes only dayIndex");
        }
        UUID user = current.userId();
        tasks.move(user, weekId, taskId, version == null ? -1 : version, patch.getDayIndex());
        return taskResponse(user, weekId, taskId);
    }

    @Override
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<Week> rebalanceWeek(
            UUID idempotencyKey, UUID weekId, @Nullable RebalanceWeekRequest request) {
        UUID user = caller.userId();
        return idempotent.run(user, idempotencyKey, "rebalanceWeek:" + weekId, request, Week.class, () -> {
            tasks.rebalance(user, weekId);
            return weekOutcome(user, weekId);
        });
    }

    @Override
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<Week> finishWeekEarly(UUID idempotencyKey, UUID weekId) {
        UUID user = caller.userId();
        return idempotent.run(user, idempotencyKey, "finishWeekEarly:" + weekId, null, Week.class, () -> {
            tasks.finishEarly(user, weekId);
            return weekOutcome(user, weekId);
        });
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<WeekTask> addWeekTask(
            UUID idempotencyKey, String ifMatch, UUID weekId, AddWeekTaskRequest request) {
        UUID tutor = caller.userId();
        Integer version = ETags.version(ifMatch);
        NewTask task = newTask(request);
        return idempotent.run(tutor, idempotencyKey, "addWeekTask:" + weekId, request, WeekTask.class, () -> {
            var added = tutorWeeks.addTask(tutor, weekId, version == null ? -1 : version, task);
            var view = tutorWeeks.week(tutor, weekId);
            return new IdempotentExecution.Outcome<>(
                    HttpStatus.CREATED,
                    WeekDtoMapper.task(view.week(), added),
                    URI.create("/api/v1/weeks/" + weekId + "/tasks/" + added.id())
                            .toString(),
                    ETags.of(view.week().version()));
        });
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<Void> deleteWeekTask(String ifMatch, UUID weekId, UUID taskId) {
        UUID tutor = caller.userId();
        Integer version = ETags.version(ifMatch);
        tutorWeeks.deleteTask(tutor, weekId, taskId, version == null ? -1 : version);
        return ResponseEntity.noContent()
                .eTag(ETags.of(tutorWeeks.week(tutor, weekId).week().version()))
                .build();
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<Week> approveWeek(UUID idempotencyKey, UUID weekId, @Nullable ApproveWeekRequest request) {
        UUID tutor = caller.userId();
        String note = request == null ? null : request.getNote();
        return idempotent.run(tutor, idempotencyKey, "approveWeek:" + weekId, request, Week.class, () -> {
            tutorWeeks.approve(tutor, weekId, note);
            var view = tutorWeeks.week(tutor, weekId);
            return IdempotentExecution.Outcome.ok(
                    WeekDtoMapper.week(view), ETags.of(view.week().version()));
        });
    }

    @Override
    public ResponseEntity<Week> reorderWeekTasks(String ifMatch, UUID weekId, ReorderWeekTasksRequest request) {
        throw new NotImplementedException("reorderWeekTasks");
    }

    @Override
    public ResponseEntity<String> streamWeekEvents(UUID weekId, @Nullable String lastEventID) {
        throw new NotImplementedException("streamWeekEvents");
    }

    private static NewTask newTask(AddWeekTaskRequest request) {
        return switch (request) {
            case AddItemSetTask set ->
                new NewTask(
                        WeekTaskKind.ITEM_SET,
                        section(set.getWeekSection()),
                        set.getItemSetId(),
                        null,
                        null,
                        null,
                        set.getDayIndex(),
                        set.getNote());
            case AddGrammarUnitTask unit ->
                new NewTask(
                        WeekTaskKind.GRAMMAR_UNIT,
                        section(unit.getWeekSection()),
                        unit.getUnitId(),
                        null,
                        null,
                        null,
                        unit.getDayIndex(),
                        unit.getNote());
            case AddVocabularyUnitTask unit ->
                new NewTask(
                        WeekTaskKind.VOCABULARY_UNIT,
                        section(unit.getWeekSection()),
                        unit.getUnitId(),
                        null,
                        null,
                        null,
                        unit.getDayIndex(),
                        unit.getNote());
            case AddExternalResourceTask resource ->
                new NewTask(
                        WeekTaskKind.EXTERNAL_RESOURCE,
                        section(resource.getWeekSection()),
                        null,
                        resource.getResourceUrl().toString(),
                        resource.getTitle(),
                        resource.getEstimatedMinutes(),
                        resource.getDayIndex(),
                        resource.getNote());
            // Materials of the tutor come with TutorMaterial after the show (docs/12 §3.1).
            default -> throw new NotImplementedException("addWeekTask " + request.getKind());
        };
    }

    private static WeekSection section(com.toefly.planning.adapter.in.web.dto.WeekSection section) {
        return WeekSection.valueOf(section.name());
    }

    private IdempotentExecution.Outcome<Week> weekOutcome(UUID user, UUID weekId) {
        var view = queries.week(user, weekId).orElseThrow();
        return IdempotentExecution.Outcome.ok(
                WeekDtoMapper.week(view), ETags.of(view.week().version()));
    }

    private ResponseEntity<WeekTask> taskResponse(UUID user, UUID weekId, UUID taskId) {
        var view = queries.week(user, weekId).orElseThrow();
        return ResponseEntity.ok()
                .eTag(ETags.of(view.week().version()))
                .body(WeekDtoMapper.task(view.week(), view.week().task(taskId)));
    }

    private ResponseEntity<WeekTask> tutorTaskResponse(UUID tutor, UUID weekId, UUID taskId) {
        var view = tutorWeeks.week(tutor, weekId);
        return ResponseEntity.ok()
                .eTag(ETags.of(view.week().version()))
                .body(WeekDtoMapper.task(view.week(), view.week().task(taskId)));
    }
}
