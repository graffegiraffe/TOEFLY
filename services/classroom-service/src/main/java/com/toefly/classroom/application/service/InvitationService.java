package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.EnrollmentUseCase.EnrollmentView;
import com.toefly.classroom.application.port.in.InvitationUseCase;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.InvitationRepository;
import com.toefly.classroom.application.port.out.TutorProfileRepository;
import com.toefly.classroom.application.port.out.TutorSeatsPort;
import com.toefly.classroom.domain.enrollment.DataScope;
import com.toefly.classroom.domain.invitation.Invitation;
import com.toefly.classroom.domain.invitation.InvitationCodes;
import com.toefly.classroom.domain.invitation.InvitationCodes.Reference;
import com.toefly.classroom.domain.invitation.InvitationStatus;
import com.toefly.classroom.domain.tutor.TutorProfile;
import com.toefly.classroom.domain.tutor.Workspace;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Invitations (US-22.02) and their acceptance (US-22.03, docs/04 §5.8). Acceptance fails closed: without a seat
 * confirmed by billing-service no enrollment is created (INV-CLS-02).
 */
@Service
public class InvitationService implements InvitationUseCase {

    static final int LIST_LIMIT = 100;
    static final int CODE_RETRIES = 5;

    private final InvitationRepository invitations;
    private final EnrollmentRepository enrollments;
    private final TutorProfileRepository profiles;
    private final TutorSeatsPort seats;
    private final CodeAttempts codeAttempts;
    private final Joining joining;
    private final Access access;
    private final ClassroomSettings settings;
    private final Clock clock;

    public InvitationService(
            InvitationRepository invitations,
            EnrollmentRepository enrollments,
            TutorProfileRepository profiles,
            TutorSeatsPort seats,
            CodeAttempts codeAttempts,
            Joining joining,
            Access access,
            ClassroomSettings settings,
            Clock clock) {
        this.invitations = invitations;
        this.enrollments = enrollments;
        this.profiles = profiles;
        this.seats = seats;
        this.codeAttempts = codeAttempts;
        this.joining = joining;
        this.access = access;
        this.settings = settings;
        this.clock = clock;
    }

    @Override
    @Transactional
    public InvitationView create(Caller tutor, @Nullable Integer maxUses, @Nullable String targetEmail) {
        Access.requireTutor(tutor);
        Workspace workspace = access.workspace(tutor.userId());
        if (!workspace.active()) {
            throw ClassroomException.entitlementRequired();
        }
        int free = workspace.freeSeats(enrollments.countActiveByTutor(tutor.userId()));
        if (free == 0) {
            throw ClassroomException.conflict(
                    "seat-limit-reached", "All " + workspace.seatLimit() + " seats are taken.");
        }
        Optional<TutorProfile> profile = profiles.find(tutor.userId());
        Instant now = clock.instant();
        for (int attempt = 0; attempt < CODE_RETRIES; attempt++) {
            Invitation invitation = Invitation.create(
                    UUID.randomUUID(),
                    tutor.userId(),
                    TutorProfileService.tutorName(tutor, profile),
                    InvitationCodes.newToken(),
                    InvitationCodes.newCode(),
                    maxUses == null ? free : maxUses,
                    targetEmail,
                    now);
            if (invitations.insert(invitation)) {
                return view(invitation, now);
            }
        }
        throw new IllegalStateException("No free invitation code after " + CODE_RETRIES + " attempts");
    }

    @Override
    @Transactional(readOnly = true)
    public List<InvitationView> list(Caller tutor, @Nullable InvitationStatus status) {
        Access.requireTutor(tutor);
        Instant now = clock.instant();
        return invitations.listByTutor(tutor.userId(), LIST_LIMIT).stream()
                .map(invitation -> view(invitation, now))
                .filter(view -> status == null || view.status() == status)
                .toList();
    }

    @Override
    @Transactional
    public void revoke(Caller tutor, UUID invitationId) {
        Access.requireTutor(tutor);
        Invitation invitation = invitations
                .findById(invitationId)
                .filter(found -> found.tutorId().equals(tutor.userId()))
                .orElseThrow(() -> ClassroomException.notFound("No such invitation."));
        invitation.revoke(clock.instant());
        invitations.update(invitation);
    }

    @Override
    @Transactional(readOnly = true)
    public Preview preview(String codeOrToken) {
        Invitation invitation = InvitationCodes.parse(codeOrToken)
                .flatMap(reference -> invitations.find(reference, false))
                .orElseThrow(() -> ClassroomException.notFound("No such invitation."));
        Instant now = clock.instant();
        if (!invitation.validAt(now)) {
            throw expired();
        }
        String bio = profiles.find(invitation.tutorId()).map(TutorProfile::bio).orElse(null);
        return new Preview(invitation.tutorName(), bio, true, invitation.expiresAt(), DataScope.all());
    }

    @Override
    public EnrollmentView accept(Caller student, String codeOrToken, boolean replaceCurrentTutor) {
        Access.requireStudent(student);
        codeAttempts.ensureNotLocked(student.userId());
        Optional<Reference> reference = InvitationCodes.parse(codeOrToken);
        Optional<Invitation> found = reference.flatMap(ref -> invitations.find(ref, false));
        if (found.isEmpty()) {
            codeAttempts.failed(student.userId());
            throw ClassroomException.notFound("No invitation has this code.");
        }
        if (!found.get().validAt(clock.instant())) {
            throw expired();
        }
        // Fail closed before any lock is taken: no seat confirmed, no enrollment (docs/04 §3.13).
        TutorSeatsPort.Seats billed = seats.seats(found.get().tutorId());
        EnrollmentView view = joining.join(student, reference.get(), replaceCurrentTutor, billed);
        codeAttempts.succeeded(student.userId());
        return view;
    }

    private InvitationView view(Invitation invitation, Instant now) {
        return new InvitationView(invitation, invitation.statusAt(now), settings.joinUrl(invitation.token()));
    }

    static ClassroomException expired() {
        return ClassroomException.conflict(
                "invitation-expired", "This invitation is no longer valid. Ask your tutor for a new one.");
    }
}
