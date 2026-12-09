package com.toefly.notification.domain.template;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Text of a type in a language and channel (docs/03 §6.14). The key is {@code <type>.<channel>.<language>} (docs/05
 * §6.13); {@code subject} is the email subject or the in-app and push title.
 */
public record Template(
        NotificationType type,
        String language,
        NotificationChannel channel,
        @Nullable String subject,
        String body,
        int version) {

    public static final int MAX_LENGTH = 4000;

    public String key() {
        return key(type, channel, language);
    }

    public static String key(NotificationType type, NotificationChannel channel, String language) {
        return type.name() + "." + channel.name() + "." + language;
    }

    public record Key(NotificationType type, NotificationChannel channel, String language) {}

    public static Optional<Key> parseKey(String key) {
        String[] parts = key.split("\\.");
        if (parts.length != 3 || !parts[2].matches("[a-z]{2}")) {
            return Optional.empty();
        }
        Optional<NotificationType> type = NotificationType.parse(parts[0]);
        Optional<NotificationChannel> channel;
        try {
            channel = Optional.of(NotificationChannel.valueOf(parts[1].toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            channel = Optional.empty();
        }
        if (type.isEmpty() || channel.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Key(type.get(), channel.get(), parts[2]));
    }

    public Template edited(@Nullable String nextSubject, String nextBody) {
        if (nextBody.isBlank()
                || nextBody.length() > MAX_LENGTH
                || (nextSubject != null && nextSubject.length() > 300)) {
            throw new InvalidTemplateException(
                    "A template needs a body of 1-4000 and a subject of up to 300 characters");
        }
        return new Template(type, language, channel, nextSubject, nextBody, version + 1);
    }
}
