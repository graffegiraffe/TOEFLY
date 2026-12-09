package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.invitation.Invitation;
import com.toefly.classroom.domain.invitation.InvitationCodes.Reference;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface InvitationRepository {

    /** {@code false} when the code is already taken by a pending invitation. */
    boolean insert(Invitation invitation);

    void update(Invitation invitation);

    Optional<Invitation> findById(UUID id);

    /**
     * The invitation of a code (the pending one first, else the latest) or of a link token; locked when
     * {@code forUpdate}.
     */
    Optional<Invitation> find(Reference reference, boolean forUpdate);

    List<Invitation> listByTutor(UUID tutorId, int limit);
}
