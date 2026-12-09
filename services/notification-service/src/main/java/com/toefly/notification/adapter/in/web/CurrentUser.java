package com.toefly.notification.adapter.in.web;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** The caller of the current request: {@code sub} and the realm roles STUDENT, TUTOR, ADMIN. */
@Component
public class CurrentUser {

    public record Caller(UUID userId, Set<String> roles) {}

    public Caller get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null) {
            throw new IllegalStateException("No authentication");
        }
        Set<String> roles = new HashSet<>();
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith("ROLE_")) {
                String role = name.substring("ROLE_".length());
                if (Set.of("STUDENT", "TUTOR", "ADMIN").contains(role)) {
                    roles.add(role);
                }
            }
        }
        return new Caller(UUID.fromString(authentication.getName()), Set.copyOf(roles));
    }
}
