-- docs/12 stage 9: generated sets: the source "generated" and their generation block (docs/08 §8.8, §8.9).

INSERT INTO source (id, code, title, publisher, year, url, exam_format, legacy, attribution_text, license_note)
VALUES ('6d9b0d8e-2f1a-3c4b-9a7e-5f0c1d2e3a4b', 'generated', 'Generated for TOEFLY', 'TOEFLY', NULL, NULL,
        'TOEFL_2026', false, 'Generated for TOEFLY, modelled on the task types of the TOEFL iBT 2026', 'GENERATED')
ON CONFLICT (code) DO NOTHING;

CREATE TABLE item_set_generation (
    item_set_id        uuid PRIMARY KEY REFERENCES item_set (id) ON DELETE CASCADE,
    request_id         uuid         NOT NULL,
    job_id             uuid         NOT NULL,
    prompt_version     varchar(120) NOT NULL,
    model_id           varchar(120) NOT NULL,
    recommended_status varchar(12)  NOT NULL,
    generation         jsonb        NOT NULL,
    created_at         timestamptz  NOT NULL
);

CREATE INDEX item_set_generation_request_idx ON item_set_generation (request_id);
