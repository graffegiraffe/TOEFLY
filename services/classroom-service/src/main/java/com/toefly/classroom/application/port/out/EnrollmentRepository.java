package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.enrollment.Enrollment;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EnrollmentRepository {

    void insert(Enrollment enrollment);

    void update(Enrollment enrollment);

    Optional<Enrollment> findById(UUID id);

    Optional<Enrollment> findActiveByStudent(UUID studentId);

    List<Enrollment> listActiveByTutor(UUID tutorId);

    int countActiveByTutor(UUID tutorId);

    /** Every enrollment the user is part of, as learner or tutor, newest first. */
    List<Enrollment> listByUser(UUID userId);
}
