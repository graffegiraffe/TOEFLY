package com.toefly.planning.application.service;

import com.toefly.planning.application.port.in.SyncLearnerUseCase;
import com.toefly.planning.application.port.out.ItemSetCatalogPort;
import com.toefly.planning.application.port.out.ItemSetCatalogPort.CatalogEntry;
import com.toefly.planning.application.port.out.LearnerModelPort;
import com.toefly.planning.application.port.out.LearnerSignalPort;
import com.toefly.planning.application.port.out.StudyPlanRepository;
import com.toefly.planning.application.port.out.TutorLinkPort;
import com.toefly.planning.application.port.out.WeekRepository;
import com.toefly.planning.domain.learner.LearnerModelView;
import com.toefly.planning.domain.week.TaskType;
import com.toefly.planning.domain.week.WeekSection;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
public class LearnerSyncService implements SyncLearnerUseCase {

    private final LearnerSignalPort signals;
    private final ItemSetCatalogPort catalog;
    private final StudyPlanRepository plans;
    private final WeekRepository weeks;
    private final LearnerModelPort models;
    private final TutorLinkPort links;
    private final GenerationRequests generation;
    private final com.toefly.planning.application.port.out.PendingGenerationPort pending;

    public LearnerSyncService(
            LearnerSignalPort signals,
            ItemSetCatalogPort catalog,
            StudyPlanRepository plans,
            WeekRepository weeks,
            LearnerModelPort models,
            TutorLinkPort links,
            GenerationRequests generation,
            com.toefly.planning.application.port.out.PendingGenerationPort pending) {
        this.signals = signals;
        this.catalog = catalog;
        this.plans = plans;
        this.weeks = weeks;
        this.models = models;
        this.links = links;
        this.generation = generation;
        this.pending = pending;
    }

    @Override
    public void abilityUpdated(UUID userId, WeekSection section, double theta, Instant occurredAt) {
        signals.recordTheta(userId, section, theta, occurredAt);
    }

    @Override
    public void itemSetPublished(
            UUID itemSetId,
            int version,
            TaskType taskType,
            String examFormat,
            double difficultyB,
            double estimatedMinutes,
            String topic,
            @Nullable UUID ownerTutorId,
            Instant occurredAt) {
        catalog.published(
                new CatalogEntry(
                        itemSetId, version, taskType, examFormat, difficultyB, estimatedMinutes, topic, ownerTutorId),
                occurredAt);
    }

    @Override
    public void itemSetProvenance(
            UUID itemSetId, String provenance, @Nullable UUID generationRequestId, Instant occurredAt) {
        catalog.provenance(itemSetId, provenance);
        if (generationRequestId != null) {
            generation.fill(generationRequestId, itemSetId, occurredAt);
        }
    }

    @Override
    public void itemDifficultyRecalibrated(UUID itemSetId, double difficultyB, Instant occurredAt) {
        catalog.difficulty(itemSetId, difficultyB, occurredAt);
    }

    @Override
    public void itemSetHidden(UUID itemSetId, Instant occurredAt) {
        catalog.hidden(itemSetId, occurredAt);
    }

    @Override
    public void learnerModelUpdated(LearnerModelView model) {
        models.save(model);
    }

    @Override
    public void deleteUser(UUID userId) {
        weeks.deleteByUser(userId);
        plans.deleteByUser(userId);
        signals.deleteByUser(userId);
        models.deleteByUser(userId);
        links.deleteByStudent(userId);
        pending.deleteByUser(userId);
    }
}
