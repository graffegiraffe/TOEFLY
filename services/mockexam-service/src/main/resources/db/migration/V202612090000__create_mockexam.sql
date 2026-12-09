-- mockexam-service (docs/03 §6.10, §9; docs/04 §3.11): exam forms, sessions with their modules and practice
-- attempts, results, the raw → band conversion table and the projections of the item bank and rights.

CREATE TABLE exam_form (
    id                  uuid PRIMARY KEY,
    kind                text          NOT NULL CHECK (kind IN ('DIAGNOSTIC', 'MOCK_EXAM')),
    version             text          NOT NULL,
    active              boolean       NOT NULL,
    router_threshold    numeric(3, 2) NOT NULL,
    lower_path_max_band numeric(2, 1) NOT NULL,
    created_at          timestamptz   NOT NULL,
    UNIQUE (kind, version)
);

CREATE TABLE exam_form_module (
    form_id            uuid     NOT NULL REFERENCES exam_form (id) ON DELETE CASCADE,
    position           smallint NOT NULL,
    section            text     NOT NULL CHECK (section IN ('READING', 'LISTENING', 'WRITING', 'SPEAKING')),
    level              text CHECK (level IN ('ROUTER', 'LOWER', 'UPPER')),
    composition        jsonb    NOT NULL,
    item_count         smallint NOT NULL,
    time_limit_seconds integer  NOT NULL,
    PRIMARY KEY (form_id, position)
);

CREATE TABLE exam_session (
    id                  uuid PRIMARY KEY,
    user_id             uuid          NOT NULL,
    form_id             uuid          NOT NULL REFERENCES exam_form (id),
    kind                text          NOT NULL CHECK (kind IN ('DIAGNOSTIC', 'MOCK_EXAM')),
    status              text          NOT NULL
        CHECK (status IN ('IN_PROGRESS', 'AWAITING_EVALUATION', 'COMPLETED', 'ABANDONED')),
    week_task_id        uuid,
    started_at          timestamptz   NOT NULL,
    completed_at        timestamptz,
    routing             jsonb         NOT NULL,
    router_threshold    numeric(3, 2) NOT NULL,
    lower_path_max_band numeric(2, 1) NOT NULL,
    speaking_skipped    boolean       NOT NULL,
    start_key           uuid          NOT NULL,
    report              jsonb         NOT NULL,
    version             integer       NOT NULL,
    UNIQUE (user_id, start_key)
);

-- INV-EXM-05: at most one IN_PROGRESS session per student.
CREATE UNIQUE INDEX exam_session_active_idx ON exam_session (user_id) WHERE status = 'IN_PROGRESS';
CREATE INDEX exam_session_user_idx ON exam_session (user_id, started_at DESC, id DESC);
CREATE INDEX exam_session_open_idx ON exam_session (started_at) WHERE status = 'IN_PROGRESS';

-- plan: the routed module plan {refs, timeLimitSeconds, audioSeconds}; candidates: the LOWER and UPPER plans of
-- an adaptive module until the router picks one (INV-EXM-03).
CREATE TABLE exam_session_module (
    id             uuid PRIMARY KEY,
    session_id     uuid     NOT NULL REFERENCES exam_session (id) ON DELETE CASCADE,
    position       smallint NOT NULL,
    section        text     NOT NULL CHECK (section IN ('READING', 'LISTENING', 'WRITING', 'SPEAKING')),
    stage          text     NOT NULL CHECK (stage IN ('ROUTER', 'ADAPTIVE', 'LINEAR')),
    level          text CHECK (level IN ('ROUTER', 'LOWER', 'UPPER')),
    plan           jsonb,
    candidates     jsonb    NOT NULL,
    status         text     NOT NULL CHECK (status IN ('PENDING', 'IN_PROGRESS', 'SUBMITTED')),
    started_at     timestamptz,
    deadline_at    timestamptz,
    submitted_at   timestamptz,
    results        jsonb    NOT NULL,
    submission_ids uuid[]   NOT NULL,
    submit_key     uuid,
    raw_score      smallint,
    max_score      smallint,
    UNIQUE (session_id, position)
);

CREATE INDEX exam_session_module_deadline_idx ON exam_session_module (deadline_at) WHERE status = 'IN_PROGRESS';

-- EXAM attempts of practice-service for the closed sets of a module, as practice returned them at the start;
-- the answers recorded since then are mirrored in exam_answer and laid over the snapshot on read.
CREATE TABLE exam_attempt (
    attempt_id  uuid PRIMARY KEY,
    module_id   uuid        NOT NULL REFERENCES exam_session_module (id) ON DELETE CASCADE,
    item_set_id uuid        NOT NULL,
    task_type   text        NOT NULL,
    attempt     jsonb       NOT NULL,
    created_at  timestamptz NOT NULL,
    UNIQUE (module_id, item_set_id)
);

CREATE TABLE exam_answer (
    attempt_id     uuid        NOT NULL REFERENCES exam_attempt (attempt_id) ON DELETE CASCADE,
    item_id        uuid        NOT NULL,
    answer         jsonb       NOT NULL,
    answered_in_ms integer,
    recorded_at    timestamptz NOT NULL,
    PRIMARY KEY (attempt_id, item_id)
);

