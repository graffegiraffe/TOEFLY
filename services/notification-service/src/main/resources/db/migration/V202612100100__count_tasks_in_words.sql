-- "1 task", not "1 tasks": the reminder and the new week take the count in words (docs/12 phase 11b). Templates an
-- admin has edited (version > 0) stay as they are.
UPDATE template
SET subject = replace(subject, '{{taskCount}} tasks', '{{tasks}}'),
    body = replace(body, '{{taskCount}} tasks', '{{tasks}}'),
    version = version + 1,
    updated_at = now()
WHERE type IN ('DAILY_REMINDER', 'WEEK_PUBLISHED') AND language = 'en' AND version = 0;
