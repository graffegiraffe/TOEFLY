package com.toefly.contentfactory.domain.policy;

/** Output guard of the generation call (policy {@code GENERATED_CONTENT}). */
public enum GuardOutcome {
    SAFE,
    UNSAFE,
    UNAVAILABLE
}
