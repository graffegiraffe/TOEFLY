package com.toefly.speech.application.service;

import com.toefly.speech.application.port.in.NotFoundException;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase;
import com.toefly.speech.application.port.out.AiSpeechPort;
import com.toefly.speech.application.port.out.AiSpeechPort.UnavailableException;
import com.toefly.speech.application.port.out.ContentItemSetPort;
import com.toefly.speech.application.port.out.ContentItemSetPort.ItemSetView;
import com.toefly.speech.application.port.out.ObjectStoragePort;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort;
import com.toefly.speech.application.port.out.SpeechEventPublisherPort.Cause;
import com.toefly.speech.application.port.out.SynthesizedAudioRepository;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import com.toefly.speech.domain.synthesis.ItemSetScript;
import com.toefly.speech.domain.synthesis.SynthesizedAudio;
import com.toefly.speech.domain.synthesis.Utterance;
import com.toefly.speech.domain.synthesis.Voices;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/** TTS cache in {@code toefly-audio} and Speaking synthesis on publish (ADR-0036). */
@Service
public class SynthesisService implements SynthesizeSpeechUseCase {

    private static final Logger log = LoggerFactory.getLogger(SynthesisService.class);
    private static final String MP3 = "audio/mpeg";

    private final SynthesizedAudioRepository audio;
    private final ObjectStoragePort storage;
    private final AiSpeechPort ai;
    private final ContentItemSetPort content;
    private final SpeechEventPublisherPort events;
    private final Transactions transactions;
    private final Executor synthesisExecutor;
    private final Clock clock;

    public SynthesisService(
            SynthesizedAudioRepository audio,
            ObjectStoragePort storage,
            AiSpeechPort ai,
            ContentItemSetPort content,
            SpeechEventPublisherPort events,
            Transactions transactions,
            @Qualifier("speechSynthesisExecutor") Executor synthesisExecutor,
            Clock clock) {
        this.audio = audio;
        this.storage = storage;
        this.ai = ai;
        this.content = content;
        this.events = events;
        this.transactions = transactions;
        this.synthesisExecutor = synthesisExecutor;
        this.clock = clock;
    }

    @Override
    public Spoken synthesize(String text, String voiceOrLocale) {
        if (text.length() > Utterance.MAX_PUBLIC_TEXT) {
            throw new IllegalArgumentException("text is at most " + Utterance.MAX_PUBLIC_TEXT + " characters");
        }
        return ensure(new Utterance(Voices.resolve(voiceOrLocale), text), AudioPurpose.WORD, null);
    }

    @Override
    public InternalTicket request(UUID requestId, String text, String voiceOrLocale, AudioPurpose purpose) {
        if (text.length() > Utterance.MAX_PUBLIC_TEXT) {
            throw new IllegalArgumentException("text is at most " + Utterance.MAX_PUBLIC_TEXT + " characters");
        }
        Utterance utterance = new Utterance(Voices.resolve(voiceOrLocale), text);
        var existing = audio.find(utterance.key());
        if (existing.isPresent() && storage.audioExists(utterance.objectKey())) {
            SynthesizedAudio cached = existing.get();
            String url = storage.publicAudioUrl(utterance.objectKey());
            transactions.run(() -> events.audioSynthesized(
                    requestId,
                    cached.key(),
                    url,
                    cached.durationMs(),
                    cached.voice(),
                    purpose,
                    true,
                    null,
                    null,
                    null,
                    Cause.none()));
            return new InternalTicket(requestId, true, url, true);
        }
        synthesisExecutor.execute(() -> synthesizeForRequest(requestId, utterance, purpose));
        return new InternalTicket(requestId, false, null, false);
    }

    @Override
    public ItemSetJob synthesizeItemSet(UUID itemSetId) {
        // The admin call has no consumed event to commit with; the events still go out in one transaction (outbox).
        return synthesizeItemSet(itemSetId, Cause.none(), effect -> {
            transactions.run(effect);
            return true;
        });
    }

    @Override
    public ItemSetJob synthesizeItemSet(UUID itemSetId, Cause cause, Predicate<Runnable> commitOnce) {
        ItemSetView set = content.find(itemSetId).orElseThrow(() -> new NotFoundException("item set " + itemSetId));
        if (!ItemSetScript.TASK_TYPES.contains(set.taskType())) {
            commitOnce.test(() -> {});
            return new ItemSetJob(itemSetId, set.version(), 0);
        }
        List<ItemSetScript.Clip> scripts = ItemSetScript.of(itemSetId, set.taskType(), set.payload());
        List<PublishedClip> published = new ArrayList<>(scripts.size());
        for (ItemSetScript.Clip script : scripts) {
            Spoken ready = ensure(script.utterance(), script.purpose(), null);
            published.add(new PublishedClip(
                    UUID.nameUUIDFromBytes((itemSetId + script.payloadPath()).getBytes(StandardCharsets.UTF_8)),
                    ready,
                    script.payloadPath(),
                    script.purpose()));
        }
        commitOnce.test(() -> {
            for (PublishedClip clip : published) {
                events.audioSynthesized(
                        clip.requestId(),
                        clip.clip().audio().key(),
                        clip.clip().audioUrl(),
                        clip.clip().audio().durationMs(),
                        clip.clip().audio().voice(),
                        clip.purpose(),
                        clip.clip().cached(),
                        itemSetId,
                        set.version(),
                        clip.payloadPath(),
                        cause);
            }
        });
        return new ItemSetJob(itemSetId, set.version(), published.size());
    }

    private void synthesizeForRequest(UUID requestId, Utterance utterance, AudioPurpose purpose) {
        try {
            Spoken ready = ensure(utterance, purpose, null);
            transactions.run(() -> events.audioSynthesized(
                    requestId,
                    ready.audio().key(),
                    ready.audioUrl(),
                    ready.audio().durationMs(),
                    ready.audio().voice(),
                    purpose,
                    ready.cached(),
                    null,
                    null,
                    null,
                    Cause.none()));
        } catch (RuntimeException failure) {
            log.warn("Async synthesis of {} failed: {}", requestId, failure.getMessage());
        }
    }

    private Spoken ensure(Utterance utterance, AudioPurpose purpose, @Nullable UUID userId) {
        var existing = audio.find(utterance.key());
        if (existing.isPresent() && storage.audioExists(utterance.objectKey())) {
            SynthesizedAudio cached = existing.get();
            return new Spoken(cached, storage.publicAudioUrl(utterance.objectKey()), true);
        }
        byte[] bytes;
        boolean providerCache;
        try {
            var result = ai.synthesize(utterance.ssml(), utterance.voice(), userId);
            bytes = result.audio();
            providerCache = result.cacheHit();
        } catch (UnavailableException | AiSpeechPort.QuotaExhaustedException failure) {
            throw new IllegalStateException("TTS unavailable: " + failure.getMessage(), failure);
        }
        if (bytes.length == 0) {
            throw new IllegalStateException("TTS returned empty audio");
        }
        storage.putAudio(utterance.objectKey(), bytes, MP3);
        SynthesizedAudio saved = new SynthesizedAudio(
                utterance.key(),
                utterance.voice(),
                utterance.text(),
                purpose,
                bytes.length,
                Utterance.durationMs(bytes.length),
                clock.instant());
        transactions.run(() -> audio.save(saved));
        return new Spoken(saved, storage.publicAudioUrl(utterance.objectKey()), providerCache);
    }

    private record PublishedClip(UUID requestId, Spoken clip, String payloadPath, AudioPurpose purpose) {}
}
