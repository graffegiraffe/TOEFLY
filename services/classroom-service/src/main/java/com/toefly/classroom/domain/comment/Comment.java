package com.toefly.classroom.domain.comment;

import com.toefly.classroom.domain.shared.Texts;
import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** A comment in a thread: plain text up to 2000 characters (AC-25.01.2, T-F5-03). */
public record Comment(
        UUID id,
        UUID authorId,
        AuthorRole authorRole,
        String authorName,
        String body,
        Instant createdAt,
        @Nullable Instant editedAt) {

    public static final int BODY_LENGTH = 2000;

    public static Comment write(UUID id, UUID authorId, AuthorRole role, String authorName, String body, Instant now) {
        return new Comment(id, authorId, role, authorName, Texts.required(body, BODY_LENGTH, "body"), now, null);
    }
}
