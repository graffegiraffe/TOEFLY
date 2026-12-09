package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.EnrollmentsApi;
import com.toefly.classroom.adapter.in.web.dto.EnrollmentList;
import com.toefly.classroom.application.port.in.EnrollmentUseCase;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** The learner's tutor, and the end of a tutoring by either side (US-26.01, US-26.02, US-22.07). */
@RestController
public class EnrollmentController implements EnrollmentsApi {

    private final EnrollmentUseCase enrollments;
    private final CurrentCaller caller;

    public EnrollmentController(EnrollmentUseCase enrollments, CurrentCaller caller) {
        this.enrollments = enrollments;
        this.caller = caller;
    }

    @Override
    @PreAuthorize("hasRole('STUDENT')")
    public ResponseEntity<EnrollmentList> listMyEnrollments() {
        return ResponseEntity.ok(new EnrollmentList()
                .items(enrollments.mine(caller.get()).stream()
                        .map(view -> ClassroomDtoMapper.enrollment(view.enrollment()))
                        .toList()));
    }

    @Override
    @PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
    public ResponseEntity<Void> endEnrollment(UUID enrollmentId) {
        enrollments.end(caller.get(), enrollmentId);
        return ResponseEntity.noContent().build();
    }
}
