package com.toefly.planning.application.service;

import com.toefly.planning.application.port.out.AiUnavailableException;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.ConcurrencyConflictException;
import com.toefly.planning.application.port.out.ItemSetCatalogPort;
import com.toefly.planning.application.port.out.LearnerModelPort;
import com.toefly.planning.application.port.out.LearnerSignalPort;
import com.toefly.planning.application.port.out.PlanningEventPublisherPort;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.TutorLinkPort;
import com.toefly.planning.application.port.out.UnitCatalogPort;
import com.toefly.planning.application.port.out.WeekDraftAiPort;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.composition.CompositionRules;
import com.toefly.planning.domain.composition.ResourceLink;
import com.toefly.planning.domain.composition.UnitRef;
import com.toefly.planning.domain.composition.WeakTypes.Accuracy;
import com.toefly.planning.domain.learner.LearnerModelView;
import com.toefly.planning.domain.plan.StudyPlan;
import com.toefly.planning.domain.week.Rebalance;
import com.toefly.planning.domain.week.TaskType;
import com.toefly.planning.domain.week.Week;
import com.toefly.planning.domain.week.WeekSection;
import com.toefly.planning.domain.week.WeekTask;
import com.toefly.planning.domain.week.WeekTaskKind;
import com.toefly.planning.domain.week.WeekTaskStatus;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

/** In-memory ports and a clock that tests move by hand. */
final class Fakes {

    final MutableClock clock;
    final Plans plans = new Plans();
    final Weeks weeks = new Weeks();
    final Catalog catalog = new Catalog();
    final Units units = new Units();
    final Signals signals = new Signals();
    final LearnerModels models = new LearnerModels();
    final Events events = new Events();
    final Pending pending = new Pending();
    final GenerationRequests generation;
    final TutorLinks links = new TutorLinks();
    final StudyPlanService planService;
    final AttemptTrackingService attempts;
    final WeekTaskService tasks;
    final PlanQueryService queries;
    final RolloverService rollover;
    final LearnerSyncService sync;
    final DraftAi ai = new DraftAi();
    final NextWeekDraftService drafts;
    final AgentTaskService agentTasks;
    final TutorLinkService tutorLinks;
    final TutorWeekService tutorWeeks;

    static final Set<TaskType> CLOSED = EnumSet.of(
            TaskType.COMPLETE_THE_WORDS,
            TaskType.READ_DAILY_LIFE,
            TaskType.READ_ACADEMIC_PASSAGE,
            TaskType.LISTEN_CHOOSE_RESPONSE,
            TaskType.LISTEN_CONVERSATION,
            TaskType.LISTEN_ANNOUNCEMENT,
            TaskType.LISTEN_ACADEMIC_TALK,
            TaskType.BUILD_A_SENTENCE,
            TaskType.GRAMMAR_EXERCISE);

    Fakes(Instant start) {
        clock = new MutableClock(start);
        PlanningSettings settings = new PlanningSettings(
                CLOSED,
                false,
                true,
                "TOEFL_2026",
                List.of(
                        new ResourceLink(
                                "https://www.toeflresources.com/reading-section/",
                                "Reading",
                                Set.of(WeekSection.READING)),
                        new ResourceLink(
                                "https://www.toeflresources.com/listening-section/",
                                "Listening",
                                Set.of(WeekSection.LISTENING))));
        generation = new GenerationRequests(
                pending, catalog, weeks, plans, events, new GenerationRequests.Settings(true, 10, 3));
        WeekPlanner planner = new WeekPlanner(
                weeks, catalog, units, signals, models, CompositionRules.standard(), settings, generation);
        WeekLifecycle lifecycle = new WeekLifecycle(plans, weeks, planner, events, links);
        Transactions transactions = new Transactions(new NoTransactions());
        planService = new StudyPlanService(plans, weeks, planner, events, clock);
        attempts = new AttemptTrackingService(weeks, plans, signals, events, clock);
        tasks = new WeekTaskService(weeks, plans, events, lifecycle, clock);
        queries = new PlanQueryService(plans, weeks, clock, catalog);
        rollover = new RolloverService(plans, weeks, lifecycle, events, transactions, clock);
        sync = new LearnerSyncService(signals, catalog, plans, weeks, models, links, generation, pending);
        agentTasks = new AgentTaskService(weeks, plans, catalog, clock);
        drafts = new NextWeekDraftService(plans, weeks, planner, new WeekGenerator(ai), events, clock);
        tutorLinks = new TutorLinkService(links, plans, weeks, lifecycle, transactions, clock);
        tutorWeeks = new TutorWeekService(links, plans, weeks, catalog, planner, lifecycle, clock);
    }

