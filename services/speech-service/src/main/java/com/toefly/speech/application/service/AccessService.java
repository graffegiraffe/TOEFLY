package com.toefly.speech.application.service;

import com.toefly.speech.application.port.in.AccessUseCase;
import com.toefly.speech.application.port.in.RecordingUseCase;
import com.toefly.speech.application.port.out.AccessRepository;
import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Writes the consent and entitlement projections and deletes speech data on account deletion. */
@Service
public class AccessService implements AccessUseCase {

    private final AccessRepository access;
    private final RecordingUseCase recordings;
    private final Transactions transactions;

    public AccessService(AccessRepository access, RecordingUseCase recordings, Transactions transactions) {
        this.access = access;
        this.recordings = recordings;
        this.transactions = transactions;
    }

    @Override
    public void consentChanged(UUID userId, boolean granted, Instant changedAt) {
        transactions.run(() -> access.consent(userId, granted, changedAt));
    }

    @Override
    public void entitlementsChanged(UUID userId, Collection<String> entitlements, long version, Instant at) {
        transactions.run(() -> access.entitlements(userId, entitlements, version, at));
    }

    @Override
    public void accountDeleted(UUID userId) {
        recordings.deleteUser(userId);
    }
}
