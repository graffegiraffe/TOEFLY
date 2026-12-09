package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.ExamJobsUseCase;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository;
import com.toefly.mockexam.application.port.out.ExamAttemptRepository.StoredAttempt;
import com.toefly.mockexam.application.port.out.ExamFormRepository;
import com.toefly.mockexam.application.port.out.ExamSessionRepository;
import com.toefly.mockexam.domain.form.ExamForms;
import com.toefly.mockexam.domain.session.ExamSession;
import com.toefly.mockexam.domain.session.ExamSessionStatus;
import com.toefly.mockexam.domain.session.ItemResult;
import com.toefly.mockexam.domain.session.SessionModule;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class ExamJobsService implements ExamJobsUseCase {

    private static final Logger log = LoggerFactory.getLogger(ExamJobsService.class);
    static final int BATCH = 50;

    private final ExamSessionRepository sessions;
    private final ExamAttemptRepository attempts;
    private final ExamFormRepository forms;
    private final ExamFormCatalog catalog;
    private final ExamFlow flow;
    private final ExamSettings settings;
    private final Transactions tx;
    private final Clock clock;

    public ExamJobsService(
            ExamSessionRepository sessions,
            ExamAttemptRepository attempts,
            ExamFormRepository forms,
            ExamFormCatalog catalog,
            ExamFlow flow,
            ExamSettings settings,
            Transactions tx,
            Clock clock) {
        this.sessions = sessions;
        this.attempts = attempts;
        this.forms = forms;
        this.catalog = catalog;
        this.flow = flow;
        this.settings = settings;
        this.tx = tx;
        this.clock = clock;
    }

    @Override
    public int submitExpiredModules() {
        int submitted = 0;
        // Answers are accepted until deadline + GRACE, so the module is closed only after that.
        for (UUID id : sessions.withExpiredModule(clock.instant().minus(SessionModule.GRACE), BATCH)) {
            try {
                if (submitExpired(id)) {
                    submitted++;
                }
            } catch (RuntimeException e) {
                log.warn("Could not submit the expired module of exam session {}", id, e);
            }
        }
        return submitted;
    }

    @Override
    public int abandonStaleSessions() {
        int abandoned = 0;
        for (UUID id : sessions.startedBefore(clock.instant().minus(ExamSession.MAX_DURATION), BATCH)) {
            Optional<ExamSession> found = sessions.find(id);
            if (found.isPresent() && found.get().status() == ExamSessionStatus.IN_PROGRESS) {
                ExamSession session = found.get();
                session.abandon();
                tx.run(() -> sessions.save(session));
                abandoned++;
            }
        }
        return abandoned;
    }

    @Override
    public void syncForms() {
        tx.run(() -> forms.sync(ExamForms.all(), catalog.active(), clock.instant()));
    }

    private boolean submitExpired(UUID sessionId) {
        Optional<ExamSession> found = sessions.find(sessionId);
        if (found.isEmpty()) {
            return false;
        }
        ExamSession session = found.get();
        Instant now = clock.instant();
        Optional<SessionModule> expired = session.expiredModule(now);
        if (expired.isEmpty()) {
            return false;
        }
        SessionModule module = expired.get();
        List<ItemResult> results = flow.score(module);
        // Writing and Speaking works the client did not hand in stay unknown; their scores still match by set.
        session.submitModule(module.id(), results, List.of(), false, null, now, settings.timerScale(session.kind()));
        List<StoredAttempt> started =
                session.current().map(next -> flow.startAttempts(session, next)).orElse(List.of());
        tx.run(() -> {
            flow.settle(session);
            sessions.save(session);
            started.forEach(attempts::save);
        });
        return true;
    }
}
