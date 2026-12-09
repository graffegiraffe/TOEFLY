package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.InternalApi;
import com.toefly.classroom.adapter.in.web.dto.ClassroomUserDataExport;
import com.toefly.classroom.adapter.in.web.dto.EnrollmentStatus;
import com.toefly.classroom.adapter.in.web.dto.InternalEnrollmentList;
import com.toefly.classroom.adapter.in.web.dto.TutorWorkspace;
import com.toefly.classroom.adapter.in.web.dto.TutorWorkspaceRequest;
import com.toefly.classroom.application.port.in.ExportUseCase;
import com.toefly.classroom.application.port.in.WorkspaceUseCase;
import com.toefly.classroom.domain.tutor.WorkspaceState;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

/** Steps of the billing saga and the GDPR export (docs/05 §9.3.6); {@code /internal/**} needs the service token. */
@RestController
public class InternalController implements InternalApi {

    /** docs/05 §9.3.6: at most 30 items, no paging. */
    static final int MAX_ENROLLMENTS = 30;

    private final WorkspaceUseCase workspaces;
    private final ExportUseCase export;

    public InternalController(WorkspaceUseCase workspaces, ExportUseCase export) {
        this.workspaces = workspaces;
        this.export = export;
    }

    @Override
    public ResponseEntity<TutorWorkspace> putWorkspace(UUID tutorId, TutorWorkspaceRequest request) {
        var workspace = workspaces.put(
                tutorId,
                WorkspaceState.valueOf(request.getState().getValue()),
                request.getSeatLimit(),
                request.getPlanTierCode());
        return ResponseEntity.ok(ClassroomDtoMapper.workspace(workspace));
    }

    @Override
    public ResponseEntity<InternalEnrollmentList> listTutorEnrollments(
            UUID tutorId, @Nullable EnrollmentStatus status) {
        // Only ACTIVE enrollments are kept per tutor for the saga; ENDED ones are history of the learner.
        List<com.toefly.classroom.domain.enrollment.Enrollment> items =
                status == EnrollmentStatus.ENDED ? List.of() : workspaces.activeEnrollments(tutorId);
        return ResponseEntity.ok(new InternalEnrollmentList()
                .items(items.stream()
                        .limit(MAX_ENROLLMENTS)
                        .map(ClassroomDtoMapper::internalEnrollment)
                        .toList()));
    }

    @Override
    public ResponseEntity<ClassroomUserDataExport> exportClassroomUserData(UUID userId) {
        return ResponseEntity.ok(ClassroomDtoMapper.export(export.export(userId)));
    }
}
