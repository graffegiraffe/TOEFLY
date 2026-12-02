package com.toefly.tutoragent.adapter.in.web;

import com.toefly.tutoragent.adapter.in.web.api.InterviewSessionsApi;
import com.toefly.tutoragent.adapter.in.web.dto.InterviewSession;
import com.toefly.tutoragent.adapter.in.web.dto.InterviewSessionInterviewer;
import com.toefly.tutoragent.adapter.in.web.dto.InterviewSessionQuestionsInner;
import com.toefly.tutoragent.adapter.in.web.dto.InterviewSessionScenario;
import com.toefly.tutoragent.adapter.in.web.dto.InterviewSessionTimeline;
import com.toefly.tutoragent.adapter.in.web.dto.StartInterviewSessionRequest;
import com.toefly.tutoragent.application.port.in.InterviewSessionUseCase;
import com.toefly.tutoragent.domain.interview.InterviewScript;
import java.net.URI;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Take an Interview sessions of InterviewerAgent (docs/05 §6, docs/06 §5.9). */
@RestController
@PreAuthorize("hasRole('STUDENT')")
class InterviewSessionController implements InterviewSessionsApi {

    private final InterviewSessionUseCase interviews;
    private final CurrentUser user;

    InterviewSessionController(InterviewSessionUseCase interviews, CurrentUser user) {
        this.interviews = interviews;
        this.user = user;
    }

    @Override
    public ResponseEntity<InterviewSession> startInterviewSession(
            UUID idempotencyKey, StartInterviewSessionRequest body) {
        var session = interviews.start(user.id(), body.getItemSetId(), body.getWeekTaskId());
        return ResponseEntity.created(URI.create("/api/v1/interview-sessions/" + session.id()))
                .body(dto(session));
    }

    @Override
    public ResponseEntity<InterviewSession> getInterviewSession(UUID sessionId) {
        return ResponseEntity.ok(dto(interviews.get(user.id(), sessionId)));
    }

    private static InterviewSession dto(com.toefly.tutoragent.domain.interview.InterviewSession session) {
        InterviewScript script = session.script();
        return new InterviewSession()
                .sessionId(session.id())
                .itemSetId(session.itemSetId())
                .scenario(new InterviewSessionScenario()
                        .text(script.scenario().text())
                        .audioUrl(URI.create(script.scenario().audioUrl())))
                .interviewer(new InterviewSessionInterviewer()
                        .name(script.interviewerName())
                        .voice(script.voice()))
                .questions(script.questions().stream()
                        .map(q -> new InterviewSessionQuestionsInner()
                                .ordinal(q.ordinal())
                                .kind(InterviewSessionQuestionsInner.KindEnum.fromValue(q.kind()))
                                .audioUrl(URI.create(q.audioUrl()))
                                .responseSeconds(q.responseSeconds()))
                        .toList())
                .timeline(new InterviewSessionTimeline()
                        .prepSec(script.timeline().prepSec())
                        .beepBeforeRecord(script.timeline().beepBeforeRecord())
                        .autoAdvance(script.timeline().autoAdvance())
                        .allowReplay(script.timeline().allowReplay()))
                .submissionId(session.submissionId())
                .createdAt(OffsetDateTime.ofInstant(session.createdAt(), ZoneOffset.UTC));
    }
}
