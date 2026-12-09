package com.toefly.mockexam.adapter.in.web;

import com.toefly.mockexam.adapter.in.web.api.ExamSessionsApi;
import com.toefly.mockexam.adapter.in.web.dto.ExamAnswerRequest;
import com.toefly.mockexam.adapter.in.web.dto.ExamAnswerState;
import com.toefly.mockexam.adapter.in.web.dto.ExamKind;
import com.toefly.mockexam.adapter.in.web.dto.ExamModule;
import com.toefly.mockexam.adapter.in.web.dto.ExamModuleTransition;
import com.toefly.mockexam.adapter.in.web.dto.ExamSession;
import com.toefly.mockexam.adapter.in.web.dto.ExamSessionPage;
import com.toefly.mockexam.adapter.in.web.dto.ExamSessionStatus;
import com.toefly.mockexam.adapter.in.web.dto.StartExamSessionRequest;
import com.toefly.mockexam.adapter.in.web.dto.SubmitExamModuleRequest;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.AnswerState;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.ModuleView;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Page;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Transition;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** Diagnostic and mock exam sessions (docs/05 §6.9). */
@RestController
@PreAuthorize("hasRole('STUDENT')")
public class ExamSessionController implements ExamSessionsApi {

    private final ExamSessionUseCase sessions;
    private final CurrentUser currentUser;
    private final ExamDtoMapper mapper;
    private final JsonMapper json;

    public ExamSessionController(
            ExamSessionUseCase sessions, CurrentUser currentUser, ExamDtoMapper mapper, JsonMapper json) {
        this.sessions = sessions;
        this.currentUser = currentUser;
        this.mapper = mapper;
        this.json = json;
    }

    @Override
    public ResponseEntity<ExamSession> startExamSession(UUID idempotencyKey, StartExamSessionRequest request) {
        com.toefly.mockexam.domain.session.ExamSession session = sessions.start(
                currentUser.id(),
                com.toefly.mockexam.domain.exam.ExamKind.valueOf(
                        request.getKind().getValue()),
                request.getWeekTaskId(),
                idempotencyKey);
        return ResponseEntity.status(HttpStatus.CREATED)
                .location(URI.create("/api/v1/exam-sessions/" + session.id()))
                .body(session(session));
    }

    @Override
    public ResponseEntity<ExamSessionPage> listExamSessions(
            @Nullable ExamKind kind, @Nullable ExamSessionStatus status, Integer limit, @Nullable String cursor) {
        Page<com.toefly.mockexam.domain.session.ExamSession> page = sessions.list(
                currentUser.id(),
                kind == null ? null : com.toefly.mockexam.domain.exam.ExamKind.valueOf(kind.getValue()),
                status == null ? null : com.toefly.mockexam.domain.session.ExamSessionStatus.valueOf(status.getValue()),
                cursor,
                limit);
        return ResponseEntity.ok(new ExamSessionPage()
                .items(page.items().stream().map(this::session).toList())
                .nextCursor(page.nextCursor()));
    }

    @Override
    public ResponseEntity<ExamSession> getExamSession(UUID sessionId) {
        return ResponseEntity.ok(session(sessions.get(currentUser.id(), sessionId)));
    }

    @Override
    public ResponseEntity<ExamModule> getCurrentExamModule(UUID sessionId) {
        ModuleView view = sessions.currentModule(currentUser.id(), sessionId);
        return ResponseEntity.ok(
                mapper.module(view, sessions.timerScale(view.session().kind())));
    }

    @Override
    public ResponseEntity<ExamAnswerState> recordExamModuleAnswer(
            UUID sessionId, UUID moduleId, UUID itemId, ExamAnswerRequest request) {
        AnswerState state = sessions.recordAnswer(
                currentUser.id(),
                sessionId,
                moduleId,
                itemId,
                json.valueToTree(request.getAnswer()),
                request.getAnsweredInMs());
        return ResponseEntity.ok(new ExamAnswerState()
                .itemId(state.itemId())
                .answered(state.answered())
                .recordedAt(ExamDtoMapper.required(state.recordedAt()))
                .deadlineAt(ExamDtoMapper.required(state.deadlineAt())));
    }

    @Override
    public ResponseEntity<ExamModuleTransition> submitExamModule(
            UUID idempotencyKey, UUID sessionId, UUID moduleId, @Nullable SubmitExamModuleRequest request) {
        List<UUID> submissionIds =
                request == null || request.getSubmissionIds() == null ? List.of() : request.getSubmissionIds();
        boolean skipped = request != null && Boolean.TRUE.equals(request.getSpeakingSkipped());
        Transition transition =
                sessions.submitModule(currentUser.id(), sessionId, moduleId, submissionIds, skipped, idempotencyKey);
        double scale = sessions.timerScale(transition.session().kind());
        return ResponseEntity.ok(new ExamModuleTransition()
                .session(mapper.session(transition.session(), scale))
                .nextModule(transition.nextModule() == null ? null : mapper.module(transition.nextModule(), scale)));
    }

    @Override
    public ResponseEntity<ExamSession> abandonExamSession(UUID sessionId) {
        return ResponseEntity.ok(session(sessions.abandon(currentUser.id(), sessionId)));
    }

    private ExamSession session(com.toefly.mockexam.domain.session.ExamSession session) {
        return mapper.session(session, sessions.timerScale(session.kind()));
    }
}
