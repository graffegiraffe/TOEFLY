package com.toefly.notification.domain.preference;

import com.toefly.notification.domain.notification.NotificationChannel;
import com.toefly.notification.domain.notification.NotificationType;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * Channels per type (AC-19.07.1): everything is on by default, so only the channels switched off are kept. Types
 * outside the settings (transactional ones) are always on.
 */
public final class ChannelMatrix {

    private final Map<NotificationType, Set<NotificationChannel>> disabled;

    private ChannelMatrix(Map<NotificationType, Set<NotificationChannel>> disabled) {
        this.disabled = disabled;
    }

    public static ChannelMatrix allOn() {
        return new ChannelMatrix(new EnumMap<>(NotificationType.class));
    }

    public static ChannelMatrix ofDisabled(Map<NotificationType, ? extends Set<NotificationChannel>> off) {
        Map<NotificationType, Set<NotificationChannel>> copy = new EnumMap<>(NotificationType.class);
        off.forEach((type, channels) -> {
            if (type.configurable() && !channels.isEmpty()) {
                copy.put(type, EnumSet.copyOf(channels));
            }
        });
        return new ChannelMatrix(copy);
    }

    public boolean enabled(NotificationType type, NotificationChannel channel) {
        if (!type.configurable()) {
            return true;
        }
        return !disabled.getOrDefault(type, Set.of()).contains(channel);
    }

    public ChannelMatrix with(NotificationType type, NotificationChannel channel, boolean on) {
        if (!type.configurable()) {
            return this;
        }
        Map<NotificationType, Set<NotificationChannel>> next = new EnumMap<>(NotificationType.class);
        disabled.forEach((key, value) -> next.put(key, EnumSet.copyOf(value)));
        Set<NotificationChannel> off = next.computeIfAbsent(type, key -> EnumSet.noneOf(NotificationChannel.class));
        if (on) {
            off.remove(channel);
        } else {
            off.add(channel);
        }
        if (off.isEmpty()) {
            next.remove(type);
        }
        return new ChannelMatrix(next);
    }

    /** The channels switched off, for storage. */
    public Map<NotificationType, Set<NotificationChannel>> disabled() {
        Map<NotificationType, Set<NotificationChannel>> copy = new EnumMap<>(NotificationType.class);
        disabled.forEach((type, channels) -> copy.put(type, Set.copyOf(channels)));
        return copy;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ChannelMatrix matrix && matrix.disabled.equals(disabled);
    }

    @Override
    public int hashCode() {
        return disabled.hashCode();
    }
}
