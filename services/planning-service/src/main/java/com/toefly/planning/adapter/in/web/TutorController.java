package com.toefly.planning.adapter.in.web;

import com.toefly.planning.adapter.in.web.api.TutorApi;
import com.toefly.planning.adapter.in.web.dto.PendingApprovalPage;
import com.toefly.planning.adapter.in.web.dto.StudyPlan;
import com.toefly.planning.adapter.in.web.dto.WeekSummaryList;
import com.toefly.planning.application.port.in.TutorWeekUseCase;
import com.toefly.planning.domain.week.Week;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/**
 * The plan and the weeks of a learner of the tutor and the drafts waiting for the tutor (AC-22.06.1, AC-23.02.1); a
 * learner who is not the tutor's is {@code 403 not-your-student}.
 */
@RestController
@PreAuthorize("hasRole('TUTOR')")
public class TutorController implements TutorApi {

    private final TutorWeekUseCase tutorWeeks;
    private final CurrentCaller caller;

    public TutorController(TutorWeekUseCase tutorWeeks, CurrentCaller caller) {
        this.tutorWeeks = tutorWeeks;
        this.caller = caller;
    }

    @Override
    public ResponseEntity<StudyPlan> getStudentStudyPlan(UUID studentId) {
        var plan = tutorWeeks.plan(caller.userId(), studentId);
        return ResponseEntity.ok(WeekDtoMapper.plan(plan, tutorWeeks.today(plan)));
    }

    @Override
    public ResponseEntity<WeekSummaryList> listStudentWeeks(UUID studentId) {
        UUID tutor = caller.userId();
        var plan = tutorWeeks.plan(tutor, studentId);
        var today = tutorWeeks.today(plan);
        return ResponseEntity.ok(new WeekSummaryList()
                .items(tutorWeeks.weeks(tutor, studentId).stream()
                        .map(slot -> WeekDtoMapper.summary(slot, today))
                        .toList()));
    }

    /** At most 30 learners, so one page holds every draft (docs/05 §6.7). */
    @Override
    public ResponseEntity<PendingApprovalPage> listPendingApprovals(
            String sort, Integer limit, @Nullable String cursor) {
        Comparator<Week> byDeadline =
                Comparator.comparing(week -> week.approval().deadline());
        List<Week> drafts = tutorWeeks.pendingApprovals(caller.userId()).stream()
                .sorted(sort.startsWith("-") ? byDeadline.reversed() : byDeadline)
                .limit(limit)
                .toList();
        return ResponseEntity.ok(new PendingApprovalPage()
                .items(drafts.stream().map(WeekDtoMapper::pendingApproval).toList())
                .page(new com.toefly.planning.adapter.in.web.dto.PageInfo()
                        .limit(limit)
                        .hasMore(false)
                        .nextCursor(null)));
    }
}
