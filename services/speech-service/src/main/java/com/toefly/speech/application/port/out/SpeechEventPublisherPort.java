package com.toefly.speech.application.port.out;

import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Recording;
import com.toefly.speech.domain.recording.Transcript;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Outbox writes for speech topics (docs/05 §8.5.8). */
public interface SpeechEventPublisherPort {

    record Cause(@Nullable UUID correlationId, @Nullable UUID causationId) {
        public static Cause of(@Nullable UUID correlationId, @Nullable UUID causationId) {
            return new Cause(correlationId, causationId);
        }

        public static Cause none() {
            return new Cause(null, null);
        }
    }

    void transcriptionCompleted(
            Recording recording, Transcript transcript, @Nullable Integer retryAfterSeconds, Cause cause);

    void pronunciationAssessed(
            Recording recording, PronunciationResult result, @Nullable Integer retryAfterSeconds, Cause cause);

    void audioSynthesized(
            UUID requestId,
            String key,
            String audioUrl,
            long durationMs,
            String voice,
            AudioPurpose purpose,
            boolean cached,
            @Nullable UUID itemSetId,
            @Nullable Integer itemSetVersion,
            @Nullable String payloadPath,
            Cause cause);
}
