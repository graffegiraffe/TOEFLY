-- docs/12 stage 9, decision 4: learner answers that refine item difficulty (docs/08 §9.4).

-- b0: the starting difficulty, the prior of the recalibration.
ALTER TABLE item ADD COLUMN b0 numeric(5, 3);
UPDATE item SET b0 = b;

-- First unaided answers; the learner is a HMAC digest (docs/03 §14.1).
CREATE TABLE item_response (
    item_id     uuid          NOT NULL REFERENCES item (id) ON DELETE CASCADE,
    user_digest char(64)      NOT NULL,
    item_set_id uuid          NOT NULL,
    set_version int           NOT NULL,
    theta       numeric(5, 3) NOT NULL,
    correct     boolean       NOT NULL,
    answered_at timestamptz   NOT NULL,
    PRIMARY KEY (item_id, user_digest)
);

CREATE INDEX item_response_digest_idx ON item_response (user_digest);
CREATE INDEX item_response_item_idx ON item_response (item_id, set_version);

CREATE TABLE item_calibration (
    item_id       uuid PRIMARY KEY REFERENCES item (id) ON DELETE CASCADE,
    sample_size   int           NOT NULL,
    b_previous    numeric(5, 3),
    calibrated_at timestamptz   NOT NULL
);
