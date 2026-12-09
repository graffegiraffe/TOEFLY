package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.dto.AuthorRole;
import com.toefly.classroom.adapter.in.web.dto.ClassroomUserDataExport;
import com.toefly.classroom.adapter.in.web.dto.CommentAnchor;
import com.toefly.classroom.adapter.in.web.dto.CommentTargetType;
import com.toefly.classroom.adapter.in.web.dto.DataScope;
import com.toefly.classroom.adapter.in.web.dto.EnrollmentEndedBy;
import com.toefly.classroom.adapter.in.web.dto.EnrollmentStatus;
import com.toefly.classroom.adapter.in.web.dto.InternalEnrollment;
import com.toefly.classroom.adapter.in.web.dto.InvitationPreview;
import com.toefly.classroom.adapter.in.web.dto.InvitationStatus;
import com.toefly.classroom.adapter.in.web.dto.StudentDetail;
import com.toefly.classroom.adapter.in.web.dto.StudentSummary;
import com.toefly.classroom.adapter.in.web.dto.TutorProfile;
import com.toefly.classroom.adapter.in.web.dto.TutorWorkspace;
import com.toefly.classroom.adapter.in.web.dto.TutorWorkspaceSummary;
import com.toefly.classroom.adapter.in.web.dto.WorkspaceState;
import com.toefly.classroom.application.port.in.ExportUseCase;
import com.toefly.classroom.application.port.in.InvitationUseCase;
import com.toefly.classroom.application.port.in.TutorProfileUseCase.ProfileView;
import com.toefly.classroom.domain.comment.Anchor;
import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.comment.TargetType;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.classroom.domain.tutor.Workspace;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Domain objects to the DTOs of classroom-service.yaml. */
final class ClassroomDtoMapper {

    private ClassroomDtoMapper() {}

    static TutorProfile profile(ProfileView view) {
        return new TutorProfile()
                .tutorId(view.tutorId())
                .displayName(view.displayName())
                .bio(view.bio())
                .timezone(view.timezone())
                .configured(view.configured())
                .version(view.version())
                .workspace(new TutorWorkspaceSummary()
                        .state(WorkspaceState.valueOf(view.workspace().state().name()))
                        .seatLimit(view.workspace().seatLimit())
                        .seatsUsed(view.workspace().seatsUsed())
                        .planTierCode(view.workspace().planTierCode()));
    }

    static com.toefly.classroom.adapter.in.web.dto.Invitation invitation(InvitationUseCase.InvitationView view) {
        var invitation = view.invitation();
        return new com.toefly.classroom.adapter.in.web.dto.Invitation()
                .invitationId(invitation.id())
                .code(invitation.code())
                .token(invitation.token())
                .url(view.url())
                .status(InvitationStatus.valueOf(view.status().name()))
                .maxUses(invitation.maxUses())
                .usesCount(invitation.usesCount())
                .targetEmail(invitation.targetEmail())
                .expiresAt(time(invitation.expiresAt()))
                .createdAt(time(invitation.createdAt()))
                .revokedAt(timeOrNull(invitation.revokedAt()));
    }

    static InvitationPreview preview(InvitationUseCase.Preview preview) {
        return new InvitationPreview()
                .tutorName(preview.tutorName())
                .tutorBio(preview.tutorBio())
                .valid(preview.valid())
                .expiresAt(time(preview.expiresAt()))
                .scopes(scopes(preview.scopes()))
                .hiddenFromTutor(List.of(
                        InvitationPreview.HiddenFromTutorEnum.TUTOR_CHAT,
                        InvitationPreview.HiddenFromTutorEnum.PAYMENTS));
    }

    static com.toefly.classroom.adapter.in.web.dto.Enrollment enrollment(Enrollment enrollment) {
        return new com.toefly.classroom.adapter.in.web.dto.Enrollment()
                .enrollmentId(enrollment.id())
                .tutorId(enrollment.tutorId())
                .tutorName(enrollment.tutorName())
                .studentId(enrollment.studentId())
                .status(EnrollmentStatus.valueOf(enrollment.status().name()))
                .scopes(scopes(enrollment.consent().scopes()))
                .startedAt(time(enrollment.startedAt()))
                .endedAt(timeOrNull(enrollment.endedAt()))
                .endedBy(
                        enrollment.endedBy() == null
                                ? null
                                : EnrollmentEndedBy.valueOf(enrollment.endedBy().name()));
    }

