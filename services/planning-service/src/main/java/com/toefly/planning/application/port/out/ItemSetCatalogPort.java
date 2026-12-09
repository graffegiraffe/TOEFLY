package com.toefly.planning.application.port.out;

import com.toefly.planning.domain.week.TaskType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Local catalog of approved item sets, built from the events of content-service (docs/12, phase 4, decision 10). */
public interface ItemSetCatalogPort {

    void published(CatalogEntry entry, Instant occurredAt);

    void hidden(UUID itemSetId, Instant occurredAt);

    /** {@code EXTRACTED}, {@code GENERATED} or {@code TUTOR_CREATED} of a published set (docs/05 §8.5.9). */
    void provenance(UUID itemSetId, String provenance);

    /** The provenance of the catalog sets among {@code refIds}; sets it does not know are left out. */
    java.util.Map<String, String> provenanceOf(java.util.Collection<String> refIds);

    /** {@code item-difficulty-recalibrated}: the new mean difficulty of a set. */
    void difficulty(UUID itemSetId, double difficultyB, Instant occurredAt);

    /** Visible sets of a type in the format of the exam, without sets of tutors. */
    List<CatalogEntry> visible(TaskType type);

    /** A visible set by id, of any format and owner; empty for a hidden or unknown set. */
    Optional<CatalogEntry> find(UUID itemSetId);

    record CatalogEntry(
            UUID itemSetId,
            int version,
            TaskType taskType,
            String examFormat,
            double difficultyB,
            double estimatedMinutes,
            String topic,
            @Nullable UUID ownerTutorId) {}
}
