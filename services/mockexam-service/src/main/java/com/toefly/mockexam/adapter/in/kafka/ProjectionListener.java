package com.toefly.mockexam.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.billing.EntitlementsChangedV1;
import com.toefly.events.content.ItemDifficultyRecalibratedV1;
import com.toefly.events.content.ItemSetHiddenV1;
import com.toefly.events.content.ItemSetPublishedV1;
import com.toefly.mockexam.application.port.in.ExamProjectionUseCase;
import com.toefly.mockexam.application.port.in.ExamProjectionUseCase.PublishedItem;
import com.toefly.mockexam.application.port.in.ExamProjectionUseCase.PublishedSet;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Keeps the item pool and the rights projection of mockexam_db (docs/04 §3.11). */
@Component
public class ProjectionListener {

    private final ProcessedEventGuard guard;
    private final ExamProjectionUseCase projections;

    public ProjectionListener(ProcessedEventGuard guard, ExamProjectionUseCase projections) {
        this.guard = guard;
        this.projections = projections;
    }

    @ToeflyListener(id = "mockexam-item-set-published", topics = "toefly.content.item-set-published.v1")
    void onPublished(ConsumerRecord<String, ItemSetPublishedV1> record) {
        ItemSetPublishedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ProjectionListener.itemSetPublished",
                () -> projections.itemSetPublished(new PublishedSet(
                        event.getItemSetId(),
                        event.getVersion(),
                        event.getTaskType(),
                        event.getExamFormat(),
                        event.getCefr(),
                        event.getDifficultyB(),
                        event.getItemCount(),
                        event.getEstimatedMinutes(),
                        event.getTopic(),
                        event.getOwnerTutorId(),
                        event.getItems().stream()
                                .map(item -> new PublishedItem(item.getItemId(), item.getOrdinal(), item.getB()))
                                .toList(),
                        event.getOccurredAt())));
    }

    @ToeflyListener(id = "mockexam-item-set-hidden", topics = "toefly.content.item-set-hidden.v1")
    void onHidden(ConsumerRecord<String, ItemSetHiddenV1> record) {
        ItemSetHiddenV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record, "ProjectionListener.itemSetHidden", () -> projections.itemSetHidden(event.getItemSetId()));
    }

    @ToeflyListener(
            id = "mockexam-item-difficulty-recalibrated",
            topics = "toefly.content.item-difficulty-recalibrated.v1")
    void onRecalibrated(ConsumerRecord<String, ItemDifficultyRecalibratedV1> record) {
        ItemDifficultyRecalibratedV1 event = record.value();
        if (event == null) {
            return;
        }
        java.util.Map<java.util.UUID, Double> itemB = new java.util.HashMap<>();
        event.getItems().forEach(item -> itemB.put(item.getItemId(), item.getBNew()));
        guard.runOnce(
                record,
                "ProjectionListener.recalibrated",
                () -> projections.itemDifficultyRecalibrated(
                        event.getItemSetId(), event.getVersion(), event.getDifficultyB(), itemB));
    }

    @ToeflyListener(id = "mockexam-entitlements", topics = "toefly.billing.entitlements-changed.v1")
    void onEntitlements(ConsumerRecord<String, EntitlementsChangedV1> record) {
        EntitlementsChangedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ProjectionListener.entitlements",
                () -> projections.entitlementsChanged(
                        event.getUserId(),
                        event.getEntitlements().stream().map(Enum::name).toList(),
                        event.getEntitlementsVersion(),
                        event.getChangedAt()));
    }
}
