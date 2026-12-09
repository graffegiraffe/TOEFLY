package com.toefly.planning.application.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.planning.application.port.in.OnboardingGoal;
import com.toefly.planning.application.port.in.PlanQueryUseCase.WeekSlot;
import com.toefly.planning.application.port.in.TutorWeekUseCase.NewTask;
import com.toefly.planning.application.port.in.VersionMismatchException;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.TutorLinkPort.TutorLink;
import com.toefly.planning.domain.plan.LearnerCalendar;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekRuleException;
import com.toefly.planning.domain.week.WeekSection;
import com.toefly.planning.domain.week.WeekStatus;
import com.toefly.planning.domain.week.WeekTask;
import com.toefly.planning.domain.week.WeekTaskKind;
import com.toefly.planning.domain.week.WeekTaskSkipReason;
import com.toefly.planning.domain.week.WeekTaskStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The next week of a learner with a tutor (docs/03 §10.7): drafted at the local midnight after day 5, it waits 48
 * hours for the tutor, who edits and approves it; otherwise it goes out by itself. A clock moved by hand.
 */
class TutorApprovalScenarioTest {

    static final Instant START = Instant.parse("2026-11-10T09:00:00Z");
    static final ZoneId MINSK = ZoneId.of("Europe/Minsk");
    static final LocalDate DAY1 = LocalDate.of(2026, 11, 10);

    private final Fakes fakes = new Fakes(START);
    private final UUID tutor = UUID.randomUUID();
    private UUID student;

    @BeforeEach
    void setUp() {
        student = UUID.randomUUID();
        fakes.planService.onboardingCompleted(
                new OnboardingGoal(student, 1, LocalDate.of(2027, 1, 5), MINSK, 60, Map.of("OVERALL", 4.5)),
                Cause.none());
        fakes.tutorLinks.studentEnrolled(
                new TutorLink(tutor, student, UUID.randomUUID(), List.of("WEEKS", "SUBMISSIONS"), START));
    }

    private StudyPlan plan() {
        return fakes.plans.findByUser(student).orElseThrow();
    }

    private Week week(int weekNo) {
        return fakes.weeks.findByPlan(plan().id()).stream()
                .filter(week -> week.weekNo() == weekNo)
                .findFirst()
                .orElseThrow();
    }

    private void moveTo(LocalDate date) {
        fakes.clock.set(date.atStartOfDay(MINSK).toInstant().plus(Duration.ofHours(10)));
        fakes.rollover.rolloverAll();
    }

    /** The midnight of day 6, when the draft of week 2 is built. */
    private Instant draftMidnight() {
        return LearnerCalendar.midnight(DAY1.plusDays(5), MINSK);
    }

    private Week draft() {
        moveTo(DAY1.plusDays(5));
        return week(2);
    }

    @Test
    @DisplayName("AC-04.08.1: after day 5 the next week is drafted for the tutor with 48 hours to approve")
    void draftAfterDayFive() {
        moveTo(DAY1.plusDays(4));
        assertThat(fakes.weeks.findByPlan(plan().id())).hasSize(1);

        Week draft = draft();

        assertThat(draft.status()).isEqualTo(WeekStatus.AWAITING_TUTOR_APPROVAL);
        assertThat(draft.approval().deadline()).isEqualTo(draftMidnight().plus(Duration.ofHours(48)));
        assertThat(draft.day1()).isEqualTo(DAY1.plusDays(7));
        assertThat(draft.publishedAt()).isNull();
        assertThat(fakes.events.of("week-draft-generated")).hasSize(1);
        assertThat(fakes.queries.weeks(student).get(1).week())
                .as("the learner does not see the draft")
                .isNull();
        List<WeekSlot> tutorView = fakes.tutorWeeks.weeks(tutor, student);
        assertThat(tutorView.get(1).week()).isNotNull();
        assertThat(fakes.tutorWeeks.pendingApprovals(tutor))
                .extracting(Week::id)
                .containsExactly(draft.id());

        moveTo(DAY1.plusDays(6));
        assertThat(fakes.events.of("week-draft-generated")).as("drafted once").hasSize(1);
    }

