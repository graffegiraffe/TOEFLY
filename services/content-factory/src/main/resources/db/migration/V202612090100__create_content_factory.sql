-- content-factory (docs/03 §6.4, docs/08 §8.3): generation jobs, their slots and the validation report of every
-- attempt. ExtractionJob comes with TutorMaterial (docs/12, stage 9, decision 15).

CREATE TABLE generation_job (
    id                uuid PRIMARY KEY,
    request_id        uuid          NOT NULL UNIQUE,
    origin            varchar(12)   NOT NULL CHECK (origin IN ('PLANNING', 'COVERAGE', 'ADMIN', 'CLASSROOM')),
    priority          varchar(8)    NOT NULL CHECK (priority IN ('URGENT', 'NIGHTLY')),
    task_type         varchar(40)   NOT NULL,
    count             smallint      NOT NULL CHECK (count BETWEEN 1 AND 10),
    target_cefr       char(2),
    target_difficulty numeric(4, 3),
    topic_area        varchar(120),
    skill_focus       text[]        NOT NULL DEFAULT '{}',
    requested_by      varchar(80)   NOT NULL,
    deadline_at       timestamptz,
    status            varchar(20)   NOT NULL,
    prompt_version    varchar(120),
    model_id          varchar(120),
    last_error        text,
    created_at        timestamptz   NOT NULL,
    updated_at        timestamptz   NOT NULL,
    next_run_at       timestamptz   NOT NULL,
    unavailable_since timestamptz,
    finished_at       timestamptz
);

CREATE INDEX generation_job_due_idx ON generation_job (priority DESC, next_run_at, created_at)
    WHERE status NOT IN ('COMPLETED', 'PARTIAL', 'FAILED');
CREATE INDEX generation_job_list_idx ON generation_job (created_at DESC, id DESC);

CREATE TABLE generation_slot (
    job_id      uuid         NOT NULL REFERENCES generation_job (id) ON DELETE CASCADE,
    slot_no     smallint     NOT NULL,
    seed        bigint       NOT NULL,
    status      varchar(10)  NOT NULL CHECK (status IN ('PENDING', 'PUBLISHED', 'REJECTED', 'FAILED')),
    attempts    smallint     NOT NULL CHECK (attempts BETWEEN 0 AND 3),
    item_set_id uuid,
    report_id   uuid,
    topic       varchar(200),
    feedback    text,
    fixed       boolean      NOT NULL DEFAULT false,
    updated_at  timestamptz  NOT NULL,
    PRIMARY KEY (job_id, slot_no)
);

CREATE INDEX generation_slot_topic_idx ON generation_slot (updated_at DESC) WHERE topic IS NOT NULL;

CREATE TABLE validation_report (
    id                 uuid PRIMARY KEY,
    generation_job_id  uuid          NOT NULL REFERENCES generation_job (id) ON DELETE CASCADE,
    slot_no            smallint      NOT NULL,
    attempt            smallint      NOT NULL,
    stages             jsonb         NOT NULL,
    solver_agreement   numeric(4, 3),
    difficulty_b       numeric(4, 2),
    difficulty_basis   varchar(12)   NOT NULL,
    verdict            varchar(8)    NOT NULL CHECK (verdict IN ('PASS', 'WARN', 'FAIL')),
    recommended_status varchar(12),
    model              varchar(120),
    draft              jsonb         NOT NULL,
    payload            jsonb         NOT NULL,
    created_at         timestamptz   NOT NULL
);

CREATE INDEX validation_report_job_idx ON validation_report (generation_job_id, slot_no, attempt);
