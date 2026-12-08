package com.toefly.classroom.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Wrong invitation codes per account (AC-22.02.4). */
public interface CodeAttemptRepository {

    void record(UUID userId, Instant at);

    List<Instant> since(UUID userId, Instant since);

    void clear(UUID userId);
}
