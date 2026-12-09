package com.toefly.notification.application.port.in;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;

/** Recipients from profile events: roles, time zone, study time, consents and erasure. */
public interface RecipientUseCase {

    void profileCreated(UUID userId, Set<String> roles);

    /** {@code onboarding-completed} ({@code onboarding = true}) or {@code preferences-updated}. */
    void profileChanged(UUID userId, ZoneId zone, int minutesPerDay, LocalTime studyTime, boolean onboarding);

    void marketingConsent(UUID userId, boolean granted);

    /** {@code account-deletion-requested}: every row of the user goes (docs/10 §9). */
    void erase(UUID userId);
}