    // ---- clock ----

    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant instant) {
            now = instant;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    static final class NoTransactions implements org.springframework.transaction.PlatformTransactionManager {
        @Override
        public org.springframework.transaction.TransactionStatus getTransaction(
                org.springframework.transaction.TransactionDefinition definition) {
            return new org.springframework.transaction.support.SimpleTransactionStatus();
        }

        @Override
        public void commit(org.springframework.transaction.TransactionStatus status) {}

        @Override
        public void rollback(org.springframework.transaction.TransactionStatus status) {}
    }

    // ---- repositories ----

    static final class Plans implements StudyPlanRepository {
        final Map<UUID, StudyPlan> byId = new LinkedHashMap<>();

        @Override
        public Optional<StudyPlan> findByUser(UUID userId) {
            return byId.values().stream()
                    .filter(plan -> plan.userId().equals(userId))
                    .findFirst();
        }

        @Override
        public Optional<StudyPlan> findById(UUID planId) {
            return Optional.ofNullable(byId.get(planId));
        }

        @Override
        public void insert(StudyPlan plan) {
            byId.put(plan.id(), plan);
        }

        @Override
        public int update(StudyPlan plan) {
            plan.saved(plan.version() + 1);
            byId.put(plan.id(), plan);
            return plan.version();
        }

        @Override
        public void deleteByUser(UUID userId) {
            byId.values().removeIf(plan -> plan.userId().equals(userId));
        }
    }

    static final class Weeks implements WeekRepository {
        final Map<UUID, Week> byId = new LinkedHashMap<>();
        final Map<UUID, Integer> versions = new HashMap<>();

        @Override
        public Optional<Week> findById(UUID weekId) {
            return Optional.ofNullable(byId.get(weekId));
        }

        @Override
        public Optional<Week> findByTask(UUID weekTaskId) {
            return byId.values().stream()
                    .filter(week -> week.hasTask(weekTaskId))
                    .findFirst();
        }

        @Override
        public List<Week> findByPlan(UUID planId) {
            return byId.values().stream()
                    .filter(week -> week.planId().equals(planId))
                    .sorted(Comparator.comparingInt(Week::weekNo))
                    .toList();
        }

        @Override
        public List<UUID> plansWithOpenWeeks() {
            return byId.values().stream()
                    .filter(week -> week.status().open())
                    .map(Week::planId)
                    .distinct()
                    .toList();
        }

        @Override
        public List<UUID> awaitingDue(Instant now) {
            return byId.values().stream()
                    .filter(week -> week.approvalDue(now))
                    .map(Week::id)
                    .toList();
        }

        @Override
        public List<Week> awaitingOf(java.util.Collection<UUID> userIds) {
            return byId.values().stream()
                    .filter(week -> week.awaitingTutor() && userIds.contains(week.userId()))
                    .sorted(Comparator.comparing(week -> week.approval().deadline()))
                    .toList();
        }

        @Override
        public void insert(Week week) {
            byId.put(week.id(), week);
            versions.put(week.id(), week.version());
        }

        @Override
        public int update(Week week) {
            if (!versions.get(week.id()).equals(week.version())) {
                throw new ConcurrencyConflictException("week " + week.id());
            }
            week.saved(week.version() + 1);
            versions.put(week.id(), week.version());
            return week.version();
        }

        @Override
        public Set<String> assignedRefs(UUID userId) {
            Set<String> refs = new HashSet<>();
            byId.values().stream()
                    .filter(week -> week.userId().equals(userId))
                    .flatMap(week -> week.tasks().stream())
                    .forEach(task -> {
                        if (task.refId() != null) {
                            refs.add(task.refId());
                        }
                    });
            return refs;
        }

        @Override
        public Set<String> assignedRefs(UUID userId, UUID exceptWeekId) {
            Set<String> refs = new HashSet<>();
            byId.values().stream()
                    .filter(week -> week.userId().equals(userId) && !week.id().equals(exceptWeekId))
                    .flatMap(week -> week.tasks().stream())
                    .forEach(task -> {
                        if (task.refId() != null) {
                            refs.add(task.refId());
                        }
                    });
            return refs;
        }

        @Override
        public Map<TaskType, List<UUID>> doneItemSets(UUID userId) {
            Map<TaskType, List<UUID>> done = new EnumMap<>(TaskType.class);
            byId.values().stream()
                    .filter(week -> week.userId().equals(userId))
                    .flatMap(week -> week.tasks().stream())
                    .filter(task -> task.kind() == WeekTaskKind.ITEM_SET && task.status() == WeekTaskStatus.DONE)
                    .forEach(task -> done.computeIfAbsent(task.taskType(), type -> new ArrayList<>())
                            .add(UUID.fromString(task.refId())));
            return done;
        }

        @Override
        public Map<TaskType, Integer> typeCounts(UUID planId, int fromWeekNo) {
            Map<TaskType, Integer> counts = new EnumMap<>(TaskType.class);
            findByPlan(planId).stream()
                    .filter(week -> week.weekNo() >= fromWeekNo)
                    .flatMap(week -> week.tasks().stream())
                    .filter(task -> task.taskType() != null)
                    .forEach(task -> counts.merge(task.taskType(), 1, Integer::sum));
            return counts;
        }

        @Override
        public void deleteByUser(UUID userId) {
            byId.values().removeIf(week -> week.userId().equals(userId));
        }
    }

    static final class Catalog implements ItemSetCatalogPort {
        final Map<UUID, CatalogEntry> entries = new LinkedHashMap<>();
        final Set<UUID> hidden = new HashSet<>();

        Catalog() {
            for (TaskType type : TaskType.values()) {
                IntStream.range(0, 120)
                        .forEach(
                                i -> { // enough that the share of the bank (docs/03 §10.2) does not bind
                                    UUID id = UUID.randomUUID();
                                    entries.put(
                                            id,
                                            new CatalogEntry(
                                                    id,
                                                    1,
                                                    type,
                                                    type.legacy() ? "TOEFL_LEGACY" : "TOEFL_2026",
                                                    (i % 9 - 4) * 0.3,
                                                    CompositionRules.standard().minutesOf(type),
                                                    "topic " + i,
                                                    null));
                                });
            }
        }

        @Override
        public void published(CatalogEntry entry, Instant occurredAt) {
            entries.put(entry.itemSetId(), entry);
        }

        @Override
        public void hidden(UUID itemSetId, Instant occurredAt) {
            hidden.add(itemSetId);
        }

        final Map<String, String> provenance = new java.util.HashMap<>();

        @Override
        public void provenance(UUID itemSetId, String value) {
            provenance.put(itemSetId.toString(), value);
        }

        @Override
        public Map<String, String> provenanceOf(java.util.Collection<String> refIds) {
            Map<String, String> out = new java.util.HashMap<>();
            refIds.forEach(ref -> {
                if (provenance.containsKey(ref)) {
                    out.put(ref, provenance.get(ref));
                }
            });
            return out;
        }

        @Override
        public void difficulty(UUID itemSetId, double difficultyB, Instant occurredAt) {
            CatalogEntry e = entries.get(itemSetId);
            if (e != null) {
                entries.put(
                        itemSetId,
                        new CatalogEntry(
                                e.itemSetId(),
                                e.version(),
                                e.taskType(),
                                e.examFormat(),
                                difficultyB,
                                e.estimatedMinutes(),
                                e.topic(),
                                e.ownerTutorId()));
            }
        }

        @Override
        public Optional<CatalogEntry> find(UUID itemSetId) {
            return hidden.contains(itemSetId) ? Optional.empty() : Optional.ofNullable(entries.get(itemSetId));
        }

        @Override
        public List<CatalogEntry> visible(TaskType type) {
            return entries.values().stream()
                    .filter(entry -> entry.taskType() == type && !hidden.contains(entry.itemSetId()))
                    .toList();
        }
    }

    static final class Units implements UnitCatalogPort {
        final List<UnitRef> roundUp = units("Round-Up Unit");
        final List<UnitRef> grammar = units("Collins Grammar Unit");
        final List<UnitRef> vocabulary = units("Collins Vocabulary Unit");

        private static List<UnitRef> units(String prefix) {
            return IntStream.rangeClosed(1, 20)
                    .mapToObj(i -> new UnitRef(UUID.randomUUID(), prefix + " " + i))
                    .toList();
        }

        @Override
        public List<UnitRef> roundUp() {
            return roundUp;
        }

        @Override
        public List<UnitRef> collinsGrammar() {
            return grammar;
        }

        @Override
        public List<UnitRef> collinsVocabulary() {
            return vocabulary;
        }
    }

    static final class Signals implements LearnerSignalPort {
        record Result(UUID userId, TaskType type, int correct, int total, Instant at) {}

        final List<Result> results = new ArrayList<>();
        final Map<UUID, Map<WeekSection, Double>> theta = new HashMap<>();

        @Override
        public void recordResult(UUID userId, UUID attemptId, TaskType type, int correct, int total, Instant scoredAt) {
            results.add(new Result(userId, type, correct, total, scoredAt));
        }

        @Override
        public Map<TaskType, Accuracy> accuracySince(UUID userId, Instant since) {
            Map<TaskType, Accuracy> accuracy = new EnumMap<>(TaskType.class);
            for (Result result : results) {
                if (result.userId().equals(userId) && !result.at().isBefore(since)) {
                    accuracy.merge(
                            result.type(),
                            new Accuracy(result.correct(), result.total()),
                            (a, b) -> new Accuracy(a.correct() + b.correct(), a.total() + b.total()));
                }
            }
            return accuracy;
        }

        @Override
        public void recordTheta(UUID userId, WeekSection section, double value, Instant occurredAt) {
            theta.computeIfAbsent(userId, id -> new EnumMap<>(WeekSection.class))
                    .put(section, value);
        }

        @Override
        public Map<WeekSection, Double> theta(UUID userId) {
            return theta.getOrDefault(userId, Map.of());
        }

        @Override
        public void deleteByUser(UUID userId) {
            results.removeIf(result -> result.userId().equals(userId));
            theta.remove(userId);
        }
    }

    static final class LearnerModels implements LearnerModelPort {
        final Map<UUID, LearnerModelView> byUser = new HashMap<>();

        @Override
        public void save(LearnerModelView view) {
            LearnerModelView current = byUser.get(view.userId());
            if (current == null || current.version() < view.version()) {
                byUser.put(view.userId(), view);
            }
        }

        @Override
        public Optional<LearnerModelView> find(UUID userId) {
            return Optional.ofNullable(byUser.get(userId));
        }

        @Override
        public void deleteByUser(UUID userId) {
            byUser.remove(userId);
        }
    }

    /** ai-gateway answering from a queue of recorded replies; an empty queue is an unavailable gateway. */
    static final class DraftAi implements WeekDraftAiPort {
        final Deque<Object> replies = new ArrayDeque<>();
        final List<DraftCall> calls = new ArrayList<>();

        @Override
        public DraftReply draft(DraftCall call) {
            calls.add(call);
            Object reply = replies.pollFirst();
            if (reply instanceof DraftReply draft) {
                return draft;
            }
            throw new AiUnavailableException("503 ai-unavailable");
        }
    }

    /** tutor_student_link: the learners of each tutor. */
    static final class TutorLinks implements TutorLinkPort {
        final Map<UUID, TutorLink> byStudent = new LinkedHashMap<>();

        @Override
        public void link(TutorLink link) {
            byStudent.put(link.studentId(), link);
        }

        @Override
        public boolean unlink(UUID tutorId, UUID studentId) {
            TutorLink link = byStudent.get(studentId);
            if (link == null || !link.tutorId().equals(tutorId)) {
                return false;
            }
            byStudent.remove(studentId);
            return true;
        }

        @Override
        public boolean linked(UUID tutorId, UUID studentId) {
            TutorLink link = byStudent.get(studentId);
            return link != null && link.tutorId().equals(tutorId);
        }

        @Override
        public Optional<UUID> tutorOf(UUID studentId) {
            return Optional.ofNullable(byStudent.get(studentId)).map(TutorLink::tutorId);
        }

        @Override
        public List<UUID> studentsOf(UUID tutorId) {
            return byStudent.values().stream()
                    .filter(link -> link.tutorId().equals(tutorId))
                    .map(TutorLink::studentId)
                    .toList();
        }

        @Override
        public void deleteByStudent(UUID studentId) {
            byStudent.remove(studentId);
        }
    }

    static final class Pending implements com.toefly.planning.application.port.out.PendingGenerationPort {
        final Map<UUID, PendingGeneration> rows = new LinkedHashMap<>();

        @Override
        public boolean openExists(UUID weekId, TaskType type) {
            return rows.values().stream()
                    .anyMatch(p -> p.weekId().equals(weekId) && p.taskType() == type && p.status() == Status.OPEN);
        }

        @Override
        public int createdSince(Instant since) {
            return (int) rows.values().stream()
                    .filter(p -> !p.createdAt().isBefore(since))
                    .count();
        }

        @Override
        public void insert(PendingGeneration pending) {
            rows.put(pending.requestId(), pending);
        }

        @Override
        public Optional<PendingGeneration> findOpen(UUID requestId) {
            return Optional.ofNullable(rows.get(requestId)).filter(p -> p.status() == Status.OPEN);
        }

        @Override
        public void save(PendingGeneration pending) {
            rows.put(pending.requestId(), pending);
        }

        @Override
        public void deleteByUser(UUID userId) {
            rows.values().removeIf(p -> p.userId().equals(userId));
        }
    }

    static final class Events implements PlanningEventPublisherPort {
        record Published(String topic, UUID weekId, Object detail) {}

        final List<Published> published = new ArrayList<>();

        List<Published> of(String topic) {
            return published.stream()
                    .filter(event -> event.topic().equals(topic))
                    .toList();
        }

        @Override
        public List<String> topics() {
            return List.of();
        }

        @Override
        public void studyPlanCreated(StudyPlan plan, Cause cause) {
            published.add(new Published("study-plan-created", plan.id(), plan.weeksTotal()));
        }

        @Override
        public void weekPublished(Week week, Cause cause) {
            published.add(new Published("week-published", week.id(), week.weekNo()));
        }

        @Override
        public void generationRequested(GenerationCommand command, Cause cause) {
            published.add(new Published("generation-requested", command.weekId(), command));
        }

        @Override
        public void weekAwaitingApproval(Week week, Cause cause) {
            published.add(new Published(
                    "week-draft-generated", week.id(), week.approval().deadline()));
        }

        @Override
        public void weekApproved(Week week, Cause cause) {
            published.add(
                    new Published("week-approved", week.id(), week.approval().autoPublished()));
        }

        @Override
        public void weekTaskCompleted(Week week, WeekTask task, LocalDate localDate, Cause cause) {
            published.add(new Published("week-task-completed", week.id(), task.id()));
        }

        @Override
        public void weekRebalanced(Week week, Rebalance rebalance, Instant occurredAt, Cause cause) {
            published.add(new Published("week-rebalanced", week.id(), rebalance));
        }

        @Override
        public void weekCompleted(Week week, Cause cause) {
            published.add(new Published("week-completed", week.id(), week.closedBy()));
        }
    }
}
