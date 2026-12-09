package com.toefly.content.application.port.in;

import com.toefly.content.domain.catalog.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Stores a set of {@code item-set-generated} with its recommended status (docs/08 §8.8). */
public interface StoreGeneratedSetUseCase {

    /** An item; {@code b} is null for open tasks, {@code maxScore} is 1 for closed items. */
    record GeneratedItem(
            int ordinal,
            @Nullable String subskill,
            @Nullable Double b,
            int maxScore) {}

    /**
     * The event as content-service needs it.
     *
     * @param payload JSON of the set by the schema of its task type
     * @param generation JSON of the generation block (docs/08 §8.9)
     * @param audioSeconds estimated length of the stimulus audio (Listening), 0 otherwise
     * @param searchText the strings of the payload for full-text search
     */
    record GeneratedSet(
            UUID itemSetId,
            UUID requestId,
            UUID jobId,
            TaskType taskType,
            @Nullable String cefr,
            String topic,
            @Nullable String domain,
            List<String> skills,
            String payload,
            List<GeneratedItem> items,
            double difficultyB,
            String recommendedStatus,
            String promptVersion,
            String modelId,
            String generation,
            double audioSeconds,
            String searchText,
            Instant occurredAt) {

        public GeneratedSet {
            skills = List.copyOf(skills);
            items = List.copyOf(items);
        }
    }

    /** Idempotent by {@code itemSetId}: a repeated event leaves the stored set as it is. */
    void store(GeneratedSet set);

    /** The generation block of a GENERATED set for the review screen (docs/08 §8.9), as JSON. */
    java.util.Optional<String> generation(UUID itemSetId);
}
