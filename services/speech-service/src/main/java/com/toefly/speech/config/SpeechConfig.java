package com.toefly.speech.config;

import com.toefly.common.security.ClientCredentialsInterceptor;
import com.toefly.speech.adapter.out.client.AiGatewaySpeechAdapter;
import com.toefly.speech.adapter.out.storage.S3ObjectStorageAdapter;
import com.toefly.speech.application.port.out.AiSpeechPort;
import com.toefly.speech.application.port.out.ObjectStoragePort;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.client.RestClient;
import software.amazon.awssdk.auth.credentials.AnonymousCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
@EnableConfigurationProperties(SpeechProperties.class)
class SpeechConfig {

    static final String REGISTRATION = "svc-speech-service";

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    OAuth2AuthorizedClientManager serviceClientManager(
            ClientRegistrationRepository registrations, OAuth2AuthorizedClientService authorizedClients) {
        var manager = new AuthorizedClientServiceOAuth2AuthorizedClientManager(registrations, authorizedClients);
        manager.setAuthorizedClientProvider(OAuth2AuthorizedClientProviderBuilder.builder()
                .clientCredentials()
                .build());
        return manager;
    }

    @Bean
    LockProvider lockProvider(JdbcTemplate jdbc) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(jdbc)
                .usingDbTime()
                .build());
    }

    @Bean
    S3Client s3Client(SpeechProperties properties) {
        return s3(properties.s3());
    }

    @Bean
    S3Presigner s3Presigner(SpeechProperties properties) {
        SpeechProperties.S3 s3 = properties.s3();
        return S3Presigner.builder()
                .endpointOverride(URI.create(s3.endpoint()))
                .region(Region.of("auto".equals(s3.region()) ? "us-east-1" : s3.region()))
                .credentialsProvider(credentials(s3))
                .serviceConfiguration(
                        S3Configuration.builder().pathStyleAccessEnabled(true).build())
                .build();
    }

    @Bean
    ObjectStoragePort objectStorage(S3Client s3, S3Presigner presigner, SpeechProperties properties) {
        return new S3ObjectStorageAdapter(
                s3,
                presigner,
                properties.s3().recordingsBucket(),
                properties.s3().audioBucket(),
                properties.s3().publicAudioBaseUrl());
    }

    @Bean
    AiSpeechPort aiSpeechPort(
            RestClient.Builder builder, OAuth2AuthorizedClientManager clients, SpeechProperties properties) {
        return new AiGatewaySpeechAdapter(
                client(builder, clients, properties.aiGatewayUrl(), Duration.ofSeconds(1), properties.aiReadTimeout()));
    }

    @Bean
    RestClient contentClient(
            RestClient.Builder builder, OAuth2AuthorizedClientManager clients, SpeechProperties properties) {
        return client(
                builder,
                clients,
                properties.contentUrl(),
                properties.contentConnectTimeout(),
                properties.contentReadTimeout());
    }

    @Bean(name = "speechSynthesisExecutor")
    Executor speechSynthesisExecutor() {
        return Executors.newVirtualThreadPerTaskExecutor();
    }

    static S3Client s3(SpeechProperties.S3 s3) {
        return S3Client.builder()
                .httpClient(UrlConnectionHttpClient.create())
                .endpointOverride(URI.create(s3.endpoint()))
                .region(Region.of("auto".equals(s3.region()) ? "us-east-1" : s3.region()))
                .forcePathStyle(true)
                .credentialsProvider(credentials(s3))
                .build();
    }

    private static AwsCredentialsProvider credentials(SpeechProperties.S3 s3) {
        return s3.accessKey().isBlank()
                ? AnonymousCredentialsProvider.create()
                : StaticCredentialsProvider.create(AwsBasicCredentials.create(s3.accessKey(), s3.secretKey()));
    }

    static RestClient client(
            RestClient.Builder builder,
            OAuth2AuthorizedClientManager clients,
            String baseUrl,
            Duration connect,
            Duration read) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        return builder.clone()
                .baseUrl(baseUrl)
                .requestFactory(factory)
                .requestInterceptor(new ClientCredentialsInterceptor(clients, REGISTRATION))
                .build();
    }
}
