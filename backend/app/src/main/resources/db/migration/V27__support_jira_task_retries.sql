ALTER TABLE engineering_task
    DROP CONSTRAINT engineering_task_jira_issue_unique,
    ADD COLUMN retry_of uuid,
    ADD CONSTRAINT engineering_task_retry_identity UNIQUE (organization_id, retry_of),
    ADD CONSTRAINT engineering_task_issue_identity UNIQUE (organization_id, id, jira_issue_id),
    ADD CONSTRAINT engineering_task_retry_parent FOREIGN KEY (organization_id, retry_of, jira_issue_id)
        REFERENCES engineering_task (organization_id, id, jira_issue_id),
    ADD CONSTRAINT engineering_task_retry_mode CHECK (
        retry_of IS NULL OR (mode = 'JIRA' AND jira_issue_id IS NOT NULL AND retry_of <> id)
    );

CREATE UNIQUE INDEX engineering_task_issue_root_idx
    ON engineering_task (organization_id, jira_issue_id) WHERE retry_of IS NULL;
