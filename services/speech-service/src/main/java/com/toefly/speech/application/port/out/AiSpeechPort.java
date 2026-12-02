package com.toefly.speech.application.port.out;

import com.toefly.speech.domain.recording.PronunciationMode;
import com.toefly.speech.domain.recording.PronunciationResult;
import com.toefly.speech.domain.recording.Transcript;
import java.time.Duration;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** STT, pronunciation and TTS through ai-gateway (docs/05 §9.3.7). */
public interface AiSpeechPort {

    record TranscriptResult(Transcript transcript, String provider, String model) {}

    record PronunciationOutcome(PronunciationResult result) {}

    record SynthesisResult(byte[] audio, boolean cacheHit, String voice) {}

    TranscriptResult transcribe(String audioUrl, @Nullable UUID userId, @Nullable String feature);

    PronunciationOutcome assess(
            String audioUrl,
            PronunciationMode mode,
            @Nullable String referenceText,
            String locale,
            @Nullable UUID userId,
            @Nullable String feature);

    /** Azure neural TTS; {@code ssml} already wraps the voice and prosody (docs/06 §5.9). */
    SynthesisResult synthesize(String ssml, String voice, @Nullable UUID userId);

    /** 429 from ai-gateway on the Azure F0 seconds. */
    class QuotaExhaustedException extends RuntimeException {
        private final Duration retryAfter;

        public QuotaExhaustedException(String message, @Nullable Duration retryAfter) {
            super(message);
            this.retryAfter = retryAfter == null ? Duration.ofHours(1) : retryAfter;
        }

        public Duration retryAfter() {
            return retryAfter;
        }
    }

    /** 503 or transport failure. */
    class UnavailableException extends RuntimeException {
        private final @Nullable Duration retryAfter;

        public UnavailableException(String message, @Nullable Duration retryAfter, @Nullable Throwable cause) {
            super(message, cause);
            this.retryAfter = retryAfter;
        }

        public @Nullable Duration retryAfter() {
            return retryAfter;
        }
    }
}
