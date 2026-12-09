package com.toefly.planning.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.planning.application.port.in.OnboardingGoal;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.ItemSetCatalogPort.CatalogEntry;
import com.toefly.planning.application.port.out.PendingGenerationPort.PendingGeneration;
import com.toefly.planning.application.port.out.PendingGenerationPort.Status;
import com.toefly.planning.application.port.out.PlanningEventPublisherPort.GenerationCommand;
import com.toefly.planning.domain.composition.CompositionRules;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.TaskType;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekTask;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * docs/12 stage 9, decision 12: a week that lacks fresh sets of a type asks content-factory for them and takes the
 * generated set when content-service publishes it.
 */
class GenerationRequestScenarioTest {

    static final Instant START = Instant.parse("2026-12-09T09:00:00Z");
    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    private final Fakes fakes = new Fakes(START);

    /** Only one Academic Talk in the bank: the week gets a repeat or nothing and asks for more. */
    private UUID learnerShortOfTalks() {
        fakes.catalog.entries.values().removeIf(e -> e.taskType() == TaskType.LISTEN_ACADEMIC_TALK);
        UUID user = UUID.randomUUID();
        fakes.planService.onboardingCompleted(
                new OnboardingGoal(user, 1, LocalDate.of(2027, 3, 1), WARSAW, 90, Map.of("OVERALL", 4.5)),
                Cause.none());
        return user;
    }

    private Week week1(UUID user) {
        StudyPlan plan = fakes.plans.findByUser(user).orElseThrow();
        return fakes.weeks.findByPlan(plan.id()).stream()
                .filter(w -> w.weekNo() == 1)
                .findFirst()
                .orElseThrow();
    }

    private GenerationCommand command() {
        return (GenerationCommand)
                fakes.events.of("generation-requested").getFirst().detail();
    }

    @Test
    @DisplayName("a week without Academic Talks asks for them once, with the learner's target difficulty")
    void requestsMissingSets() {
        UUID user = learnerShortOfTalks();
        Week week = week1(user);

        assertThat(fakes.events.of("generation-requested")).hasSize(1);
        GenerationCommand command = command();
        assertThat(command.taskType()).isEqualTo(TaskType.LISTEN_ACADEMIC_TALK);
        assertThat(command.weekId()).isEqualTo(week.id());
        assertThat(command.count()).isBetween(1, 3);
        assertThat(command.targetDifficulty()).isBetween(0.0, 1.0);
        assertThat(command.targetCefr()).isIn("A2", "B1", "B2", "C1", "C2");
        assertThat(command.deadlineAt()).isEqualTo(START.plusSeconds(15 * 60));
        assertThat(fakes.pending.rows.values()).singleElement().satisfies(p -> {
            assertThat(p.status()).isEqualTo(Status.OPEN);
            assertThat(p.userId()).isEqualTo(user);
        });
        // A second composition of the same week does not ask again while the request is open.
        fakes.generation.request(week, new FixedShortage(TaskType.LISTEN_ACADEMIC_TALK), START);
        assertThat(fakes.events.of("generation-requested")).hasSize(1);
    }

    @Test
    @DisplayName("the published generated set goes into the waiting week and shows as GENERATED")
    void filledByThePublishedSet() {
        UUID user = learnerShortOfTalks();
        GenerationCommand command = command();
        UUID set = publishGenerated(command.requestId());

        Week week = week1(user);
        WeekTask task = week.tasks().stream()
                .filter(t -> set.toString().equals(t.refId()))
                .findFirst()
                .orElseThrow();
        assertThat(task.taskType()).isEqualTo(TaskType.LISTEN_ACADEMIC_TALK);
        assertThat(task.repeat()).isFalse();
        assertThat(task.rationale()).isEqualTo(GenerationRequests.WHY);
        assertThat(task.dayNo()).isBetween(1, Week.DAYS);
        PendingGeneration pending = fakes.pending.rows.get(command.requestId());
        assertThat(pending.filled()).isEqualTo(1);
        assertThat(pending.status()).isEqualTo(command.count() == 1 ? Status.FILLED : Status.OPEN);
        var view = fakes.queries.currentWeek(user).orElseThrow();
        assertThat(view.provenance()).containsEntry(set.toString(), "GENERATED");
        // The same set again is not added twice.
        assertThat(fakes.generation.fill(command.requestId(), set, START)).isFalse();
    }

