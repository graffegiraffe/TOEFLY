-- Speaking item answers (docs/03 §5, docs/05 §6.5): one recording per item of a submission version.

CREATE TABLE submission_response (
    id            uuid PRIMARY KEY,
    submission_id uuid        NOT NULL REFERENCES submission (id) ON DELETE CASCADE,
    version_no    smallint    NOT NULL CHECK (version_no BETWEEN 1 AND 3),
    item_id       uuid        NOT NULL,
    item_ordinal  smallint    NOT NULL CHECK (item_ordinal >= 1),
    recording_id  uuid,
    UNIQUE (submission_id, version_no, item_id)
);
CREATE INDEX submission_response_version ON submission_response (submission_id, version_no);
CREATE INDEX submission_response_recording ON submission_response (recording_id) WHERE recording_id IS NOT NULL;
