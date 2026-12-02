package com.toefly.speech.application.port.in;

import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import com.toefly.speech.domain.synthesis.SynthesizedAudio;
import java.util.UUID;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/** Public, internal and item-set TTS (docs/05 §9.3.7, ADR-0036). */
public interface SynthesizeSpeechUseCase {

    record Spoken(SynthesizedAudio audio, String audioUrl, boolean cached) {}

    record InternalTicket(
            UUID requestId, boolean ready, @Nullable String audioUrl, boolean cached) {}

    record ItemSetJob(UUID itemSetId, int itemSetVersion, int clips) {}

    /** Synchronous learner/tutor synthesis (text ≤ 500). */
    Spoken synthesize(String text, String voiceOrLocale);

    /**
     * Service-to-service: cache hit is ready immediately; a miss starts synthesis and publishes
     * {@code audio-synthesized} for {@code requestId}.
     */
    InternalTicket request(UUID requestId, String text, String voiceOrLocale, AudioPurpose purpose);

    /** Admin backfill of a published Speaking set. */
    ItemSetJob synthesizeItemSet(UUID itemSetId);

    /** {@code item-set-published} consumer path with outbox idempotency. */
    ItemSetJob synthesizeItemSet(UUID itemSetId, Cause cause, Predicate<Runnable> commitOnce);
}
