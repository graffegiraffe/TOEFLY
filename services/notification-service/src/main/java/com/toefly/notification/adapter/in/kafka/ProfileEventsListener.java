package com.toefly.notification.adapter.in.kafka;

import com.toefly.common.events.ToeflyListener;
import com.toefly.common.outbox.ProcessedEventGuard;
import com.toefly.events.common.ConsentType;
import com.toefly.events.profile.AccountDeletionRequestedV1;
import com.toefly.events.profile.ConsentChangedV1;
import com.toefly.events.profile.OnboardingCompletedV1;
import com.toefly.events.profile.PreferencesUpdatedV1;
import com.toefly.events.profile.ProfileCreatedV1;
import com.toefly.notification.application.port.in.RecipientUseCase;
import java.time.DateTimeException;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

/** Recipients from profile-service: roles, time zone, study time, marketing consent and erasure. */
@Component
public class ProfileEventsListener {

    private final ProcessedEventGuard guard;
    private final RecipientUseCase recipients;

    public ProfileEventsListener(ProcessedEventGuard guard, RecipientUseCase recipients) {
        this.guard = guard;
        this.recipients = recipients;
    }

    @ToeflyListener(id = "notification-profile-created", topics = "toefly.profile.profile-created.v1")
    void onProfileCreated(ConsumerRecord<String, ProfileCreatedV1> record) {
        ProfileCreatedV1 event = record.value();
        if (event == null) {
            return;
        }
        Set<String> roles = event.getRoles().stream()
                .map(Enum::name)
                .filter(role -> !"UNKNOWN".equals(role))
                .collect(Collectors.toSet());
        guard.runOnce(
                record, "ProfileEventsListener.created", () -> recipients.profileCreated(event.getUserId(), roles));
    }

    @ToeflyListener(id = "notification-onboarding-completed", topics = "toefly.profile.onboarding-completed.v1")
    void onOnboardingCompleted(ConsumerRecord<String, OnboardingCompletedV1> record) {
        OnboardingCompletedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ProfileEventsListener.onboarded",
                () -> recipients.profileChanged(
                        event.getUserId(),
                        zone(event.getTimezone()),
                        event.getMinutesPerDay(),
                        time(event.getPreferredStudyTime()),
                        true));
    }

    @ToeflyListener(id = "notification-preferences-updated", topics = "toefly.profile.preferences-updated.v1")
    void onPreferencesUpdated(ConsumerRecord<String, PreferencesUpdatedV1> record) {
        PreferencesUpdatedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(
                record,
                "ProfileEventsListener.preferences",
                () -> recipients.profileChanged(
                        event.getUserId(),
                        zone(event.getTimezone()),
                        event.getMinutesPerDay(),
                        time(event.getPreferredStudyTime()),
                        false));
    }

    @ToeflyListener(id = "notification-consent-changed", topics = "toefly.profile.consent-changed.v1")
    void onConsentChanged(ConsumerRecord<String, ConsentChangedV1> record) {
        ConsentChangedV1 event = record.value();
        if (event == null || event.getConsentType() != ConsentType.MARKETING_EMAILS) {
            return;
        }
        guard.runOnce(
                record,
                "ProfileEventsListener.consent",
                () -> recipients.marketingConsent(event.getUserId(), event.getGranted()));
    }

    @ToeflyListener(id = "notification-account-deletion", topics = "toefly.profile.account-deletion-requested.v1")
    void onDeletionRequested(ConsumerRecord<String, AccountDeletionRequestedV1> record) {
        AccountDeletionRequestedV1 event = record.value();
        if (event == null) {
            return;
        }
        guard.runOnce(record, "ProfileEventsListener.erase", () -> recipients.erase(event.getUserId()));
    }

    static ZoneId zone(String timezone) {
        try {
            return ZoneId.of(timezone);
        } catch (DateTimeException unknown) {
            return ZoneOffset.UTC;
        }
    }

    static LocalTime time(String value) {
        try {
            return LocalTime.parse(value);
        } catch (DateTimeException unknown) {
            return LocalTime.of(19, 0);
        }
    }
}
