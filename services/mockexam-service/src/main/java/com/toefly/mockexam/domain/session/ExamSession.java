package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.NameUuids;
import com.toefly.mockexam.domain.exam.Section;
import com.toefly.mockexam.domain.form.AssembledForm;
import com.toefly.mockexam.domain.form.AssembledModule;
import com.toefly.mockexam.domain.form.ExamForm;
import com.toefly.mockexam.domain.scoring.Router;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A diagnostic or mock exam of one learner (docs/03 §6.10, §9.5): modules in the fixed order Reading → Listening →
 * Writing → Speaking (INV-EXM-01), a server deadline per module (INV-EXM-02) and the router decided once
 * (INV-EXM-03).
 */
public final class ExamSession {

    /** A session that is not finished within this time is abandoned (AC-12.02.4, AC-03.01.6). */
    public static final Duration MAX_DURATION = Duration.ofHours(24);

    private final UUID id;
    private final UUID userId;
    private final UUID formId;
    private final ExamKind kind;
    private ExamSessionStatus status;
    private final @Nullable UUID weekTaskId;
    private final Instant startedAt;
    private @Nullable Instant completedAt;
    private final Map<Section, ModuleLevel> routing;
    private final BigDecimal routerThreshold;
    private final double lowerPathMaxBand;
    private boolean speakingSkipped;
    private final UUID startKey;
    private final List<SessionModule> modules;
    private final AssemblyReport report;
    private final int version;

    /** Repeated sets and warnings of the form assembly (INV-EXM-04, docs/12 phase 7 decision 2). */
    public record AssemblyReport(List<UUID> repeats, List<String> warnings) {
        public AssemblyReport {
            repeats = List.copyOf(repeats);
            warnings = List.copyOf(warnings);
        }
    }

    public ExamSession(
            UUID id,
            UUID userId,
            UUID formId,
            ExamKind kind,
            ExamSessionStatus status,
            @Nullable UUID weekTaskId,
            Instant startedAt,
            @Nullable Instant completedAt,
            Map<Section, ModuleLevel> routing,
            BigDecimal routerThreshold,
            double lowerPathMaxBand,
            boolean speakingSkipped,
            UUID startKey,
            List<SessionModule> modules,
            AssemblyReport report,
            int version) {
        this.id = id;
        this.userId = userId;
        this.formId = formId;
        this.kind = kind;
        this.status = status;
        this.weekTaskId = weekTaskId;
        this.startedAt = startedAt;
        this.completedAt = completedAt;
        this.routing = routing.isEmpty() ? new EnumMap<>(Section.class) : new EnumMap<>(routing);
        this.routerThreshold = routerThreshold;
        this.lowerPathMaxBand = lowerPathMaxBand;
        this.speakingSkipped = speakingSkipped;
        this.startKey = startKey;
        this.modules = List.copyOf(modules);
        this.report = report;
        this.version = version;
    }

    /** Creates the session from an assembled form and starts the first Reading module. */
    public static ExamSession start(
            UUID id,
            UUID userId,
            ExamForm form,
            AssembledForm assembled,
            @Nullable UUID weekTaskId,
            UUID startKey,
            Instant now,
            double timerScale) {
        List<SessionModule> modules = new ArrayList<>();
        Map<Section, Map<ModuleLevel, ModulePlan>> adaptive = new EnumMap<>(Section.class);
        int position = 0;
        for (Section section : Section.values()) {
            for (AssembledModule module : assembled.modules()) {
                if (module.definition().section() != section) {
                    continue;
                }
                @Nullable ModuleLevel level = module.definition().level();
                if (level == ModuleLevel.LOWER || level == ModuleLevel.UPPER) {
                    adaptive.computeIfAbsent(section, key -> new EnumMap<>(ModuleLevel.class))
                            .put(level, ModulePlan.of(module));
                } else {
                    modules.add(SessionModule.fixed(
                            moduleId(id, position), position++, section, level, ModulePlan.of(module)));
                }
            }
            Map<ModuleLevel, ModulePlan> candidates = adaptive.get(section);
            if (candidates != null) {
                modules.add(SessionModule.adaptive(moduleId(id, position), position++, section, candidates));
            }
        }
        if (modules.isEmpty()) {
            throw new IllegalArgumentException("A form without modules");
        }
        modules.getFirst().start(now, timerScale);
        return new ExamSession(
                id,
                userId,
                form.id(),
                form.kind(),
                ExamSessionStatus.IN_PROGRESS,
                weekTaskId,
                now,
                null,
                Map.of(),
                form.routerThreshold(),
                form.lowerPathMaxBand(),
                false,
                startKey,
                modules,
                new AssemblyReport(assembled.repeats(), assembled.warnings()),
                0);
    }

    static UUID moduleId(UUID sessionId, int position) {
        return NameUuids.of("toefly:mockexam:exam-session-module:" + sessionId + ":" + position);
    }

    // ---- commands ----

