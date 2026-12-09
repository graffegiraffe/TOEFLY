-- docs/12 stage 9, decision 1: a draft whose attempt stopped on an unavailable AI (solver, validator) is kept, so the
-- next run of the job goes on from it instead of generating the set again. One row per slot; a finished attempt
-- deletes it.

CREATE TABLE generation_draft (
    generation_job_id uuid         NOT NULL REFERENCES generation_job (id) ON DELETE CASCADE,
    slot_no           smallint     NOT NULL,
    attempt           smallint     NOT NULL,
    draft             jsonb        NOT NULL,
    model             varchar(120) NOT NULL,
    prompt_version    varchar(120) NOT NULL,
    ai_call_id        varchar(80)  NOT NULL,
    integrity_flags   text[]       NOT NULL DEFAULT '{}',
    created_at        timestamptz  NOT NULL,
    PRIMARY KEY (generation_job_id, slot_no)
);
