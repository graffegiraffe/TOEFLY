package com.toefly.practice.application.port.out;

import java.util.UUID;

/** Local projection tutor_student_link, kept by the classroom events (phase 10). */
public interface TutorLinkPort {

    boolean linked(UUID tutorId, UUID studentId);

    void link(UUID tutorId, UUID studentId);

    void unlink(UUID tutorId, UUID studentId);
}
