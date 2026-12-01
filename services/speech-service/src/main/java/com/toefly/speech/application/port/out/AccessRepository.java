package com.toefly.speech.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/** Projections of consent-changed ({@code VOICE_RECORDINGS}) and entitlements-changed ({@code SPEAKING}). */
public interface AccessRepository {

    boolean voiceConsent(UUID userId);

    boolean entitled(UUID userId, String entitlement);

    void consent(UUID userId, boolean granted, Instant changedAt);

    void entitlements(UUID userId, Collection<String> entitlements, long version, Instant at);

    void deleteUser(UUID userId);
}
