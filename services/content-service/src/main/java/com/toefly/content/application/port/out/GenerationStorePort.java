package com.toefly.content.application.port.out;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** {@code item_set_generation}: provenance data of GENERATED sets. */
public interface GenerationStorePort {

    record Generation(UUID itemSetId, UUID requestId, UUID jobId, String generationJson) {}

    void save(Generation generation, String promptVersion, String modelId, String recommendedStatus, Instant now);

    Optional<Generation> find(UUID itemSetId);
}
