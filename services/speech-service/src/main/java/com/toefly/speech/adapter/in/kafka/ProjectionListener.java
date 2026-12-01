package com.toefly.speech.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.billing.EntitlementsChangedV1;
import com.toefly.events.common.ConsentType;
import com.toefly.events.profile.AccountDeletionRequestedV1;
import com.toefly.events.profile.ConsentChangedV1;
import com.toefly.speech.application.port.in.AccessUseCase;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Consent, entitlements and account deletion for the recordings API (docs/12, phase 6, decision 10). */
@Component
public class ProjectionListener {

    private final ProcessedEventGuard guard;
    private final AccessUseCase access;

    public ProjectionListener(ProcessedEventGuard guard, AccessUseCase access) {
        this.guard = guard;
        this.access = access;
    }

    @ToeflyListener(id = "speech-consent", topics = "toefly.profile.consent-changed.v1")
    void onConsent(ConsumerRecord<String, ConsentChangedV1> record) {
        ConsentChangedV1 event = record.value();
        if (event == null || event.getConsentType() != ConsentType.VOICE_RECORDINGS) {
            return;
        }
        guard.runOnce(
                record,
                "ProjectionListener.consent",
                () -> access.consentChanged(event.getUserId(), event.getGranted(), event.getOccurredAt()));
    }

    @ToeflyListener(id = "speech-entitlements", topics = "toefly.billing.entitlements-changed.v1")
    void onEntitlements(ConsumerRecord<String, EntitlementsChangedV1> record) {
        EntitlementsChangedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ProjectionListener.entitlements",
                () -> access.entitlementsChanged(
                        event.getUserId(),
                        event.getEntitlements().stream().map(Enum::name).toList(),
                        event.getEntitlementsVersion(),
                        event.getChangedAt()));
    }

    @ToeflyListener(id = "speech-account-deletion", topics = "toefly.profile.account-deletion-requested.v1")
    void onDeletion(ConsumerRecord<String, AccountDeletionRequestedV1> record) {
        AccountDeletionRequestedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(record, "ProjectionListener.accountDeletion", () -> access.accountDeleted(event.getUserId()));
    }
}
