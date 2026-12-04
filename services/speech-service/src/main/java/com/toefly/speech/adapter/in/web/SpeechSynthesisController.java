package com.toefly.speech.adapter.in.web;

import com.toefly.speech.adapter.in.web.api.AdminSpeechApi;
import com.toefly.speech.adapter.in.web.api.SpeechSynthesesApi;
import com.toefly.speech.adapter.in.web.dto.ItemSetSynthesis;
import com.toefly.speech.adapter.in.web.dto.SpeechSynthesisRequest;
import com.toefly.speech.adapter.in.web.dto.SynthesizedAudio;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase.ItemSetJob;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase.Spoken;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SpeechSynthesisController implements SpeechSynthesesApi, AdminSpeechApi {

    private final SynthesizeSpeechUseCase synthesis;

    public SpeechSynthesisController(SynthesizeSpeechUseCase synthesis) {
        this.synthesis = synthesis;
    }

    @Override
    public ResponseEntity<SynthesizedAudio> synthesizeSpeech(SpeechSynthesisRequest request) {
        Spoken spoken = synthesis.synthesize(request.getText(), request.getVoice());
        return ResponseEntity.ok(new SynthesizedAudio()
                .key(spoken.audio().key())
                .audioUrl(URI.create(spoken.audioUrl()))
                .durationMs((int) spoken.audio().durationMs())
                .voice(spoken.audio().voice())
                .cached(spoken.cached()));
    }

    @Override
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ItemSetSynthesis> synthesizeItemSetAudio(UUID itemSetId) {
        ItemSetJob job = synthesis.synthesizeItemSet(itemSetId);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(new ItemSetSynthesis()
                        .itemSetId(job.itemSetId())
                        .itemSetVersion(job.itemSetVersion())
                        .clips(job.clips()));
    }
}
