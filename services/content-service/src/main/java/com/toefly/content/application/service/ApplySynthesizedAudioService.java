package com.toefly.content.application.service;

import com.toefly.content.application.port.in.ApplySynthesizedAudioUseCase;
import com.toefly.content.application.port.out.ItemSetStorePort;
import com.toefly.content.domain.catalog.ItemSet;
import java.time.Clock;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Patches TTS urls into the payload without a new ItemSet version (ADR-0036). */
@Service
public class ApplySynthesizedAudioService implements ApplySynthesizedAudioUseCase {

    private static final Logger log = LoggerFactory.getLogger(ApplySynthesizedAudioService.class);

    private final ItemSetStorePort store;
    private final Clock clock;

    public ApplySynthesizedAudioService(ItemSetStorePort store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    @Override
    public void apply(
            UUID itemSetId,
            @Nullable Integer itemSetVersion,
            String payloadPath,
            String audioUrl,
            int durationMs,
            String voice) {
        ItemSet set = store.findById(itemSetId).orElse(null);
        if (set == null) {
            log.warn("audio-synthesized for unknown item set {}", itemSetId);
            return;
        }
        if (itemSetVersion != null && itemSetVersion != set.version()) {
            log.info("Skipping audio for {} v{}: catalog is now v{}", itemSetId, itemSetVersion, set.version());
            return;
        }
        String patched = PayloadAudio.write(set.payload(), payloadPath, audioUrl, durationMs / 1000.0, voice);
        if (patched.equals(set.payload())) {
            return;
        }
        String audioState = PayloadAudio.allTtsReady(patched) ? "READY" : set.audioState();
        store.saveAudioPayload(set.withAudio(patched, audioState, clock.instant()));
    }
}
