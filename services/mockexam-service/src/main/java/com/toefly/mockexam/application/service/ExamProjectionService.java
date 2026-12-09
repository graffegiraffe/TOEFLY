package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.ExamProjectionUseCase;
import com.toefly.mockexam.application.port.out.AccessRepository;
import com.toefly.mockexam.application.port.out.ItemPoolRepository;
import com.toefly.mockexam.domain.exam.TaskType;
import com.toefly.mockexam.domain.form.PoolItem;
import com.toefly.mockexam.domain.form.PoolSet;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ExamProjectionService implements ExamProjectionUseCase {

    static final String EXAM_FORMAT = "TOEFL_2026";

    private final ItemPoolRepository pool;
    private final AccessRepository access;

    public ExamProjectionService(ItemPoolRepository pool, AccessRepository access) {
        this.pool = pool;
        this.access = access;
    }

    @Override
    public void itemSetPublished(PublishedSet set) {
        Optional<TaskType> type = TaskType.parse(set.taskType());
        if (type.isEmpty() || !EXAM_FORMAT.equals(set.examFormat()) || set.ownerTutorId() != null) {
            return;
        }
        List<PoolItem> items = set.items().stream()
                .map(item ->
                        new PoolItem(item.itemId(), item.ordinal(), item.b() == null ? set.difficultyB() : item.b()))
                .toList();
        pool.publish(
                new PoolSet(
                        set.itemSetId(),
                        set.version(),
                        type.get(),
                        set.difficultyB(),
                        set.itemCount(),
                        set.estimatedMinutes(),
                        set.topic(),
                        items,
                        set.publishedAt()),
                set.cefr());
    }

    @Override
    public void itemSetHidden(UUID itemSetId) {
        pool.hide(itemSetId);
    }

    @Override
    public void itemDifficultyRecalibrated(
            UUID itemSetId, int version, double bMean, java.util.Map<UUID, Double> itemB) {
        pool.recalibrate(itemSetId, version, bMean, itemB);
    }

    @Override
    public void entitlementsChanged(UUID userId, List<String> entitlements, long version, Instant changedAt) {
        access.entitlements(userId, entitlements, version, changedAt);
    }
}
