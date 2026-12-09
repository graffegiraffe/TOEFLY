package com.toefly.notification.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code toefly.notification.*}.
 *
 * @param webBaseUrl origin of the web app for links in emails
 * @param apiBaseUrl origin of api-gateway for the RFC 8058 unsubscribe URL
 * @param profileUrl profile-service for the address of the recipient
 * @param unsubscribeSecret HMAC key of the unsubscribe tokens (at least 16 characters; a secret in the cluster)
 */
@ConfigurationProperties("toefly.notification")
public record NotificationProperties(
        String webBaseUrl,
        String apiBaseUrl,
        String profileUrl,
        @DefaultValue("PT0.5S") Duration profileConnectTimeout,
        @DefaultValue("PT2S") Duration profileReadTimeout,
        String unsubscribeSecret,
        @DefaultValue("P90D") Duration retention,
        @DefaultValue("50") int batch,
        @DefaultValue("PT24H") Duration maxEventAge,
        @DefaultValue Mail mail,
        @DefaultValue Push push,
        @DefaultValue Jobs jobs) {

    /** @param from sender of every email ({@code TOEFLY <no-reply@...>}) */
    public record Mail(
            @DefaultValue("TOEFLY <no-reply@toefly.localhost>")
            String from) {}

    /**
     * @param apnsDir where the demo adapter writes {@code .apns} files
     * @param bundleId the iOS app for {@code xcrun simctl push}
     */
    public record Push(
            @DefaultValue("toefly-apns") String apnsDir,
            @DefaultValue("app.toefly.ios") String bundleId) {}

    /** Switches the scheduled jobs off in tests that drive them by hand. */
    public record Jobs(@DefaultValue("true") boolean enabled) {}
}
