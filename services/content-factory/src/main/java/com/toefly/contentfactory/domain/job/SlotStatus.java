package com.toefly.contentfactory.domain.job;

/** {@code PUBLISHED} — sent to content-service; {@code REJECTED} — unsafe content; {@code FAILED} — 3 attempts used. */
public enum SlotStatus {
    PENDING,
    PUBLISHED,
    REJECTED,
    FAILED;

    public boolean open() {
        return this == PENDING;
    }
}
