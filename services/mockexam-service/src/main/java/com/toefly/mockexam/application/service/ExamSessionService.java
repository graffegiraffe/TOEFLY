package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.EntitlementRequiredException;
import com.toefly.mockexam.application.port.in.ExamSessionActiveException;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase;
import com.toefly.mockexam.application.port.in.NotFoundException;
import com.toefly.mockexam.application.port.out.AccessRepository;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository.StoredAnswer;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository.StoredAttempt;
import com.toefly.mockexam.application.port.out.ExamSessionRepository;
import com.toefly.mockexam.application.port.out.ItemPoolRepository;
import com.toefly.mockexam.application.port.out.PracticeAttemptPort;
import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.NameUuids;
import com.toefly.mockexam.domain.form.AssembledForm;
import com.toefly.mockexam.domain.form.ExamForm;
import com.toefly.mockexam.domain.form.FormAssembler;
import com.toefly.mockexam.domain.form.ItemRef;
import com.toefly.mockexam.domain.session.AttemptTimeExpiredException;
import com.toefly.mockexam.domain.session.ExamModuleLockedException;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import com.toefly.mockexam.domain.session.ItemResult;
import com.toefly.mockexam.domain.session.ModulePlan;
import com.toefly.mockexam.domain.session.ModuleStatus;
import com.toefly.mockexam.domain.session.SessionModule;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

@Service
public class ExamSessionService implements ExamSessionUseCase {

    static final String MOCK_EXAM_ENTITLEMENT = "MOCK_EXAM";

    private final ExamSessionRepository sessions;
    private final ExamAttemptRepository attempts;
    private final ItemPoolRepository pool;
    private final AccessRepository access;
    private final PracticeAttemptPort practice;
    private final ExamFormCatalog catalog;
    private final ExamFlow flow;
    private final ExamSettings settings;
    private final Transactions tx;
    private final Clock clock;

