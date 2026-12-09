package com.toefly.contentfactory.config;

import com.toefly.common.security.ClientCredentialsInterceptor;
import com.toefly.contentfactory.adapter.out.client.AiGatewayFactoryAdapter;
import com.toefly.contentfactory.adapter.out.client.ContentServiceCatalogAdapter;
import com.toefly.contentfactory.adapter.out.profile.ClasspathProfileAdapter;
import com.toefly.contentfactory.adapter.out.schema.PayloadSchemaAdapter;
import com.toefly.contentfactory.application.service.FactorySettings;
import java.time.Clock;
import java.time.Duration;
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
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
@EnableMethodSecurity
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT15M")
@EnableConfigurationProperties(FactoryProperties.class)
class FactoryConfig {

    static final String REGISTRATION = "svc-content-factory";

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    FactorySettings factorySettings(FactoryProperties properties) {
        String second = properties.secondSolverModel();
        return new FactorySettings(
                second == null || second.isBlank() ? null : second.strip(),
                properties.examples(),
                properties.avoidTopics(),
                properties.retryDelay());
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
    AiGatewayFactoryAdapter aiGatewayFactoryAdapter(
            RestClient.Builder builder,
            OAuth2AuthorizedClientManager clients,
            FactoryProperties properties,
            JsonMapper json) {
        RestClient ai = client(
                builder, clients, properties.aiGatewayUrl(), properties.aiConnectTimeout(), properties.aiReadTimeout());
        return new AiGatewayFactoryAdapter(
                ai,
                json,
                new AiGatewayFactoryAdapter.Prompts(
                        properties.prompts().solve(), properties.prompts().validate()));
    }

    @Bean
    ContentServiceCatalogAdapter contentServiceCatalogAdapter(
            RestClient.Builder builder,
            OAuth2AuthorizedClientManager clients,
            FactoryProperties properties,
            JsonMapper json) {
        return new ContentServiceCatalogAdapter(
                client(
                        builder,
                        clients,
                        properties.contentUrl(),
                        properties.contentConnectTimeout(),
                        properties.contentReadTimeout()),
                json);
    }

    @Bean
    ClasspathProfileAdapter classpathProfileAdapter() {
        return new ClasspathProfileAdapter();
    }

    @Bean
    PayloadSchemaAdapter payloadSchemaAdapter() {
        return new PayloadSchemaAdapter();
    }

    private static RestClient client(
            RestClient.Builder builder,
            OAuth2AuthorizedClientManager clients,
            String url,
            Duration connect,
            Duration read) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(connect);
        factory.setReadTimeout(read);
        return builder.clone()
                .baseUrl(url)
                .requestFactory(factory)
                .requestInterceptor(new ClientCredentialsInterceptor(clients, REGISTRATION))
                .build();
    }
}