-- Writing and Speaking scores of the session from assessment.submission-evaluated (0–5 per set).
CREATE TABLE exam_evaluation (
    submission_id uuid PRIMARY KEY,
    session_id    uuid          NOT NULL,
    user_id       uuid          NOT NULL,
    item_set_id   uuid          NOT NULL,
    task_type     text          NOT NULL,
    score         numeric(3, 2) NOT NULL CHECK (score BETWEEN 0 AND 5),
    evaluated_at  timestamptz   NOT NULL
);

CREATE INDEX exam_evaluation_session_idx ON exam_evaluation (session_id);

CREATE TABLE exam_result (
    session_id       uuid PRIMARY KEY REFERENCES exam_session (id) ON DELETE CASCADE,
    user_id          uuid        NOT NULL,
    kind             text        NOT NULL CHECK (kind IN ('DIAGNOSTIC', 'MOCK_EXAM')),
    sections         jsonb       NOT NULL,
    overall          numeric(2, 1),
    cefr             char(2),
    comparable_0_120 smallint,
    weak_task_types  text[]      NOT NULL,
    provisional      boolean     NOT NULL,
    created_at       timestamptz NOT NULL,
    updated_at       timestamptz NOT NULL
);

CREATE INDEX exam_result_user_idx ON exam_result (user_id, created_at DESC, session_id DESC);

-- docs/03 §9.4: the minimum path raw score (scaled to 35) for each band; a band missing on a path is unreachable.
CREATE TABLE score_conversion_table (
    id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    version integer       NOT NULL,
    section text          NOT NULL CHECK (section IN ('READING', 'LISTENING')),
    path    text          NOT NULL CHECK (path IN ('LOWER', 'UPPER')),
    raw     smallint      NOT NULL CHECK (raw BETWEEN 0 AND 35),
    band    numeric(2, 1) NOT NULL CHECK (band BETWEEN 1 AND 6),
    UNIQUE (version, section, path, band)
);

INSERT INTO score_conversion_table (version, section, path, raw, band)
SELECT 1, t.section, t.path, t.raw, t.band
FROM (VALUES
    ('READING', 'UPPER', 34, 6.0), ('READING', 'UPPER', 31, 5.5), ('READING', 'UPPER', 27, 5.0),
    ('READING', 'UPPER', 24, 4.5), ('READING', 'UPPER', 19, 4.0), ('READING', 'UPPER', 12, 3.5),
    ('READING', 'UPPER', 6, 3.0), ('READING', 'UPPER', 3, 2.5), ('READING', 'UPPER', 2, 2.0),
    ('READING', 'UPPER', 2, 1.5), ('READING', 'UPPER', 0, 1.0),
    ('READING', 'LOWER', 30, 5.0), ('READING', 'LOWER', 28, 4.5), ('READING', 'LOWER', 24, 4.0),
    ('READING', 'LOWER', 16, 3.5), ('READING', 'LOWER', 9, 3.0), ('READING', 'LOWER', 5, 2.5),
    ('READING', 'LOWER', 4, 2.0), ('READING', 'LOWER', 3, 1.5), ('READING', 'LOWER', 0, 1.0),
    ('LISTENING', 'UPPER', 34, 6.0), ('LISTENING', 'UPPER', 31, 5.5), ('LISTENING', 'UPPER', 28, 5.0),
    ('LISTENING', 'UPPER', 24, 4.5), ('LISTENING', 'UPPER', 19, 4.0), ('LISTENING', 'UPPER', 12, 3.5),
    ('LISTENING', 'UPPER', 6, 3.0), ('LISTENING', 'UPPER', 3, 2.5), ('LISTENING', 'UPPER', 2, 2.0),
    ('LISTENING', 'UPPER', 2, 1.5), ('LISTENING', 'UPPER', 0, 1.0),
    ('LISTENING', 'LOWER', 30, 5.0), ('LISTENING', 'LOWER', 27, 4.5), ('LISTENING', 'LOWER', 23, 4.0),
    ('LISTENING', 'LOWER', 16, 3.5), ('LISTENING', 'LOWER', 8, 3.0), ('LISTENING', 'LOWER', 5, 2.5),
    ('LISTENING', 'LOWER', 3, 2.0), ('LISTENING', 'LOWER', 3, 1.5), ('LISTENING', 'LOWER', 0, 1.0)
) AS t (section, path, raw, band);

-- Projection of the APPROVED TOEFL_2026 item sets without a tutor owner (content.item-set-published/-hidden).
CREATE TABLE item_pool (
    item_set_id       uuid PRIMARY KEY,
    version           integer       NOT NULL,
    task_type         text          NOT NULL,
    cefr              char(2),
    b_mean            numeric(4, 2) NOT NULL,
    item_count        smallint      NOT NULL,
    estimated_minutes numeric(3, 1) NOT NULL,
    topic             text          NOT NULL,
    items             jsonb         NOT NULL,
    hidden            boolean       NOT NULL DEFAULT false,
    published_at      timestamptz   NOT NULL
);

CREATE INDEX item_pool_type_idx ON item_pool (task_type) WHERE NOT hidden;

-- Sets already given to the student in an exam form (INV-EXM-04).
CREATE TABLE exam_item_seen (
    user_id     uuid        NOT NULL,
    item_set_id uuid        NOT NULL,
    seen_at     timestamptz NOT NULL,
    PRIMARY KEY (user_id, item_set_id)
);

CREATE TABLE entitlement_view (
    user_id    uuid PRIMARY KEY,
    features   text[]      NOT NULL,
    version    bigint      NOT NULL,
    updated_at timestamptz NOT NULL
);
