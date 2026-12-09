package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.application.port.in.Caller;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * The caller of the current request: {@code sub}, realm roles and the name the other side sees (the {@code name}
 * claim, else the login, else the part of the email before {@code @}).
 */
@Component
public class CurrentCaller {

    public Caller get() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getName() == null) {
            throw new IllegalStateException("No authentication");
        }
        Set<Caller.Role> roles = EnumSet.noneOf(Caller.Role.class);
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            if (name != null && name.startsWith("ROLE_")) {
                try {
                    roles.add(Caller.Role.valueOf(name.substring("ROLE_".length())));
                } catch (IllegalArgumentException other) {
                    // SERVICE and roles of other services do not matter here
                }
            }
        }
        String email = null;
        String name = null;
        if (authentication.getPrincipal() instanceof Jwt jwt) {
            email = blankToNull(jwt.getClaimAsString("email"));
            name = firstNonBlank(jwt.getClaimAsString("name"), jwt.getClaimAsString("preferred_username"));
        }
        if (name == null) {
            name = email != null ? email.substring(0, Math.max(1, email.indexOf('@'))) : "Learner";
        }
        return new Caller(UUID.fromString(authentication.getName()), roles, name, email);
    }

    private static @Nullable String firstNonBlank(@Nullable String first, @Nullable String second) {
        String value = blankToNull(first);
        return value != null ? value : blankToNull(second);
    }

    private static @Nullable String blankToNull(@Nullable String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
