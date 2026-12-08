package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.RosterUseCase;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.Workspace;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RosterService implements RosterUseCase {

    private final EnrollmentRepository enrollments;
    private final Access access;

    public RosterService(EnrollmentRepository enrollments, Access access) {
        this.enrollments = enrollments;
        this.access = access;
    }

    @Override
    @Transactional(readOnly = true)
    public Roster students(Caller tutor) {
        Access.requireTutor(tutor);
        Workspace workspace = access.workspace(tutor.userId());
        if (!workspace.readable()) {
            throw ClassroomException.entitlementRequired();
        }
        List<Enrollment> active = enrollments.listActiveByTutor(tutor.userId());
        return new Roster(active, workspace.seatLimit(), active.size());
    }

    @Override
    @Transactional(readOnly = true)
    public Enrollment student(Caller tutor, UUID studentId) {
        return access.studentOf(tutor, studentId, "getStudent");
    }
}
