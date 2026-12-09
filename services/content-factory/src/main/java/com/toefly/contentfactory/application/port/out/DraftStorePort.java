package com.toefly.contentfactory.application.port.out;

import java.util.Optional;
import java.util.UUID;

/**
 * Drafts of attempts that stopped on an unavailable AI after the generation (docs/12 stage 9, decision 1): the next run
 * of the slot goes on from the kept draft, so a busy solver does not cost another generation.
 */
public interface DraftStorePort {

    void keep(UUID jobId, int slot, int attempt, ItemGeneratorPort.Generated generated);

    /** The draft kept for this attempt of the slot, if any. */
    Optional<ItemGeneratorPort.Generated> kept(UUID jobId, int slot, int attempt);

    void drop(UUID jobId, int slot);
}
