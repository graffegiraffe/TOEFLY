package com.toefly.contentfactory.adapter.out.messaging;

import com.toefly.common.outbox.IntegrationEvent;
import com.toefly.common.outbox.IntegrationEventPublisher;
import com.toefly.contentfactory.application.port.out.GeneratedSetPublisherPort;
import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.events.contentfactory.GeneratedItem;
import com.toefly.events.contentfactory.GenerationOrigin;
import com.toefly.events.contentfactory.ItemSetGeneratedV1;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** {@code toefly.content-factory.item-set-generated.v1} through the transactional outbox (docs/05 §8.5.9). */
@Component
public class OutboxGeneratedSetPublisherAdapter implements GeneratedSetPublisherPort {

    static final String ITEM_SET_GENERATED = "toefly.content-factory.item-set-generated.v1";

    private final IntegrationEventPublisher publisher;
    private final JsonMapper json;
    private final Clock clock;

    public OutboxGeneratedSetPublisherAdapter(IntegrationEventPublisher publisher, JsonMapper json, Clock clock) {
        this.publisher = publisher;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void itemSetGenerated(GeneratedSet out) {
        UUID eventId = UUID.randomUUID();
        Instant now = clock.instant();
        AssembledSet set = out.set();
        ItemSetGeneratedV1 payload = ItemSetGeneratedV1.newBuilder()
                .setEventId(eventId)
                .setOccurredAt(now)
                .setUserId(null)
                .setCorrelationId(out.requestId())
                .setCausationId(null)
                .setRequestId(out.requestId())
                .setJobId(out.jobId())
                .setSlot(out.slot())
                .setOrigin(GenerationOrigin.valueOf(out.origin().name()))
                .setItemSetId(out.itemSetId())
                .setTaskType(set.taskType().name())
                .setSection(set.taskType().section().name())
                .setExamFormat("TOEFL_2026")
                .setCefr(out.cefr().name())
                .setTopic(set.topic())
                .setDomain(set.domain())
                .setSkills(set.skills())
                .setPayload(json.writeValueAsString(set.payload()))
                .setItems(set.items().stream()
                        .map(item -> GeneratedItem.newBuilder()
                                .setOrdinal(item.ordinal())
                                .setSubskill(item.subskill())
                                .setB(out.difficulty().itemB().get(item.ordinal()))
                                .build())
                        .toList())
                .setDifficultyB(out.difficulty().meanB())
                .setRecommendedStatus(out.status().name())
                .setPromptVersion(out.promptVersion())
                .setModelId(out.modelId())
                .setGeneration(json.writeValueAsString(out.generation()))
                .build();
        publisher.publish(new IntegrationEvent(
                eventId,
                ITEM_SET_GENERATED,
                "ItemSet",
                out.itemSetId().toString(),
                out.requestId().toString(),
                "item-sets/" + out.itemSetId(),
                now,
                null,
                out.requestId(),
                null,
                payload));
    }
}
