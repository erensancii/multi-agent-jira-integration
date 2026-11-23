ALTER TABLE jira_issue_inbox ADD COLUMN priority_rank smallint NOT NULL DEFAULT 2
    CHECK (priority_rank BETWEEN 0 AND 4);
ALTER TABLE engineering_task ADD COLUMN priority_rank smallint NOT NULL DEFAULT 2
    CHECK (priority_rank BETWEEN 0 AND 4);

DROP INDEX engineering_task_worker_idx;
CREATE INDEX engineering_task_worker_idx ON engineering_task (status, priority_rank, created_at, id)
    WHERE mode = 'JIRA' AND status IN ('QUEUED', 'ASSIGNED');
