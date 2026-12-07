package com.toefly.planning.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.mockexam.ExamCompletedV1;
import com.toefly.planning.application.port.in.TrackAttemptUseCase;
import com.toefly.planning.application.port.out.Cause;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** A completed mock exam closes its {@code MOCK_EXAM} task of the week (docs/04 §5.6, docs/12 phase 7 decision 6). */
@Component
public class MockExamEventsListener {

    private final ProcessedEventGuard guard;
    private final TrackAttemptUseCase attempts;

    public MockExamEventsListener(ProcessedEventGuard guard, TrackAttemptUseCase attempts) {
        this.guard = guard;
        this.attempts = attempts;
    }

    @ToeflyListener(id = "exam-completed", topics = "toefly.mockexam.exam-completed.v1")
    void onCompleted(ConsumerRecord<String, ExamCompletedV1> record) {
        ExamCompletedV1 event = record.value();
        if (event == null || event.getWeekTaskId() == null) {
            return;
        }
        guard.runOnce(
                record,
                "MockExamEventsListener.completed",
                () -> attempts.examCompleted(
                        event.getUserId(),
                        event.getWeekTaskId(),
                        event.getSessionId(),
                        event.getCompletedAt(),
                        new Cause(event.getCorrelationId(), event.getEventId())));
    }
}
