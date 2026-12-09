package com.toefly.mockexam.application.port.out;

import com.toefly.mockexam.domain.form.ExamForm;
import java.time.Instant;
import java.util.Collection;

/** Exam forms of the code catalogue mirrored to {@code exam_form}, so sessions can refer to them. */
public interface ExamFormRepository {

    /** Writes the forms and marks exactly the given ones active. */
    void sync(Collection<ExamForm> forms, Collection<ExamForm> active, Instant at);
}
