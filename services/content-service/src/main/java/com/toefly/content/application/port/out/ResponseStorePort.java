package com.toefly.content.application.port.out;

import com.toefly.content.domain.calibration.Response;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** {@code item_response}: first answers per learner and item, keyed by the HMAC digest of the learner. */
public interface ResponseStorePort {

    /** An item of a TOEFL_2026 set with its current version and difficulties. */
    record CalibrationItem(UUID itemId, UUID itemSetId, int ordinal, int setVersion, double b, double b0) {}

    /** Item id → set id, version, ordinal and b of the items of the set, or empty for unknown or legacy sets. */
    List<CalibrationItem> itemsOf(UUID itemSetId);

    /** Stores the answer unless the learner answered the item before (first attempts only). */
    void saveFirst(
            UUID itemId,
            String userDigest,
            UUID itemSetId,
            int setVersion,
            double theta,
            boolean correct,
            Instant answeredAt);

    /** Items whose current-version answers reach the minimum; with their data. */
    List<CalibrationItem> due(int minAnswers);

    List<Response> responses(UUID itemId, int setVersion);

    void updateDifficulty(UUID itemId, double b, int sampleSize, Instant now);

    /** Recomputes {@code b_mean} of the set from its items and returns it. */
    double refreshSetMean(UUID itemSetId);

    int deleteByDigest(String userDigest);
}
