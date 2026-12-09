package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.enrollment.Enrollment;

/** Classroom events through the transactional outbox, keyed by the learner (docs/04 §6). */
public interface ClassroomEventPublisherPort {

    void studentEnrolled(Enrollment enrollment);

    void studentUnenrolled(Enrollment enrollment);

    void commentAdded(CommentThread thread, Comment comment);
}
