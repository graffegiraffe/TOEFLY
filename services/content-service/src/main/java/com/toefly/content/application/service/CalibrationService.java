package com.toefly.content.application.service;

import com.toefly.content.application.port.in.CalibrationUseCase;
import com.toefly.content.application.port.out.ContentEventPublisherPort;
import com.toefly.content.application.port.out.ContentEventPublisherPort.Recalibrated;
import com.toefly.content.application.port.out.ItemSetStorePort;
import com.toefly.content.application.port.out.ResponseStorePort;
import com.toefly.content.application.port.out.ResponseStorePort.CalibrationItem;
import com.toefly.content.domain.calibration.RaschCalibration;
import com.toefly.content.domain.calibration.Response;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Learner answers refine the difficulty of items (docs/08 §9.4, docs/12 stage 9 decision 4). Only first, unaided
 * answers to {@code TOEFL_2026} items of the current set version count; learners are kept as an HMAC digest, so
 * deleting an account deletes its rows. The nightly run updates an item when its difficulty moves by 0.15 or more
 * and publishes {@code item-difficulty-recalibrated} for the set.
 */
@Service
public class CalibrationService implements CalibrationUseCase {

    private static final Logger log = LoggerFactory.getLogger(CalibrationService.class);

    /** Key of the learner digest ({@code toefly.content.calibration.digest-key}). */
    public record Settings(String digestKey) {}

    private final ResponseStorePort responses;
    private final ItemSetStorePort itemSets;
    private final ContentEventPublisherPort events;
    private final Settings settings;
    private final Clock clock;

    public CalibrationService(
            ResponseStorePort responses,
            ItemSetStorePort itemSets,
            ContentEventPublisherPort events,
            Settings settings,
            Clock clock) {
        this.responses = responses;
        this.itemSets = itemSets;
        this.events = events;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void record(ScoredAttempt attempt) {
        if (!attempt.unaided()) {
            return;
        }
        Map<UUID, CalibrationItem> items = new LinkedHashMap<>();
        responses.itemsOf(attempt.itemSetId()).forEach(item -> items.put(item.itemId(), item));
        if (items.isEmpty()) {
            return;
        }
        String digest = digest(attempt.userId());
        for (Answer answer : attempt.answers()) {
            CalibrationItem item = items.get(answer.itemId());
            if (item != null) {
                responses.saveFirst(
                        item.itemId(),
                        digest,
                        item.itemSetId(),
                        item.setVersion(),
                        attempt.thetaBefore(),
                        answer.correct(),
                        attempt.scoredAt());
            }
        }
    }

    @Override
    @Transactional
    public int recalibrate() {
        Instant now = clock.instant();
        Map<UUID, List<Recalibrated>> changed = new LinkedHashMap<>();
        for (CalibrationItem item : responses.due(RaschCalibration.MIN_ANSWERS)) {
            List<Response> answers = responses.responses(item.itemId(), item.setVersion());
            // One row per learner (first attempts only), so the answers are also the learners.
            if (!RaschCalibration.eligible(answers.size(), answers.size())) {
                continue;
            }
            RaschCalibration.Estimate estimate = RaschCalibration.estimate(answers, item.b0(), item.b());
            if (estimate.changed()) {
                responses.updateDifficulty(item.itemId(), estimate.b(), answers.size(), now);
                changed.computeIfAbsent(item.itemSetId(), id -> new ArrayList<>())
                        .add(new Recalibrated(item.itemId(), item.ordinal(), item.b(), estimate.b(), answers.size()));
            }
        }
        for (Map.Entry<UUID, List<Recalibrated>> set : changed.entrySet()) {
            responses.refreshSetMean(set.getKey());
            itemSets.findById(set.getKey())
                    .ifPresent(itemSet -> events.itemDifficultyRecalibrated(itemSet, set.getValue(), now));
        }
        if (!changed.isEmpty()) {
            log.info("Recalibrated the difficulty of {} item sets", changed.size());
        }
        return changed.size();
    }

    @Override
    @Transactional
    public void forget(UUID userId) {
        int deleted = responses.deleteByDigest(digest(userId));
        if (deleted > 0) {
            log.info("Deleted {} calibration answers of a deleted account", deleted);
        }
    }

    String digest(UUID userId) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(settings.digestKey().getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(userId.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("HMAC is not available", e);
        }
    }
}
