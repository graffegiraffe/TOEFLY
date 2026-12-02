package com.toefly.content.application.port.in;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Writes a public TTS URL into an ItemSet payload (ADR-0036). */
public interface ApplySynthesizedAudioUseCase {

    void apply(
            UUID itemSetId,
            @Nullable Integer itemSetVersion,
            String payloadPath,
            String audioUrl,
            int durationMs,
            String voice);
}
