package com.toefly.classroom.adapter.in.web;

import com.toefly.classroom.adapter.in.web.api.CommentThreadsApi;
import com.toefly.classroom.adapter.in.web.dto.Comment;
import com.toefly.classroom.adapter.in.web.dto.CommentTargetType;
import com.toefly.classroom.adapter.in.web.dto.CommentThread;
import com.toefly.classroom.adapter.in.web.dto.CommentThreadList;
import com.toefly.classroom.adapter.in.web.dto.CommentThreadPatch;
import com.toefly.classroom.adapter.in.web.dto.CreateCommentRequest;
import com.toefly.classroom.adapter.in.web.dto.CreateCommentThreadRequest;
import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.CommentUseCase;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.RestController;

/** Comment threads on a learner's objects between the learner and their tutor (US-25.01). */
@RestController
@PreAuthorize("hasAnyRole('STUDENT', 'TUTOR')")
public class CommentThreadController implements CommentThreadsApi {

    private final CommentUseCase comments;
    private final CurrentCaller caller;
    private final IdempotentExecution idempotent;

    public CommentThreadController(CommentUseCase comments, CurrentCaller caller, IdempotentExecution idempotent) {
        this.comments = comments;
        this.caller = caller;
        this.idempotent = idempotent;
    }

    @Override
    public ResponseEntity<CommentThread> createCommentThread(UUID idempotencyKey, CreateCommentThreadRequest request) {
        Caller author = caller.get();
        return idempotent.run(
                author.userId(),
                idempotencyKey,
                "createCommentThread",
                request,
                CommentThread.class,
                () -> ClassroomDtoMapper.thread(comments.open(
                        author,
                        new CommentUseCase.NewThread(
                                ClassroomDtoMapper.targetType(request.getTargetType()),
                                request.getTargetId(),
                                request.getStudentId(),
                                ClassroomDtoMapper.anchor(request.getAnchor()),
                                request.getBody()))));
    }

    @Override
    public ResponseEntity<CommentThreadList> listCommentThreads(
            CommentTargetType targetType, UUID targetId, @Nullable UUID studentId) {
        return ResponseEntity.ok(new CommentThreadList()
                .items(
                        comments
                                .list(caller.get(), ClassroomDtoMapper.targetType(targetType), targetId, studentId)
                                .stream()
                                .map(ClassroomDtoMapper::thread)
                                .toList()));
    }

    @Override
    public ResponseEntity<Comment> addComment(UUID idempotencyKey, UUID threadId, CreateCommentRequest request) {
        Caller author = caller.get();
        return idempotent.run(
                author.userId(),
                idempotencyKey,
                "addComment:" + threadId,
                request,
                Comment.class,
                () -> ClassroomDtoMapper.comment(comments.reply(author, threadId, request.getBody())));
    }

    @Override
    public ResponseEntity<CommentThread> patchCommentThread(UUID threadId, CommentThreadPatch patch) {
        return ResponseEntity.ok(
                ClassroomDtoMapper.thread(comments.resolve(caller.get(), threadId, patch.getResolved())));
    }
}
