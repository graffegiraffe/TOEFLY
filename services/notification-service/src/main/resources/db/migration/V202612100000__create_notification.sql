-- notification-service (docs/03 §6.14, docs/12 phase 11b). processed_events, shedlock and the unused outbox_event
-- come from db/common of toefly-common-outbox.

CREATE TABLE notification_preference (
    user_id              uuid        PRIMARY KEY,
    roles                varchar(40) NOT NULL DEFAULT 'STUDENT',
    -- Channels the user switched off, by type: {"WEEK_PUBLISHED": ["EMAIL"]}; everything else is on (AC-19.07.1).
    matrix               jsonb       NOT NULL DEFAULT '{}'::jsonb,
    quiet_hours_start    time        NOT NULL DEFAULT '23:00',
    quiet_hours_end      time        NOT NULL DEFAULT '08:00',
    timezone             varchar(50) NOT NULL DEFAULT 'UTC',
    marketing_opt_in     boolean     NOT NULL DEFAULT false,
    reminder_time        time        NOT NULL DEFAULT '19:00',
    reminder_time_custom boolean     NOT NULL DEFAULT false,
    minutes_per_day      smallint    NOT NULL DEFAULT 30,
    onboarded            boolean     NOT NULL DEFAULT false,
    version              integer     NOT NULL DEFAULT 0,
    updated_at           timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE notification (
    id           uuid         PRIMARY KEY,
    user_id      uuid         NOT NULL,
    type         varchar(32)  NOT NULL,
    channel      varchar(8)   NOT NULL,
    status       varchar(12)  NOT NULL,
    -- Template parameters, deep link, names to resolve and, once delivered, the rendered title and body.
    payload      jsonb        NOT NULL,
    dedupe_key   varchar(200) NOT NULL UNIQUE,
    -- An immediate non-transactional email or push counts toward the daily limit (AC-19.07.3).
    immediate    boolean      NOT NULL DEFAULT false,
    reason       varchar(40),
    attempts     smallint     NOT NULL DEFAULT 0,
    scheduled_at timestamptz  NOT NULL,
    sent_at      timestamptz,
    read_at      timestamptz,
    created_at   timestamptz  NOT NULL
);

CREATE INDEX notification_due ON notification (scheduled_at) WHERE status IN ('PENDING', 'DEFERRED');
CREATE INDEX notification_feed ON notification (user_id, scheduled_at DESC) WHERE channel = 'IN_APP';
CREATE INDEX notification_external ON notification (user_id, created_at) WHERE channel <> 'IN_APP';
CREATE INDEX notification_created ON notification (created_at);

CREATE TABLE reminder_schedule (
    id           uuid        PRIMARY KEY,
    user_id      uuid        NOT NULL,
    kind         varchar(16) NOT NULL,
    local_time   time        NOT NULL,
    timezone     varchar(50) NOT NULL,
    enabled      boolean     NOT NULL,
    next_fire_at timestamptz,
    UNIQUE (user_id, kind)
);

CREATE INDEX reminder_schedule_due ON reminder_schedule (next_fire_at) WHERE enabled;

CREATE TABLE device_token (
    token        varchar(200) PRIMARY KEY,
    user_id      uuid         NOT NULL,
    platform     varchar(10)  NOT NULL,
    environment  varchar(10)  NOT NULL,
    created_at   timestamptz  NOT NULL,
    last_seen_at timestamptz  NOT NULL
);

CREATE INDEX device_token_user ON device_token (user_id);

CREATE TABLE template (
    type       varchar(32) NOT NULL,
    language   char(2)     NOT NULL,
    channel    varchar(8)  NOT NULL,
    subject    text,
    body       text        NOT NULL,
    version    integer     NOT NULL DEFAULT 0,
    updated_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (type, language, channel)
);

-- Goal of the day and streak by the rules of analytics (INV-ANL-03), kept locally for INV-NTF-04.
CREATE TABLE daily_goal_state (
    user_id        uuid     PRIMARY KEY,
    local_date     date     NOT NULL,
    active_seconds integer  NOT NULL DEFAULT 0,
    goal_met       boolean  NOT NULL DEFAULT false,
    -- Days in a row with the goal met before local_date.
    streak         smallint NOT NULL DEFAULT 0
);

-- Tasks of published weeks: the "N tasks, about M min" of the reminder and the shortest task of the streak saver.
CREATE TABLE planned_task (
    week_task_id      uuid         PRIMARY KEY,
    user_id           uuid         NOT NULL,
    week_id           uuid         NOT NULL,
    week_no           integer      NOT NULL,
    local_date        date         NOT NULL,
    estimated_minutes numeric(6, 1) NOT NULL,
    done              boolean      NOT NULL DEFAULT false,
    skipped           boolean      NOT NULL DEFAULT false
);

CREATE INDEX planned_task_day ON planned_task (user_id, local_date);

CREATE TABLE tutor_link (
    student_id    uuid PRIMARY KEY,
    tutor_id      uuid NOT NULL,
    enrollment_id uuid NOT NULL
);

CREATE INDEX tutor_link_tutor ON tutor_link (tutor_id);

-- English templates (docs/12 phase 11b, decision 8). IN_APP also serves push; {{name}} is replaced and escaped.
INSERT INTO template (type, language, channel, subject, body) VALUES
('DAILY_REMINDER', 'en', 'IN_APP', 'Your plan for today', 'Your plan for today: {{taskCount}} tasks, about {{minutes}} min.'),
('DAILY_REMINDER', 'en', 'EMAIL', 'Your plan for today: {{taskCount}} tasks',
 'Your plan for today: {{taskCount}} tasks, about {{minutes}} min.

A little every day adds up. Start with the shortest task.'),
('STREAK_SAVER', 'en', 'IN_APP', 'Your {{streak}}-day streak ends at midnight', 'Your {{streak}}-day streak ends at midnight. A 10-minute task will save it.'),
('STREAK_SAVER', 'en', 'EMAIL', 'Your {{streak}}-day streak ends at midnight',
 'Your {{streak}}-day streak ends at midnight. A 10-minute task will save it.'),
('REENGAGEMENT', 'en', 'IN_APP', '{{title}}', '{{body}}'),
('REENGAGEMENT', 'en', 'EMAIL', '{{title}}', '{{body}}'),
('WEEK_PUBLISHED', 'en', 'IN_APP', 'Week {{weekNo}} is ready', '{{taskCount}} tasks, about {{minutes}} min in total.'),
('WEEK_PUBLISHED', 'en', 'EMAIL', 'Week {{weekNo}} is ready',
 'Your Week {{weekNo}} is ready: {{taskCount}} tasks, about {{minutes}} min in total.

It starts on {{day1}}. Do the tasks in any order.'),
('WEEKLY_REVIEW_READY', 'en', 'IN_APP', 'Weekly review is ready', '{{whose}} review of Week {{weekNo}} is ready.'),
('WEEKLY_REVIEW_READY', 'en', 'EMAIL', 'Weekly review of Week {{weekNo}} is ready',
 '{{whose}} review of Week {{weekNo}} is ready: what went well, the mistakes that repeat and the focus of the next week.'),
('EVALUATION_READY', 'en', 'IN_APP', 'Your {{taskName}} was checked: {{score}}', 'Open the review to see the comments.'),
('EVALUATION_READY', 'en', 'EMAIL', 'Your {{taskName}} was checked: {{score}}',
 'Your {{taskName}} was checked: {{score}}.

Open the review to see the comments and what to fix in your next attempt.'),
('MOCK_EXAM_RESULT', 'en', 'IN_APP', '{{whose}} {{examName}} result is ready', 'Overall band {{overall}}, CEFR {{cefr}}, {{comparable}} on the 0-120 scale.'),
('MOCK_EXAM_RESULT', 'en', 'EMAIL', '{{whose}} {{examName}} result is ready',
 '{{whose}} {{examName}} result is ready: overall band {{overall}}, CEFR {{cefr}}, {{comparable}} on the 0-120 scale.'),
('COMMENT_ADDED', 'en', 'IN_APP', '{{authorName}} commented', '{{authorName}} commented on {{targetName}}.'),
('COMMENT_ADDED', 'en', 'EMAIL', '{{summary}}', '{{summary}}

Open the thread to read and reply.'),
('WEEK_AWAITING_APPROVAL', 'en', 'IN_APP', 'Week {{weekNo}} of {{studentName}} awaits approval', 'Approve or edit it by {{deadline}}, or it is published as it is.'),
('WEEK_AWAITING_APPROVAL', 'en', 'EMAIL', 'Week {{weekNo}} of {{studentName}} awaits your approval',
 'The AI drafted Week {{weekNo}} for {{studentName}}.

Approve or edit it by {{deadline}}. After that it is published automatically without changes.'),
('WEEK_AUTO_PUBLISHED', 'en', 'IN_APP', 'Week {{weekNo}} was published automatically', 'Week {{weekNo}} of {{studentName}} was published without changes after 48 hours.'),
('WEEK_AUTO_PUBLISHED', 'en', 'EMAIL', 'Week {{weekNo}} was published automatically',
 'Week {{weekNo}} of {{studentName}} was published without changes after 48 hours. You can still edit it.'),
('WEEK_REBALANCED', 'en', 'IN_APP', '{{whose}} Week {{weekNo}} was rebuilt', '{{skipped}} tasks were dropped so that the rest of the week fits.'),
('WEEK_REBALANCED', 'en', 'EMAIL', '{{whose}} Week {{weekNo}} was rebuilt',
 '{{whose}} Week {{weekNo}} fell behind, so it was rebuilt: {{skipped}} tasks were dropped so that the rest of the week fits.'),
('STUDENT_ENROLLED', 'en', 'IN_APP', '{{studentName}} joined your classroom', 'You can see their weeks, submissions and scores now.'),
('STUDENT_ENROLLED', 'en', 'EMAIL', '{{studentName}} joined your classroom',
 '{{studentName}} accepted your invitation. You can see their weeks, submissions and scores now.'),
('STUDENT_LEFT', 'en', 'IN_APP', 'Tutoring with {{otherName}} has ended', '{{detail}}'),
('STUDENT_LEFT', 'en', 'EMAIL', 'Tutoring with {{otherName}} has ended', 'Tutoring with {{otherName}} has ended. {{detail}}'),
('PAYMENT_FAILED', 'en', 'IN_APP', 'Payment failed', 'We could not charge your card for {{plan}}: {{reason}}'),
('PAYMENT_FAILED', 'en', 'EMAIL', 'Payment failed',
 'We could not charge your card for {{plan}}: {{reason}}

Update your payment method to keep your plan.'),
('TRIAL_ENDING', 'en', 'IN_APP', 'Your Pro trial ends {{endsOn}}', 'Choose a plan to keep Pro after the trial.'),
('TRIAL_ENDING', 'en', 'EMAIL', 'Your Pro trial ends {{endsOn}}',
 'Your Pro trial ends {{endsOn}}. Choose a plan to keep unlimited AI checks, mock exams and your weekly reviews.'),
('PAYMENT_RECEIPT', 'en', 'IN_APP', 'Receipt for {{plan}}', '{{testMark}}{{amount}} paid for {{period}}.'),
('PAYMENT_RECEIPT', 'en', 'EMAIL', '{{testMark}}Receipt for {{plan}}',
 '{{testMark}}Thank you. We received {{amount}} for {{plan}}, {{period}}.'),
('DATA_EXPORT_READY', 'en', 'IN_APP', 'Your data export is ready', 'The download link works for 7 days.'),
('DATA_EXPORT_READY', 'en', 'EMAIL', 'Your data export is ready', 'Your data export is ready. The download link works for 7 days and needs you to sign in.'),
('TUTOR_WEEK_UPDATED', 'en', 'IN_APP', 'Your tutor updated Week {{weekNo}}', 'Open the week to see what changed.'),
('TUTOR_WEEK_UPDATED', 'en', 'EMAIL', 'Your tutor updated Week {{weekNo}}', 'Your tutor updated Week {{weekNo}}. Open the week to see what changed.');
