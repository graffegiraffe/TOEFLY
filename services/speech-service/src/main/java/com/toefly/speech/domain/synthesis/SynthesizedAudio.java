package com.toefly.speech.domain.synthesis;

import java.time.Instant;

/** A cached clip in {@code toefly-audio}; {@code key} is {@link Utterance#key()}. */
public record SynthesizedAudio(
        String key,
        String voice,
        String text,
        AudioPurpose purpose,
        long sizeBytes,
        long durationMs,
        Instant createdAt) {}
