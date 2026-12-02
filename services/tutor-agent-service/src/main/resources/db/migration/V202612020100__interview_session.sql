-- Take an Interview sessions of InterviewerAgent (docs/03 §6.9, docs/06 §5.9); the script is kept as JSON.
CREATE TABLE interview_session (
    id            uuid PRIMARY KEY,
    user_id       uuid        NOT NULL,
    item_set_id   uuid        NOT NULL,
    week_task_id  uuid,
    questions     jsonb       NOT NULL,
    submission_id uuid,
    started_at    timestamptz NOT NULL
);

CREATE INDEX interview_session_user ON interview_session (user_id);
