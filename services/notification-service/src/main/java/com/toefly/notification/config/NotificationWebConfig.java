package com.toefly.notification.config;

import com.toefly.notification.adapter.in.web.api.DevicesApi;
import com.toefly.notification.adapter.in.web.api.NotificationsApi;
import com.toefly.notification.adapter.in.web.api.PreferencesApi;
import com.toefly.notification.adapter.in.web.api.TemplatesApi;
import com.toefly.notification.adapter.in.web.api.UnsubscribeApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * notification-service.yaml keeps the paths relative to {@code /api/v1}. The unsubscribe links need no token
 * (RFC 8058, docs/05 §6.13): the signed path is the credential.
 */
@Configuration(proxyBeanMethods = false)
class NotificationWebConfig implements WebMvcConfigurer {

    static final String PUBLIC_PREFIX = "/api/v1";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(
                PUBLIC_PREFIX,
                HandlerTypePredicate.forAssignableType(
                        NotificationsApi.class,
                        PreferencesApi.class,
                        DevicesApi.class,
                        TemplatesApi.class,
                        UnsubscribeApi.class));
    }

    @Bean
    WebSecurityCustomizer publicUnsubscribe() {
        return web -> web.ignoring().requestMatchers("/api/v1/notification-unsubscriptions/*");
    }
}
