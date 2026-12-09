package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.Workspace;
import com.toefly.classroom.domain.tutor.WorkspaceState;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Steps of the billing saga (docs/05 §9.3.6). */
public interface WorkspaceUseCase {

    Workspace put(UUID tutorId, WorkspaceState state, int seatLimit, @Nullable String planTierCode);

    List<Enrollment> activeEnrollments(UUID tutorId);
}
