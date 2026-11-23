ALTER TABLE jira_issue_inbox
    ADD COLUMN claude_request_count integer NOT NULL DEFAULT 0 CHECK (claude_request_count >= 0);
