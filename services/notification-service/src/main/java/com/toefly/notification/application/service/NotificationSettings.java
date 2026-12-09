package com.toefly.notification.application.service;

import com.toefly.notification.domain.unsubscribe.UnsubscribeToken;
import java.time.Duration;

/**
 * Settings of the service.
 *
 * @param webBaseUrl origin of the web app for links in emails ({@code http://app.toefly.localhost:5173})
 * @param apiBaseUrl origin of api-gateway for the RFC 8058 unsubscribe URL
 * @param retention how long notifications are kept (90 days, docs/10 §9)
 * @param batch notifications or reminders handled per job run
 * @param maxEventAge older events update the projections but do not notify (INV-NTF-08)
 */
public record NotificationSettings(
        String webBaseUrl,
        String apiBaseUrl,
        Duration retention,
        int batch,
        Duration maxEventAge,
        UnsubscribeToken unsubscribe) {

    public NotificationSettings {
        webBaseUrl = strip(webBaseUrl);
        apiBaseUrl = strip(apiBaseUrl);
    }

    private static String strip(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