    /**
     * Submits the current module with the scored items of its attempts and the submissions of its productions, routes
     * after a router and starts the next module.
     *
     * @return {@code true} when this is a repeat of the submission with the same {@code key}: nothing changes
     */
    public boolean submitModule(
            UUID moduleId,
            List<ItemResult> results,
            List<UUID> submissionIds,
            boolean skipSpeaking,
            @Nullable UUID key,
            Instant now,
            double timerScale) {
        SessionModule module = module(moduleId);
        if (module.status() == ModuleStatus.SUBMITTED && key != null && key.equals(module.submitKey())) {
            return true;
        }
        requireOpen();
        if (current().filter(c -> c.id().equals(moduleId)).isEmpty()) {
            throw new ExamModuleLockedException();
        }
        if (skipSpeaking && (kind != ExamKind.DIAGNOSTIC || module.section() != Section.SPEAKING)) {
            throw new SpeakingSkipNotAllowedException();
        }
        module.submit(now, results, submissionIds, key);
        if (module.stage() == ModuleStage.ROUTER) {
            ModuleLevel level = Router.route(module.correct(), module.scoredItems(), routerThreshold);
            routing.putIfAbsent(module.section(), level);
            modules.stream()
                    .filter(m -> m.section() == module.section() && m.stage() == ModuleStage.ADAPTIVE)
                    .forEach(m -> m.route(routing.get(module.section())));
        }
        if (skipSpeaking) {
            speakingSkipped = true;
        }
        modules.stream()
                .filter(m -> m.status() == ModuleStatus.PENDING)
                .findFirst()
                .ifPresent(next -> next.start(now, timerScale));
        return false;
    }

    /** Once every module is submitted: COMPLETED when nothing is pending, otherwise AWAITING_EVALUATION (§9.5). */
    public void settle(boolean resultFinal, Instant now) {
        if (!allSubmitted() || status == ExamSessionStatus.COMPLETED || status == ExamSessionStatus.ABANDONED) {
            return;
        }
        if (resultFinal) {
            status = ExamSessionStatus.COMPLETED;
            completedAt = now;
        } else {
            status = ExamSessionStatus.AWAITING_EVALUATION;
        }
    }

    /** «Exit exam» (AC-12.02.5) or 24 hours without completion (AC-12.02.4). */
    public void abandon() {
        requireOpen();
        status = ExamSessionStatus.ABANDONED;
    }

    // ---- queries ----

    public void requireOpen() {
        if (status != ExamSessionStatus.IN_PROGRESS) {
            throw new ExamSessionClosedException();
        }
    }

    /** The module answers go to: open session, current module and before its deadline (INV-EXM-02). */
    public SessionModule requireAnswerable(UUID moduleId, Instant now) {
        SessionModule module = module(moduleId);
        requireOpen();
        if (current().filter(c -> c.id().equals(moduleId)).isEmpty()) {
            throw new ExamModuleLockedException();
        }
        if (!module.answerable(now)) {
            throw new AttemptTimeExpiredException();
        }
        return module;
    }

    public Optional<SessionModule> current() {
        if (status != ExamSessionStatus.IN_PROGRESS) {
            return Optional.empty();
        }
        return modules.stream()
                .filter(m -> m.status() == ModuleStatus.IN_PROGRESS)
                .findFirst();
    }

    public SessionModule module(UUID moduleId) {
        return modules.stream()
                .filter(m -> m.id().equals(moduleId))
                .findFirst()
                .orElseThrow(() -> new ModuleNotFoundException(moduleId));
    }

    public boolean allSubmitted() {
        return modules.stream().allMatch(m -> m.status() == ModuleStatus.SUBMITTED);
    }

    public boolean stale(Instant now) {
        return status == ExamSessionStatus.IN_PROGRESS && !now.isBefore(startedAt.plus(MAX_DURATION));
    }

    public Optional<SessionModule> expiredModule(Instant now) {
        return current().filter(m -> m.expired(now));
    }

    public Optional<Section> currentSection() {
        return current().map(SessionModule::section);
    }

    public UUID id() {
        return id;
    }

    public UUID userId() {
        return userId;
    }

    public UUID formId() {
        return formId;
    }

    public ExamKind kind() {
        return kind;
    }

    public ExamSessionStatus status() {
        return status;
    }

    public @Nullable UUID weekTaskId() {
        return weekTaskId;
    }

    public Instant startedAt() {
        return startedAt;
    }

    public @Nullable Instant completedAt() {
        return completedAt;
    }

    public Map<Section, ModuleLevel> routing() {
        return Map.copyOf(routing);
    }

    public BigDecimal routerThreshold() {
        return routerThreshold;
    }

    public double lowerPathMaxBand() {
        return lowerPathMaxBand;
    }

    public boolean speakingSkipped() {
        return speakingSkipped;
    }

    public UUID startKey() {
        return startKey;
    }

    public List<SessionModule> modules() {
        return modules;
    }

    public AssemblyReport report() {
        return report;
    }

    public int version() {
        return version;
    }
}
