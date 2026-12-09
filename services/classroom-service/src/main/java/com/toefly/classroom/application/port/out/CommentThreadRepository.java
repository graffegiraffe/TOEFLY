package com.toefly.classroom.application.port.out;

import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.comment.TargetType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public interface CommentThreadRepository {

    void insert(CommentThread thread);

    void addComment(UUID threadId, Comment comment);

    void updateResolved(CommentThread thread);

    Optional<CommentThread> findById(UUID threadId);

    /** Threads of a learner on an object, of one tutor when {@code tutorId} is given; oldest first. */
    List<CommentThread> listByTarget(TargetType type, UUID targetId, UUID studentId, @Nullable UUID tutorId);

    List<Comment> listByAuthor(UUID authorId);
}
