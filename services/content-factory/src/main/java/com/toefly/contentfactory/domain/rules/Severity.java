package com.toefly.contentfactory.domain.rules;

/** A hard violation fails the attempt; a soft one only counts against auto-approval (docs/08 §8.2, §8.8). */
public enum Severity {
    FAIL,
    WARN
}
