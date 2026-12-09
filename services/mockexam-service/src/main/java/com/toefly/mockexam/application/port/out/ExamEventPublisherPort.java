package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.session.ExamResult;
import com.toefly.mockexam.domain.session.ExamSession;

/** Integration events of mockexam-service through the outbox. */
public interface ExamEventPublisherPort {

    /** {@code toefly.mockexam.exam-completed.v1}, once all sections are scored or skipped (INV-EXM-06). */
    void examCompleted(ExamSession session, ExamResult result);
}
