ALTER TABLE jira_code_proposal_job
    ADD COLUMN attempt_count integer NOT NULL DEFAULT 0 CHECK (attempt_count BETWEEN 0 AND 3);
UPDATE jira_code_proposal_job SET attempt_count = 1 WHERE status <> 'QUEUED';
