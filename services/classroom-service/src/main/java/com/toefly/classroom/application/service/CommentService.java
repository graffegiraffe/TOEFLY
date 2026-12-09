package com.toefly.classroom.application.service;

import com.toefly.classroom.application.port.in.Caller;
import com.toefly.classroom.application.port.in.ClassroomException;
import com.toefly.classroom.application.port.in.CommentUseCase;
import com.toefly.classroom.application.port.out.ClassroomEventPublisherPort;
import com.toefly.classroom.application.port.out.CommentThreadRepository;
import com.toefly.classroom.application.port.out.EnrollmentRepository;
import com.toefly.classroom.domain.comment.AuthorRole;
import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.comment.TargetType;
import com.toefly.classroom.domain.enrollment.Enrollment;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Comment threads between a learner and their ACTIVE tutor (US-25.01, INV-CLS-07). A learner keeps and reads all
 * threads on their objects, also those with a former tutor (INV-CLS-06); a tutor sees only threads of an active
 * student, so the end of a tutoring hides them at once (AC-26.02.4).
 */
@Service
public class CommentService implements CommentUseCase {

    private final CommentThreadRepository threads;
    private final EnrollmentRepository enrollments;
    private final ClassroomEventPublisherPort events;
    private final Access access;
    private final Clock clock;

    public CommentService(
            CommentThreadRepository threads,
            EnrollmentRepository enrollments,
            ClassroomEventPublisherPort events,
            Access access,
            Clock clock) {
        this.threads = threads;
        this.enrollments = enrollments;
        this.events = events;
        this.access = access;
        this.clock = clock;
    }

    @Override
    @Transactional
    public CommentThread open(Caller caller, NewThread request) {
        Enrollment enrollment = enrollmentFor(caller, request.studentId(), "createCommentThread");
        Comment first = write(caller, enrollment, request.body());
        CommentThread thread = CommentThread.open(
                UUID.randomUUID(),
                request.targetType(),
                request.targetId(),
                request.anchor(),
                enrollment.studentId(),
                enrollment.tutorId(),
                first);
        threads.insert(thread);
        events.commentAdded(thread, first);
        return thread;
    }

    @Override
    @Transactional(readOnly = true)
    public List<CommentThread> list(Caller caller, TargetType targetType, UUID targetId, @Nullable UUID studentId) {
        if (caller.tutor()) {
            Enrollment enrollment = studentOf(caller, studentId, "listCommentThreads");
            return threads.listByTarget(targetType, targetId, enrollment.studentId(), caller.userId());
        }
        return threads.listByTarget(targetType, targetId, caller.userId(), null);
    }

    @Override
    @Transactional
    public Comment reply(Caller caller, UUID threadId, String body) {
        CommentThread thread = threadOf(caller, threadId, "addComment");
        Enrollment enrollment = activeBetween(thread);
        Comment comment = write(caller, enrollment, body);
        thread.reply(comment);
        threads.addComment(thread.id(), comment);
        threads.updateResolved(thread);
        events.commentAdded(thread, comment);
        return comment;
    }

    @Override
    @Transactional
    public CommentThread resolve(Caller caller, UUID threadId, boolean resolved) {
        CommentThread thread = threadOf(caller, threadId, "patchCommentThread");
        thread.resolve(resolved);
        threads.updateResolved(thread);
        return thread;
    }

    /** The learner's own ACTIVE enrollment, or the tutor's enrollment with the learner of the request. */
    private Enrollment enrollmentFor(Caller caller, @Nullable UUID studentId, String operation) {
        if (caller.tutor()) {
            return studentOf(caller, studentId, operation);
        }
        if (!caller.student()) {
            throw ClassroomException.forbidden("forbidden", "Only a learner and their tutor comment.");
        }
        return enrollments
                .findActiveByStudent(caller.userId())
                .orElseThrow(() -> ClassroomException.conflict("no-tutor", "You have no tutor to comment with."));
    }

    private Enrollment studentOf(Caller tutor, @Nullable UUID studentId, String operation) {
        if (studentId == null) {
            throw ClassroomException.invalid("studentId is required for a tutor.");
        }
        return access.studentOf(tutor, studentId, operation);
    }

    /** A thread of the caller: the learner of any of their threads, the tutor only while the learner is theirs. */
    private CommentThread threadOf(Caller caller, UUID threadId, String operation) {
        CommentThread thread = threads.findById(threadId)
                .filter(found -> found.participant(caller.userId()))
                .orElseThrow(() -> ClassroomException.notFound("No such thread."));
        if (caller.tutor()) {
            access.studentOf(caller, thread.studentId(), operation);
        }
        return thread;
    }

    private Enrollment activeBetween(CommentThread thread) {
        return enrollments
                .findActiveByStudent(thread.studentId())
                .filter(enrollment -> enrollment.tutorId().equals(thread.tutorId()))
                .orElseThrow(() -> ClassroomException.conflict(
                        "tutoring-ended", "This tutoring has ended; the thread is read-only."));
    }

    private Comment write(Caller caller, Enrollment enrollment, String body) {
        boolean tutor = caller.tutor();
        return Comment.write(
                UUID.randomUUID(),
                caller.userId(),
                tutor ? AuthorRole.TUTOR : AuthorRole.STUDENT,
                tutor ? enrollment.tutorName() : enrollment.studentName(),
                body,
                clock.instant());
    }
}
