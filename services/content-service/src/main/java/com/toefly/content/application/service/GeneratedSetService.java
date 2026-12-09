package com.toefly.content.application.service;

import com.toefly.content.application.port.in.StoreGeneratedSetUseCase;
import com.toefly.content.application.port.out.ContentEventPublisherPort;
import com.toefly.content.application.port.out.GenerationStorePort;
import com.toefly.content.application.port.out.ItemSetStorePort;
import com.toefly.content.application.port.out.ItemSetStorePort.ItemRow;
import com.toefly.content.application.port.out.SourceStorePort;
import com.toefly.content.domain.catalog.Difficulty;
import com.toefly.content.domain.catalog.ItemSet;
import com.toefly.content.domain.catalog.ItemStatus;
import com.toefly.content.domain.catalog.Provenance;
import com.toefly.content.domain.catalog.Source;
import com.toefly.content.domain.catalog.TaskType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stores sets of {@code item-set-generated} (docs/08 §8.8): provenance {@code GENERATED}, the source "Generated for
 * TOEFLY", the recommended status, the starting difficulty from text metrics and the generation block. An
 * {@code APPROVED} set is published at once; an {@code IN_REVIEW} one when an administrator approves it.
 */
@Service
public class GeneratedSetService implements StoreGeneratedSetUseCase {

    private static final Logger log = LoggerFactory.getLogger(GeneratedSetService.class);

    public static final String GENERATED_SOURCE = "generated";
    static final int TOPIC_LENGTH = 120;

    private final ItemSetStorePort itemSets;
    private final SourceStorePort sources;
    private final GenerationStorePort generations;
    private final ContentEventPublisherPort events;
    private final Clock clock;

    public GeneratedSetService(
            ItemSetStorePort itemSets,
            SourceStorePort sources,
            GenerationStorePort generations,
            ContentEventPublisherPort events,
            Clock clock) {
        this.itemSets = itemSets;
        this.sources = sources;
        this.generations = generations;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void store(GeneratedSet g) {
        if (itemSets.findById(g.itemSetId()).isPresent()) {
            log.debug("Generated set {} is already stored", g.itemSetId());
            return;
        }
        Source source = sources.findByCode(GENERATED_SOURCE)
                .orElseThrow(() -> new IllegalStateException("source 'generated' is missing (Flyway)"));
        Instant now = clock.instant();
        ItemStatus status = "APPROVED".equals(g.recommendedStatus()) ? ItemStatus.APPROVED : ItemStatus.IN_REVIEW;
        TaskType type = g.taskType();
        int norm = type.etsNormSeconds(g.items().size(), g.audioSeconds());
        List<ItemRow> rows = g.items().stream()
                .map(i -> new ItemRow(
                        UUID.nameUUIDFromBytes(("generated-item:" + g.itemSetId() + ":" + i.ordinal())
                                .getBytes(StandardCharsets.UTF_8)),
                        i.ordinal(),
                        i.subskill(),
                        i.maxScore(),
                        i.b(),
                        Difficulty.TEXT_METRICS))
                .toList();
        String topic = g.topic().length() > TOPIC_LENGTH ? g.topic().substring(0, TOPIC_LENGTH) : g.topic();
        ItemSet set = new ItemSet(
                g.itemSetId(),
                null,
                1,
                type.section(),
                type,
                type.examFormat(),
                g.cefr(),
                topic,
                g.domain(),
                g.skills(),
                source.id(),
                null,
                null,
                Provenance.GENERATED,
                status,
                null,
                null,
                Math.round(g.difficultyB() * 100) / 100.0,
                Difficulty.TEXT_METRICS,
                norm,
                TaskType.estimatedMinutes(norm),
                g.items().size(),
                g.payload(),
                "UNCHECKED",
                sha256(g.payload()),
                g.searchText(),
                status == ItemStatus.APPROVED ? now : null,
                now,
                now);
        itemSets.insert(set, rows);
        generations.save(
                new GenerationStorePort.Generation(g.itemSetId(), g.requestId(), g.jobId(), g.generation()),
                g.promptVersion(),
                g.modelId(),
                g.recommendedStatus(),
                now);
        if (status == ItemStatus.APPROVED) {
            events.itemSetPublished(set, rows, g.requestId(), now);
        }
        log.info("Stored generated set {} ({}, {}) for request {}", g.itemSetId(), type, status, g.requestId());
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Optional<String> generation(UUID itemSetId) {
        return generations.find(itemSetId).map(GenerationStorePort.Generation::generationJson);
    }

    static String sha256(String text) {
        try {
            return java.util.HexFormat.of()
                    .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                            .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
