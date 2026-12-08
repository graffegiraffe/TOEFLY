package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.enrollment.Enrollment;
import java.util.List;
import java.util.UUID;

/** The learner's tutor and the end of a tutoring by either side (US-26.01, US-26.02, US-22.07). */
public interface EnrollmentUseCase {

    List<EnrollmentView> mine(Caller student);

    void end(Caller caller, UUID enrollmentId);

    record EnrollmentView(Enrollment enrollment) {}
}
