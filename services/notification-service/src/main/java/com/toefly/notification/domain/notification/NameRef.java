package com.toefly.notification.domain.notification;

import java.util.UUID;

/**
 * A template parameter that holds the name of another user: names are not in events (docs/05 §8.1), so the dispatcher
 * looks them up when it renders. {@code possessive} renders {@code "Maria P.'s"}.
 */
public record NameRef(UUID userId, String fallback, boolean possessive) {

    public String render(@org.jspecify.annotations.Nullable String displayName) {
        String name = displayName == null || displayName.isBlank() ? fallback : displayName.strip();
        if (!possessive) {
            return name;
        }
        return name.endsWith("s") ? name + "'" : name + "'s";
    }
}
