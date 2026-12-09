package com.toefly.notification.application.port.out;

import java.util.Optional;
import java.util.UUID;

/** Who tutors a learner, from the enrollment events of classroom-service. */
public interface TutorLinkRepository {

    void link(UUID studentId, UUID tutorId, UUID enrollmentId);

    /** Removes the link of this enrollment; a newer enrollment of the learner stays. */
    void unlink(UUID studentId, UUID enrollmentId);

    Optional<UUID> tutorOf(UUID studentId);

    /** Removes the links where the user is the learner or the tutor. */
    void deleteByUser(UUID userId);
}
