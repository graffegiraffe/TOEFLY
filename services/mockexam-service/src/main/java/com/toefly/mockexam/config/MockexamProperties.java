package com.toefly.mockexam.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings {@code toefly.mockexam.*}. */
@ConfigurationProperties("toefly.mockexam")
public record MockexamProperties(
        @DefaultValue("http://localhost:8084") String practiceUrl,
        @DefaultValue("500ms") Duration practiceConnectTimeout,
        @DefaultValue("PT5S") Duration practiceReadTimeout,
        @DefaultValue("1.0") double timerScale,
        @DefaultValue("false") boolean demoForms,
        @DefaultValue Jobs jobs) {

    public record Jobs(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT5S") Duration expiryInterval,
            @DefaultValue("PT10M") Duration staleInterval) {}
}
