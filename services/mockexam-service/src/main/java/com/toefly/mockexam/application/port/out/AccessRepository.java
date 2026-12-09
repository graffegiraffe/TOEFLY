package com.toefly.mockexam.application.port.out;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/** Projection of billing.entitlements-changed. */
public interface AccessRepository {

    boolean entitled(UUID userId, String entitlement);

    void entitlements(UUID userId, Collection<String> entitlements, long version, Instant at);
}
