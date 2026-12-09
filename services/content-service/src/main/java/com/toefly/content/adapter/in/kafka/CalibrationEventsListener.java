package com.toefly.content.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.content.application.port.in.CalibrationUseCase;
import com.toefly.content.application.port.in.CalibrationUseCase.Answer;
import com.toefly.content.application.port.in.CalibrationUseCase.ScoredAttempt;
import com.toefly.events.practice.AttemptScoredV1;
import com.toefly.events.profile.AccountDeletionRequestedV1;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/**
 * Answers of learners for the difficulty of items (docs/08 §9.4) and the deletion of an account's answers (docs/03
 * §14.1).
 */
@Component
public class CalibrationEventsListener {

    private final ProcessedEventGuard guard;
    private final CalibrationUseCase calibration;

    public CalibrationEventsListener(ProcessedEventGuard guard, CalibrationUseCase calibration) {
        this.guard = guard;
        this.calibration = calibration;
    }

    @ToeflyListener(id = "content-attempt-scored", topics = "toefly.practice.attempt-scored.v1")
    void onScored(ConsumerRecord<String, AttemptScoredV1> record) {
        AttemptScoredV1 event = record.value();
        if (event == null || event.getThetaBefore() == null) {
            return;
        }
        guard.runOnce(
                record,
                "CalibrationEventsListener.scored",
                () -> calibration.record(new ScoredAttempt(
                        event.getUserId(),
                        event.getItemSetId(),
                        event.getThetaBefore(),
                        event.getUnaided(),
                        event.getItems().stream()
                                .filter(i -> i.getB() != null)
                                .map(i -> new Answer(i.getItemId(), i.getCorrect()))
                                .toList(),
                        event.getScoredAt())));
    }

    @ToeflyListener(id = "content-account-deletion", topics = "toefly.profile.account-deletion-requested.v1")
    void onDeletion(ConsumerRecord<String, AccountDeletionRequestedV1> record) {
        AccountDeletionRequestedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(record, "CalibrationEventsListener.deletion", () -> calibration.forget(event.getUserId()));
    }
}
