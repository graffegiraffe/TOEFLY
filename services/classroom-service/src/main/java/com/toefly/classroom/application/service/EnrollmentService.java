package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.EnrollmentUseCase;
import com.toefly.classroom.application.port.out.ClassroomEventPublisherPort;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.domain.enrollment.EndedBy;
import com.toefly.classroom.domain.enrollment.Enrollment;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Either side ends a tutoring at any time (AC-22.07.1, AC-26.02.1); {@code student-unenrolled} leaves in the same
 * transaction, and every data holder closes the tutor's access when it arrives.
 */
@Service
public class EnrollmentService implements EnrollmentUseCase {

    private final EnrollmentRepository enrollments;
    private final ClassroomEventPublisherPort events;
    private final Clock clock;

    public EnrollmentService(EnrollmentRepository enrollments, ClassroomEventPublisherPort events, Clock clock) {
        this.enrollments = enrollments;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional(readOnly = true)
    public List<EnrollmentView> mine(Caller student) {
        Access.requireStudent(student);
        return enrollments.listByUser(student.userId()).stream()
                .filter(enrollment -> enrollment.studentId().equals(student.userId()))
                .map(EnrollmentView::new)
                .toList();
    }

    @Override
    @Transactional
    public void end(Caller caller, UUID enrollmentId) {
        Enrollment enrollment = enrollments
                .findById(enrollmentId)
                .filter(found -> caller.tutor()
                        ? found.tutorId().equals(caller.userId())
                        : found.studentId().equals(caller.userId()))
                .orElseThrow(() -> ClassroomException.notFound("No such tutoring."));
        enrollment.end(caller.tutor() ? EndedBy.TUTOR : EndedBy.STUDENT, clock.instant());
        enrollments.update(enrollment);
        events.studentUnenrolled(enrollment);
    }
}
