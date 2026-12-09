package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.DependencyUnavailableException;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.AttemptView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.ModuleView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.ProductionView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Transition;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository.StoredAnswer;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository.StoredAttempt;
import com.toefly.mockexam.application.port.out.ExamEvaluationRepository;
import com.toefly.mockexam.application.port.out.ExamEventPublisherPort;
import com.toefly.mockexam.application.port.out.ExamResultRepository;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.PracticeUnavailableException;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.ScoreSummary;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort.StartExamAttempt;
import com.toefly.mockexam.application.port.out.ScoreConversionRepository;
import com.toefly.mockexam.domain.exam.NameUuids;
import com.toefly.mockexam.domain.form.ItemRef;
import com.toefly.mockexam.domain.form.PoolItem;
import com.toefly.mockexam.domain.session.ExamResult;
import com.toefly.mockexam.domain.session.ExamScorer;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import com.toefly.mockexam.domain.session.ItemResult;
import com.toefly.mockexam.domain.session.ModulePlan;
import com.toefly.mockexam.domain.session.SessionModule;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Steps shared by the REST flow, the jobs and the evaluation consumer: the practice attempts of a module, the view of
 * a module with the saved answers laid over, and the scoring of a finished session.
 */
@Component
class ExamFlow {

    private final ExamAttemptRepository attempts;
    private final ExamResultRepository results;
    private final ExamEvaluationRepository evaluations;
    private final ScoreConversionRepository conversions;
    private final PracticeAttemptPort practice;
    private final ExamEventPublisherPort events;
    private final Clock clock;

    ExamFlow(
            ExamAttemptRepository attempts,
            ExamResultRepository results,
            ExamEvaluationRepository evaluations,
            ScoreConversionRepository conversions,
            PracticeAttemptPort practice,
            ExamEventPublisherPort events,
            Clock clock) {
        this.attempts = attempts;
        this.results = results;
        this.evaluations = evaluations;
        this.conversions = conversions;
        this.practice = practice;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Starts an EXAM attempt in practice for every closed set of a started module. Keys are derived from the module
     * and the set, so a retried request gets the same attempts. Runs outside a transaction.
     */
    List<StoredAttempt> startAttempts(ExamSession session, SessionModule module) {
        ModulePlan plan = module.plan().orElseThrow(() -> new IllegalStateException("The module is not routed"));
        Instant deadline =
                Objects.requireNonNull(module.deadlineAt(), "deadlineAt").plus(SessionModule.GRACE);
        Instant now = clock.instant();
        List<StoredAttempt> started = new ArrayList<>();
        for (ItemRef ref : plan.refs()) {
            if (!ref.taskType().closed()) {
                continue;
            }
            JsonNode attempt = call(() -> practice.start(
                    new StartExamAttempt(
                            session.userId(), ref.itemSetId(), session.id(), module.id(), deadline, ref.ordinals()),
                    NameUuids.of("toefly:mockexam:exam-attempt:" + module.id() + ":" + ref.itemSetId())));
            started.add(new StoredAttempt(
                    UUID.fromString(attempt.path("attemptId").asString()),
                    module.id(),
                    ref.itemSetId(),
                    ref.taskType(),
                    attempt,
                    now));
        }
        return started;
    }

    /** Submits the practice attempts of the module and turns their scores into item results (with item b). */
    List<ItemResult> score(SessionModule module) {
        Map<UUID, ItemRef> refBySet = new HashMap<>();
        Map<UUID, @Nullable Double> bByItem = new HashMap<>();
        for (ItemRef ref : module.plan().map(ModulePlan::refs).orElse(List.of())) {
            refBySet.put(ref.itemSetId(), ref);
            for (PoolItem item : ref.items()) {
                bByItem.put(item.itemId(), item.b() == null ? ref.bMean() : item.b());
            }
        }
        List<ItemResult> scored = new ArrayList<>();
        for (StoredAttempt attempt : attempts.forModule(module.id())) {
            ItemRef ref = refBySet.get(attempt.itemSetId());
            if (ref == null) {
                continue;
            }
            ScoreSummary summary = call(() -> practice.submit(
                    attempt.attemptId(), NameUuids.of("toefly:mockexam:attempt-submission:" + attempt.attemptId())));
            summary.items()
                    .forEach(item -> scored.add(new ItemResult(
                            item.itemId(), ref.taskType(), item.correct(), bByItem.getOrDefault(item.itemId(), null))));
        }
        return scored;
    }

    /**
     * Scores a session whose modules are all in, saves the result and publishes {@code exam-completed} when the
     * session becomes COMPLETED. Runs inside the caller's transaction; the caller saves the session.
     */
    void settle(ExamSession session) {
        if (!session.allSubmitted() || session.status() == ExamSessionStatus.ABANDONED) {
            return;
        }
        Instant now = clock.instant();
        ExamResult result = ExamScorer.score(session, conversions.latest(), evaluations.forSession(session.id()));
        boolean completedBefore = session.status() == ExamSessionStatus.COMPLETED;
        session.settle(!result.provisional(), now);
        results.save(result, now);
        if (!completedBefore && session.status() == ExamSessionStatus.COMPLETED) {
            events.examCompleted(session, result);
        }
    }

    Transition transition(ExamSession session) {
        return new Transition(
                session, session.current().map(next -> view(session, next)).orElse(null));
    }

    ModuleView view(ExamSession session, SessionModule module) {
        List<StoredAttempt> stored = attempts.forModule(module.id());
        Map<UUID, List<StoredAnswer>> answers =
                attempts.answers(stored.stream().map(StoredAttempt::attemptId).toList()).stream()
                        .collect(Collectors.groupingBy(StoredAnswer::attemptId));
        List<AttemptView> views = stored.stream()
                .map(a -> new AttemptView(
                        a.attemptId(),
                        a.itemSetId(),
                        a.taskType(),
                        overlay(a.attempt(), answers.getOrDefault(a.attemptId(), List.of()))))
                .toList();
        List<ProductionView> productions = module.plan().map(ModulePlan::refs).orElse(List.of()).stream()
                .filter(ref -> !ref.taskType().closed())
                .map(ref -> new ProductionView(
                        ref.itemSetId(),
                        ref.version(),
                        ref.taskType(),
                        ref.items().stream().map(PoolItem::ordinal).toList()))
                .toList();
        return new ModuleView(session, module, views, productions, clock.instant());
    }

    /** True when the item belongs to the attempt snapshot. */
    static boolean contains(JsonNode attempt, UUID itemId) {
        for (JsonNode item : attempt.path("items")) {
            if (itemId.toString().equals(item.path("itemId").asString())) {
                return true;
            }
        }
        return false;
    }

    <T> T call(Supplier<T> work) {
        try {
            return work.get();
        } catch (PracticeUnavailableException e) {
            throw new DependencyUnavailableException("practice-service is unavailable", e);
        }
    }

    private static JsonNode overlay(JsonNode attempt, List<StoredAnswer> answers) {
        if (answers.isEmpty()) {
            return attempt;
        }
        Map<String, JsonNode> byItem = new HashMap<>();
        answers.forEach(answer -> byItem.put(answer.itemId().toString(), answer.answer()));
        JsonNode copy = attempt.deepCopy();
        for (JsonNode item : copy.path("items")) {
            JsonNode answer = byItem.get(item.path("itemId").asString());
            if (answer != null && item instanceof ObjectNode object) {
                object.set("answer", answer);
            }
        }
        return copy;
    }
}
