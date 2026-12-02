package com.toefly.tutoragent.application.port.out;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Published item sets from content-service for InterviewerAgent (docs/06 §5.9). */
public interface ContentItemSetPort {

    record ItemSetView(UUID id, int version, String taskType, String status, Map<String, Object> payload) {
        public ItemSetView {
            payload = Map.copyOf(payload);
        }
    }

    Optional<ItemSetView> find(UUID itemSetId);
}
