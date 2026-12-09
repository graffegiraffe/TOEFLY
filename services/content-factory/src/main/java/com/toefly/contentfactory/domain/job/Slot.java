package com.toefly.contentfactory.domain.job;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One set of a job. The seed is {@code hash(requestId, slot)} (docs/08 §8.3), every attempt adds its number to it,
 * and the id of the generated set is derived the same way, so a replayed job publishes the same ids.
 *
 * @param feedback violations of the last attempt, given to the generator in the next one
 */
public record Slot(
        int number,
        long seed,
        SlotStatus status,
        int attempts,
        @Nullable UUID itemSetId,
        @Nullable UUID reportId,
        @Nullable String topic,
        @Nullable String feedback,
        boolean fixed) {

    public static final int MAX_ATTEMPTS = 3;

    public static Slot open(UUID requestId, int number) {
        long seed = UUID.nameUUIDFromBytes((requestId + ":" + number).getBytes(StandardCharsets.UTF_8))
                .getMostSignificantBits();
        return new Slot(number, Math.abs(seed % 1_000_000_007L), SlotStatus.PENDING, 0, null, null, null, null, false);
    }

    public static UUID itemSetId(UUID requestId, int number) {
        return UUID.nameUUIDFromBytes(("generated:" + requestId + ":" + number).getBytes(StandardCharsets.UTF_8));
    }

    public long attemptSeed() {
        return seed + attempts;
    }

    public boolean exhausted() {
        return attempts >= MAX_ATTEMPTS;
    }

    /** An attempt failed; the slot fails for good after the third one. */
    public Slot failed(UUID reportId, String feedback, boolean fixRequested) {
        int next = attempts + 1;
        return new Slot(
                number,
                seed,
                next >= MAX_ATTEMPTS ? SlotStatus.FAILED : SlotStatus.PENDING,
                next,
                null,
                reportId,
                topic,
                feedback,
                fixed || fixRequested);
    }

    public Slot rejected(UUID reportId, String reason) {
        return new Slot(number, seed, SlotStatus.REJECTED, attempts + 1, null, reportId, topic, reason, fixed);
    }

    public Slot published(UUID itemSetId, UUID reportId, String topic) {
        return new Slot(number, seed, SlotStatus.PUBLISHED, attempts + 1, itemSetId, reportId, topic, null, fixed);
    }

    public Slot reopened() {
        return status == SlotStatus.PUBLISHED
                ? this
                : new Slot(number, seed, SlotStatus.PENDING, 0, null, reportId, topic, null, false);
    }
}
