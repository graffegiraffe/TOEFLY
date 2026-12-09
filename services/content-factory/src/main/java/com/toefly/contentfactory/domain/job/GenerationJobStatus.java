package com.toefly.contentfactory.domain.job;

/**
 * Stage of a job (docs/00-README.md §5.5, docs/08 §8.3). While slots are open the status is the stage of the slot
 * in work; {@code COMPLETED}, {@code PARTIAL} and {@code FAILED} are final. {@code AUDIO}, {@code AWAITING_TTS_QUOTA}
 * and {@code AUDIO_CHECK} are not used yet: audio is spoken on publication (docs/12, stage 9, decision 11).
 */
public enum GenerationJobStatus {
    ACCEPTED,
    PLANNING,
    GENERATING,
    RULE_CHECK,
    DEDUP,
    GUARD,
    SOLVING,
    VALIDATING,
    CALIBRATING,
    AUDIO,
    AWAITING_TTS_QUOTA,
    AUDIO_CHECK,
    PUBLISHING,
    COMPLETED,
    PARTIAL,
    FAILED;

    public boolean terminal() {
        return this == COMPLETED || this == PARTIAL || this == FAILED;
    }
}
