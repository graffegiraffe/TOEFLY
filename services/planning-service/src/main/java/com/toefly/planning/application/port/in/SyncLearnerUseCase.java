package com.toefly.planning.application.port.in;

import com.toefly.planning.domain.learner.LearnerModelView;
import com.toefly.planning.domain.week.TaskType;
import com.toefly.planning.domain.week.WeekSection;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Local copies of what other services know: θ, the catalog of item sets, erasure. */
public interface SyncLearnerUseCase {

    void abilityUpdated(UUID userId, WeekSection section, double theta, Instant occurredAt);

    void itemSetPublished(
            UUID itemSetId,
            int version,
            TaskType taskType,
            String examFormat,
            double difficultyB,
            double estimatedMinutes,
            String topic,
            @Nullable UUID ownerTutorId,
            Instant occurredAt);

    /**
     * A published set with its provenance; a set generated for a request of a week fills that week (docs/12 stage 9,
     * decision 12).
     */
    void itemSetProvenance(UUID itemSetId, String provenance, @Nullable UUID generationRequestId, Instant occurredAt);

    /** {@code item-difficulty-recalibrated}: the catalog takes the new difficulty (docs/08 §9.4). */
    void itemDifficultyRecalibrated(UUID itemSetId, double difficultyB, Instant occurredAt);

    void itemSetHidden(UUID itemSetId, Instant occurredAt);

    /** {@code learner-model-updated}: keeps the newest version of the learner model of tutor-agent. */
    void learnerModelUpdated(LearnerModelView model);

    /** {@code account-deletion-requested}: the plan, the weeks and the signals of the user (docs/03 §14). */
    void deleteUser(UUID userId);
}
