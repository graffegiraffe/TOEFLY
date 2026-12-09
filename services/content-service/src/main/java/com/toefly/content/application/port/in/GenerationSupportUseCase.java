package com.toefly.content.application.port.in;

import com.toefly.content.domain.catalog.ItemSet;
import com.toefly.content.domain.catalog.Provenance;
import com.toefly.content.domain.catalog.TaskType;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** What content-factory asks the bank (docs/08 §8.5, §8.7). */
public interface GenerationSupportUseCase {

    record Nearest(UUID itemSetId, Provenance provenance, double cosine) {}

    record Similarity(
            @Nullable Double maxCosine, List<Nearest> nearest, double maxNgramOverlap, int longestCommonRunWords) {

        public Similarity {
            nearest = List.copyOf(nearest);
        }
    }

    /** Real sets of the type for few-shot prompts, best first. */
    List<ItemSet> examples(
            TaskType type, @Nullable Double targetB, @Nullable String topic, int limit, List<UUID> exclude);

    Similarity similarity(TaskType type, String text, List<UUID> exclude);
}
