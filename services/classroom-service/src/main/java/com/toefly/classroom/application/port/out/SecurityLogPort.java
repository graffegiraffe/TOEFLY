package com.toefly.classroom.application.port.out;

import java.util.UUID;

/** Security journal of refused tutor access (AC-22.06.5, docs/10 §11). */
public interface SecurityLogPort {

    void tutorDenied(UUID tutorId, UUID studentId, String operation);
}
