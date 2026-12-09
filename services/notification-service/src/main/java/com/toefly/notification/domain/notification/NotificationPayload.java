package com.toefly.notification.domain.notification;

import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * What a notification says: template parameters, the deep link (a path of the web app), names to look up and, once
 * delivered, the rendered title and body that the in-app feed shows.
 */
public record NotificationPayload(
        Map<String, String> params,
        @Nullable String link,
        Map<String, NameRef> names,
        @Nullable String title,
        @Nullable String body) {

    public NotificationPayload {
        params = Map.copyOf(params);
        names = Map.copyOf(names);
    }

    public static NotificationPayload of(
            Map<String, String> params, @Nullable String link, Map<String, NameRef> names) {
        return new NotificationPayload(params, link, names, null, null);
    }

    public NotificationPayload rendered(String title, String body) {
        return new NotificationPayload(params, link, names, title, body);
    }

    public NotificationPayload withParam(String name, String value) {
        Map<String, String> next = new LinkedHashMap<>(params);
        next.put(name, value);
        return new NotificationPayload(next, link, names, title, body);
    }

    public @Nullable String param(String name) {
        return params.get(name);
    }
}
