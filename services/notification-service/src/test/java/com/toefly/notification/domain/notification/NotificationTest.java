package com.toefly.notification.domain.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationTest {

    static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");

    static Notification email() {
        return new Notification(
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationType.WEEK_PUBLISHED,
                NotificationChannel.EMAIL,
                NotificationStatus.PENDING,
                NotificationPayload.of(Map.of("weekNo", "2"), "/weeks/2", Map.of()),
                "event:WEEK_PUBLISHED:user:EMAIL",
                true,
                null,
                0,
                NOW,
                null,
                null,
                NOW);
    }

    @Test
    @DisplayName("docs/04 §3.15 a failed delivery is retried after 1, 2, 4… minutes and FAILED after 6 attempts")
    void backoff() {
        Notification n = email().failedAttempt(NOW, "SMTP down");
        assertThat(n.status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(n.scheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(1)));
        n = n.failedAttempt(NOW, "SMTP down");
        assertThat(n.scheduledAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
        for (int i = 2; i < Notification.MAX_ATTEMPTS; i++) {
            n = n.failedAttempt(NOW, "SMTP down with a very long explanation of the failure");
        }
        assertThat(n.status()).isEqualTo(NotificationStatus.FAILED);
        assertThat(n.attempts()).isEqualTo(Notification.MAX_ATTEMPTS);
        assertThat(n.reason()).hasSize(40);
        assertThat(email().failed("NO_CONTACT").status()).isEqualTo(NotificationStatus.FAILED);
        assertThat(email().suppressed("GOAL_MET").reason()).isEqualTo("GOAL_MET");
    }

    @Test
    @DisplayName("AC-19.08.1 only a delivered in-app notification becomes READ")
    void read() {
        Notification sent = email().sent(NOW, email().payload().rendered("Week 2 is ready", "5 tasks"));
        assertThat(sent.status()).isEqualTo(NotificationStatus.SENT);
        assertThat(sent.payload().title()).isEqualTo("Week 2 is ready");
        assertThat(sent.read(NOW)).isSameAs(sent);
        Notification inApp = new Notification(
                sent.id(),
                sent.userId(),
                sent.type(),
                NotificationChannel.IN_APP,
                NotificationStatus.SENT,
                sent.payload(),
                sent.dedupeKey(),
                false,
                null,
                1,
                NOW,
                NOW,
                null,
                NOW);
        assertThat(inApp.read(NOW).status()).isEqualTo(NotificationStatus.READ);
        assertThat(inApp.read(NOW).readAt()).isEqualTo(NOW);
        assertThat(NotificationStatus.DEFERRED.due()).isTrue();
        assertThat(NotificationStatus.SENT.due()).isFalse();
    }

    @Test
    @DisplayName("INV-NTF-01 the dedupe key joins the source, the type, the recipient and the channel")
    void dedupeKey() {
        UUID user = UUID.fromString("00000000-0000-4000-8000-000000000001");
        assertThat(Notification.dedupeKey("e1", NotificationType.COMMENT_ADDED, user, NotificationChannel.PUSH))
                .isEqualTo("e1:COMMENT_ADDED:00000000-0000-4000-8000-000000000001:PUSH");
    }

    @Test
    @DisplayName("AC-19.07.1 the settings list the types of the roles; names render possessive")
    void typesAndNames() {
        List<NotificationType> learner = NotificationType.configurableFor(true, false);
        assertThat(learner)
                .contains(NotificationType.DAILY_REMINDER, NotificationType.WEEK_REBALANCED)
                .doesNotContain(
                        NotificationType.WEEK_AWAITING_APPROVAL,
                        NotificationType.PAYMENT_FAILED,
                        NotificationType.PAYMENT_RECEIPT);
        assertThat(NotificationType.configurableFor(false, true))
                .contains(NotificationType.WEEK_AWAITING_APPROVAL)
                .doesNotContain(NotificationType.DAILY_REMINDER);
        assertThat(NotificationType.parse("NOPE")).isEmpty();
        NameRef ref = new NameRef(UUID.randomUUID(), "Your student", true);
        assertThat(ref.render("Maria P.")).isEqualTo("Maria P.'s");
        assertThat(ref.render("James")).isEqualTo("James'");
        assertThat(ref.render(null)).isEqualTo("Your student's");
        assertThat(new NameRef(UUID.randomUUID(), "a student", false).render(" "))
                .isEqualTo("a student");
        NotificationPayload payload =
                NotificationPayload.of(Map.of("a", "1"), null, Map.of()).withParam("b", "2");
        assertThat(payload.param("b")).isEqualTo("2");
        assertThat(NotificationChannel.IN_APP.external()).isFalse();
    }
}
