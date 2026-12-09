package com.toefly.classroom.domain.tutor;

/** Tutor workspace, set by the billing saga (docs/03 §6.12); {@code NONE} until the first subscription. */
public enum WorkspaceState {
    NONE,
    ACTIVE,
    SUSPENDED
}
