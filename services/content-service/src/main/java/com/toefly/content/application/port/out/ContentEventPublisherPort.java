package com.toefly.content.application.port.out;

import com.toefly.content.domain.catalog.ItemSet;
import java.time.Instant;
import java.util.List;

public interface ContentEventPublisherPort {

    void itemSetPublished(ItemSet itemSet, List<ItemSetStorePort.ItemRow> items, Instant now);

    /** A published set that was generated for a {@code generation-requested} command (docs/05 §8.5.9). */
    default void itemSetPublished(
            ItemSet itemSet,
            List<ItemSetStorePort.ItemRow> items,
            java.util.@org.jspecify.annotations.Nullable UUID generationRequestId,
            Instant now) {
        itemSetPublished(itemSet, items, now);
    }

    /** One changed item of {@code item-difficulty-recalibrated}. */
    record Recalibrated(java.util.UUID itemId, int ordinal, double bOld, double bNew, int sampleSize) {}

    void itemDifficultyRecalibrated(ItemSet itemSet, List<Recalibrated> items, Instant now);

    void itemSetHidden(ItemSet itemSet, Instant now);
}
