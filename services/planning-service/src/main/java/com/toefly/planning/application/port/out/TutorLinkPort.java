package com.toefly.planning.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** {@code tutor_student_link}: the learners of each tutor as classroom-service announced them (AC-22.03.2). */
public interface TutorLinkPort {

    /** Saves the link; a repeated enrollment of the same pair replaces the old one. */
    void link(TutorLink link);

    /** Removes the link; false when there was none. */
    boolean unlink(UUID tutorId, UUID studentId);

    boolean linked(UUID tutorId, UUID studentId);

    /** The tutor of the learner; a learner has at most one active tutor. */
    Optional<UUID> tutorOf(UUID studentId);

    List<UUID> studentsOf(UUID tutorId);

    /** Erasure of the learner (docs/03 §14). */
    void deleteByStudent(UUID studentId);

    record TutorLink(UUID tutorId, UUID studentId, UUID enrollmentId, List<String> scopes, Instant linkedAt) {

        public TutorLink {
            scopes = List.copyOf(scopes);
        }
    }
}
