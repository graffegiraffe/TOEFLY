package com.toefly.speech.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Settings {@code toefly.speech.*}. */
@ConfigurationProperties("toefly.speech")
public record SpeechProperties(
        @DefaultValue("http://localhost:8095") String aiGatewayUrl,
        @DefaultValue("http://localhost:8082") String contentUrl,
        @DefaultValue("PT90S") Duration aiReadTimeout,
        @DefaultValue("PT500MS") Duration contentConnectTimeout,
        @DefaultValue("PT2S") Duration contentReadTimeout,
        @DefaultValue S3 s3,
        @DefaultValue Retention retention) {

    public record S3(
            @DefaultValue("http://localhost:9000") String endpoint,
            @DefaultValue("auto") String region,
            @DefaultValue("") String accessKey,
            @DefaultValue("") String secretKey,
            @DefaultValue("toefly-recordings") String recordingsBucket,
            @DefaultValue("toefly-audio") String audioBucket,

            @DefaultValue("http://localhost:9000/toefly-audio")
            String publicAudioBaseUrl) {}

    public record Retention(
            @DefaultValue("true") boolean enabled,
            @DefaultValue("PT1H") Duration interval) {}
}
