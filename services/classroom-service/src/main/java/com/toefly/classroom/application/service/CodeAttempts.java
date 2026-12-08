package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.out.CodeAttemptRepository;
import com.toefly.classroom.domain.invitation.CodeGuard;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Wrong codes are counted in their own transaction, so the refusal of the request does not roll them back. */
@Component
@Transactional(propagation = Propagation.REQUIRES_NEW)
class CodeAttempts {

    private final CodeAttemptRepository attempts;
    private final Clock clock;

    CodeAttempts(CodeAttemptRepository attempts, Clock clock) {
        this.attempts = attempts;
        this.clock = clock;
    }

    void ensureNotLocked(UUID userId) {
        Instant now = clock.instant();
        Optional<Instant> until = CodeGuard.lockedUntil(attempts.since(userId, CodeGuard.horizon(now)), now);
        if (until.isPresent()) {
            long seconds = Math.max(1, Duration.between(now, until.get()).toSeconds());
            throw new ClassroomException(
                    ClassroomException.Kind.TOO_MANY_REQUESTS,
                    "code-attempts-exceeded",
                    "Too many wrong codes. Try again in 15 minutes.",
                    Map.of("lockedUntil", until.get().toString()),
                    seconds);
        }
    }

    void failed(UUID userId) {
        attempts.record(userId, clock.instant());
    }

    void succeeded(UUID userId) {
        attempts.clear(userId);
    }
}
