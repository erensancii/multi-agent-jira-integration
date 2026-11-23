ALTER TABLE jira_result_comment
    ADD COLUMN published_commit_sha text CHECK (published_commit_sha ~ '^[a-f0-9]{40}$'),
    ADD COLUMN checks_state text CHECK (checks_state IN ('NO_CHECKS', 'INCOMPLETE', 'UNSUCCESSFUL', 'PENDING', 'SUCCESS')),
    ADD COLUMN checks_at timestamptz,
    ADD CHECK ((checks_state IS NULL) = (checks_at IS NULL)),
    ADD CHECK (checks_state IS NULL OR published_commit_sha IS NOT NULL);
