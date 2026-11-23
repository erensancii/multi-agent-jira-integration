ALTER TABLE jira_issue_inbox ADD COLUMN issue_summary varchar(255);
ALTER TABLE engineering_task ADD COLUMN issue_summary varchar(255)
    CHECK (mode = 'JIRA' OR issue_summary IS NULL);
