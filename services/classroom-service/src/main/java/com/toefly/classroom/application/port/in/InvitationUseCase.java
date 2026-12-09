package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.enrollment.DataScope;
import com.toefly.classroom.domain.invitation.Invitation;
import com.toefly.classroom.domain.invitation.InvitationStatus;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Invitations by link and code (US-22.02, US-22.03). */
public interface InvitationUseCase {

    InvitationView create(Caller tutor, @Nullable Integer maxUses, @Nullable String targetEmail);

    List<InvitationView> list(Caller tutor, @Nullable InvitationStatus status);

    void revoke(Caller tutor, UUID invitationId);

    Preview preview(String codeOrToken);

    EnrollmentUseCase.EnrollmentView accept(Caller student, String codeOrToken, boolean replaceCurrentTutor);

    record InvitationView(Invitation invitation, InvitationStatus status, String url) {}

    record Preview(
            String tutorName, @Nullable String tutorBio, boolean valid, Instant expiresAt, Set<DataScope> scopes) {}
}
