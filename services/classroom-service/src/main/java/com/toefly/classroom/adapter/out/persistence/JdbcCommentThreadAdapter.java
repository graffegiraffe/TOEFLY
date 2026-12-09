package com.toefly.classroom.adapter.out.persistence;

import com.toefly.classroom.application.port.out.CommentThreadRepository;
import com.toefly.classroom.domain.comment.Anchor;
import com.toefly.classroom.domain.comment.AuthorRole;
import com.toefly.classroom.domain.comment.Comment;
import com.toefly.classroom.domain.comment.CommentThread;
import com.toefly.classroom.domain.comment.TargetType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcCommentThreadAdapter implements CommentThreadRepository {

    private final JdbcClient jdbc;

    public JdbcCommentThreadAdapter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(CommentThread thread) {
        Anchor anchor = thread.anchor();
        jdbc.sql("""
                        INSERT INTO comment_thread (id, student_id, tutor_id, target_type, target_id, range_start,
                            range_end, range_quote, resolved, created_by, created_at)
                        VALUES (:id, :student, :tutor, :type, :target, :start, :end, :quote, :resolved, :by, :at)
                        """)
                .param("id", thread.id())
                .param("student", thread.studentId())
                .param("tutor", thread.tutorId())
                .param("type", thread.targetType().name())
                .param("target", thread.targetId())
                .param("start", anchor == null ? null : anchor.start())
                .param("end", anchor == null ? null : anchor.end())
                .param("quote", anchor == null ? null : anchor.quote())
                .param("resolved", thread.resolved())
                .param("by", thread.createdBy())
                .param("at", Sql.ts(thread.createdAt()))
                .update();
        thread.comments().forEach(comment -> addComment(thread.id(), comment));
    }

    @Override
    public void addComment(UUID threadId, Comment comment) {
        jdbc.sql("""
                        INSERT INTO comment (id, thread_id, author_id, author_role, author_name, body, created_at,
                            edited_at)
                        VALUES (:id, :thread, :author, :role, :name, :body, :at, :edited)
                        """)
                .param("id", comment.id())
                .param("thread", threadId)
                .param("author", comment.authorId())
                .param("role", comment.authorRole().name())
                .param("name", comment.authorName())
                .param("body", comment.body())
                .param("at", Sql.ts(comment.createdAt()))
                .param("edited", Sql.ts(comment.editedAt()))
                .update();
    }

    @Override
    public void updateResolved(CommentThread thread) {
        jdbc.sql("UPDATE comment_thread SET resolved = :resolved WHERE id = :id")
                .param("id", thread.id())
                .param("resolved", thread.resolved())
                .update();
    }

    @Override
    public Optional<CommentThread> findById(UUID threadId) {
        return jdbc.sql("SELECT * FROM comment_thread WHERE id = :id")
                .param("id", threadId)
                .query(this::map)
                .optional();
    }

    @Override
    public List<CommentThread> listByTarget(TargetType type, UUID targetId, UUID studentId, @Nullable UUID tutorId) {
        return jdbc.sql("""
                        SELECT * FROM comment_thread
                        WHERE target_type = :type AND target_id = :target AND student_id = :student
                          AND (CAST(:tutor AS uuid) IS NULL OR tutor_id = :tutor)
                        ORDER BY created_at
                        """)
                .param("type", type.name())
                .param("target", targetId)
                .param("student", studentId)
                .param("tutor", tutorId)
                .query(this::map)
                .list();
    }

    @Override
    public List<Comment> listByAuthor(UUID authorId) {
        return jdbc.sql("SELECT * FROM comment WHERE author_id = :author ORDER BY created_at")
                .param("author", authorId)
                .query(JdbcCommentThreadAdapter::comment)
                .list();
    }

    private CommentThread map(ResultSet rs, int row) throws SQLException {
        UUID id = rs.getObject("id", UUID.class);
        Integer start = Sql.integer(rs, "range_start");
        Integer end = Sql.integer(rs, "range_end");
        return new CommentThread(
                id,
                TargetType.valueOf(rs.getString("target_type")),
                rs.getObject("target_id", UUID.class),
                start == null || end == null ? null : new Anchor(start, end, rs.getString("range_quote")),
                rs.getObject("student_id", UUID.class),
                rs.getObject("tutor_id", UUID.class),
                rs.getBoolean("resolved"),
                rs.getObject("created_by", UUID.class),
                Sql.instant(rs, "created_at"),
                jdbc.sql("SELECT * FROM comment WHERE thread_id = :thread ORDER BY created_at, id")
                        .param("thread", id)
                        .query(JdbcCommentThreadAdapter::comment)
                        .list());
    }

    private static Comment comment(ResultSet rs, int row) throws SQLException {
        return new Comment(
                rs.getObject("id", UUID.class),
                rs.getObject("author_id", UUID.class),
                AuthorRole.valueOf(rs.getString("author_role")),
                rs.getString("author_name"),
                rs.getString("body"),
                Sql.instant(rs, "created_at"),
                Sql.optionalInstant(rs, "edited_at"));
    }
}
