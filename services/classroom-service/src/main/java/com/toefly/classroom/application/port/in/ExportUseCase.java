package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.TutorProfile;
import com.toefly.classroom.domain.tutor.Workspace;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Classroom data of a user for the GDPR export (docs/05 §9.3.9). */
public interface ExportUseCase {

    UserData export(UUID userId);

    record UserData(
            UUID userId,
            @Nullable TutorProfile profile,
            @Nullable Workspace workspace,
            int seatsUsed,
            List<Enrollment> enrollments,
            List<Comment> comments) {}
}
