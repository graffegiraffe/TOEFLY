package com.toefly.assessment.application.port.out;

import java.util.UUID;

/** One {@code REPEAT_MEANING_CHECK} call for Listen and Repeat (docs/06 §5.5.2). */
public record MeaningCheckRequest(UUID userId, String referenceText, String hypothesisText, String idempotencyKey) {}
