package com.toefly.mockexam.config;

import com.toefly.mockexam.adapter.in.web.api.ExamResultsApi;
import com.toefly.mockexam.adapter.in.web.api.ExamSessionsApi;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerTypePredicate;
import org.springframework.web.servlet.config.annotation.PathMatchConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The public operations live under {@code /api/v1} behind api-gateway. */
@Configuration(proxyBeanMethods = false)
class MockexamWebConfig implements WebMvcConfigurer {

    static final String PUBLIC_PREFIX = "/api/v1";

    @Override
    public void configurePathMatch(PathMatchConfigurer configurer) {
        configurer.addPathPrefix(
                PUBLIC_PREFIX, HandlerTypePredicate.forAssignableType(ExamSessionsApi.class, ExamResultsApi.class));
    }
}
