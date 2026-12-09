package com.toefly.practice.application.service;

import com.toefly.practice.application.port.in.TutorLinkUseCase;
import com.toefly.practice.application.port.out.TutorLinkPort;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Keeps {@code tutor_student_link} in step with classroom events; unlinking ends the tutor's access at once. */
@Service
class TutorLinkService implements TutorLinkUseCase {

    private final TutorLinkPort links;

    TutorLinkService(TutorLinkPort links) {
        this.links = links;
    }

    @Override
    public void enrolled(UUID tutorId, UUID studentId) {
        links.link(tutorId, studentId);
    }

    @Override
    public void unenrolled(UUID tutorId, UUID studentId) {
        links.unlink(tutorId, studentId);
    }
}
