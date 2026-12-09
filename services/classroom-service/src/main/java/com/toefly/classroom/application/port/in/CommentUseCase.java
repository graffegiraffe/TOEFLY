package com.toefly.classroom.application.port.in;

import com.toefly.classroom.domain.comment.Anchor;
import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.comment.TargetType;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Comment threads in context (US-25.01). */
public interface CommentUseCase {

    CommentThread open(Caller caller, NewThread thread);

    List<CommentThread> list(Caller caller, TargetType targetType, UUID targetId, @Nullable UUID studentId);

    Comment reply(Caller caller, UUID threadId, String body);

    CommentThread resolve(Caller caller, UUID threadId, boolean resolved);

    record NewThread(
            TargetType targetType,
            UUID targetId,
            @Nullable UUID studentId,
            @Nullable Anchor anchor,
            String body) {}
}
