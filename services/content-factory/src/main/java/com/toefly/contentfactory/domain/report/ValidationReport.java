package com.toefly.contentfactory.domain.report;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Report of one attempt of a slot (docs/03 §6.4): the stages it went through, the solver agreement, the difficulty
 * estimate and the verdict; the draft and the payload stay with it for the review screen.
 */
public record ValidationReport(
        UUID id,
        UUID jobId,
        int slot,
        int attempt,
        List<StageResult> stages,
        @Nullable Double solverAgreement,
        @Nullable Double difficultyB,
        String difficultyBasis,
        ReportVerdict verdict,
        @Nullable String recommendedStatus,
        @Nullable String model,
        Map<String, Object> draft,
        Map<String, Object> payload,
        Instant createdAt) {

    public ValidationReport {
        stages = List.copyOf(stages);
    }
}
