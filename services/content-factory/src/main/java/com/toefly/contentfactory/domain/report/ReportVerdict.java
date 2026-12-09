package com.toefly.contentfactory.domain.report;

/** {@code PASS} — auto-approved, {@code WARN} — published for review, {@code FAIL} — the attempt was rejected. */
public enum ReportVerdict {
    PASS,
    WARN,
    FAIL
}