    static StudentSummary student(Enrollment enrollment) {
        return new StudentSummary()
                .studentId(enrollment.studentId())
                .enrollmentId(enrollment.id())
                .displayName(enrollment.studentName())
                .email(enrollment.studentEmail())
                .enrolledAt(time(enrollment.startedAt()));
    }

    static StudentDetail studentDetail(Enrollment enrollment) {
        return new StudentDetail()
                .studentId(enrollment.studentId())
                .enrollmentId(enrollment.id())
                .displayName(enrollment.studentName())
                .email(enrollment.studentEmail())
                .enrolledAt(time(enrollment.startedAt()))
                .scopes(scopes(enrollment.consent().scopes()));
    }

    static com.toefly.classroom.adapter.in.web.dto.CommentThread thread(CommentThread thread) {
        return new com.toefly.classroom.adapter.in.web.dto.CommentThread()
                .threadId(thread.id())
                .targetType(CommentTargetType.valueOf(thread.targetType().name()))
                .targetId(thread.targetId())
                .studentId(thread.studentId())
                .tutorId(thread.tutorId())
                .anchor(anchor(thread.anchor()))
                .resolved(thread.resolved())
                .createdAt(time(thread.createdAt()))
                .comments(thread.comments().stream()
                        .map(ClassroomDtoMapper::comment)
                        .toList());
    }

    static com.toefly.classroom.adapter.in.web.dto.Comment comment(Comment comment) {
        return new com.toefly.classroom.adapter.in.web.dto.Comment()
                .commentId(comment.id())
                .authorId(comment.authorId())
                .authorRole(AuthorRole.valueOf(comment.authorRole().name()))
                .authorName(comment.authorName())
                .body(comment.body())
                .createdAt(time(comment.createdAt()));
    }

    static TargetType targetType(CommentTargetType type) {
        return TargetType.valueOf(type.name());
    }

    static @Nullable Anchor anchor(@Nullable CommentAnchor anchor) {
        return anchor == null ? null : new Anchor(anchor.getStart(), anchor.getEnd(), anchor.getQuote());
    }

    static TutorWorkspace workspace(Workspace workspace) {
        return new TutorWorkspace()
                .tutorId(workspace.tutorId())
                .state(TutorWorkspace.StateEnum.fromValue(workspace.state().name()))
                .seatLimit(workspace.seatLimit())
                .updatedAt(time(workspace.updatedAt() == null ? Instant.EPOCH : workspace.updatedAt()));
    }

    static InternalEnrollment internalEnrollment(Enrollment enrollment) {
        return new InternalEnrollment()
                .enrollmentId(enrollment.id())
                .studentId(enrollment.studentId())
                .enrolledAt(time(enrollment.startedAt()));
    }

    static ClassroomUserDataExport export(ExportUseCase.UserData data) {
        var saved = data.profile();
        Workspace workspace = data.workspace() != null ? data.workspace() : Workspace.none(data.userId());
        return new ClassroomUserDataExport()
                .userId(data.userId())
                .tutorProfile(
                        saved == null
                                ? null
                                : new TutorProfile()
                                        .tutorId(saved.tutorId())
                                        .displayName(saved.displayName())
                                        .bio(saved.bio())
                                        .timezone(saved.timezone())
                                        .configured(true)
                                        .version(saved.version())
                                        .workspace(new TutorWorkspaceSummary()
                                                .state(WorkspaceState.valueOf(
                                                        workspace.state().name()))
                                                .seatLimit(workspace.seatLimit())
                                                .seatsUsed(data.seatsUsed())
                                                .planTierCode(workspace.planTierCode())))
                .enrollments(data.enrollments().stream()
                        .map(ClassroomDtoMapper::enrollment)
                        .toList())
                .comments(data.comments().stream()
                        .map(ClassroomDtoMapper::comment)
                        .toList());
    }

    private static @Nullable CommentAnchor anchor(@Nullable Anchor anchor) {
        return anchor == null
                ? null
                : new CommentAnchor().start(anchor.start()).end(anchor.end()).quote(anchor.quote());
    }

    private static List<DataScope> scopes(Collection<com.toefly.classroom.domain.enrollment.DataScope> scopes) {
        return scopes.stream()
                .map(scope -> DataScope.valueOf(scope.name()))
                .sorted()
                .toList();
    }

    static OffsetDateTime time(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    private static @Nullable OffsetDateTime timeOrNull(@Nullable Instant instant) {
        return instant == null ? null : time(instant);
    }
}
