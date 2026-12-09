package com.toefly.classroom.domain.invitation;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Brute-force guard of invitation codes (AC-22.02.4, INV-CLS-04): 10 wrong codes within 10 minutes lock the input of
 * that account for 15 minutes after the tenth.
 */
public final class CodeGuard {

    public static final int MAX_FAILURES = 10;
    public static final Duration WINDOW = Duration.ofMinutes(10);
    public static final Duration LOCK = Duration.ofMinutes(15);

    private CodeGuard() {}

    /** How far back the failures matter. */
    public static Instant horizon(Instant now) {
        return now.minus(WINDOW).minus(LOCK);
    }

    /** The end of the current lock, if the failures since {@link #horizon} make one. */
    public static Optional<Instant> lockedUntil(List<Instant> failures, Instant now) {
        List<Instant> sorted = new ArrayList<>(failures);
        sorted.sort(Comparator.naturalOrder());
        Instant until = null;
        for (int last = MAX_FAILURES - 1; last < sorted.size(); last++) {
            Instant first = sorted.get(last - MAX_FAILURES + 1);
            Instant tenth = sorted.get(last);
            if (Duration.between(first, tenth).compareTo(WINDOW) <= 0) {
                Instant end = tenth.plus(LOCK);
                if (until == null || end.isAfter(until)) {
                    until = end;
                }
            }
        }
        return until != null && until.isAfter(now) ? Optional.of(until) : Optional.empty();
    }
}
