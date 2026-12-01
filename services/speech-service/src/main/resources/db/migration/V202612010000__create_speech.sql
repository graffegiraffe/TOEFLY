-- speech-service (docs/03 §6.7, docs/04 §3.8): recordings of Speaking answers, their transcripts and pronunciation
-- scores, the cache of synthesized clips and the rights projections. The audio itself lives in R2.

CREATE TABLE recording (
    id               uuid PRIMARY KEY,
    user_id          uuid        NOT NULL,
    idempotency_key  uuid        NOT NULL,
    status           text        NOT NULL CHECK (status IN ('PENDING_UPLOAD', 'UPLOADED', 'PROCESSED', 'EXPIRED')),
    object_key       text        NOT NULL,
    content_type     text        NOT NULL,
    size_bytes       bigint      NOT NULL,
    duration_ms      bigint      NOT NULL,
    submission_id    uuid,
    item_ordinal     integer,
    audio_deleted    boolean     NOT NULL DEFAULT false,
    created_at       timestamptz NOT NULL,
    uploaded_at      timestamptz,
    expires_at       timestamptz NOT NULL,
    UNIQUE (user_id, idempotency_key)
);

CREATE INDEX recording_user_idx ON recording (user_id, created_at DESC);
CREATE INDEX recording_expiry_idx ON recording (expires_at) WHERE NOT audio_deleted;
CREATE INDEX recording_pending_idx ON recording (created_at) WHERE status = 'PENDING_UPLOAD';

CREATE TABLE transcription (
    recording_id uuid PRIMARY KEY REFERENCES recording (id) ON DELETE CASCADE,
    available    boolean     NOT NULL,
    text         text        NOT NULL,
    words        jsonb       NOT NULL,
    duration_ms  bigint      NOT NULL,
    language     text        NOT NULL,
    provider     text,
    model        text,
    fallback     boolean     NOT NULL,
    created_at   timestamptz NOT NULL
);

CREATE TABLE pronunciation_result (
    recording_id    uuid PRIMARY KEY REFERENCES recording (id) ON DELETE CASCADE,
    mode            text        NOT NULL CHECK (mode IN ('SCRIPTED', 'UNSCRIPTED')),
    status          text        NOT NULL CHECK (status IN ('ASSESSED', 'UNAVAILABLE')),
    quota_exhausted boolean     NOT NULL,
    reference_text  text,
    accuracy        double precision,
    fluency         double precision,
    completeness    double precision,
    prosody         double precision,
    pron_score      double precision,
    recognized_text text,
    words           jsonb       NOT NULL,
    created_at      timestamptz NOT NULL
);

CREATE TABLE synthesized_audio (
    key         text PRIMARY KEY,
    voice       text        NOT NULL,
    text        text        NOT NULL,
    purpose     text        NOT NULL CHECK (purpose IN ('ITEM', 'INTERVIEWER', 'WORD', 'STIMULUS_FALLBACK')),
    size_bytes  bigint      NOT NULL,
    duration_ms bigint      NOT NULL,
    created_at  timestamptz NOT NULL
);

CREATE TABLE entitlement_view (
    user_id    uuid PRIMARY KEY,
    features   text[]      NOT NULL,
    version    bigint      NOT NULL,
    updated_at timestamptz NOT NULL
);

CREATE TABLE consent_view (
    user_id    uuid PRIMARY KEY,
    granted    boolean     NOT NULL,
    changed_at timestamptz NOT NULL
);
