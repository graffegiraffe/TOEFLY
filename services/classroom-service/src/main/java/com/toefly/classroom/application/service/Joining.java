package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.EnrollmentUseCase.EnrollmentView;
import com.toefly.classroom.application.port.out.ClassroomEventPublisherPort;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.InvitationRepository;
import com.toefly.classroom.application.port.out.TutorSeatsPort;
import com.toefly.classroom.application.port.out.WorkspaceRepository;
import com.toefly.classroom.domain.enrollment.EndedBy;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.invitation.Invitation;
import com.toefly.classroom.domain.invitation.InvitationCodes.Reference;
import com.toefly.classroom.domain.tutor.Workspace;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * The transaction of an acceptance: the invitation and the tutor's workspace rows are locked, so the last seat and
 * the last use of an invitation go to one learner only (INV-CLS-01, INV-CLS-02, docs/04 §5.8).
 */
@Component
class Joining {

    private final InvitationRepository invitations;
    private final EnrollmentRepository enrollments;
    private final WorkspaceRepository workspaces;
    private final ClassroomEventPublisherPort events;
    private final Clock clock;

    Joining(
            InvitationRepository invitations,
            EnrollmentRepository enrollments,
            WorkspaceRepository workspaces,
            ClassroomEventPublisherPort events,
            Clock clock) {
        this.invitations = invitations;
        this.enrollments = enrollments;
        this.workspaces = workspaces;
        this.events = events;
        this.clock = clock;
    }

    @Transactional
    EnrollmentView join(Caller student, Reference reference, boolean replace, TutorSeatsPort.Seats billed) {
        Instant now = clock.instant();
        Invitation invitation =
                invitations.find(reference, true).orElseThrow(() -> ClassroomException.notFound("No such invitation."));
        if (!invitation.validAt(now)) {
            throw InvitationService.expired();
        }
        Optional<Enrollment> current = enrollments.findActiveByStudent(student.userId());
        if (current.isPresent()) {
            Enrollment existing = current.get();
            if (existing.tutorId().equals(invitation.tutorId())) {
                throw ClassroomException.conflict("already-enrolled", existing.tutorName() + " is already your tutor.");
            }
            if (!replace) {
                throw new ClassroomException(
                        ClassroomException.Kind.CONFLICT,
                        "already-enrolled",
                        "You can have one tutor at a time. Leave " + existing.tutorName() + " and join "
                                + invitation.tutorName() + "?",
                        Map.of("currentTutorName", existing.tutorName(), "newTutorName", invitation.tutorName()),
                        null);
            }
            existing.end(EndedBy.STUDENT, now);
            enrollments.update(existing);
            events.studentUnenrolled(existing);
        }
        Workspace workspace =
                workspaces.lock(invitation.tutorId()).orElseGet(() -> Workspace.none(invitation.tutorId()));
        int limit = Math.min(workspace.seatLimit(), billed.seatLimit());
        if (!workspace.active() || enrollments.countActiveByTutor(invitation.tutorId()) >= limit) {
            throw ClassroomException.conflict(
                    "seat-limit-reached", "Your tutor has no free seats right now. We've let them know.");
        }
        invitation.accept(now);
        invitations.update(invitation);
        Enrollment enrollment = Enrollment.start(
                UUID.randomUUID(),
                invitation.tutorId(),
                invitation.tutorName(),
                student.userId(),
                student.displayName(),
                student.email(),
                invitation.id(),
                now);
        enrollments.insert(enrollment);
        events.studentEnrolled(enrollment);
        return new EnrollmentView(enrollment);
    }

}
