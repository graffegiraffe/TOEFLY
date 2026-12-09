package com.toefly.classroom.domain.comment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.toefly.classroom.domain.shared.DomainRuleException;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class CommentThreadTest {

    static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    static final UUID TUTOR = UUID.randomUUID();
    static final UUID STUDENT = UUID.randomUUID();

    static Comment by(UUID author, AuthorRole role, String body) {
        return Comment.write(UUID.randomUUID(), author, role, role.name(), body, NOW);
    }

    static CommentThread essayThread() {
        return CommentThread.open(
                UUID.randomUUID(),
                TargetType.SUBMISSION_VERSION,
                UUID.randomUUID(),
                new Anchor(10, 42, "In my opinion"),
                STUDENT,
                TUTOR,
                by(TUTOR, AuthorRole.TUTOR, "Use a stronger thesis here."));
    }

    @Test
    @DisplayName("AC-25.01.1: a tutor opens an inline thread on a range of the essay; the learner is notified")
    void tutorOpensInlineThread() {
        CommentThread thread = essayThread();

        assertThat(thread.resolved()).isFalse();
        assertThat(thread.createdBy()).isEqualTo(TUTOR);
        assertThat(thread.anchor()).isEqualTo(new Anchor(10, 42, "In my opinion"));
        assertThat(thread.recipientOf(TUTOR)).isEqualTo(STUDENT);
        assertThat(thread.recipientOf(STUDENT)).isEqualTo(TUTOR);
    }

    @Test
    @DisplayName("AC-25.01.1: only a submission version takes a text anchor")
    void anchorOnlyOnSubmissions() {
        assertThatThrownBy(() -> CommentThread.open(
                        UUID.randomUUID(),
                        TargetType.WEEK_TASK,
                        UUID.randomUUID(),
                        new Anchor(0, 5, null),
                        STUDENT,
                        TUTOR,
                        by(STUDENT, AuthorRole.STUDENT, "Question")))
                .isInstanceOf(DomainRuleException.class);
    }

    @Test
    @DisplayName("INV-CLS-07: only the learner and the tutor of the thread write in it")
    void outsidersCannotWrite() {
        CommentThread thread = essayThread();
        UUID other = UUID.randomUUID();

        assertThatThrownBy(() -> thread.reply(by(other, AuthorRole.TUTOR, "Hi")))
                .isInstanceOf(DomainRuleException.class)
                .extracting("code")
                .isEqualTo("forbidden");
        assertThat(thread.participant(other)).isFalse();
    }

    @Test
    @DisplayName("AC-25.01.4: a resolved thread is reopened by a reply")
    void replyReopens() {
        CommentThread thread = essayThread();
        thread.resolve(true);

        thread.reply(by(STUDENT, AuthorRole.STUDENT, "Thanks, fixed it."));

        assertThat(thread.resolved()).isFalse();
        assertThat(thread.comments()).hasSize(2);
        assertThat(thread.last().authorId()).isEqualTo(STUDENT);
    }

    @Test
    @DisplayName("AC-25.01.2, T-F5-03: bodies are plain text up to 2000 characters")
    void bodies() {
        assertThat(by(TUTOR, AuthorRole.TUTOR, "  <script>alert(1)</script>\u0007  ")
                        .body())
                .isEqualTo("<script>alert(1)</script>");
        assertThatThrownBy(() -> by(TUTOR, AuthorRole.TUTOR, "x".repeat(2001))).isInstanceOf(DomainRuleException.class);
        assertThatThrownBy(() -> by(TUTOR, AuthorRole.TUTOR, "   ")).isInstanceOf(DomainRuleException.class);
    }

    @Test
    @DisplayName("An anchor needs 0 <= start < end; a long quote is cut to 500 characters")
    void anchors() {
        assertThatThrownBy(() -> new Anchor(5, 5, null)).isInstanceOf(DomainRuleException.class);
        assertThatThrownBy(() -> new Anchor(-1, 5, null)).isInstanceOf(DomainRuleException.class);
        assertThat(new Anchor(0, 900, "q".repeat(900)).quote()).hasSize(500);
    }
}
