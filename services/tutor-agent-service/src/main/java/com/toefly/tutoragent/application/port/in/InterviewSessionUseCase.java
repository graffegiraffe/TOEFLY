package com.toefly.tutoragent.application.port.in;

import com.toefly.tutoragent.domain.interview.InterviewSession;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** InterviewerAgent: starts and reads Take an Interview sessions (docs/06 §5.9). */
public interface InterviewSessionUseCase {

    InterviewSession start(UUID userId, UUID itemSetId, @Nullable UUID weekTaskId);

    InterviewSession get(UUID userId, UUID sessionId);
}
