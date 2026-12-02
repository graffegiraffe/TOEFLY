-- Partial STT and pronunciation results while SpeakingEvaluationAssembler waits for every recording
-- of a submission version (docs/06 §5.5, docs/04 §5.5).

CREATE TABLE speech_partial_result (
    submission_id          uuid        NOT NULL REFERENCES submission (id) ON DELETE CASCADE,
    version_no             smallint    NOT NULL CHECK (version_no BETWEEN 1 AND 3),
    recording_id           uuid        NOT NULL,
    item_ordinal           smallint    NOT NULL CHECK (item_ordinal >= 1),
    transcript_json        jsonb,
    pronunciation_json     jsonb,
    updated_at             timestamptz NOT NULL,
    PRIMARY KEY (submission_id, version_no, recording_id)
);
CREATE INDEX speech_partial_result_version ON speech_partial_result (submission_id, version_no);
