package com.toefly.mockexam.application.service;

import com.toefly.mockexam.application.port.in.ExamResultNotReadyException;
import com.toefly.mockexam.application.port.in.ExamResultUseCase;
import com.toefly.mockexam.application.port.in.ExamSessionUseCase.Page;
import com.toefly.mockexam.application.port.in.NotFoundException;
import com.toefly.mockexam.application.port.out.ExamResultRepository;
import com.toefly.mockexam.application.port.out.ExamResultRepository.StoredResult;
import com.toefly.mockexam.application.port.out.ExamSessionRepository;
import com.toefly.mockexam.domain.exam.ExamKind;
import com.toefly.mockexam.domain.session.ExamSession;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

@Service
public class ExamResultService implements ExamResultUseCase {

    private final ExamSessionRepository sessions;
    private final ExamResultRepository results;

    public ExamResultService(ExamSessionRepository sessions, ExamResultRepository results) {
        this.sessions = sessions;
        this.results = results;
    }

    @Override
    public ResultView result(UUID userId, UUID sessionId) {
        ExamSession session = sessions.find(sessionId)
                .filter(s -> s.userId().equals(userId))
                .orElseThrow(() -> new NotFoundException("No exam session " + sessionId));
        StoredResult stored = results.find(sessionId).orElseThrow(ExamResultNotReadyException::new);
        return view(session, stored);
    }

    @Override
    public Page<ResultView> list(UUID userId, @Nullable ExamKind kind, @Nullable String cursor, int limit) {
        Cursors.Position after = Cursors.decode(cursor);
        List<StoredResult> found = results.list(
                userId,
                kind,
                after == null ? null : new ExamResultRepository.Cursor(after.at(), after.id()),
                limit + 1);
        List<StoredResult> page = found.stream().limit(limit).toList();
        List<ResultView> views = page.stream()
                .flatMap(stored ->
                        sessions.find(stored.result().sessionId()).stream().map(session -> view(session, stored)))
                .toList();
        String next = found.size() > limit
                ? Cursors.encode(
                        page.getLast().createdAt(), page.getLast().result().sessionId())
                : null;
        return new Page<>(views, next);
    }

    private static ResultView view(ExamSession session, StoredResult stored) {
        return new ResultView(stored.result(), session.status(), session.startedAt(), session.completedAt());
    }
}
