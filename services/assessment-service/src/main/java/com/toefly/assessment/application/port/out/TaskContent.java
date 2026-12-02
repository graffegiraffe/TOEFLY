package com.toefly.assessment.application.port.out;

import com.toefly.assessment.domain.submission.ModelAnswer;
import com.toefly.assessment.domain.submission.TaskType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What content-service returns for a Writing or Speaking set: the Writing prompt and allow-list, or the ordered
 * Speaking items with their stable {@code itemId}s from the content item table.
 */
public record TaskContent(
        UUID itemSetId,
        int itemSetVersion,
        TaskType taskType,
        String promptText,
        List<String> sourceTexts,
        List<String> allowList,
        int bulletCount,
        int minWords,
        int timeLimitSeconds,
        @Nullable String modelAnswer,
        @Nullable String modelAnswerSource,
        List<Item> items) {

    /** One item of a Speaking set (or the single Writing pseudo-item when stamped). */
    public record Item(
            UUID itemId, int ordinal, String text, @Nullable String modelAnswer) {}

    public TaskContent {
        sourceTexts = List.copyOf(sourceTexts);
        allowList = List.copyOf(allowList);
        items = List.copyOf(items);
    }

    /** The model answer of a Writing task, or null if it has none. */
    public @Nullable ModelAnswer model() {
        if (!taskType.writing()) {
            return null;
        }
        return modelAnswer == null || modelAnswer.isBlank() ? null : new ModelAnswer(modelAnswer, modelAnswerSource);
    }

    public Optional<Item> item(UUID itemId) {
        return items.stream().filter(item -> item.itemId().equals(itemId)).findFirst();
    }

    /**
     * Reference sentences for {@code LISTEN_AND_REPEAT}, aligned with the given spoken responses (same order as
     * {@code recordingIds}). Interview and Writing yield an empty list.
     */
    public List<String> referenceTexts(List<UUID> itemIdsInOrder) {
        if (taskType != TaskType.LISTEN_AND_REPEAT) {
            return List.of();
        }
        return itemIdsInOrder.stream()
                .map(id -> item(id).map(Item::text).orElse(""))
                .toList();
    }
}
