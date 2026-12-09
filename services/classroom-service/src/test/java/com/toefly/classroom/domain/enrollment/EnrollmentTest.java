package com.toefly.classroom.domain.enrollment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EnrollmentTest {

    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    static final UUID TUTOR = UUID.randomUUID();
    static final UUID STUDENT = UUID.randomUUID();

    static Enrollment start() {
        return Enrollment.start(
                UUID.randomUUID(), TUTOR, "Anna K.", STUDENT, "Maria P.", "maria@example.com", UUID.randomUUID(), NOW);
    }

    @Test
    @DisplayName("AC-22.03.2: joining starts an ACTIVE enrollment with consent to every data category")
    void startsActive() {
        Enrollment enrollment = start();

        assertThat(enrollment.active()).isTrue();
        assertThat(enrollment.between(TUTOR, STUDENT)).isTrue();
        assertThat(enrollment.consent().scopes()).containsExactlyInAnyOrder(DataScope.values());
        assertThat(enrollment.consent().acceptedAt()).isEqualTo(NOW);
        assertThat(enrollment.consent().policyVersion()).isEqualTo(Consent.POLICY_VERSION);
    }

    @Test
    @DisplayName("INV-CLS-03: a tutor never joins their own invitation")
    void tutorCannotJoinThemselves() {
        assertThatThrownBy(() -> Enrollment.start(
                        UUID.randomUUID(), TUTOR, "Anna K.", TUTOR, "Anna K.", null, UUID.randomUUID(), NOW))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("tutor-cannot-join");
    }

    @Test
    @DisplayName("AC-22.07.1, AC-26.02.1: either side ends the enrollment once, for good")
    void endsOnce() {
        Enrollment enrollment = start();

        enrollment.end(EndedBy.STUDENT, NOW.plusSeconds(60));

        assertThat(enrollment.active()).isFalse();
        assertThat(enrollment.status()).isEqualTo(EnrollmentStatus.ENDED);
        assertThat(enrollment.endedBy()).isEqualTo(EndedBy.STUDENT);
        assertThat(enrollment.endedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThatThrownBy(() -> enrollment.end(EndedBy.TUTOR, NOW.plusSeconds(120)))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("enrollment-ended");
    }
}
