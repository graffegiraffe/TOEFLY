package com.toefly.speech.application.port.out;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Speaking payloads from {@code GET /internal/v1/item-sets/{id}} (ADR-0036). */
public interface ContentItemSetPort {

    record ItemSetView(UUID id, int version, String taskType, Map<String, Object> payload) {}

    Optional<ItemSetView> find(UUID itemSetId);
}
