package com.toefly.content.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.content.application.port.in.ApplySynthesizedAudioUseCase;
import com.toefly.events.speech.AudioSynthesizedV1;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Fills Speaking AudioRef urls from speech-service (ADR-0036). */
@Component
public class AudioSynthesizedListener {

    static final String CONSUMER = "AudioSynthesizedListener.payload";

    private final ProcessedEventGuard guard;
    private final ApplySynthesizedAudioUseCase audio;

    public AudioSynthesizedListener(ProcessedEventGuard guard, ApplySynthesizedAudioUseCase audio) {
        this.guard = guard;
        this.audio = audio;
    }

    @ToeflyListener(
            id = "content-audio-synthesized",
            topics = "toefly.speech.audio-synthesized.v1",
            groupId = "content-audio-workers")
    void onSynthesized(ConsumerRecord<String, AudioSynthesizedV1> record) {
        AudioSynthesizedV1 event = record.value();
        if (event == null || event.getItemSetId() == null || event.getPayloadPath() == null) {
            return;
        }
        guard.runOnce(
                record,
                CONSUMER,
                () -> audio.apply(
                        event.getItemSetId(),
                        event.getItemSetVersion(),
                        event.getPayloadPath(),
                        event.getAudioUrl(),
                        event.getDurationMs(),
                        event.getVoice()));
    }
}
