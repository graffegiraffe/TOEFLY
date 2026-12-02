package com.toefly.speech.adapter.in.web;

import com.toefly.speech.adapter.in.web.api.InternalSpeechApi;
import com.toefly.speech.adapter.in.web.dto.InternalSynthesis;
import com.toefly.speech.adapter.in.web.dto.InternalSynthesisRequest;
import com.toefly.speech.adapter.in.web.dto.SpeechUserDataExport;
import com.toefly.speech.adapter.in.web.dto.SpeechUserDataExportRecordingsInner;
import com.toefly.speech.application.port.in.RecordingUseCase;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase;
import com.toefly.speech.application.port.in.SynthesizeSpeechUseCase.InternalTicket;
import com.toefly.speech.domain.synthesis.AudioPurpose;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InternalSpeechController implements InternalSpeechApi {

    private final RecordingUseCase recordings;
    private final SynthesizeSpeechUseCase synthesis;

    public InternalSpeechController(RecordingUseCase recordings, SynthesizeSpeechUseCase synthesis) {
        this.recordings = recordings;
        this.synthesis = synthesis;
    }

    @Override
    public ResponseEntity<InternalSynthesis> requestSynthesis(InternalSynthesisRequest request) {
        AudioPurpose purpose = request.getPurpose() == null
                ? AudioPurpose.WORD
                : AudioPurpose.valueOf(request.getPurpose().getValue());
        String voice = request.getLocale() != null ? request.getLocale().getValue() : request.getVoice();
        InternalTicket ticket = synthesis.request(request.getRequestId(), request.getText(), voice, purpose);
        InternalSynthesis body = new InternalSynthesis()
                .requestId(ticket.requestId())
                .status(ticket.ready() ? InternalSynthesis.StatusEnum.READY : InternalSynthesis.StatusEnum.PENDING)
                .audioUrl(ticket.audioUrl() == null ? null : URI.create(ticket.audioUrl()))
                .cached(ticket.cached());
        return ResponseEntity.status(ticket.ready() ? HttpStatus.OK : HttpStatus.ACCEPTED)
                .body(body);
    }

    @Override
    public ResponseEntity<SpeechUserDataExport> exportSpeechUserData(UUID userId) {
        return ResponseEntity.ok(new SpeechUserDataExport()
                .userId(userId)
                .recordings(recordings.exportUser(userId).stream()
                        .map(row -> new SpeechUserDataExportRecordingsInner()
                                .recordingId(row.recordingId())
                                .status(com.toefly.speech.adapter.in.web.dto.RecordingStatus.fromValue(row.status()))
                                .durationMs((int) row.durationMs())
                                .createdAt(OffsetDateTime.ofInstant(row.createdAt(), ZoneOffset.UTC))
                                .audioDeleted(row.audioDeleted())
                                .submissionId(row.submissionId())
                                .itemOrdinal(row.itemOrdinal())
                                .transcript(row.transcript())
                                .pronScore(row.pronScore()))
                        .toList()));
    }
}
