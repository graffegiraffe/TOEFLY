-- docs/12 stage 9, decisions 12-13: the provenance of catalog sets and the generation requests of weeks that lacked
-- fresh sets. No foreign key to week: the request is written while the week is being composed.
ALTER TABLE item_set_catalog ADD COLUMN provenance varchar(16) NOT NULL DEFAULT 'EXTRACTED';

CREATE TABLE pending_generation (
    request_id uuid PRIMARY KEY,
    week_id    uuid         NOT NULL,
    user_id    uuid         NOT NULL,
    task_type  varchar(40)  NOT NULL,
    needed     smallint     NOT NULL CHECK (needed BETWEEN 1 AND 10),
    filled     smallint     NOT NULL DEFAULT 0,
    status     varchar(10)  NOT NULL CHECK (status IN ('OPEN', 'FILLED', 'EXPIRED')),
    created_at timestamptz  NOT NULL,
    updated_at timestamptz  NOT NULL
);

CREATE UNIQUE INDEX pending_generation_open_idx ON pending_generation (week_id, task_type) WHERE status = 'OPEN';
CREATE INDEX pending_generation_created_idx ON pending_generation (created_at);
CREATE INDEX pending_generation_user_idx ON pending_generation (user_id);
