package com.toefly.classroom.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InvitationTest {

    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    static Invitation invitation(int maxUses) {
        return Invitation.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Anna K.",
                InvitationCodes.newToken(),
                InvitationCodes.newCode(),
                maxUses,
                null,
                NOW);
    }

    @Test
    @DisplayName("AC-22.02.1: a new invitation is pending for 14 days")
    void pendingForFourteenDays() {
        Invitation invitation = invitation(3);

        assertThat(invitation.expiresAt()).isEqualTo(NOW.plus(Duration.ofDays(14)));
        assertThat(invitation.statusAt(NOW.plus(Duration.ofDays(14)).minusSeconds(1)))
                .isEqualTo(InvitationStatus.PENDING);
        assertThat(invitation.statusAt(NOW.plus(Duration.ofDays(14)))).isEqualTo(InvitationStatus.EXPIRED);
        assertThat(invitation.storedStatus()).isEqualTo(InvitationStatus.PENDING);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 31})
    @DisplayName("AC-22.02.1: maxUses is 1 to 30")
    void boundsOfUses(int maxUses) {
        assertThatThrownBy(() -> invitation(maxUses))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("validation-failed");
    }

    @Test
    @DisplayName("INV-CLS-04: every acceptance counts; the last use closes the invitation as ACCEPTED")
    void lastUseAccepts() {
        Invitation invitation = invitation(2);

        invitation.accept(NOW);
        assertThat(invitation.usesCount()).isEqualTo(1);
        assertThat(invitation.statusAt(NOW)).isEqualTo(InvitationStatus.PENDING);

        invitation.accept(NOW);
        assertThat(invitation.statusAt(NOW)).isEqualTo(InvitationStatus.ACCEPTED);
        assertThatThrownBy(() -> invitation.accept(NOW))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("invitation-expired");
    }

    @Test
    @DisplayName("AC-22.03.4: an expired invitation is refused")
    void expiredIsRefused() {
        Invitation invitation = invitation(1);

        assertThatThrownBy(() -> invitation.accept(NOW.plus(Duration.ofDays(15))))
                .isInstanceOf(DomainRuleException.class)
                .hasMessageContaining("no longer valid");
    }

    @Test
    @DisplayName("AC-22.02.2: a revoked invitation stops working at once and cannot be revoked again")
    void revoke() {
        Invitation invitation = invitation(5);

        invitation.revoke(NOW);

        assertThat(invitation.statusAt(NOW)).isEqualTo(InvitationStatus.REVOKED);
        assertThat(invitation.revokedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> invitation.accept(NOW)).isInstanceOf(DomainRuleException.class);
        assertThatThrownBy(() -> invitation.revoke(NOW))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("invitation-not-pending");
    }
}
