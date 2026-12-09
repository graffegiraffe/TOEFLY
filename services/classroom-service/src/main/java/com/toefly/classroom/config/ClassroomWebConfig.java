package com.toefly.classroom.config;

import com.toefly.classroom.adapter.in.web.api.CommentThreadsApi;
import com.toefly.classroom.adapter.in.web.api.EnrollmentsApi;
import com.toefly.classroom.adapter.in.web.api.InvitationsApi;
import com.toefly.classroom.adapter.in.web.api.StudentsApi;
import com.toefly.classroom.adapter.in.web.api.TutorProfileApi;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.configuration.WebSecurityCustomizer;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * classroom-service.yaml keeps the public paths relative to {@code /api/v1}; the internal paths carry
 * {@code /internal/v1}. The preview of an invitation needs no token (docs/04 §5.8).
 */
@Configuration(proxyBeanMethods = false)
class ClassroomWebConfig implements WebMvcConfigurer {

    static final String PUBLIC_PREFIX = "/api/v1";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(
                PUBLIC_PREFIX,
                HandlerTypePredicate.forAssignableType(
                        TutorProfileApi.class,
                        InvitationsApi.class,
                        EnrollmentsApi.class,
                        StudentsApi.class,
                        CommentThreadsApi.class));
    }

    @Bean
    WebSecurityCustomizer publicInvitationPreview() {
        return web -> web.ignoring().requestMatchers(HttpMethod.GET, "/api/v1/invitations/*/preview");
    }
}
