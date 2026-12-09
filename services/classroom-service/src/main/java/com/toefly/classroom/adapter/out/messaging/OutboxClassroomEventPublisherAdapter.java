package com.toefly.classroom.adapter.out.messaging;

import com.toefly.classroom.application.port.out.ClassroomEventPublisherPort;
import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.enrollment.Enrollment;
import com.toefly.common.outbox.IntegrationEvent;
import com.toefly.common.outbox.IntegrationEventPublisher;
import com.toefly.events.classroom.CommentAddedV1;
import com.toefly.events.classroom.CommentAuthorRole;
import com.toefly.events.classroom.CommentTargetType;
import com.toefly.events.classroom.EnrollmentEndedBy;
import com.toefly.events.classroom.EnrollmentScope;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.apache.avro.specific.SpecificRecord;
import org.springframework.stereotype.Component;

/** Classroom events through the transactional outbox; the key of every topic is the learner (docs/04 §6). */
@Component
public class OutboxClassroomEventPublisherAdapter implements ClassroomEventPublisherPort {

    static final String ENROLLED = "toefly.classroom.student-enrolled.v1";
    static final String UNENROLLED = "toefly.classroom.student-unenrolled.v1";
    static final String COMMENT_ADDED = "toefly.classroom.comment-added.v1";

    private final IntegrationEventPublisher publisher;

    public OutboxClassroomEventPublisherAdapter(IntegrationEventPublisher publisher) {
        this.publisher = publisher;
    }

    @Override
    public void studentEnrolled(Enrollment enrollment) {
        UUID eventId = UUID.randomUUID();
        Instant at = enrollment.startedAt();
        publish(
                eventId,
                ENROLLED,
                "Enrollment",
                enrollment.id(),
                enrollment.studentId(),
                "enrollments/" + enrollment.id(),
                at,
                StudentEnrolledV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(at)
                        .setUserId(enrollment.studentId())
                        .setCorrelationId(null)
                        .setCausationId(null)
                        .setEnrollmentId(enrollment.id())
                        .setTutorId(enrollment.tutorId())
                        .setStudentId(enrollment.studentId())
                        .setScopes(enrollment.consent().scopes().stream()
                                .map(scope -> EnrollmentScope.valueOf(scope.name()))
                                .toList())
                        .setEnrolledAt(at)
                        .build());
    }

    @Override
    public void studentUnenrolled(Enrollment enrollment) {
        UUID eventId = UUID.randomUUID();
        Instant at = Objects.requireNonNull(enrollment.endedAt());
        publish(
                eventId,
                UNENROLLED,
                "Enrollment",
                enrollment.id(),
                enrollment.studentId(),
                "enrollments/" + enrollment.id(),
                at,
                StudentUnenrolledV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(at)
                        .setUserId(enrollment.studentId())
                        .setCorrelationId(null)
                        .setCausationId(null)
                        .setEnrollmentId(enrollment.id())
                        .setTutorId(enrollment.tutorId())
                        .setStudentId(enrollment.studentId())
                        .setEndedBy(EnrollmentEndedBy.valueOf(
                                Objects.requireNonNull(enrollment.endedBy()).name()))
                        .setEndedAt(at)
                        .build());
    }

    @Override
    public void commentAdded(CommentThread thread, Comment comment) {
        UUID eventId = UUID.randomUUID();
        Instant at = comment.createdAt();
        publish(
                eventId,
                COMMENT_ADDED,
                "CommentThread",
                thread.id(),
                thread.studentId(),
                "comment-threads/" + thread.id(),
                at,
                CommentAddedV1.newBuilder()
                        .setEventId(eventId)
                        .setOccurredAt(at)
                        .setUserId(thread.studentId())
                        .setCorrelationId(null)
                        .setCausationId(null)
                        .setThreadId(thread.id())
                        .setCommentId(comment.id())
                        .setTutorId(thread.tutorId())
                        .setAuthorId(comment.authorId())
                        .setAuthorRole(
                                CommentAuthorRole.valueOf(comment.authorRole().name()))
                        .setRecipients(List.of(thread.recipientOf(comment.authorId())))
                        .setTargetType(
                                CommentTargetType.valueOf(thread.targetType().name()))
                        .setTargetId(thread.targetId())
                        .setFirstInThread(thread.comments().size() == 1)
                        .build());
    }

    private void publish(
            UUID eventId,
            String topic,
            String aggregateType,
            UUID aggregateId,
            UUID studentId,
            String subject,
            Instant at,
            SpecificRecord payload) {
        publisher.publish(new IntegrationEvent(
                eventId,
                topic,
                aggregateType,
                aggregateId.toString(),
                studentId.toString(),
                subject,
                at,
                studentId,
                null,
                null,
                payload));
    }
}
