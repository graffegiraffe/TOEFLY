package com.toefly.notification.domain.preference;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class QuietHoursTest {

    static final ZoneId WARSAW = ZoneId.of("Europe/Warsaw");

    @Test
    @DisplayName("AC-19.07.2 the default quiet hours 23:00-08:00 cross midnight")
    void defaultCrossesMidnight() {
        QuietHours quiet = QuietHours.DEFAULT;
        assertThat(quiet.contains(LocalTime.of(23, 0))).isTrue();
        assertThat(quiet.contains(LocalTime.of(2, 30))).isTrue();
        assertThat(quiet.contains(LocalTime.of(7, 59))).isTrue();
        assertThat(quiet.contains(LocalTime.of(8, 0))).isFalse();
        assertThat(quiet.contains(LocalTime.of(22, 59))).isFalse();
    }

    @Test
    @DisplayName("AC-19.07.2 quiet hours within one day, and none when start equals end")
    void sameDayAndNone() {
        QuietHours afternoon = new QuietHours(LocalTime.of(13, 0), LocalTime.of(15, 0));
        assertThat(afternoon.contains(LocalTime.of(14, 0))).isTrue();
        assertThat(afternoon.contains(LocalTime.of(15, 0))).isFalse();
        assertThat(afternoon.contains(LocalTime.of(12, 59))).isFalse();
        QuietHours none = new QuietHours(LocalTime.of(8, 0), LocalTime.of(8, 0));
        assertThat(none.contains(LocalTime.of(8, 0))).isFalse();
    }

    @Test
    @DisplayName("AC-19.07.2 the end of quiet hours is in the time zone of the user, the next morning after midnight")
    void endInTheZoneOfTheUser() {
        // 23:30 in Warsaw on 9 December (UTC+1) ends at 08:00 Warsaw on 10 December = 07:00 UTC.
        Instant late = Instant.parse("2026-12-09T22:30:00Z");
        assertThat(QuietHours.DEFAULT.endAfter(late, WARSAW)).isEqualTo(Instant.parse("2026-12-10T07:00:00Z"));
        // 06:00 Warsaw ends the same morning.
        Instant early = Instant.parse("2026-12-10T05:00:00Z");
        assertThat(QuietHours.DEFAULT.endAfter(early, WARSAW)).isEqualTo(Instant.parse("2026-12-10T07:00:00Z"));
        // Outside quiet hours nothing moves.
        Instant noon = Instant.parse("2026-12-10T11:00:00Z");
        assertThat(QuietHours.DEFAULT.endAfter(noon, WARSAW)).isEqualTo(noon);
    }
}
