package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.tutor.TutorProfile;
import java.util.Optional;
import java.util.UUID;

public interface TutorProfileRepository {

    Optional<TutorProfile> find(UUID tutorId);

    void insert(TutorProfile profile);

    /** {@code false} when another request changed the profile since {@code expectedVersion}. */
    boolean update(TutorProfile profile, int expectedVersion);
}
