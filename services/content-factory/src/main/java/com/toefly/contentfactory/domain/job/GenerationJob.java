package com.toefly.contentfactory.domain.job;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Generation of {@code count} sets for one request (docs/03 §6.4). INV-FAC-02: one job per {@code requestId}.
 * INV-FAC-03: at most three attempts per slot. Slots are worked one at a time; the job ends {@code COMPLETED} when
 * every slot is published, {@code PARTIAL} when some are, {@code FAILED} when none is or the AI stayed unavailable
 * for a day.
 *
 * @param nextRunAt when the worker may take the job again (later after an unavailable AI)
 * @param unavailableSince first failed call of a run of AI outages
 */
public record GenerationJob(
        UUID id,
        GenerationRequest request,
        GenerationJobStatus status,
        List<Slot> slots,
        @Nullable String promptVersion,
        @Nullable String modelId,
        @Nullable String lastError,
        Instant createdAt,
        Instant updatedAt,
        Instant nextRunAt,
        @Nullable Instant unavailableSince,
        @Nullable Instant finishedAt) {

    public static final Duration UNAVAILABLE_LIMIT = Duration.ofHours(24);

    public GenerationJob {
        slots = List.copyOf(slots);
    }

    public static GenerationJob accept(UUID id, GenerationRequest request, Instant now) {
        List<Slot> slots = new ArrayList<>();
        for (int i = 1; i <= request.count(); i++) {
            slots.add(Slot.open(request.requestId(), i));
        }
        return new GenerationJob(
                id, request, GenerationJobStatus.ACCEPTED, slots, null, null, null, now, now, now, null, null);
    }

    public Optional<Slot> nextSlot() {
        return slots.stream().filter(slot -> slot.status().open()).findFirst();
    }

    public GenerationJob inStage(GenerationJobStatus stage, Instant now) {
        return new GenerationJob(
                id,
                request,
                stage,
                slots,
                promptVersion,
                modelId,
                lastError,
                createdAt,
                now,
                nextRunAt,
                unavailableSince,
                finishedAt);
    }

    /** Stores a slot after an attempt and closes the job when no slot is open. */
    public GenerationJob withSlot(Slot slot, @Nullable String prompt, @Nullable String model, Instant now) {
        List<Slot> next = new ArrayList<>(slots);
        next.replaceAll(s -> s.number() == slot.number() ? slot : s);
        GenerationJob job = new GenerationJob(
                id,
                request,
                status,
                next,
                prompt == null ? promptVersion : prompt,
                model == null ? modelId : model,
                slot.feedback(),
                createdAt,
                now,
                now,
                null,
                null);
        return job.nextSlot().isPresent() ? job.inStage(GenerationJobStatus.PLANNING, now) : job.finish(now);
    }

    GenerationJob finish(Instant now) {
        long published =
                slots.stream().filter(s -> s.status() == SlotStatus.PUBLISHED).count();
        GenerationJobStatus end = published == slots.size()
                ? GenerationJobStatus.COMPLETED
                : published > 0 ? GenerationJobStatus.PARTIAL : GenerationJobStatus.FAILED;
        return new GenerationJob(
                id, request, end, slots, promptVersion, modelId, lastError, createdAt, now, now, null, now);
    }

    /**
     * The AI or content-service did not answer: no attempt is spent, the job waits; after a day of outages it fails
     * (docs/03 §6.4).
     */
    public GenerationJob postponed(String error, Instant until, Instant now) {
        Instant since = unavailableSince == null ? now : unavailableSince;
        if (Duration.between(since, now).compareTo(UNAVAILABLE_LIMIT) >= 0) {
            List<Slot> failed = slots.stream()
                    .map(s -> s.status().open()
                            ? new Slot(
                                    s.number(),
                                    s.seed(),
                                    SlotStatus.FAILED,
                                    s.attempts(),
                                    null,
                                    s.reportId(),
                                    s.topic(),
                                    error,
                                    s.fixed())
                            : s)
                    .toList();
            return new GenerationJob(
                            id,
                            request,
                            status,
                            failed,
                            promptVersion,
                            modelId,
                            error,
                            createdAt,
                            now,
                            now,
                            since,
                            null)
                    .finish(now);
        }
        return new GenerationJob(
                id, request, status, slots, promptVersion, modelId, error, createdAt, now, until, since, finishedAt);
    }

    public GenerationJob retried(Instant now) {
        if (status != GenerationJobStatus.FAILED && status != GenerationJobStatus.PARTIAL) {
            throw new JobNotRetryableException(id, status);
        }
        return new GenerationJob(
                id,
                request,
                GenerationJobStatus.ACCEPTED,
                slots.stream().map(Slot::reopened).toList(),
                promptVersion,
                modelId,
                null,
                createdAt,
                now,
                now,
                null,
                null);
    }

    public long published() {
        return slots.stream().filter(s -> s.status() == SlotStatus.PUBLISHED).count();
    }
}
