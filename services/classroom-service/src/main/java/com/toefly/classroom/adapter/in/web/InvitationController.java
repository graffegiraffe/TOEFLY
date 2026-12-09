package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.InvitationsApi;
import com.toefly.classroom.adapter.in.web.dto.AcceptInvitationRequest;
import com.toefly.classroom.adapter.in.web.dto.CreateInvitationRequest;
import com.toefly.classroom.adapter.in.web.dto.Enrollment;
import com.toefly.classroom.adapter.in.web.dto.Invitation;
import com.toefly.classroom.adapter.in.web.dto.InvitationList;
import com.toefly.classroom.adapter.in.web.dto.InvitationPreview;
import com.toefly.classroom.adapter.in.web.dto.InvitationStatus;
import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.InvitationUseCase;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Invitations by link and code (US-22.02) and their acceptance by a learner (US-22.03). */
@RestController
public class InvitationController implements InvitationsApi {

    private final InvitationUseCase invitations;
    private final CurrentCaller caller;
    private final IdempotentExecution idempotent;

    public InvitationController(InvitationUseCase invitations, CurrentCaller caller, IdempotentExecution idempotent) {
        this.invitations = invitations;
        this.caller = caller;
        this.idempotent = idempotent;
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<Invitation> createInvitation(UUID idempotencyKey, @Nullable CreateInvitationRequest request) {
        Caller tutor = caller.get();
        return idempotent.run(
                tutor.userId(),
                idempotencyKey,
                "createInvitation",
                request,
                Invitation.class,
                () -> ClassroomDtoMapper.invitation(invitations.create(
                        tutor,
                        request == null ? null : request.getMaxUses(),
                        request == null ? null : request.getTargetEmail())));
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<InvitationList> listInvitations(@Nullable InvitationStatus status) {
        var filter =
                status == null ? null : com.toefly.classroom.domain.invitation.InvitationStatus.valueOf(status.name());
        return ResponseEntity.ok(new InvitationList()
                .items(invitations.list(caller.get(), filter).stream()
                        .map(ClassroomDtoMapper::invitation)
                        .toList()));
    }

    @Override
    @PreAuthorize("hasRole('TUTOR')")
    public ResponseEntity<Void> revokeInvitation(UUID invitationId) {
        invitations.revoke(caller.get(), invitationId);
        return ResponseEntity.noContent().build();
    }

    @Override
    public ResponseEntity<InvitationPreview> previewInvitation(String code) {
        return ResponseEntity.ok(ClassroomDtoMapper.preview(invitations.preview(code)));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Enrollment> acceptInvitation(
            UUID idempotencyKey, String code, @Nullable AcceptInvitationRequest request) {
        Caller student = caller.get();
        boolean replace = request != null && Boolean.TRUE.equals(request.getReplaceCurrentTutor());
        return idempotent.run(
                student.userId(),
                idempotencyKey,
                "acceptInvitation:" + code,
                request,
                Enrollment.class,
                () -> ClassroomDtoMapper.enrollment(
                        invitations.accept(student, code, replace).enrollment()));
    }
}
