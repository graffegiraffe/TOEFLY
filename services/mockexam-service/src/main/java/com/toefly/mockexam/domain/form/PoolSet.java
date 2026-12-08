package com.toefly.mockexam.domain.form;

import com.toefly.mockexam.domain.exam.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An APPROVED TOEFL_2026 set of the local {@code item_pool} projection (docs/03 §6.10). */
public record PoolSet(
        UUID itemSetId,
        int version,
        TaskType taskType,
        double bMean,
        int itemCount,
        double estimatedMinutes,
        String topic,
        List<PoolItem> items,
        Instant publishedAt) {

    public PoolSet {
        items = List.copyOf(items);
    }
}
