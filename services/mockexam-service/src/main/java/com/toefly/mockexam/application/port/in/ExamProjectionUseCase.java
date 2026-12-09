package com.toefly.mockexam.application.port.in;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Local projections of the item bank and of the student's rights (docs/04 §3.11). */
public interface ExamProjectionUseCase {

    /** Adds an APPROVED TOEFL_2026 set without a tutor owner to the exam pool; other sets are ignored. */
    void itemSetPublished(PublishedSet set);

    void itemSetHidden(UUID itemSetId);

    /** The difficulty learners measured replaces the starting one in the pool (docs/12 stage 9, decision 4). */
    void itemDifficultyRecalibrated(UUID itemSetId, int version, double bMean, java.util.Map<UUID, Double> itemB);

    void entitlementsChanged(UUID userId, List<String> entitlements, long version, Instant changedAt);

    record PublishedSet(
            UUID itemSetId,
            int version,
            String taskType,
            String examFormat,
            @Nullable String cefr,
            double difficultyB,
            int itemCount,
            double estimatedMinutes,
            String topic,
            @Nullable UUID ownerTutorId,
            List<PublishedItem> items,
            Instant publishedAt) {}

    record PublishedItem(UUID itemId, int ordinal, @Nullable Double b) {}
}
