package com.toefly.contentfactory.domain.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ValidationReportTest {

    @Test
    @DisplayName("stage details keep null values (no embeddings, no second solver) and cannot be changed")
    void stageDetails() {
        Map<String, Object> details = new HashMap<>();
        details.put("maxCosine", null);
        details.put("maxNgramOverlap", 0.0);

        StageResult stage = new StageResult("DEDUP", true, details);
        details.put("later", 1);

        assertThat(stage.details()).containsEntry("maxCosine", null).doesNotContainKey("later");
        assertThatThrownBy(() -> stage.details().put("x", 1)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void reportCopiesItsStages() {
        List<StageResult> stages = new ArrayList<>(List.of(new StageResult("PLANNING", true, Map.of("seed", 7))));
        ValidationReport report = new ValidationReport(
                UUID.randomUUID(),
                UUID.randomUUID(),
                1,
                1,
                stages,
                1.0,
                0.4,
                "TEXT_METRICS",
                ReportVerdict.WARN,
                "IN_REVIEW",
                "openai/gpt-oss-120b",
                Map.of("topic", "t"),
                Map.of(),
                Instant.EPOCH);
        stages.clear();

        assertThat(report.stages()).hasSize(1);
        assertThat(report.verdict()).isEqualTo(ReportVerdict.WARN);
    }
}
