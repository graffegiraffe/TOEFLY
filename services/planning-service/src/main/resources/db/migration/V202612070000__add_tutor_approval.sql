-- Learners of a tutor, projected from classroom-service (student-enrolled / student-unenrolled, AC-22.03.2,
-- AC-22.07.2): planning-service authorises the tutor operations and drafts the weeks for approval from it.
CREATE TABLE tutor_student_link (
    tutor_id      uuid        NOT NULL,
    student_id    uuid        NOT NULL,
    enrollment_id uuid        NOT NULL,
    scopes        jsonb       NOT NULL DEFAULT '[]',
    linked_at     timestamptz NOT NULL,
    PRIMARY KEY (tutor_id, student_id)
);

CREATE INDEX tutor_student_link_student_idx ON tutor_student_link (student_id);

-- The approval of a week by the tutor (AC-04.08.1–04.08.3): the deadline of the draft, whether it went out without the
-- tutor, whether the tutor changed it (a weekly review no longer redrafts it) and the note of the approval.
ALTER TABLE week
    ADD COLUMN approval_deadline timestamptz,
    ADD COLUMN auto_published    boolean NOT NULL DEFAULT false,
    ADD COLUMN tutor_edited      boolean NOT NULL DEFAULT false,
    ADD COLUMN tutor_note        varchar(1000);

CREATE INDEX week_awaiting_idx ON week (approval_deadline) WHERE status = 'AWAITING_TUTOR_APPROVAL';

-- The note of the tutor on a task (WeekTaskPatch.note, AddWeekTaskRequest.note).
ALTER TABLE week_task ADD COLUMN note varchar(1000);
