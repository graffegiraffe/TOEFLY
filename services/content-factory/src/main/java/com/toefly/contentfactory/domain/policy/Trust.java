package com.toefly.contentfactory.domain.policy;

/**
 * Trust in a pair {@code (taskType, promptVersion)} (docs/08 §8.8, rule 8). Until review decisions reach
 * content-factory every pair stays {@code CANARY} (docs/12, stage 9, decision 10).
 */
public enum Trust {
    CANARY,
    ACCEPTED
}
