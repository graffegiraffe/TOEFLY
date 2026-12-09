package com.toefly.contentfactory.application.port.out;

import com.toefly.contentfactory.domain.difficulty.DifficultyEstimate;
import com.toefly.contentfactory.domain.draft.AssembledSet;
import com.toefly.contentfactory.domain.job.GenerationOrigin;
import com.toefly.contentfactory.domain.policy.RecommendedStatus;
import com.toefly.contentfactory.domain.task.Cefr;
import java.util.Map;
import java.util.UUID;

/** {@code toefly.content-factory.item-set-generated.v1} through the outbox. */
public interface GeneratedSetPublisherPort {

    /**
     * A set ready for content-service.
     *
     * @param generation the generation block of docs/08 §8.9
     */
    record GeneratedSet(
            UUID requestId,
            UUID jobId,
            int slot,
            GenerationOrigin origin,
            UUID itemSetId,
            AssembledSet set,
            Cefr cefr,
            DifficultyEstimate difficulty,
            RecommendedStatus status,
            String promptVersion,
            String modelId,
            Map<String, Object> generation) {}

    void itemSetGenerated(GeneratedSet set);
}
