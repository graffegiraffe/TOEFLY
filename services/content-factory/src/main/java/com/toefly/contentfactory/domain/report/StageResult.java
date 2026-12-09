package com.toefly.contentfactory.domain.report;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Result of one stage of an attempt (docs/08 §8.3).
 *
 * @param details JSON-ready values: violations, scores, verdicts
 */
public record StageResult(String stage, boolean passed, Map<String, Object> details) {

    public StageResult {
        // Values may be null (no embeddings, no second solver), so no Map.copyOf.
        details = Collections.unmodifiableMap(new LinkedHashMap<>(details));
    }
}
