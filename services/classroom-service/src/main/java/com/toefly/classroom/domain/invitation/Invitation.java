package com.toefly.classroom.domain.invitation;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Invitation of a tutor (US-22.02, docs/03 §6.12): valid only while {@code PENDING} and before {@code expiresAt}
 * (INV-CLS-04); every acceptance counts a use, and the last use moves it to {@code ACCEPTED}.
 */
public final class Invitation {

    public static final Duration LIFETIME = Duration.ofDays(14);
    public static final int MAX_USES = 30;

    private final UUID id;
    private final UUID tutorId;
    private final String tutorName;
    private final String token;
    private final String code;
    private final int maxUses;
    private int usesCount;
    private final @Nullable String targetEmail;
    private InvitationStatus status;
    private final Instant expiresAt;
    private @Nullable Instant revokedAt;
    private final Instant createdAt;

    public Invitation(
            UUID id,
            UUID tutorId,
            String tutorName,
            String token,
            String code,
            int maxUses,
            int usesCount,
            @Nullable String targetEmail,
            InvitationStatus status,
            Instant expiresAt,
            @Nullable Instant revokedAt,
            Instant createdAt) {
        this.id = id;
        this.tutorId = tutorId;
        this.tutorName = tutorName;
        this.token = token;
        this.code = code;
        this.maxUses = maxUses;
        this.usesCount = usesCount;
        this.targetEmail = targetEmail;
        this.status = status;
        this.expiresAt = expiresAt;
        this.revokedAt = revokedAt;
        this.createdAt = createdAt;
    }

    public static Invitation create(
            UUID id,
            UUID tutorId,
            String tutorName,
            String token,
            String code,
            int maxUses,
            @Nullable String targetEmail,
            Instant now) {
        if (maxUses < 1 || maxUses > MAX_USES) {
            throw new DomainRuleException("validation-failed", "maxUses must be between 1 and " + MAX_USES + ".");
        }
        return new Invitation(
                id,
                tutorId,
                tutorName,
                token,
                code,
                maxUses,
                0,
                targetEmail,
                InvitationStatus.PENDING,
                now.plus(LIFETIME),
                null,
                now);
    }

    /** The stored status, with a pending invitation past its date shown as {@code EXPIRED}. */
    public InvitationStatus statusAt(Instant now) {
        if (status == InvitationStatus.PENDING && !now.isBefore(expiresAt)) {
            return InvitationStatus.EXPIRED;
        }
        return status;
    }

    public boolean validAt(Instant now) {
        return statusAt(now) == InvitationStatus.PENDING;
    }

    /** One learner joined (AC-22.03.2); an invalid invitation answers AC-22.03.4. */
    public void accept(Instant now) {
        if (!validAt(now)) {
            throw new DomainRuleException(
                    "invitation-expired", "This invitation is no longer valid. Ask your tutor for a new one.");
        }
        usesCount++;
        if (usesCount >= maxUses) {
            status = InvitationStatus.ACCEPTED;
        }
    }

    /** Link and code stop working at once; enrolled learners stay (AC-22.02.2). */
    public void revoke(Instant now) {
        if (statusAt(now) != InvitationStatus.PENDING) {
            throw new DomainRuleException("invitation-not-pending", "Only a pending invitation can be revoked.");
        }
        status = InvitationStatus.REVOKED;
        revokedAt = now;
    }

    public UUID id() {
        return id;
    }

    public UUID tutorId() {
        return tutorId;
    }

    public String tutorName() {
        return tutorName;
    }

    public String token() {
        return token;
    }

    public String code() {
        return code;
    }

    public int maxUses() {
        return maxUses;
    }

    public int usesCount() {
        return usesCount;
    }

    public @Nullable String targetEmail() {
        return targetEmail;
    }

    public InvitationStatus storedStatus() {
        return status;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public @Nullable Instant revokedAt() {
        return revokedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
