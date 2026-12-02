package com.toefly.tutoragent.application.service;

import com.toefly.tutoragent.application.port.in.InterviewSessionException;
import com.toefly.tutoragent.application.port.in.InterviewSessionUseCase;
import com.toefly.tutoragent.application.port.out.ContentItemSetPort;
import com.toefly.tutoragent.application.port.out.InterviewSessionRepository;
import com.toefly.tutoragent.domain.interview.InterviewScript;
import com.toefly.tutoragent.domain.interview.InterviewSession;
import java.time.Clock;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * InterviewerAgent (docs/06 §5.9): no LLM — builds {@link InterviewScript} from the published ItemSet and returns
 * audio URLs the client already needs for the exam-like timeline.
 */
public class InterviewerAgentService implements InterviewSessionUseCase {

    private final ContentItemSetPort content;
    private final InterviewSessionRepository sessions;
    private final Transactions transactions;
    private final Clock clock;

    public InterviewerAgentService(
            ContentItemSetPort content, InterviewSessionRepository sessions, Transactions transactions, Clock clock) {
        this.content = content;
        this.sessions = sessions;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public InterviewSession start(UUID userId, UUID itemSetId, @Nullable UUID weekTaskId) {
        ContentItemSetPort.ItemSetView set = content.find(itemSetId).orElseThrow(InterviewSessionException::notFound);
        if (!"PUBLISHED".equals(set.status()) && !"APPROVED".equals(set.status())) {
            throw InterviewSessionException.notFound();
        }
        InterviewScript script;
        try {
            script = InterviewScript.from(itemSetId, set.taskType(), set.payload());
        } catch (IllegalArgumentException failure) {
            throw InterviewSessionException.notInterview();
        }
        if (!script.audioReady()) {
            throw InterviewSessionException.audioUnavailable();
        }
        InterviewSession session =
                new InterviewSession(UUID.randomUUID(), userId, itemSetId, weekTaskId, script, null, clock.instant());
        return transactions.call(() -> {
            sessions.save(session);
            return session;
        });
    }

    @Override
    public InterviewSession get(UUID userId, UUID sessionId) {
        InterviewSession session = sessions.find(sessionId).orElseThrow(InterviewSessionException::notFound);
        if (!session.userId().equals(userId)) {
            throw InterviewSessionException.notFound();
        }
        return session;
    }
}
