package com.toefly.classroom.application.port.in;

import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** The signed-in user of a request: id, realm roles and the name shown to the other side. */
public record Caller(
        UUID userId,
        Set<Role> roles,
        String displayName,
        @Nullable String email) {

    public enum Role {
        STUDENT,
        TUTOR,
        ADMIN
    }

    public Caller {
        roles = Set.copyOf(roles);
    }

    public boolean tutor() {
        return roles.contains(Role.TUTOR);
    }

    public boolean student() {
        return roles.contains(Role.STUDENT);
    }
}
