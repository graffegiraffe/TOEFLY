-- classroom-service (docs/03-domain-model.md §6.12). Materials (tutor_material, material_page_range) come after the
-- show (docs/12 §3.1).

CREATE TABLE tutor_profile (
    tutor_id     uuid         PRIMARY KEY,
    display_name varchar(100) NOT NULL,
    bio          varchar(300),
    timezone     varchar(50),
    version      int          NOT NULL DEFAULT 0,
    created_at   timestamptz  NOT NULL,
    updated_at   timestamptz  NOT NULL
);

-- Written by the billing saga (PUT /internal/v1/tutors/{tutorId}/workspace), even before the profile exists.
CREATE TABLE workspace_state (
    tutor_id       uuid        PRIMARY KEY,
    status         varchar(10) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    seat_limit     smallint    NOT NULL CHECK (seat_limit >= 0),
    plan_tier_code varchar(20),
    updated_at     timestamptz NOT NULL
);

CREATE TABLE invitation (
    id           uuid         PRIMARY KEY,
    tutor_id     uuid         NOT NULL,
    token        char(43)     NOT NULL UNIQUE,
    code         char(8)      NOT NULL,
    max_uses     smallint     NOT NULL CHECK (max_uses >= 1),
    uses_count   smallint     NOT NULL DEFAULT 0 CHECK (uses_count >= 0),
    target_email varchar(254),
    status       varchar(10)  NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REVOKED')),
    tutor_name   varchar(100) NOT NULL,
    expires_at   timestamptz  NOT NULL,
    revoked_at   timestamptz,
    created_at   timestamptz  NOT NULL
);
CREATE INDEX invitation_tutor_idx ON invitation (tutor_id, created_at DESC);
-- INV-CLS-04: a code is unique among PENDING invitations.
CREATE UNIQUE INDEX invitation_pending_code_uk ON invitation (code) WHERE status = 'PENDING';

CREATE TABLE enrollment (
    id            uuid         PRIMARY KEY,
    tutor_id      uuid         NOT NULL,
    student_id    uuid         NOT NULL,
    invitation_id uuid         NOT NULL REFERENCES invitation (id),
    status        varchar(8)   NOT NULL CHECK (status IN ('ACTIVE', 'ENDED')),
    consent       jsonb        NOT NULL,
    tutor_name    varchar(100) NOT NULL,
    student_name  varchar(100) NOT NULL,
    student_email varchar(254),
    ended_by      varchar(8)   CHECK (ended_by IN ('STUDENT', 'TUTOR', 'SYSTEM')),
    started_at    timestamptz  NOT NULL,
    ended_at      timestamptz
);
-- INV-CLS-01: one ACTIVE enrollment per learner.
CREATE UNIQUE INDEX enrollment_active_student_uk ON enrollment (student_id) WHERE status = 'ACTIVE';
CREATE INDEX enrollment_tutor_active_idx ON enrollment (tutor_id) WHERE status = 'ACTIVE';

-- Wrong invitation codes per account (AC-22.02.4): 10 in 10 minutes lock the input for 15 minutes.
CREATE TABLE code_attempt (
    user_id      uuid        NOT NULL,
    attempted_at timestamptz NOT NULL
);
CREATE INDEX code_attempt_user_idx ON code_attempt (user_id, attempted_at DESC);

CREATE TABLE comment_thread (
    id           uuid        PRIMARY KEY,
    student_id   uuid        NOT NULL,
    tutor_id     uuid        NOT NULL,
    target_type  varchar(24) NOT NULL,
    target_id    uuid        NOT NULL,
    range_start  int,
    range_end    int,
    range_quote  varchar(500),
    resolved     boolean     NOT NULL DEFAULT false,
    created_by   uuid        NOT NULL,
    created_at   timestamptz NOT NULL,
    CHECK ((range_start IS NULL AND range_end IS NULL) OR (range_start >= 0 AND range_end > range_start))
);
CREATE INDEX comment_thread_target_idx ON comment_thread (target_type, target_id, student_id);

CREATE TABLE comment (
    id          uuid         PRIMARY KEY,
    thread_id   uuid         NOT NULL REFERENCES comment_thread (id) ON DELETE CASCADE,
    author_id   uuid         NOT NULL,
    author_role varchar(8)   NOT NULL CHECK (author_role IN ('STUDENT', 'TUTOR')),
    author_name varchar(100) NOT NULL,
    body        text         NOT NULL CHECK (char_length(body) BETWEEN 1 AND 2000),
    created_at  timestamptz  NOT NULL,
    edited_at   timestamptz
);
CREATE INDEX comment_thread_idx ON comment (thread_id, created_at);
CREATE INDEX comment_author_idx ON comment (author_id);
