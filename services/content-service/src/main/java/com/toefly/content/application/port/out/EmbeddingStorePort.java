package com.toefly.content.application.port.out;

import java.util.List;
import java.util.UUID;

public interface EmbeddingStorePort {

    record Pending(UUID itemSetId, String text) {}

    List<Pending> pending(int limit);

    void save(UUID itemSetId, int chunkNo, String content, float[] embedding);

    /** The first chunk embedding of each set that has one (diversity of few-shot examples, docs/08 §8.5). */
    java.util.Map<UUID, float[]> vectors(java.util.Collection<UUID> itemSetIds);
}
