package com.toefly.assessment.adapter.in.kafka;

import com.toefly.assessment.application.port.in.TutorLinkUseCase;
import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Enrollments open and close the tutor's access to submissions and estimates (INV-CLS-05, AC-26.02.4). */
@Component
public class ClassroomEventsListener {

    private final ProcessedEventGuard guard;
    private final TutorLinkUseCase links;

    public ClassroomEventsListener(ProcessedEventGuard guard, TutorLinkUseCase links) {
        this.guard = guard;
        this.links = links;
    }

    @ToeflyListener(id = "assessment-student-enrolled", topics = "toefly.classroom.student-enrolled.v1")
    void onEnrolled(ConsumerRecord<String, StudentEnrolledV1> record) {
        StudentEnrolledV1 event = record.value();
        if (event == null) {
            return; // tombstone after an erasure
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.enrolled",
                () -> links.enrolled(event.getTutorId(), event.getStudentId()));
    }

    @ToeflyListener(id = "assessment-student-unenrolled", topics = "toefly.classroom.student-unenrolled.v1")
    void onUnenrolled(ConsumerRecord<String, StudentUnenrolledV1> record) {
        StudentUnenrolledV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.unenrolled",
                () -> links.unenrolled(event.getTutorId(), event.getStudentId()));
    }
}
