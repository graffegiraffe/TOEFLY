package com.toefly.notification.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.classroom.CommentAddedV1;
import com.toefly.events.classroom.CommentAuthorRole;
import com.toefly.events.classroom.EnrollmentEndedBy;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import com.toefly.notification.application.port.in.EventNotificationsUseCase;
import com.toefly.notification.application.port.in.EventNotificationsUseCase.EventRef;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Enrollments and comment threads of classroom-service. */
@Component
public class ClassroomEventsListener {

    private final ProcessedEventGuard guard;
    private final EventNotificationsUseCase notifications;

    public ClassroomEventsListener(ProcessedEventGuard guard, EventNotificationsUseCase notifications) {
        this.guard = guard;
        this.notifications = notifications;
    }

    @ToeflyListener(id = "notification-student-enrolled", topics = "toefly.classroom.student-enrolled.v1")
    void onEnrolled(ConsumerRecord<String, StudentEnrolledV1> record) {
        StudentEnrolledV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.enrolled",
                () -> notifications.studentEnrolled(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getEnrollmentId(),
                        event.getTutorId(),
                        event.getStudentId()));
    }

    @ToeflyListener(id = "notification-student-unenrolled", topics = "toefly.classroom.student-unenrolled.v1")
    void onUnenrolled(ConsumerRecord<String, StudentUnenrolledV1> record) {
        StudentUnenrolledV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.unenrolled",
                () -> notifications.studentUnenrolled(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getEnrollmentId(),
                        event.getTutorId(),
                        event.getStudentId(),
                        event.getEndedBy() == EnrollmentEndedBy.STUDENT));
    }

    @ToeflyListener(id = "notification-comment-added", topics = "toefly.classroom.comment-added.v1")
    void onComment(ConsumerRecord<String, CommentAddedV1> record) {
        CommentAddedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.comment",
                () -> notifications.commentAdded(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getThreadId(),
                        event.getTutorId(),
                        event.getAuthorId(),
                        event.getAuthorRole() == CommentAuthorRole.TUTOR,
                        List.copyOf(event.getRecipients()),
                        event.getTargetType().name(),
                        event.getTargetId()));
    }
}
