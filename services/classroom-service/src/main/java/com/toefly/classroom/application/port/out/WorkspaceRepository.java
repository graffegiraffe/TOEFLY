package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.tutor.Workspace;
import java.util.Optional;
import java.util.UUID;

public interface WorkspaceRepository {

    Optional<Workspace> find(UUID tutorId);

    /** Locks the row until the end of the transaction, so two learners never take the last seat together. */
    Optional<Workspace> lock(UUID tutorId);

    void upsert(Workspace workspace);
}
