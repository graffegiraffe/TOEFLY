package com.toefly.planning.domain.week;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The approval of a week by the tutor (docs/03 §10.7, AC-04.08, AC-23.01). */
class WeekApprovalTest {

    static final Instant NOW = Weeks.NOW;

    static Week draft() {
        Week week = Weeks.week()
                .status(WeekStatus.PUBLISHED)
                .set(1, TaskType.READ_ACADEMIC_PASSAGE, 20)
                .set(2, TaskType.BUILD_A_SENTENCE, 10)
                .build();
        week.awaitTutor(NOW);
        return week;
    }

    static WeekTask link(String url) {
        return WeekTask.pending(
                WeekTaskKind.EXTERNAL_RESOURCE,
                WeekSection.RESOURCES,
                null,
                url,
                "Speaking tips",
                15,
                TaskOrigin.TUTOR,
                null,
                false);
    }

    @Test
    @DisplayName("AC-04.08.1: a fresh week waits 48 hours for the tutor and is hidden from the learner")
    void awaitsTheTutor() {
        Week week = draft();

        assertThat(week.status()).isEqualTo(WeekStatus.AWAITING_TUTOR_APPROVAL);
        assertThat(week.status().visibleToStudent()).isFalse();
        assertThat(week.publishedAt()).isNull();
        assertThat(week.approval().deadline()).isEqualTo(NOW.plus(Duration.ofHours(48)));
        assertThat(week.approvalDue(NOW.plus(Duration.ofHours(48)).minusMillis(1)))
                .isFalse();
        assertThat(week.approvalDue(NOW.plus(Duration.ofHours(48)))).isTrue();
    }

    @Test
    @DisplayName("Only a fresh week is held: an open week with progress stays published")
    void onlyFreshWeeks() {
        Week started = Weeks.week()
                .status(WeekStatus.IN_PROGRESS)
                .set(1, TaskType.BUILD_A_SENTENCE, 10)
                .build();

        assertThatThrownBy(() -> started.awaitTutor(NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("AC-04.08.1, AC-04.08.2: approved or auto-published, the draft becomes PUBLISHED from its day 1")
    void approveAndAutoPublish() {
        Week approved = draft();
        LocalDate start = Weeks.DAY1.plusDays(7);

        approved.approve(start, "Focus on speaking", NOW.plusSeconds(60));

        assertThat(approved.status()).isEqualTo(WeekStatus.PUBLISHED);
        assertThat(approved.day1()).isEqualTo(start);
        assertThat(approved.publishedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(approved.approval().autoPublished()).isFalse();
        assertThat(approved.approval().note()).isEqualTo("Focus on speaking");
        assertThat(approved.approvalDue(NOW.plus(Duration.ofDays(3)))).isFalse();
        assertThatThrownBy(() -> approved.approve(start, null, NOW))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("week-not-editable");

        Week auto = draft();
        auto.autoPublish(start, NOW.plus(Duration.ofHours(48)));
        assertThat(auto.status()).isEqualTo(WeekStatus.PUBLISHED);
        assertThat(auto.approval().autoPublished()).isTrue();
    }

    @Test
    @DisplayName("AC-23.01.1: the tutor adds a task on a day; the same set twice is refused; days are 1 to 10")
    void addTask() {
        Week week = draft();

        WeekTask added = week.addTutorTask(link("https://example.com/a"), 4);

        assertThat(added.dayNo()).isEqualTo(4);
        assertThat(week.approval().tutorEdited()).isTrue();
        assertThat(week.redraftable()).isFalse();
        assertThatThrownBy(() -> week.addTutorTask(link("https://example.com/a"), 5))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("item-set-already-in-week");
        assertThatThrownBy(() -> week.addTutorTask(link("https://example.com/b"), 11))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("validation-failed");
    }

    @Test
    @DisplayName("AC-23.01.3: a removed task leaves a draft; in a published week it is SKIPPED by TUTOR")
    void removeTask() {
        Week week = draft();
        WeekTask first = week.tasks().getFirst();

        week.removeByTutor(first.id());
        assertThat(week.hasTask(first.id())).isFalse();
        WeekTask last = week.tasks().getFirst();
        assertThatThrownBy(() -> week.removeByTutor(last.id()))
                .as("INV-WK-03: a draft keeps one task")
                .isInstanceOf(WeekRuleException.class);

        Week open = Weeks.week()
                .status(WeekStatus.IN_PROGRESS)
                .set(1, TaskType.READ_ACADEMIC_PASSAGE, 20)
                .set(2, TaskType.BUILD_A_SENTENCE, 10)
                .build();
        WeekTask task = open.tasks().getLast();
        open.removeByTutor(task.id());
        assertThat(open.task(task.id()).status()).isEqualTo(WeekTaskStatus.SKIPPED);
        assertThat(open.task(task.id()).skippedReason()).isEqualTo(WeekTaskSkipReason.TUTOR);
        assertThat(open.task(task.id()).countsInProgress()).isFalse();
    }

    @Test
    @DisplayName("AC-23.01.2, AC-23.01.5: a started task and a completed week cannot be edited")
    void startedAndCompleted() {
        Week open = Weeks.week()
                .status(WeekStatus.IN_PROGRESS)
                .set(1, TaskType.BUILD_A_SENTENCE, 10)
                .build();
        WeekTask task = open.tasks().getFirst();
        open.start(task.id(), java.util.UUID.randomUUID(), NOW);

        assertThatThrownBy(() -> open.removeByTutor(task.id()))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("week-task-started");

        Week completed = Weeks.week()
                .status(WeekStatus.COMPLETED)
                .set(1, TaskType.BUILD_A_SENTENCE, 10)
                .build();
        assertThatThrownBy(() -> completed.addTutorTask(link("https://example.com/c"), 2))
                .isInstanceOf(WeekRuleException.class)
                .extracting("code")
                .isEqualTo("week-not-editable");
    }

    @Test
    @DisplayName("AC-23.01.1: the tutor moves a task, writes a note and relinks only an external resource")
    void patchTask() {
        Week week = draft();
        WeekTask set = week.tasks().getFirst();

        week.tutorPatch(set.id(), 6, "Read it twice", null);
        assertThat(week.task(set.id()).dayNo()).isEqualTo(6);
        assertThat(week.task(set.id()).note()).isEqualTo("Read it twice");
        week.tutorPatch(set.id(), null, " ", null);
        assertThat(week.task(set.id()).note()).isNull();
        assertThatThrownBy(() -> week.tutorPatch(set.id(), null, null, "https://example.com"))
                .isInstanceOf(WeekRuleException.class);

        WeekTask resource = week.addTutorTask(link("https://example.com/old"), 3);
        week.tutorPatch(resource.id(), null, null, "https://example.com/new");
        assertThat(week.task(resource.id()).refId()).isEqualTo("https://example.com/new");
    }
}
