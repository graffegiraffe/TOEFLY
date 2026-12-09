package com.toefly.content.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.content.application.port.in.StoreGeneratedSetUseCase;
import com.toefly.content.application.port.in.StoreGeneratedSetUseCase.GeneratedItem;
import com.toefly.content.application.port.in.StoreGeneratedSetUseCase.GeneratedSet;
import com.toefly.content.domain.catalog.TaskType;
import com.toefly.events.contentfactory.ItemSetGeneratedV1;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Stores the sets content-factory generated (docs/08 §8.8, docs/05 §8.5.9). */
@Component
public class GenerationEventsListener {

    static final String CONSUMER = "GenerationEventsListener.store";

    private final ProcessedEventGuard guard;
    private final StoreGeneratedSetUseCase store;
    private final JsonMapper json;

    public GenerationEventsListener(ProcessedEventGuard guard, StoreGeneratedSetUseCase store, JsonMapper json) {
        this.guard = guard;
        this.store = store;
        this.json = json;
    }

    @ToeflyListener(id = "content-item-set-generated", topics = "toefly.content-factory.item-set-generated.v1")
    void onGenerated(ConsumerRecord<String, ItemSetGeneratedV1> record) {
        ItemSetGeneratedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(record, CONSUMER, () -> store.store(set(event)));
    }

    GeneratedSet set(ItemSetGeneratedV1 e) {
        JsonNode payload = json.readTree(e.getPayload());
        JsonNode items = payload.path("items");
        List<GeneratedItem> generated = e.getItems().stream()
                .map(i -> new GeneratedItem(
                        i.getOrdinal(),
                        i.getSubskill(),
                        i.getB(),
                        items.path(i.getOrdinal() - 1).path("maxScore").asInt(1)))
                .toList();
        StringBuilder text = new StringBuilder();
        collect(payload, text);
        return new GeneratedSet(
                e.getItemSetId(),
                e.getRequestId(),
                e.getJobId(),
                TaskType.valueOf(e.getTaskType()),
                e.getCefr(),
                e.getTopic(),
                e.getDomain(),
                List.copyOf(e.getSkills()),
                json.writeValueAsString(payload),
                generated,
                e.getDifficultyB(),
                e.getRecommendedStatus(),
                e.getPromptVersion(),
                e.getModelId(),
                e.getGeneration(),
                audioSeconds(payload),
                text.toString().strip(),
                e.getOccurredAt());
    }

    /** Length of the stimulus audio, or of all item clips (Listen and Choose a Response). */
    static double audioSeconds(JsonNode payload) {
        double stimulus =
                payload.path("stimulus").path("audio").path("durationSeconds").asDouble(0);
        if (stimulus > 0) {
            return stimulus;
        }
        double sum = 0;
        for (JsonNode item : payload.path("items")) {
            sum += item.path("audio").path("durationSeconds").asDouble(0);
        }
        return sum;
    }

    /** The strings of the payload in document order, as the seed import builds the search text. */
    static void collect(JsonNode node, StringBuilder out) {
        if (node.isString()) {
            out.append(node.asString()).append(' ');
        } else if (node.isObject() || node.isArray()) {
            node.forEach(child -> collect(child, out));
        }
    }
}
