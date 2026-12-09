package com.toefly.notification.application.port.out;

import com.toefly.notification.domain.preference.NotificationPreference;
import java.util.Optional;
import java.util.UUID;

public interface PreferenceRepository {

    Optional<NotificationPreference> find(UUID userId);

    /** Inserts or replaces the settings without a version check (event projections). */
    void save(NotificationPreference preference);

    /** Saves if the stored version is still {@code expectedVersion}; {@code false} on a lost update. */
    boolean update(NotificationPreference preference, int expectedVersion);

    void delete(UUID userId);
}