    @Test
    @DisplayName("AC-04.08.2: 48 hours without the tutor publish the draft as it is")
    void autoPublishAfterFortyEightHours() {
        Week draft = draft();
        Instant deadline = draft.approval().deadline();

        fakes.clock.set(deadline.minusSeconds(60));
        assertThat(fakes.tutorLinks.autoPublishDue()).isZero();
        assertThat(week(2).status()).isEqualTo(WeekStatus.AWAITING_TUTOR_APPROVAL);

        fakes.clock.set(deadline);
        assertThat(fakes.tutorLinks.autoPublishDue()).isEqualTo(1);

        Week published = week(2);
        assertThat(published.status()).isEqualTo(WeekStatus.PUBLISHED);
        assertThat(published.approval().autoPublished()).isTrue();
        assertThat(published.day1()).as("week 1 is still open").isEqualTo(DAY1.plusDays(7));
        assertThat(fakes.events.of("week-approved"))
                .extracting(event -> event.detail())
                .containsExactly(true);
        assertThat(fakes.tutorLinks.autoPublishDue()).isZero();
    }

    @Test
    @DisplayName("AC-23.02.2, AC-04.08.1: the tutor approves; the week starts the day after week 1 closes")
    void tutorApproves() {
        Week draft = draft();

        Week approved = fakes.tutorWeeks.approve(tutor, draft.id(), " More speaking this week ");

        assertThat(approved.status()).isEqualTo(WeekStatus.PUBLISHED);
        assertThat(approved.approval().autoPublished()).isFalse();
        assertThat(approved.approval().note()).isEqualTo("More speaking this week");
        assertThat(fakes.events.of("week-approved"))
                .extracting(event -> event.detail())
                .containsExactly(false);
        assertThatThrownBy(() -> fakes.tutorWeeks.approve(tutor, draft.id(), null))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("week-not-editable");

        moveTo(DAY1.plusDays(10)); // week 1 closes after its 10 days
        assertThat(week(1).status()).isEqualTo(WeekStatus.COMPLETED);
        assertThat(week(2).day1()).isEqualTo(week(1).closedOn().plusDays(1));
    }

    @Test
    @DisplayName(
            "AC-23.01.1–23.01.3: the tutor adds, moves, notes and removes tasks of the draft; versions are checked")
    void tutorEditsTheDraft() {
        Week draft = draft();
        int tasksBefore = draft.tasks().size();
        WeekTask first = draft.tasks().getFirst();

        WeekTask link = fakes.tutorWeeks.addTask(
                tutor,
                draft.id(),
                draft.version(),
                new NewTask(
                        WeekTaskKind.EXTERNAL_RESOURCE,
                        WeekSection.SPEAKING,
                        null,
                        "https://www.toeflresources.com/speaking-section/",
                        "Speaking tips",
                        20,
                        3,
                        "Watch before Thursday"));
        assertThat(link.dayNo()).isEqualTo(3);
        assertThat(link.note()).isEqualTo("Watch before Thursday");
        assertThatThrownBy(() -> fakes.tutorWeeks.deleteTask(tutor, draft.id(), link.id(), draft.version() - 1))
                .isInstanceOf(VersionMismatchException.class);

        fakes.tutorWeeks.patchTask(tutor, draft.id(), first.id(), week(2).version(), 6, "Do it slowly", null);
        assertThat(week(2).task(first.id()).dayNo()).isEqualTo(6);
        assertThat(week(2).task(first.id()).note()).isEqualTo("Do it slowly");

        fakes.tutorWeeks.deleteTask(tutor, draft.id(), first.id(), week(2).version());
        assertThat(week(2).hasTask(first.id()))
                .as("a draft drops a removed task")
                .isFalse();
        assertThat(week(2).tasks()).hasSize(tasksBefore);
        assertThat(week(2).approval().tutorEdited()).isTrue();
        assertThat(week(2).redraftable())
                .as("a review no longer redrafts an edited draft")
                .isFalse();
    }

