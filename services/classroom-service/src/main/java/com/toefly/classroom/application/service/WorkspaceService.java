package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.WorkspaceUseCase;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.application.port.out.WorkspaceRepository;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.Workspace;
import com.toefly.classroom.domain.tutor.WorkspaceState;
import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The billing saga switches the workspace and reads the students on seats (docs/05 §9.3.6). */
@Service
public class WorkspaceService implements WorkspaceUseCase {

    private final WorkspaceRepository workspaces;
    private final EnrollmentRepository enrollments;
    private final Clock clock;

    public WorkspaceService(WorkspaceRepository workspaces, EnrollmentRepository enrollments, Clock clock) {
        this.workspaces = workspaces;
        this.enrollments = enrollments;
        this.clock = clock;
    }

    /** Idempotent: the same values leave the stored state as it is. */
    @Override
    @Transactional
    public Workspace put(UUID tutorId, WorkspaceState state, int seatLimit, @Nullable String planTierCode) {
        if (state == WorkspaceState.NONE) {
            throw ClassroomException.invalid("state must be ACTIVE or SUSPENDED.");
        }
        var current = workspaces.lock(tutorId);
        if (current.isPresent()
                && current.get().state() == state
                && current.get().seatLimit() == seatLimit
                && Objects.equals(current.get().planTierCode(), planTierCode)) {
            return current.get();
        }
        Workspace workspace = new Workspace(tutorId, state, seatLimit, planTierCode, clock.instant());
        workspaces.upsert(workspace);
        return workspace;
    }

    @Override
    @Transactional(readOnly = true)
    public List<Enrollment> activeEnrollments(UUID tutorId) {
        return enrollments.listActiveByTutor(tutorId);
    }
}
