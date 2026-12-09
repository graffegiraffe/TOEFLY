package com.toefly.classroom.config;

import com.toefly.classroom.adapter.out.client.BillingSeatsAdapter;
import com.toefly.classroom.application.port.out.TutorSeatsPort;
import com.toefly.classroom.application.service.ClassroomSettings;
import com.toefly.common.security.ClientCredentialsInterceptor;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableConfigurationProperties(ClassroomProperties.class)
class ClassroomConfig {

    static final String REGISTRATION = "svc-classroom-service";

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    ClassroomSettings classroomSettings(ClassroomProperties properties) {
        return new ClassroomSettings(properties.joinBaseUrl());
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

    /** billing-service confirms the seat before an acceptance (docs/04 §5.8); short timeouts, fail-closed. */
    @Bean
    TutorSeatsPort tutorSeats(
            RestClient.Builder builder, OAuth2AuthorizedClientManager clients, ClassroomProperties properties) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.billingConnectTimeout());
        factory.setReadTimeout(properties.billingReadTimeout());
        return new BillingSeatsAdapter(builder.clone()
                .baseUrl(properties.billingUrl())
                .requestFactory(factory)
                .requestInterceptor(new ClientCredentialsInterceptor(clients, REGISTRATION))
                .build());
    }
}
