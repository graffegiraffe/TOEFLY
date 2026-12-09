package com.toefly.classroom.domain.enrollment;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;

/** What the learner agreed to share, when and under which policy text (docs/03 §6.12). */
public record Consent(Set<DataScope> scopes, Instant acceptedAt, String policyVersion) {

    public static final String POLICY_VERSION = "2026-12-07";

    public Consent {
        scopes = scopes.isEmpty() ? EnumSet.noneOf(DataScope.class) : EnumSet.copyOf(scopes);
    }
}
