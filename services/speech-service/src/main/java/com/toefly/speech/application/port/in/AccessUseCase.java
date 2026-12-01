package com.toefly.speech.application.port.in;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/** Projections of consent and entitlements for the recordings API. */
public interface AccessUseCase {

    void consentChanged(UUID userId, boolean granted, Instant changedAt);

    void entitlementsChanged(UUID userId, Collection<String> entitlements, long version, Instant at);

    void accountDeleted(UUID userId);
}
