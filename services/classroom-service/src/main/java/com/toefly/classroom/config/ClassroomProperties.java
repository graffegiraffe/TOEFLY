package com.toefly.classroom.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings {@code toefly.classroom.*}. */
@ConfigurationProperties("toefly.classroom")
public record ClassroomProperties(
        @DefaultValue("http://app.toefly.localhost:5173/join")
        String joinBaseUrl,

        @DefaultValue("http://localhost:8092") String billingUrl,
        @DefaultValue("500ms") Duration billingConnectTimeout,
        @DefaultValue("PT3S") Duration billingReadTimeout) {}
