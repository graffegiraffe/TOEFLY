package com.toefly.mockexam.domain.session;

import com.toefly.mockexam.domain.exam.ModuleLevel;
import com.toefly.mockexam.domain.exam.ModuleStage;
import com.toefly.mockexam.domain.exam.Section;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A module of a session. The ADAPTIVE module of Reading and Listening holds both candidate plans (LOWER and UPPER,
 * assembled with the router, docs/03 §9.2) until the router picks one; then {@code level} and {@code plan} are set.
 */
public final class SessionModule {

    /** Answers are accepted up to two seconds after the deadline, as in practice-service (INV-ATT-02). */
    public static final Duration GRACE = Duration.ofSeconds(2);

    private final UUID id;
    private final int position;
    private final Section section;
    private final ModuleStage stage;
    private @Nullable ModuleLevel level;
    private final Map<ModuleLevel, ModulePlan> candidates;
    private @Nullable ModulePlan plan;
    private ModuleStatus status;
    private @Nullable Instant startedAt;
    private @Nullable Instant deadlineAt;
    private @Nullable Instant submittedAt;
    private List<ItemResult> results;
    private List<UUID> submissionIds;
    private @Nullable UUID submitKey;

    public SessionModule(
            UUID id,
            int position,
            Section section,
            ModuleStage stage,
            @Nullable ModuleLevel level,
            Map<ModuleLevel, ModulePlan> candidates,
            @Nullable ModulePlan plan,
            ModuleStatus status,
            @Nullable Instant startedAt,
            @Nullable Instant deadlineAt,
            @Nullable Instant submittedAt,
            List<ItemResult> results,
            List<UUID> submissionIds,
            @Nullable UUID submitKey) {
        this.id = id;
        this.position = position;
        this.section = section;
        this.stage = stage;
        this.level = level;
        this.candidates = candidates.isEmpty() ? Map.of() : new EnumMap<>(candidates);
        this.plan = plan;
        this.status = status;
        this.startedAt = startedAt;
        this.deadlineAt = deadlineAt;
        this.submittedAt = submittedAt;
        this.results = List.copyOf(results);
        this.submissionIds = List.copyOf(submissionIds);
        this.submitKey = submitKey;
    }

    static SessionModule fixed(UUID id, int position, Section section, @Nullable ModuleLevel level, ModulePlan plan) {
        return new SessionModule(
                id,
                position,
                section,
                ModuleStage.of(level),
                level,
                Map.of(),
                plan,
                ModuleStatus.PENDING,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null);
    }

    static SessionModule adaptive(UUID id, int position, Section section, Map<ModuleLevel, ModulePlan> candidates) {
        return new SessionModule(
                id,
                position,
                section,
                ModuleStage.ADAPTIVE,
                null,
                candidates,
                null,
                ModuleStatus.PENDING,
                null,
                null,
                null,
                List.of(),
                List.of(),
                null);
    }

    void start(Instant now, double timerScale) {
        ModulePlan current = requirePlan();
        status = ModuleStatus.IN_PROGRESS;
        startedAt = now;
        deadlineAt = now.plusSeconds(current.effectiveSeconds(timerScale));
    }

    void submit(Instant now, List<ItemResult> results, List<UUID> submissionIds, @Nullable UUID key) {
        status = ModuleStatus.SUBMITTED;
        submittedAt = now;
        this.results = List.copyOf(results);
        this.submissionIds = List.copyOf(submissionIds);
        this.submitKey = key;
    }

    /** The router decided (INV-EXM-03): the module becomes LOWER or UPPER once. */
    void route(ModuleLevel chosen) {
        if (level != null) {
            return;
        }
        level = chosen;
        plan = candidates.get(chosen);
    }

    public boolean expired(Instant now) {
        return status == ModuleStatus.IN_PROGRESS && deadlineAt != null && !now.isBefore(deadlineAt);
    }

    public boolean answerable(Instant now) {
        return status == ModuleStatus.IN_PROGRESS && deadlineAt != null && !now.isAfter(deadlineAt.plus(GRACE));
    }

    public int correct() {
        return (int) results.stream().filter(ItemResult::correct).count();
    }

    public int scoredItems() {
        return results.size();
    }

    /** Time limit shown to the learner; before routing the longer of the two candidates. */
    public int timeLimitSeconds(double timerScale) {
        if (startedAt != null && deadlineAt != null) {
            return (int) Math.max(1, Duration.between(startedAt, deadlineAt).toSeconds());
        }
        return plan().map(p -> p.effectiveSeconds(timerScale))
                .orElseGet(() -> candidates.values().stream()
                        .mapToInt(p -> p.effectiveSeconds(timerScale))
                        .max()
                        .orElse(1));
    }

    public Optional<ModulePlan> plan() {
        return Optional.ofNullable(plan);
    }

    ModulePlan requirePlan() {
        if (plan == null) {
            throw new IllegalStateException("The adaptive module is not routed yet");
        }
        return plan;
    }

    public UUID id() {
        return id;
    }

    public int position() {
        return position;
    }

    public Section section() {
        return section;
    }

    public ModuleStage stage() {
        return stage;
    }

    public @Nullable ModuleLevel level() {
        return level;
    }

    public Map<ModuleLevel, ModulePlan> candidates() {
        return candidates;
    }

    public ModuleStatus status() {
        return status;
    }

    public @Nullable Instant startedAt() {
        return startedAt;
    }

    public @Nullable Instant deadlineAt() {
        return deadlineAt;
    }

    public @Nullable Instant submittedAt() {
        return submittedAt;
    }

    public List<ItemResult> results() {
        return results;
    }

    public List<UUID> submissionIds() {
        return submissionIds;
    }

    public @Nullable UUID submitKey() {
        return submitKey;
    }
}