    @Test
    @DisplayName("a closed week lets the request expire")
    void closedWeekExpires() {
        UUID user = learnerShortOfTalks();
        GenerationCommand command = command();
        Week week = week1(user);
        // Day 11 closes the week by the 10-day rule (docs/03 §10.6).
        assertThat(week.closeIfDue(week.day1().plusDays(10), START)).isPresent();
        fakes.weeks.update(week);

        publishGenerated(command.requestId());

        assertThat(fakes.pending.rows.get(command.requestId()).status()).isEqualTo(Status.EXPIRED);
    }

    @Test
    @DisplayName("the daily limit caps requests; a switched-off generation asks for nothing")
    void limits() {
        UUID user = learnerShortOfTalks();
        Week week = week1(user);
        GenerationRequests limited = new GenerationRequests(
                fakes.pending,
                fakes.catalog,
                fakes.weeks,
                fakes.plans,
                fakes.events,
                new GenerationRequests.Settings(true, 1, 3));
        GenerationRequests off = new GenerationRequests(
                fakes.pending,
                fakes.catalog,
                fakes.weeks,
                fakes.plans,
                fakes.events,
                new GenerationRequests.Settings(false, 10, 3));

        limited.request(week, new FixedShortage(TaskType.READ_DAILY_LIFE), START);
        off.request(week, new FixedShortage(TaskType.WRITE_EMAIL), START);
        fakes.generation.request(week, new FixedShortage(TaskType.GRAMMAR_EXERCISE), START);

        assertThat(fakes.events.of("generation-requested")).hasSize(1);
    }

    @Test
    void cefrAndDifficultyOfTheTarget() {
        assertThat(GenerationRequests.cefr(0.4)).isEqualTo("B2");
        assertThat(GenerationRequests.cefr(-2.0)).isEqualTo("A2");
        assertThat(GenerationRequests.cefr(3.0)).isEqualTo("C2");
        assertThat(GenerationRequests.difficulty(0.0)).isEqualTo(0.5);
        assertThat(GenerationRequests.difficulty(-6)).isZero();
    }

    @Test
    void deletingTheLearnerDropsTheRequests() {
        UUID user = learnerShortOfTalks();
        fakes.sync.deleteUser(user);
        assertThat(fakes.pending.rows).isEmpty();
    }

    @Test
    void recalibratedDifficultyReachesTheCatalog() {
        CatalogEntry any = fakes.catalog.entries.values().iterator().next();
        fakes.sync.itemDifficultyRecalibrated(any.itemSetId(), 1.75, START);
        assertThat(fakes.catalog.find(any.itemSetId()).orElseThrow().difficultyB())
                .isEqualTo(1.75);
    }

    private UUID publishGenerated(UUID requestId) {
        UUID set = UUID.randomUUID();
        fakes.sync.itemSetPublished(
                set,
                1,
                TaskType.LISTEN_ACADEMIC_TALK,
                "TOEFL_2026",
                0.4,
                CompositionRules.standard().minutesOf(TaskType.LISTEN_ACADEMIC_TALK),
                "Why some birds sing at dawn",
                null,
                START);
        fakes.sync.itemSetProvenance(set, "GENERATED", requestId, START);
        return set;
    }

    /** A supply that reports a shortage of one type. */
    record FixedShortage(TaskType type) implements com.toefly.planning.domain.composition.SetSupply {
        @Override
        public java.util.Optional<com.toefly.planning.domain.composition.ItemSetCandidate> next(TaskType t) {
            return java.util.Optional.empty();
        }

        @Override
        public int freshLeft(TaskType t) {
            return 0;
        }

        @Override
        public void giveBack(com.toefly.planning.domain.composition.ItemSetCandidate candidate) {}

        @Override
        public Map<TaskType, Integer> shortages() {
            return Map.of(type, 2);
        }

        @Override
        public double target(TaskType t) {
            return 0.2;
        }
    }
}
