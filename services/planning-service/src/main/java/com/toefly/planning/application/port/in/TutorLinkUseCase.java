package com.toefly.planning.application.port.in;

import com.toefly.planning.application.port.out.Cause;
import com.toefly.planning.application.port.out.TutorLinkPort.TutorLink;
import java.util.UUID;

/** The projection of the enrollments of classroom-service and what follows from them (AC-22.03.2, AC-22.07.2). */
public interface TutorLinkUseCase {

    void studentEnrolled(TutorLink link);

    /**
     * The tutor loses access at once; a draft that waited for the tutor is published to the learner without approval.
     */
    void studentUnenrolled(UUID tutorId, UUID studentId, Cause cause);
}
