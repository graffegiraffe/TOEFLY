package com.toefly.classroom.domain.comment;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A thread of comments on one object of a learner (US-25.01). Only the learner and their tutor of the thread write in
 * it (INV-CLS-07); the thread belongs to the learner and stays with them after the tutoring ends (INV-CLS-06).
 */
public final class CommentThread {

    private final UUID id;
    private final TargetType targetType;
    private final UUID targetId;
    private final @Nullable Anchor anchor;
    private final UUID studentId;
    private final UUID tutorId;
    private boolean resolved;
    private final UUID createdBy;
    private final Instant createdAt;
    private final List<Comment> comments;

    public CommentThread(
            UUID id,
            TargetType targetType,
            UUID targetId,
            @Nullable Anchor anchor,
            UUID studentId,
            UUID tutorId,
            boolean resolved,
            UUID createdBy,
            Instant createdAt,
            List<Comment> comments) {
        this.id = id;
        this.targetType = targetType;
        this.targetId = targetId;
        this.anchor = anchor;
        this.studentId = studentId;
        this.tutorId = tutorId;
        this.resolved = resolved;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
        this.comments = new ArrayList<>(comments);
    }

    public static CommentThread open(
            UUID id,
            TargetType targetType,
            UUID targetId,
            @Nullable Anchor anchor,
            UUID studentId,
            UUID tutorId,
            Comment first) {
        if (targetType != TargetType.SUBMISSION_VERSION && anchor != null) {
            throw new DomainRuleException("validation-failed", "Only a submission version takes a text anchor.");
        }
        ensureParticipant(first.authorId(), studentId, tutorId);
        return new CommentThread(
                id,
                targetType,
                targetId,
                anchor,
                studentId,
                tutorId,
                false,
                first.authorId(),
                first.createdAt(),
                List.of(first));
    }

    /** A reply reopens a resolved thread. */
    public void reply(Comment comment) {
        ensureParticipant(comment.authorId(), studentId, tutorId);
        comments.add(comment);
        resolved = false;
    }

    public void resolve(boolean value) {
        resolved = value;
    }

    public boolean participant(UUID userId) {
        return userId.equals(studentId) || userId.equals(tutorId);
    }

    /** The other side of the thread, who is notified of a new comment (AC-25.01.2). */
    public UUID recipientOf(UUID authorId) {
        return authorId.equals(studentId) ? tutorId : studentId;
    }

    private static void ensureParticipant(UUID author, UUID student, UUID tutor) {
        if (!author.equals(student) && !author.equals(tutor)) {
            throw new DomainRuleException("forbidden", "Only the learner and their tutor write in this thread.");
        }
    }

    public UUID id() {
        return id;
    }

    public TargetType targetType() {
        return targetType;
    }

    public UUID targetId() {
        return targetId;
    }

    public @Nullable Anchor anchor() {
        return anchor;
    }

    public UUID studentId() {
        return studentId;
    }

    public UUID tutorId() {
        return tutorId;
    }

    public boolean resolved() {
        return resolved;
    }

    public UUID createdBy() {
        return createdBy;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public List<Comment> comments() {
        return List.copyOf(comments);
    }

    public Comment last() {
        return comments.getLast();
    }
}
