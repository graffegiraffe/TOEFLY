package com.toefly.notification.application.port.out;

import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Address and name of a user from profile-service (docs/05 §9.3.10). */
public interface ContactPort {

    record Contact(String email, @Nullable String displayName, String language) {}

    /**
     * The contact, or empty for an unknown or deleted user.
     *
     * @throws DeliveryUnavailableException when profile-service does not answer
     */
    Optional<Contact> contact(UUID userId);
}
