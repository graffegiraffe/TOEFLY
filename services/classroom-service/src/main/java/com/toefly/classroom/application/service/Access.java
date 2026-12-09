package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.SecurityLogPort;
import com.toefly.classroom.application.port.out.WorkspaceRepository;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.Workspace;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Who may touch whose data (INV-CLS-05): a tutor reaches a learner only through an ACTIVE enrollment, read from the
 * database on every request so that the end of a tutoring takes effect at once.
 */
@Component
class Access {

    private final EnrollmentRepository enrollments;
    private final WorkspaceRepository workspaces;
    private final SecurityLogPort security;

    Access(EnrollmentRepository enrollments, WorkspaceRepository workspaces, SecurityLogPort security) {
        this.enrollments = enrollments;
        this.workspaces = workspaces;
        this.security = security;
    }

    static void requireTutor(Caller caller) {
        if (!caller.tutor()) {
            throw ClassroomException.forbidden("forbidden", "Only tutors can do this.");
        }
    }

    static void requireStudent(Caller caller) {
        if (caller.tutor()) {
            throw ClassroomException.forbidden("tutor-cannot-join", "Tutor accounts can't join as students.");
        }
        if (!caller.student()) {
            throw ClassroomException.forbidden("forbidden", "Only learners can do this.");
        }
    }

    Workspace workspace(UUID tutorId) {
        return workspaces.find(tutorId).orElseGet(() -> Workspace.none(tutorId));
    }

    /** The tutor's ACTIVE enrollment with the learner, or {@code 403} written to the security log. */
    Enrollment studentOf(Caller tutor, UUID studentId, String operation) {
        requireTutor(tutor);
        return enrollments
                .findActiveByStudent(studentId)
                .filter(enrollment -> enrollment.tutorId().equals(tutor.userId()))
                .orElseThrow(() -> {
                    security.tutorDenied(tutor.userId(), studentId, operation);
                    return ClassroomException.notYourStudent();
                });
    }
}
