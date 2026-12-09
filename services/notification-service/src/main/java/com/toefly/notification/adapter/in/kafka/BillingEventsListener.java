package com.toefly.notification.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.billing.PaymentFailedV1;
import com.toefly.events.billing.PaymentSucceededV1;
import com.toefly.events.billing.TrialEndingV1;
import com.toefly.notification.application.port.in.EventNotificationsUseCase;
import com.toefly.notification.application.port.in.EventNotificationsUseCase.EventRef;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Payments of billing-service: failure, receipt and the end of the trial (EP-27). */
@Component
public class BillingEventsListener {

    private final ProcessedEventGuard guard;
    private final EventNotificationsUseCase notifications;

    public BillingEventsListener(ProcessedEventGuard guard, EventNotificationsUseCase notifications) {
        this.guard = guard;
        this.notifications = notifications;
    }

    @ToeflyListener(id = "notification-payment-failed", topics = "toefly.billing.payment-failed.v1")
    void onPaymentFailed(ConsumerRecord<String, PaymentFailedV1> record) {
        PaymentFailedV1 event = record.value();
        if (event == null) {
            return;
        }
        String reason = event.getMessage() == null ? event.getReason() : event.getMessage();
        guard.runOnce(
                record,
                "BillingEventsListener.failed",
                () -> notifications.paymentFailed(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getPlanTierCode().name(),
                        reason));
    }

    @ToeflyListener(id = "notification-payment-succeeded", topics = "toefly.billing.payment-succeeded.v1")
    void onPaymentSucceeded(ConsumerRecord<String, PaymentSucceededV1> record) {
        PaymentSucceededV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "BillingEventsListener.succeeded",
                () -> notifications.paymentSucceeded(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getPlanTierCode().name(),
                        event.getAmountMinor(),
                        event.getCurrency(),
                        event.getPeriodStart(),
                        event.getPeriodEnd(),
                        event.getTestMode(),
                        event.getReceiptUrl()));
    }

    @ToeflyListener(id = "notification-trial-ending", topics = "toefly.billing.trial-ending.v1")
    void onTrialEnding(ConsumerRecord<String, TrialEndingV1> record) {
        TrialEndingV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "BillingEventsListener.trialEnding",
                () -> notifications.trialEnding(
                        new EventRef(event.getEventId(), event.getOccurredAt()),
                        event.getUserId(),
                        event.getTrialEndsAt()));
    }
}
