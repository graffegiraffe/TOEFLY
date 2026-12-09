package com.toefly.contentfactory.domain.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.contentfactory.domain.task.TaskType;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** docs/03 §6.4: INV-FAC-02, INV-FAC-03 and the end states of a job. */
class GenerationJobTest {

    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    static GenerationRequest request(int count) {
        return new GenerationRequest(
                UUID.fromString("0194a000-0000-7000-8000-000000000001"),
                GenerationOrigin.PLANNING,
                GenerationPriority.URGENT,
                TaskType.LISTEN_ACADEMIC_TALK,
                count,
                null,
                null,
                " ",
                List.of(),
                "planning-service",
                null);
    }

    @Test
    @DisplayName("slots get seeds and set ids derived from the request, so a replay gives the same ids")
    void deterministicSlots() {
        GenerationJob a = GenerationJob.accept(UUID.randomUUID(), request(2), NOW);
        GenerationJob b = GenerationJob.accept(UUID.randomUUID(), request(2), NOW);

        assertThat(a.slots())
                .extracting(Slot::seed)
                .isEqualTo(b.slots().stream().map(Slot::seed).toList());
        assertThat(a.slots().get(0).seed()).isNotEqualTo(a.slots().get(1).seed());
        assertThat(Slot.itemSetId(a.request().requestId(), 1))
                .isEqualTo(Slot.itemSetId(b.request().requestId(), 1));
        assertThat(a.request().topicArea()).isNull();
        assertThat(a.status()).isEqualTo(GenerationJobStatus.ACCEPTED);
    }

    @Test
    @DisplayName("INV-FAC-03: the third failed attempt fails the slot; a job without published slots fails")
    void threeAttempts() {
        GenerationJob job = GenerationJob.accept(UUID.randomUUID(), request(1), NOW);
        Slot slot = job.nextSlot().orElseThrow();
        for (int i = 0; i < 3; i++) {
            assertThat(slot.status()).isEqualTo(SlotStatus.PENDING);
            long seed = slot.attemptSeed();
            slot = slot.failed(UUID.randomUUID(), "rule " + i, i == 0);
            assertThat(slot.attemptSeed()).isEqualTo(seed + 1);
        }
        assertThat(slot.status()).isEqualTo(SlotStatus.FAILED);
        assertThat(slot.exhausted()).isTrue();
        assertThat(slot.fixed()).isTrue();

        GenerationJob done = job.withSlot(slot, "factory.generate.LISTEN_ACADEMIC_TALK@1", "m", NOW);
        assertThat(done.status()).isEqualTo(GenerationJobStatus.FAILED);
        assertThat(done.finishedAt()).isEqualTo(NOW);
        assertThat(done.lastError()).isEqualTo("rule 2");
    }

    @Test
    void completedAndPartial() {
        GenerationJob job = GenerationJob.accept(UUID.randomUUID(), request(2), NOW);
        Slot first = job.slots().get(0).published(UUID.randomUUID(), UUID.randomUUID(), "Birds at dawn");
        GenerationJob half = job.withSlot(first, null, null, NOW);
        assertThat(half.status()).isEqualTo(GenerationJobStatus.PLANNING);
        assertThat(half.nextSlot()).map(Slot::number).contains(2);

        GenerationJob partial =
                half.withSlot(half.slots().get(1).rejected(UUID.randomUUID(), "unsafe"), null, null, NOW);
        assertThat(partial.status()).isEqualTo(GenerationJobStatus.PARTIAL);
        assertThat(partial.published()).isEqualTo(1);

        GenerationJob retried = partial.retried(NOW.plusSeconds(60));
        assertThat(retried.status()).isEqualTo(GenerationJobStatus.ACCEPTED);
        assertThat(retried.slots().get(0).status()).isEqualTo(SlotStatus.PUBLISHED);
        assertThat(retried.slots().get(1).status()).isEqualTo(SlotStatus.PENDING);
        assertThat(retried.slots().get(1).attempts()).isZero();
        assertThatThrownBy(() -> retried.retried(NOW)).isInstanceOf(JobNotRetryableException.class);

        GenerationJob complete = GenerationJob.accept(UUID.randomUUID(), request(1), NOW);
        complete = complete.withSlot(
                complete.slots().getFirst().published(UUID.randomUUID(), UUID.randomUUID(), "t"), null, null, NOW);
        assertThat(complete.status()).isEqualTo(GenerationJobStatus.COMPLETED);
        assertThat(complete.status().terminal()).isTrue();
    }

    @Test
    @DisplayName("an unavailable AI postpones without an attempt; after 24 hours the job fails")
    void postponed() {
        GenerationJob job = GenerationJob.accept(UUID.randomUUID(), request(1), NOW);
        GenerationJob waiting = job.postponed("503", NOW.plusSeconds(300), NOW);

        assertThat(waiting.nextRunAt()).isEqualTo(NOW.plusSeconds(300));
        assertThat(waiting.unavailableSince()).isEqualTo(NOW);
        assertThat(waiting.slots().getFirst().attempts()).isZero();

        GenerationJob later = waiting.postponed("503", NOW.plus(Duration.ofHours(2)), NOW.plus(Duration.ofHours(1)));
        assertThat(later.unavailableSince()).isEqualTo(NOW);

        GenerationJob failed = later.postponed("503", NOW.plus(Duration.ofDays(2)), NOW.plus(Duration.ofHours(24)));
        assertThat(failed.status()).isEqualTo(GenerationJobStatus.FAILED);
        assertThat(failed.slots().getFirst().status()).isEqualTo(SlotStatus.FAILED);
    }

    @Test
    void requestBounds() {
        assertThatThrownBy(() -> request(11)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GenerationRequest(
                        UUID.randomUUID(),
                        GenerationOrigin.ADMIN,
                        GenerationPriority.NIGHTLY,
                        TaskType.WRITE_EMAIL,
                        1,
                        null,
                        1.5,
                        null,
                        List.of(),
                        "a",
                        null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
