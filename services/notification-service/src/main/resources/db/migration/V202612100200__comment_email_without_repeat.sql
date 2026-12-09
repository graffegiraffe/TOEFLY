-- The comment email showed its summary twice (heading and first paragraph); the heading is the subject already.
UPDATE template
SET body = 'Open the thread to read the comment and reply.',
    version = version + 1,
    updated_at = now()
WHERE type = 'COMMENT_ADDED' AND channel = 'EMAIL' AND language = 'en' AND version = 0;
