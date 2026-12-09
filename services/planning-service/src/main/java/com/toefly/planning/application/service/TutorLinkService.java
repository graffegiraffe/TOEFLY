package com.toefly.planning.application.service;

import com.toefly.planning.application.port.in.ApprovalDeadlineUseCase;
import com.toefly.planning.application.port.in.TutorLinkUseCase;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.TutorLinkPort;
import com.toefly.planning.application.port.out.TutorLinkPort.TutorLink;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.week.Week;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The learners of each tutor from classroom-service and the drafts that go out without the tutor: when the 48 hours
 * are over (AC-04.08.3) or when the learner leaves the tutor (AC-22.07.2).
 */
@Service
public class TutorLinkService implements TutorLinkUseCase, ApprovalDeadlineUseCase {

    private static final Logger log = LoggerFactory.getLogger(TutorLinkService.class);

    private final TutorLinkPort links;
    private final StudyPlanRepository plans;
    private final WeekRepository weeks;
    private final WeekLifecycle lifecycle;
    private final Transactions transactions;
    private final Clock clock;

    public TutorLinkService(
            TutorLinkPort links,
            StudyPlanRepository plans,
            WeekRepository weeks,
            WeekLifecycle lifecycle,
            Transactions transactions,
            Clock clock) {
        this.links = links;
        this.plans = plans;
        this.weeks = weeks;
        this.lifecycle = lifecycle;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void studentEnrolled(TutorLink link) {
        links.link(link);
    }

    @Override
    @Transactional
    public void studentUnenrolled(UUID tutorId, UUID studentId, Cause cause) {
        if (!links.unlink(tutorId, studentId)) {
            return;
        }
        if (links.tutorOf(studentId).isPresent()) {
            return; // another tutor still approves the drafts
        }
        Instant now = clock.instant();
        plans.findByUser(studentId)
                .ifPresent(plan -> weeks.findByPlan(plan.id()).stream()
                        .filter(Week::awaitingTutor)
                        .forEach(draft -> lifecycle.publishDraft(draft, true, null, now, cause)));
    }

    @Override
    public int autoPublishDue() {
        Instant now = clock.instant();
        List<UUID> due = weeks.awaitingDue(now);
        int published = 0;
        for (UUID weekId : due) {
            try {
                boolean done = transactions.retryOnConflict(() -> weeks.findById(weekId)
                        .filter(week -> week.approvalDue(now))
                        .map(week -> lifecycle.publishDraft(week, true, null, now, Cause.none()))
                        .isPresent());
                if (done) {
                    published++;
                }
            } catch (RuntimeException failure) {
                log.warn("Auto-publish of week {} failed; the next run repeats it", weekId, failure);
            }
        }
        return published;
    }
}
