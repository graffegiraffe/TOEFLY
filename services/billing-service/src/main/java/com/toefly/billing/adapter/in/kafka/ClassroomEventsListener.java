package com.toefly.billing.adapter.in.kafka;

import com.toefly.billing.application.port.in.LifecycleUseCase;
import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.classroom.StudentEnrolledV1;
import com.toefly.events.classroom.StudentUnenrolledV1;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** A joined student takes a seat of the tutor (docs/04 §5.8); a student who left frees it (AC-26.02.2). */
@Component
public class ClassroomEventsListener {

    private final ProcessedEventGuard guard;
    private final LifecycleUseCase lifecycle;

    public ClassroomEventsListener(ProcessedEventGuard guard, LifecycleUseCase lifecycle) {
        this.guard = guard;
        this.lifecycle = lifecycle;
    }

    @ToeflyListener(id = "billing-student-enrolled", topics = "toefly.classroom.student-enrolled.v1")
    void onEnrolled(ConsumerRecord<String, StudentEnrolledV1> record) {
        StudentEnrolledV1 event = record.value();
        if (event == null) {
            return; // tombstone after an erasure
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.enrolled",
                () -> lifecycle.studentEnrolled(
                        event.getTutorId(), event.getStudentId(), event.getCorrelationId(), event.getEventId()));
    }

    @ToeflyListener(id = "billing-student-unenrolled", topics = "toefly.classroom.student-unenrolled.v1")
    void onUnenrolled(ConsumerRecord<String, StudentUnenrolledV1> record) {
        StudentUnenrolledV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ClassroomEventsListener.unenrolled",
                () -> lifecycle.studentUnenrolled(
                        event.getTutorId(), event.getStudentId(), event.getCorrelationId(), event.getEventId()));
    }
}
