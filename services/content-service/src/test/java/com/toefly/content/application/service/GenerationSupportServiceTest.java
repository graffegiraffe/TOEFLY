package com.toefly.content.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.content.domain.catalog.ExamFormat;
import com.toefly.content.domain.catalog.ItemSet;
import com.toefly.content.domain.catalog.ItemStatus;
import com.toefly.content.domain.catalog.Provenance;
import com.toefly.content.domain.catalog.Section;
import com.toefly.content.domain.catalog.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class GenerationSupportServiceTest {

    static ItemSet set(String topic) {
        return new ItemSet(
                UUID.randomUUID(),
                null,
                1,
                Section.READING,
                TaskType.READ_DAILY_LIFE,
                ExamFormat.TOEFL_2026,
                "B2",
                topic,
                null,
                List.of(),
                UUID.randomUUID(),
                null,
                null,
                Provenance.EXTRACTED,
                ItemStatus.APPROVED,
                null,
                null,
                0.5,
                "SEED_LABEL",
                60,
                1,
                1,
                "{}",
                "UNCHECKED",
                "h",
                "",
                Instant.EPOCH,
                Instant.EPOCH,
                Instant.EPOCH);
    }

    @Test
    @DisplayName("docs/08 §8.5: MMR (λ = 0.7) picks the best set, then one on another topic")
    void mmrKeepsTopicsApart() {
        ItemSet best = set("campus library hours");
        ItemSet twin = set("library hours on campus");
        ItemSet other = set("dining hall menu");
        Map<UUID, Double> score = Map.of(best.id(), 1.0, twin.id(), 0.9, other.id(), 0.7);

        List<ItemSet> picked = GenerationSupportService.mmr(List.of(best, twin, other), score, Map.of(), 2);

        assertThat(picked).containsExactly(best, other);
    }

    @Test
    void embeddingsDecideWhenPresent() {
        ItemSet a = set("one");
        ItemSet b = set("two");
        Map<UUID, float[]> vectors = Map.of(a.id(), new float[] {1, 0}, b.id(), new float[] {1, 0});

        assertThat(GenerationSupportService.closeness(a, b, vectors)).isEqualTo(1.0);
        assertThat(GenerationSupportService.cosine(new float[] {1, 0}, new float[] {0, 1}))
                .isZero();
        assertThat(GenerationSupportService.cosine(new float[] {0, 0}, new float[] {0, 1}))
                .isZero();
        assertThat(GenerationSupportService.closeness(set(""), b, Map.of())).isZero();
    }
}
