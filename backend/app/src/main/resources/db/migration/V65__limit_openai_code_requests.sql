ALTER TABLE jira_issue_inbox ADD COLUMN openai_request_count integer NOT NULL DEFAULT 0
    CHECK (openai_request_count BETWEEN 0 AND 3);
