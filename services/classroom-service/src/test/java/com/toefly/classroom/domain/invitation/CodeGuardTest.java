package com.toefly.classroom.domain.invitation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CodeGuardTest {

    static final Instant START = Instant.parse("2026-12-09T10:00:00Z");

    static List<Instant> failures(int count, Duration step) {
        List<Instant> failures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            failures.add(START.plus(step.multipliedBy(i)));
        }
        return failures;
    }

    @Test
    @DisplayName("AC-22.02.4: nine wrong codes do not lock the input")
    void nineAreFine() {
        assertThat(CodeGuard.lockedUntil(failures(9, Duration.ofSeconds(10)), START.plusSeconds(100)))
                .isEmpty();
    }

    @Test
    @DisplayName("AC-22.02.4: the tenth wrong code within 10 minutes locks the input for 15 minutes")
    void tenLockForFifteenMinutes() {
        List<Instant> failures = failures(10, Duration.ofSeconds(30));
        Instant tenth = failures.getLast();

        assertThat(CodeGuard.lockedUntil(failures, tenth)).contains(tenth.plus(Duration.ofMinutes(15)));
        assertThat(CodeGuard.lockedUntil(failures, tenth.plus(Duration.ofMinutes(15))))
                .isEmpty();
    }

    @Test
    @DisplayName("AC-22.02.4: ten wrong codes spread over more than 10 minutes do not lock")
    void spreadOutIsFine() {
        List<Instant> failures = failures(10, Duration.ofMinutes(2));

        assertThat(CodeGuard.lockedUntil(failures, failures.getLast())).isEmpty();
    }

    @Test
    @DisplayName("Failures older than the window and the lock are not read")
    void horizon() {
        assertThat(CodeGuard.horizon(START)).isEqualTo(START.minus(Duration.ofMinutes(25)));
    }
}
