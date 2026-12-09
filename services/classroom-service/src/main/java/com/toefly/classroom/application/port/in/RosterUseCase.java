package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.enrollment.Enrollment;
import java.util.List;
import java.util.UUID;

/** The tutor's students (US-22.05 summary part, US-22.06). */
public interface RosterUseCase {

    Roster students(Caller tutor);

    /** {@code 403 not-your-student} without an ACTIVE enrollment, logged to the security log (AC-22.06.5). */
    Enrollment student(Caller tutor, UUID studentId);

    record Roster(List<Enrollment> students, int seatLimit, int seatsUsed) {}
}