    public ExamSessionService(
            ExamSessionRepository sessions,
            ExamAttemptRepository attempts,
            ItemPoolRepository pool,
            AccessRepository access,
            PracticeAttemptPort practice,
            ExamFormCatalog catalog,
            ExamFlow flow,
            ExamSettings settings,
            Transactions tx,
            Clock clock) {
        this.sessions = sessions;
        this.attempts = attempts;
        this.pool = pool;
        this.access = access;
        this.practice = practice;
        this.catalog = catalog;
        this.flow = flow;
        this.settings = settings;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public ExamSession start(UUID userId, ExamKind kind, @Nullable UUID weekTaskId, UUID idempotencyKey) {
        Optional<ExamSession> replay = sessions.findByStartKey(userId, idempotencyKey);
        if (replay.isPresent()) {
            return replay.get();
        }
        if (kind == ExamKind.MOCK_EXAM && !access.entitled(userId, MOCK_EXAM_ENTITLEMENT)) {
            throw new EntitlementRequiredException(MOCK_EXAM_ENTITLEMENT);
        }
        sessions.findActive(userId).ifPresent(active -> {
            throw new ExamSessionActiveException(active.id());
        });
        ExamForm form = catalog.active(kind);
        UUID sessionId = NameUuids.of("toefly:mockexam:exam-session:" + userId + ":" + idempotencyKey);
        // Seeded by the session id, so a retried start assembles the same form and reuses the same attempts.
        AssembledForm assembled = FormAssembler.assemble(
                form, pool.available(), pool.seen(userId), new SplittableRandom(sessionId.getLeastSignificantBits()));
        Instant now = clock.instant();
        ExamSession session = ExamSession.start(
                sessionId, userId, form, assembled, weekTaskId, idempotencyKey, now, settings.timerScale(kind));
        SessionModule first = session.current().orElseThrow();
        List<StoredAttempt> started = flow.startAttempts(session, first);
        try {
            tx.run(() -> {
                sessions.save(session);
                started.forEach(attempts::save);
                pool.markSeen(userId, setIds(session), now);
            });
        } catch (DataIntegrityViolationException e) {
            // A concurrent start of the same student won the race (INV-EXM-05).
            return sessions.findByStartKey(userId, idempotencyKey)
                    .orElseThrow(() -> sessions.findActive(userId)
                            .<RuntimeException>map(active -> new ExamSessionActiveException(active.id()))
                            .orElse(e));
        }
        return session;
    }

    @Override
    public Page<ExamSession> list(
            UUID userId,
            @Nullable ExamKind kind,
            @Nullable ExamSessionStatus status,
            @Nullable String cursor,
            int limit) {
        Cursors.Position after = Cursors.decode(cursor);
        List<ExamSession> found = sessions.list(
                userId,
                kind,
                status,
                after == null ? null : new ExamSessionRepository.Cursor(after.at(), after.id()),
                limit + 1);
        List<ExamSession> page = found.stream().limit(limit).toList();
        String next = found.size() > limit
                ? Cursors.encode(page.getLast().startedAt(), page.getLast().id())
                : null;
        return new Page<>(page, next);
    }

    @Override
    public ExamSession get(UUID userId, UUID sessionId) {
        return load(userId, sessionId);
    }

    @Override
    public ModuleView currentModule(UUID userId, UUID sessionId) {
        ExamSession session = load(userId, sessionId);
        session.requireOpen();
        SessionModule module = session.current().orElseThrow(ExamModuleLockedException::new);
        return flow.view(session, module);
    }

    @Override
    public AnswerState recordAnswer(
            UUID userId, UUID sessionId, UUID moduleId, UUID itemId, JsonNode answer, @Nullable Integer answeredInMs) {
        ExamSession session = load(userId, sessionId);
        Instant now = clock.instant();
        SessionModule module = session.requireAnswerable(moduleId, now);
        StoredAttempt attempt = attempts.forModule(moduleId).stream()
                .filter(a -> ExamFlow.contains(a.attempt(), itemId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("The item is not a closed item of this module"));
        boolean accepted = flow.call(() -> practice.recordAnswer(attempt.attemptId(), itemId, answer, answeredInMs));
        if (!accepted) {
            throw new AttemptTimeExpiredException();
        }
        tx.run(() -> attempts.recordAnswer(new StoredAnswer(attempt.attemptId(), itemId, answer, answeredInMs, now)));
        return new AnswerState(
                itemId, answered(answer), now, Objects.requireNonNull(module.deadlineAt(), "deadlineAt"));
    }

    @Override
    public Transition submitModule(
            UUID userId,
            UUID sessionId,
            UUID moduleId,
            List<UUID> submissionIds,
            boolean speakingSkipped,
            UUID idempotencyKey) {
        ExamSession session = load(userId, sessionId);
        SessionModule module = session.module(moduleId);
        if (module.status() == ModuleStatus.SUBMITTED && idempotencyKey.equals(module.submitKey())) {
            return flow.transition(session);
        }
        session.requireOpen();
        if (session.current().filter(current -> current.id().equals(moduleId)).isEmpty()) {
            throw new ExamModuleLockedException();
        }
        List<ItemResult> results = flow.score(module);
        session.submitModule(
                moduleId,
                results,
                submissionIds,
                speakingSkipped,
                idempotencyKey,
                clock.instant(),
                settings.timerScale(session.kind()));
        List<StoredAttempt> started =
                session.current().map(next -> flow.startAttempts(session, next)).orElse(List.of());
        try {
            tx.run(() -> {
                flow.settle(session);
                sessions.save(session);
                started.forEach(attempts::save);
            });
        } catch (OptimisticLockingFailureException e) {
            // The same submission ran concurrently: answer with its transition when it used this key.
            ExamSession stored = load(userId, sessionId);
            if (idempotencyKey.equals(stored.module(moduleId).submitKey())) {
                return flow.transition(stored);
            }
            throw new ExamModuleLockedException();
        }
        return flow.transition(session);
    }

    @Override
    public ExamSession abandon(UUID userId, UUID sessionId) {
        ExamSession session = load(userId, sessionId);
        session.abandon();
        tx.run(() -> sessions.save(session));
        return session;
    }

    @Override
    public double timerScale(ExamKind kind) {
        return settings.timerScale(kind);
    }

    private ExamSession load(UUID userId, UUID sessionId) {
        return sessions.find(sessionId)
                .filter(session -> session.userId().equals(userId))
                .orElseThrow(() -> new NotFoundException("No exam session " + sessionId));
    }

    private static Set<UUID> setIds(ExamSession session) {
        Set<UUID> ids = new LinkedHashSet<>();
        for (SessionModule module : session.modules()) {
            Stream.concat(module.plan().stream(), module.candidates().values().stream())
                    .map(ModulePlan::refs)
                    .flatMap(List::stream)
                    .map(ItemRef::itemSetId)
                    .forEach(ids::add);
        }
        return ids;
    }

    private static boolean answered(JsonNode answer) {
        for (JsonNode value : answer) {
            if (!value.isNull() && !(value.isContainer() && value.isEmpty())) {
                return true;
            }
        }
        return answer.isValueNode() && !answer.isNull();
    }
}
