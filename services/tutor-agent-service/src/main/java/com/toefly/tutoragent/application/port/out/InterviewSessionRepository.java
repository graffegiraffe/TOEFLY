package com.toefly.tutoragent.application.port.out;

import com.toefly.tutoragent.domain.interview.InterviewSession;
import java.util.Optional;
import java.util.UUID;

public interface InterviewSessionRepository {

    void save(InterviewSession session);

    Optional<InterviewSession> find(UUID sessionId);
}
