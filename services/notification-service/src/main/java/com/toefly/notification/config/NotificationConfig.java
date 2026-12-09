package com.toefly.notification.config;

import com.toefly.common.security.ClientCredentialsInterceptor;
import com.toefly.notification.adapter.out.client.ProfileContactAdapter;
import com.toefly.notification.adapter.out.mail.SmtpEmailAdapter;
import com.toefly.notification.adapter.out.push.ApnsFileAdapter;
import com.toefly.notification.application.service.NotificationSettings;
import com.toefly.notification.domain.unsubscribe.UnsubscribeToken;
import java.nio.file.Path;
import java.time.Clock;
import javax.sql.DataSource;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.oauth2.client.AuthorizedClientServiceOAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientProviderBuilder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientService;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT5M")
@EnableConfigurationProperties(NotificationProperties.class)
class NotificationConfig {

    static final String REGISTRATION = "svc-notification-service";

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    NotificationSettings notificationSettings(NotificationProperties properties) {
        return new NotificationSettings(
                properties.webBaseUrl(),
                properties.apiBaseUrl(),
                properties.retention(),
                properties.batch(),
                properties.maxEventAge(),
                new UnsubscribeToken(properties.unsubscribeSecret()));
    }

    @Bean
    LockProvider lockProvider(DataSource dataSource) {
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(new JdbcTemplate(dataSource))
                .usingDbTime()
                .build());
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
    ProfileContactAdapter profileContactAdapter(
            RestClient.Builder builder,
            OAuth2AuthorizedClientManager clients,
            NotificationProperties properties,
            JsonMapper json) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.profileConnectTimeout());
        factory.setReadTimeout(properties.profileReadTimeout());
        RestClient profile = builder.clone()
                .baseUrl(properties.profileUrl())
                .requestFactory(factory)
                .requestInterceptor(new ClientCredentialsInterceptor(clients, REGISTRATION))
                .build();
        return new ProfileContactAdapter(profile, json);
    }

    @Bean
    SmtpEmailAdapter smtpEmailAdapter(JavaMailSender mail, NotificationProperties properties) {
        return new SmtpEmailAdapter(mail, properties.mail().from());
    }

    @Bean
    ApnsFileAdapter apnsFileAdapter(NotificationProperties properties, JsonMapper json, Clock clock) {
        return new ApnsFileAdapter(
                Path.of(properties.push().apnsDir()), properties.push().bundleId(), json, clock);
    }
}
