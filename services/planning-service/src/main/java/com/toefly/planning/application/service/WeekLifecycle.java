package com.toefly.planning.application.service;

import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.PlanningEventPublisherPort;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.TutorLinkPort;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.plan.LearnerCalendar;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * What follows a week. Without a tutor the next week is composed and published when the week closes (AC-04.07.1,
 * 04.07.4). With a tutor it is drafted at the local midnight after day 5 and waits 48 hours for approval; it starts the
 * day after the close, or on the day it goes out when the week before has closed already (AC-04.08.1–04.08.3).
 */
@Component
class WeekLifecycle {

    private final StudyPlanRepository plans;
    private final WeekRepository weeks;
    private final WeekPlanner planner;
    private final PlanningEventPublisherPort events;
    private final TutorLinkPort links;

    WeekLifecycle(
            StudyPlanRepository plans,
            WeekRepository weeks,
            WeekPlanner planner,
            PlanningEventPublisherPort events,
            TutorLinkPort links) {
        this.plans = plans;
        this.weeks = weeks;
        this.planner = planner;
        this.events = events;
        this.links = links;
    }

    /**
     * Saves the closed week, publishes {@code week-completed} and starts the next week from the day after the close:
     * a draft or an approved week moves to that day, otherwise the next week is composed. Returns the next week when
     * it is open; empty when the plan is over or the next week waits for the tutor.
     */
    Optional<Week> closed(StudyPlan plan, Week week, Instant now, Cause cause) {
        if (week.status() != WeekStatus.COMPLETED) {
            throw new IllegalStateException("Week " + week.weekNo() + " is not closed");
        }
        weeks.update(week);
        events.weekCompleted(week, cause);
        LocalDate day1 = Objects.requireNonNull(week.closedOn()).plusDays(1);
        Optional<Week> drafted = next(week);
        int next = plan.advance(week.weekNo(), day1);
        plans.update(plan);
        if (drafted.isPresent()) {
            Week following = drafted.get();
            if (movable(following)) {
                following.startOn(day1);
                weeks.update(following);
            }
            return following.status().open() ? Optional.of(following) : Optional.empty();
        }
        if (next == 0) {
            return Optional.empty();
        }
        if (links.tutorOf(plan.userId()).isPresent()) {
            Week draft = planner.draftForTutor(plan, next, day1, now);
            weeks.insert(draft);
            events.weekAwaitingApproval(draft, cause);
            return Optional.empty();
        }
        Week composed = planner.compose(plan, next, day1, now);
        weeks.insert(composed);
        events.weekPublished(composed, cause);
        return Optional.of(composed);
    }

    /**
     * The nightly check of {@code date} in an open week after day 5: drafts the next week for the tutor once, and
     * keeps a waiting or approved next week after the open one while the open one is extended (AC-04.08.1).
     */
    void dayStarted(StudyPlan plan, Week week, LocalDate date, Instant midnight) {
        if (week.dayNo(date) <= Week.DRAFT_AFTER_DAY) {
            return;
        }
        Optional<Week> existing = next(week);
        if (existing.isPresent()) {
            Week following = existing.get();
            if (movable(following) && !following.day1().isAfter(date)) {
                following.startOn(date.plusDays(1));
                weeks.update(following);
            }
            return;
        }
        if (week.weekNo() >= plan.weeksTotal() || links.tutorOf(plan.userId()).isEmpty()) {
            return;
        }
        LocalDate day1 = max(week.day1().plusDays(Week.DAYS), date.plusDays(1));
        Week draft = planner.draftForTutor(plan, week.weekNo() + 1, day1, midnight);
        weeks.insert(draft);
        events.weekAwaitingApproval(draft, Cause.none());
    }

    /**
     * Publishes a draft of the tutor: it starts as planned while the week before is open, otherwise today
     * (AC-04.08.2, AC-04.08.3, AC-22.07.2).
     */
    Week publishDraft(Week draft, boolean auto, @Nullable String note, Instant now, Cause cause) {
        StudyPlan plan = plans.findById(draft.planId()).orElseThrow();
        LocalDate today = LearnerCalendar.today(now, plan.timezone());
        boolean previousOpen = weeks.findByPlan(plan.id()).stream()
                .anyMatch(other ->
                        other.weekNo() == draft.weekNo() - 1 && other.status().open());
        LocalDate start = previousOpen ? draft.day1() : max(draft.day1(), today);
        if (auto) {
            draft.autoPublish(start, now);
        } else {
            draft.approve(start, note, now);
        }
        weeks.update(draft);
        events.weekApproved(draft, cause);
        return draft;
    }

    private Optional<Week> next(Week week) {
        return weeks.findByPlan(week.planId()).stream()
                .filter(other -> other.weekNo() == week.weekNo() + 1)
                .findFirst();
    }

    private static boolean movable(Week week) {
        return week.awaitingTutor() || (week.status().open() && week.lastRolloverDate() == null);
    }

    private static LocalDate max(LocalDate a, LocalDate b) {
        return a.isAfter(b) ? a : b;
    }
}
