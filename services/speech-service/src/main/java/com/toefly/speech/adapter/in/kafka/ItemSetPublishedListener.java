package com.toefly.speech.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.content.ItemSetPublishedV1;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import com.toefly.speech.domain.synthesis.ItemSetScript;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Speaks a published Speaking set and publishes {@code audio-synthesized} for each clip (ADR-0036). */
@Component
public class ItemSetPublishedListener {

    static final String CONSUMER = "ItemSetPublishedListener.speaking";

    private final ProcessedEventGuard guard;
    private final SynthesizeSpeechUseCase synthesis;

    public ItemSetPublishedListener(ProcessedEventGuard guard, SynthesizeSpeechUseCase synthesis) {
        this.guard = guard;
        this.synthesis = synthesis;
    }

    @ToeflyListener(
            id = "speech-item-set-published",
            topics = "toefly.content.item-set-published.v1",
            groupId = "speech-synthesis-workers")
    void onPublished(ConsumerRecord<String, ItemSetPublishedV1> record) {
        ItemSetPublishedV1 event = record.value();
        if (event == null || !ItemSetScript.TASK_TYPES.contains(event.getTaskType())) {
            return;
        }
        synthesis.synthesizeItemSet(
                event.getItemSetId(),
                Cause.of(event.getCorrelationId(), event.getEventId()),
                effect -> guard.runOnce(record, CONSUMER, effect));
    }
}
