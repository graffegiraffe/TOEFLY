package com.toefly.planning.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import com.toefly.planning.application.port.in.TutorLinkUseCase;
import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.TutorLinkPort.TutorLink;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/**
 * The learners of each tutor (AC-22.03.2): the next weeks of a linked learner wait for the tutor; when the learner
 * leaves, the tutor loses access at once and a waiting draft goes out (AC-22.07.2, AC-26.02.5).
 */
@Component
public class ClassroomEventsListener {

    private final ProcessedEventGuard guard;
    private final TutorLinkUseCase links;

    public ClassroomEventsListener(ProcessedEventGuard guard, TutorLinkUseCase links) {
        this.guard = guard;
        this.links = links;
    }

    @ToeflyListener(id = "planning-student-enrolled", topics = "toefly.classroom.student-enrolled.v1")
    void onEnrolled(ConsumerRecord<String, StudentEnrolledV1> record) {
        StudentEnrolledV1 event = record.value();
        if (event == null) {
            return; // tombstone after an erasure
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.enrolled",
                () -> links.studentEnrolled(new TutorLink(
                        event.getTutorId(),
                        event.getStudentId(),
                        event.getEnrollmentId(),
                        event.getScopes().stream().map(Enum::name).toList(),
                        event.getEnrolledAt())));
    }

    @ToeflyListener(id = "planning-student-unenrolled", topics = "toefly.classroom.student-unenrolled.v1")
    void onUnenrolled(ConsumerRecord<String, StudentUnenrolledV1> record) {
        StudentUnenrolledV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.unenrolled",
                () -> links.studentUnenrolled(
                        event.getTutorId(),
                        event.getStudentId(),
                        new Cause(event.getCorrelationId(), event.getEventId())));
    }
}
