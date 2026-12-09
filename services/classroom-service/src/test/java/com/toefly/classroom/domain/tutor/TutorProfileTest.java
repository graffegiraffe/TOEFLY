package com.toefly.classroom.domain.tutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TutorProfileTest {

    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");

    @Test
    @DisplayName("AC-22.01.1: name, bio up to 300 characters and an IANA time zone")
    void profile() {
        TutorProfile profile =
                TutorProfile.create(UUID.randomUUID(), " Anna K. ", "IELTS and TOEFL", "Europe/Warsaw", NOW);

        assertThat(profile.displayName()).isEqualTo("Anna K.");
        assertThat(profile.version()).isZero();

        profile.change("Anna Kowalska", null, null, NOW.plusSeconds(5));
        assertThat(profile.version()).isEqualTo(1);
        assertThat(profile.bio()).isNull();
        assertThat(profile.updatedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    @DisplayName("Invalid input is refused")
    void validation() {
        UUID id = UUID.randomUUID();
        assertThatThrownBy(() -> TutorProfile.create(id, " ", null, null, NOW)).isInstanceOf(DomainRuleException.class);
        assertThatThrownBy(() -> TutorProfile.create(id, "Anna", "b".repeat(301), null, NOW))
                .isInstanceOf(DomainRuleException.class);
        assertThatThrownBy(() -> TutorProfile.create(id, "Anna", null, "Mars/Olympus", NOW))
                .isInstanceOf(DomainRuleException.class);
    }

    @Test
    @DisplayName("INV-CLS-02: seats are 0 to 30; free seats never go below zero")
    void workspaceSeats() {
        UUID id = UUID.randomUUID();
        Workspace workspace = new Workspace(id, WorkspaceState.ACTIVE, 10, "TUTOR", NOW);

        assertThat(workspace.freeSeats(4)).isEqualTo(6);
        assertThat(workspace.freeSeats(12)).isZero();
        assertThat(Workspace.none(id).active()).isFalse();
        assertThat(Workspace.none(id).readable()).isFalse();
        assertThat(new Workspace(id, WorkspaceState.SUSPENDED, 10, "TUTOR", NOW).readable())
                .isTrue();
        assertThatThrownBy(() -> new Workspace(id, WorkspaceState.ACTIVE, 31, null, NOW))
                .isInstanceOf(DomainRuleException.class);
    }
}
