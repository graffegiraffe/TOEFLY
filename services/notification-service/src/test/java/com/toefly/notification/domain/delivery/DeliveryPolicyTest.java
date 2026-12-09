package com.toefly.notification.domain.delivery;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationStatus;
import com.toefly.notification.domain.notification.NotificationType;
import com.toefly.notification.domain.preference.NotificationPreference;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class DeliveryPolicyTest {

    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");
    /** 13:00 in Warsaw. */
    static final Instant NOON = Instant.parse("2026-12-10T12:00:00Z");
    /** 23:30 in Warsaw. */
    static final Instant NIGHT = Instant.parse("2026-12-10T22:30:00Z");

    static final RecipientState WEB = new RecipientState(false, 0, null, null);

    static NotificationPreference learner() {
        return NotificationPreference.defaults(UUID.randomUUID(), Set.of("STUDENT"))
                .withProfile(WARSAW, 30, LocalTime.of(19, 0), true);
    }

    static PlannedDelivery external(List<PlannedDelivery> plan) {
        return plan.stream().filter(p -> p.channel().external()).findFirst().orElseThrow();
    }

    static PlannedDelivery inApp(List<PlannedDelivery> plan) {
        return plan.stream()
                .filter(p -> p.channel() == NotificationChannel.IN_APP)
                .findFirst()
                .orElseThrow();
    }

    @Test
    @DisplayName("AC-19.05.1 in-app at once and one email on the web, immediate")
    void inAppAndEmail() {
        var plan = DeliveryPolicy.plan(NotificationType.WEEK_PUBLISHED, learner(), WEB, NOON, NOON);
        assertThat(inApp(plan).status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(inApp(plan).scheduledAt()).isEqualTo(NOON);
        assertThat(external(plan).channel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(external(plan).immediate()).isTrue();
    }

    @Test
    @DisplayName("AC-19.03.1, AC-19.03.2 push on iOS replaces the email; without push the email goes")
    void pushReplacesEmail() {
        var withDevice = new RecipientState(true, 0, null, null);
        assertThat(external(DeliveryPolicy.plan(NotificationType.DAILY_REMINDER, learner(), withDevice, NOON, NOON))
                        .channel())
                .isEqualTo(NotificationChannel.PUSH);
        var pushOff = learner()
                .edited(
                        learner().matrix().with(NotificationType.DAILY_REMINDER, NotificationChannel.PUSH, false),
                        learner().quietHours(),
                        LocalTime.of(19, 0));
        assertThat(external(DeliveryPolicy.plan(NotificationType.DAILY_REMINDER, pushOff, withDevice, NOON, NOON))
                        .channel())
                .isEqualTo(NotificationChannel.EMAIL);
    }

    @Test
    @DisplayName("AC-19.07.1 a channel switched off is suppressed, in-app too")
    void switchedOff() {
        var preference = learner();
        var off = preference.edited(
                preference
                        .matrix()
                        .with(NotificationType.WEEK_PUBLISHED, NotificationChannel.EMAIL, false)
                        .with(NotificationType.WEEK_PUBLISHED, NotificationChannel.IN_APP, false),
                preference.quietHours(),
                LocalTime.of(19, 0));
        var plan = DeliveryPolicy.plan(NotificationType.WEEK_PUBLISHED, off, WEB, NOON, NOON);
        assertThat(plan).allMatch(p -> p.status() == NotificationStatus.SUPPRESSED);
        assertThat(external(plan).reason()).isEqualTo(PlannedDelivery.PREFERENCE);
    }

    @Test
    @DisplayName("AC-19.07.2 in quiet hours of the learner's zone the email waits until 08:00, in-app is immediate")
    void quietHoursDefer() {
        var plan = DeliveryPolicy.plan(NotificationType.WEEK_PUBLISHED, learner(), WEB, NIGHT, NIGHT);
        assertThat(inApp(plan).status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(inApp(plan).scheduledAt()).isEqualTo(NIGHT);
        PlannedDelivery email = external(plan);
        assertThat(email.status()).isEqualTo(NotificationStatus.DEFERRED);
        assertThat(email.reason()).isEqualTo(PlannedDelivery.QUIET_HOURS);
        assertThat(email.scheduledAt()).isEqualTo(Instant.parse("2026-12-11T07:00:00Z"));
        assertThat(email.immediate()).isFalse();
    }

    @Test
    @DisplayName("AC-19.07.2 transactional payment emails ignore quiet hours and the daily limit")
    void transactional() {
        var busy = new RecipientState(true, 5, null, null);
        PlannedDelivery email =
                external(DeliveryPolicy.plan(NotificationType.PAYMENT_FAILED, learner(), busy, NIGHT, NIGHT));
        assertThat(email.channel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(email.status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(email.scheduledAt()).isEqualTo(NIGHT);
    }

    @Test
    @DisplayName("AC-19.07.3 the fourth immediate email of the day goes only in-app")
    void dailyLimit() {
        var plan = DeliveryPolicy.plan(
                NotificationType.EVALUATION_READY, learner(), new RecipientState(false, 3, null, null), NOON, NOON);
        assertThat(external(plan).status()).isEqualTo(NotificationStatus.SUPPRESSED);
        assertThat(external(plan).reason()).isEqualTo(PlannedDelivery.DAILY_LIMIT);
        assertThat(inApp(plan).status()).isEqualTo(NotificationStatus.PENDING);
        var later = DeliveryPolicy.plan(
                NotificationType.WEEK_AWAITING_APPROVAL,
                learner(),
                new RecipientState(false, 3, null, null),
                NOON.plus(Duration.ofHours(2)),
                NOON);
        assertThat(external(later).status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(external(later).immediate()).isFalse();
    }

    @Test
    @DisplayName("AC-19.07.3 comments go as a summary at most once an hour and do not count toward the limit")
    void commentDigest() {
        var first = external(DeliveryPolicy.plan(
                NotificationType.COMMENT_ADDED, learner(), new RecipientState(false, 3, null, null), NOON, NOON));
        assertThat(first.status()).isEqualTo(NotificationStatus.PENDING);
        assertThat(first.scheduledAt()).isEqualTo(NOON);
        assertThat(first.immediate()).isFalse();

        Instant sent = NOON.minus(Duration.ofMinutes(20));
        var throttled = external(DeliveryPolicy.plan(
                NotificationType.COMMENT_ADDED, learner(), new RecipientState(false, 0, sent, null), NOON, NOON));
        assertThat(throttled.scheduledAt()).isEqualTo(sent.plus(DeliveryPolicy.DIGEST_INTERVAL));
        assertThat(throttled.reason()).isEqualTo(PlannedDelivery.DIGEST);

        Instant pending = NOON.plus(Duration.ofMinutes(25));
        var joins = external(DeliveryPolicy.plan(
                NotificationType.COMMENT_ADDED, learner(), new RecipientState(false, 0, sent, pending), NOON, NOON));
        assertThat(joins.scheduledAt()).isEqualTo(pending);
    }

    @Test
    @DisplayName("AC-19.07.3 a comment in quiet hours waits for their end, or for the hour of the summary if later")
    void commentInQuietHours() {
        var plain = external(DeliveryPolicy.plan(NotificationType.COMMENT_ADDED, learner(), WEB, NIGHT, NIGHT));
        assertThat(plain.scheduledAt()).isEqualTo(Instant.parse("2026-12-11T07:00:00Z"));
        Instant pending = Instant.parse("2026-12-11T07:30:00Z");
        var joins = external(DeliveryPolicy.plan(
                NotificationType.COMMENT_ADDED, learner(), new RecipientState(false, 0, null, pending), NIGHT, NIGHT));
        assertThat(joins.status()).isEqualTo(NotificationStatus.DEFERRED);
        assertThat(joins.scheduledAt()).isEqualTo(pending);
    }

    @Test
    @DisplayName("AC-19.07.1 with email and push off and a device, the suppressed row names push")
    void nothingExternal() {
        var preference = learner();
        var off = preference.edited(
                preference
                        .matrix()
                        .with(NotificationType.REENGAGEMENT, NotificationChannel.EMAIL, false)
                        .with(NotificationType.REENGAGEMENT, NotificationChannel.PUSH, false),
                preference.quietHours(),
                LocalTime.of(19, 0));
        var withDevice = new RecipientState(true, 0, null, null);
        PlannedDelivery none =
                external(DeliveryPolicy.plan(NotificationType.REENGAGEMENT, off, withDevice, NOON, NOON));
        assertThat(none.channel()).isEqualTo(NotificationChannel.PUSH);
        assertThat(none.status()).isEqualTo(NotificationStatus.SUPPRESSED);
    }
}
