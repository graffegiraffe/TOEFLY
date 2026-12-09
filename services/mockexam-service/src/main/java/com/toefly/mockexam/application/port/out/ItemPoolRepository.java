package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.form.PoolSet;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Projection of the published item sets and of the sets a student already got in an exam (INV-EXM-04). */
public interface ItemPoolRepository {

    /** Stores the set unless a newer version is already there; a republished set becomes visible again. */
    void publish(PoolSet set, @Nullable String cefr);

    void hide(UUID itemSetId);

    /** New difficulties of items of a set version from {@code item-difficulty-recalibrated} (docs/08 §9.4). */
    void recalibrate(UUID itemSetId, int version, double bMean, java.util.Map<UUID, Double> itemB);

    List<PoolSet> available();

    Map<UUID, Instant> seen(UUID userId);

    void markSeen(UUID userId, Collection<UUID> itemSetIds, Instant at);
}
