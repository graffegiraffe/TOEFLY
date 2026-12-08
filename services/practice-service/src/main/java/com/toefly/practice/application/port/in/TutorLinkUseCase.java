package com.toefly.practice.application.port.in;

import java.util.UUID;

/** Projection of classroom events: which tutor may read whose attempts, abilities and time (INV-CLS-05). */
public interface TutorLinkUseCase {

    void enrolled(UUID tutorId, UUID studentId);

    void unenrolled(UUID tutorId, UUID studentId);
}
