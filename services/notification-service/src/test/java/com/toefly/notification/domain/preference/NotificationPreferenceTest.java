package com.toefly.notification.domain.preference;

import static org.assertj.core.api.Assertions.assertThat;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NotificationPreferenceTest {

    static final UUID USER = UUID.randomUUID();

    @Test
    @DisplayName("AC-19.07.1 everything is on by default, marketing off; transactional types cannot be switched off")
    void defaults() {
        NotificationPreference preference = NotificationPreference.defaults(USER, Set.of());
        assertThat(preference.roles()).containsExactly("STUDENT");
        assertThat(preference.zone().getId()).isEqualTo("UTC");
        assertThat(preference.marketingOptIn()).isFalse();
        for (NotificationType type : NotificationType.values()) {
            for (NotificationChannel channel : NotificationChannel.values()) {
                assertThat(preference.enabled(type, channel)).isTrue();
            }
        }
        ChannelMatrix matrix =
                preference.matrix().with(NotificationType.PAYMENT_FAILED, NotificationChannel.EMAIL, false);
        assertThat(matrix.enabled(NotificationType.PAYMENT_FAILED, NotificationChannel.EMAIL))
                .isTrue();
        assertThat(ChannelMatrix.ofDisabled(
                        Map.of(NotificationType.PAYMENT_RECEIPT, Set.of(NotificationChannel.EMAIL))))
                .isEqualTo(ChannelMatrix.allOn());
    }

    @Test
    @DisplayName("AC-19.07.1 a channel switched off and on again leaves the matrix as it was")
    void matrixRoundTrip() {
        ChannelMatrix off =
                ChannelMatrix.allOn().with(NotificationType.WEEK_PUBLISHED, NotificationChannel.EMAIL, false);
        assertThat(off.enabled(NotificationType.WEEK_PUBLISHED, NotificationChannel.EMAIL))
                .isFalse();
        assertThat(off.enabled(NotificationType.WEEK_PUBLISHED, NotificationChannel.IN_APP))
                .isTrue();
        assertThat(off.disabled()).containsEntry(NotificationType.WEEK_PUBLISHED, Set.of(NotificationChannel.EMAIL));
        ChannelMatrix on = off.with(NotificationType.WEEK_PUBLISHED, NotificationChannel.EMAIL, true);
        assertThat(on).isEqualTo(ChannelMatrix.allOn()).hasSameHashCodeAs(ChannelMatrix.allOn());
        assertThat(on.disabled()).isEmpty();
    }

    @Test
    @DisplayName("US-19.03 the reminder follows the study time of the profile until the user picks its own")
    void reminderFollowsProfile() {
        NotificationPreference preference = NotificationPreference.defaults(USER, Set.of("STUDENT"))
                .withProfile(ZoneId.of("Europe/Warsaw"), 45, LocalTime.of(18, 30), true);
        assertThat(preference.reminderTime()).isEqualTo(LocalTime.of(18, 30));
        assertThat(preference.onboarded()).isTrue();
        assertThat(preference.minutesPerDay()).isEqualTo(45);

        NotificationPreference edited =
                preference.edited(preference.matrix(), preference.quietHours(), LocalTime.of(20, 0));
        assertThat(edited.version()).isEqualTo(1);
        assertThat(edited.reminderTimeCustom()).isTrue();
        NotificationPreference later = edited.withProfile(ZoneId.of("Europe/Warsaw"), 30, LocalTime.of(7, 0), false);
        assertThat(later.reminderTime()).isEqualTo(LocalTime.of(20, 0));
        assertThat(later.onboarded()).isTrue();
    }

    @Test
    @DisplayName("INV-NTF-05 unsubscribing switches off the email of one type once; roles and consent are kept")
    void unsubscribe() {
        NotificationPreference preference = NotificationPreference.defaults(USER, Set.of("STUDENT", "TUTOR"));
        NotificationPreference off = preference.unsubscribed(NotificationType.DAILY_REMINDER);
        assertThat(off.enabled(NotificationType.DAILY_REMINDER, NotificationChannel.EMAIL))
                .isFalse();
        assertThat(off.enabled(NotificationType.DAILY_REMINDER, NotificationChannel.PUSH))
                .isTrue();
        assertThat(off.version()).isEqualTo(1);
        assertThat(off.unsubscribed(NotificationType.DAILY_REMINDER)).isSameAs(off);
        assertThat(off.unsubscribed(NotificationType.PAYMENT_FAILED)).isSameAs(off);
        assertThat(off.withRoles(Set.of()).roles()).containsExactlyInAnyOrder("STUDENT", "TUTOR");
        assertThat(off.withMarketing(true).marketingOptIn()).isTrue();
        assertThat(off.tutor()).isTrue();
        assertThat(new NotificationPreference(
                                USER,
                                Set.of(),
                                ChannelMatrix.allOn(),
                                QuietHours.DEFAULT,
                                ZoneId.of("UTC"),
                                false,
                                LocalTime.NOON,
                                false,
                                0,
                                false,
                                0)
                        .minutesPerDay())
                .isEqualTo(NotificationPreference.DEFAULT_MINUTES);
    }
}
