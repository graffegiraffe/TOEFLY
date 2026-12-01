package com.toefly.speech.adapter.in.web;

import com.toefly.speech.adapter.in.web.api.AdminSpeechApi;
import com.toefly.speech.adapter.in.web.api.SpeechSynthesesApi;
import com.toefly.speech.adapter.in.web.dto.ItemSetSynthesis;
import com.toefly.speech.adapter.in.web.dto.SpeechSynthesisRequest;
import com.toefly.speech.adapter.in.web.dto.SynthesizedAudio;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** TTS endpoints; filled when synthesis on publish lands. */
@RestController
public class SpeechSynthesisController implements SpeechSynthesesApi, AdminSpeechApi {

    @Override
    public ResponseEntity<SynthesizedAudio> synthesizeSpeech(SpeechSynthesisRequest request) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }

    @Override
    public ResponseEntity<ItemSetSynthesis> synthesizeItemSetAudio(UUID itemSetId) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
}