    @Test
    @DisplayName("AC-23.01.2, AC-23.01.3: in an open week a removed task is skipped by the tutor; a started one stays")
    void tutorEditsTheOpenWeek() {
        Week current = week(1);
        WeekTask started = current.tasks().stream()
                .filter(task -> task.kind() == WeekTaskKind.ITEM_SET)
                .findFirst()
                .orElseThrow();
        fakes.attempts.attemptStarted(student, started.id(), UUID.randomUUID(), false, Instant.now());
        WeekTask untouched = week(1).tasks().stream()
                .filter(task -> !task.id().equals(started.id()))
                .findFirst()
                .orElseThrow();

        fakes.tutorWeeks.deleteTask(tutor, current.id(), untouched.id(), week(1).version());

        WeekTask skipped = week(1).task(untouched.id());
        assertThat(skipped.status()).isEqualTo(WeekTaskStatus.SKIPPED);
        assertThat(skipped.skippedReason()).isEqualTo(WeekTaskSkipReason.TUTOR);
        assertThat(skipped.countsInProgress()).isFalse();
        assertThatThrownBy(() -> fakes.tutorWeeks.deleteTask(tutor, current.id(), started.id(), week(1).version()))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("week-task-started");
    }

    @Test
    @DisplayName("AC-22.07.2, AC-26.02.4: when the learner leaves, the draft goes out at once and the tutor gets 403")
    void leavingPublishesTheDraft() {
        Week draft = draft();

        fakes.tutorLinks.studentUnenrolled(tutor, student, Cause.none());

        assertThat(week(2).status()).isEqualTo(WeekStatus.PUBLISHED);
        assertThat(week(2).approval().autoPublished()).isTrue();
        assertThatThrownBy(() -> fakes.tutorWeeks.week(tutor, draft.id()))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("not-your-student");
        assertThat(fakes.tutorWeeks.pendingApprovals(tutor)).isEmpty();
    }

    @Test
    @DisplayName("INV-CLS-05: another tutor reaches neither the plan, the weeks, the drafts nor the edits")
    void anotherTutorSeesNothing() {
        Week draft = draft();
        UUID other = UUID.randomUUID();

        assertThat(fakes.tutorWeeks.pendingApprovals(other)).isEmpty();
        List<Runnable> calls = List.of(
                () -> fakes.tutorWeeks.plan(other, student),
                () -> fakes.tutorWeeks.weeks(other, student),
                () -> fakes.tutorWeeks.week(other, draft.id()),
                () -> fakes.tutorWeeks.approve(other, draft.id(), null),
                () -> fakes.tutorWeeks.deleteTask(
                        other, draft.id(), draft.tasks().getFirst().id(), draft.version()),
                () -> fakes.tutorWeeks.patchTask(
                        other, draft.id(), draft.tasks().getFirst().id(), draft.version(), 2, null, null));
        for (Runnable call : calls) {
            assertThatThrownBy(call::run)
                    .isInstanceOf(WeekRuleException.class)
                    .extracting("code")
                    .isEqualTo("not-your-student");
        }
        assertThat(week(2).status()).isEqualTo(WeekStatus.AWAITING_TUTOR_APPROVAL);
    }

    @Test
    @DisplayName("AC-26.02.5: without a tutor the next week is published at once")
    void withoutTutorPublishedAtOnce() {
        fakes.tutorLinks.studentUnenrolled(tutor, student, Cause.none());

        moveTo(DAY1.plusDays(5));
        assertThat(fakes.weeks.findByPlan(plan().id())).hasSize(1);
        moveTo(DAY1.plusDays(10));

        assertThat(week(2).status()).isIn(WeekStatus.PUBLISHED, WeekStatus.IN_PROGRESS);
        assertThat(fakes.events.of("week-draft-generated")).isEmpty();
    }
}
