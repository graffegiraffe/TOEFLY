package com.toefly.contentfactory.config;

import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings {@code toefly.factory.*}. */
@ConfigurationProperties("toefly.factory")
public record FactoryProperties(
        @DefaultValue("http://localhost:8095") String aiGatewayUrl,
        @DefaultValue("PT1S") Duration aiConnectTimeout,
        @DefaultValue("PT90S") Duration aiReadTimeout,
        @DefaultValue("http://localhost:8082") String contentUrl,
        @DefaultValue("PT0.5S") Duration contentConnectTimeout,
        @DefaultValue("PT2S") Duration contentReadTimeout,
        @Nullable String secondSolverModel,
        @DefaultValue("2") int examples,
        @DefaultValue("50") int avoidTopics,
        @DefaultValue("PT5M") Duration retryDelay,
        @DefaultValue Prompts prompts,
        @DefaultValue Jobs jobs) {

    public record Prompts(
            @DefaultValue("factory.solve") String solve,
            @DefaultValue("factory.validate") String validate) {}

    public record Jobs(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT10S") Duration interval) {}
}
