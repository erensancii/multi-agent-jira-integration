CREATE TABLE jira_repository_mapping (
    organization_id uuid NOT NULL REFERENCES organization(id),
    project_key varchar(64) NOT NULL,
    repository_kind varchar(20) NOT NULL DEFAULT 'repositories' CHECK (repository_kind = 'repositories'),
    repository_id uuid NOT NULL,
    PRIMARY KEY (organization_id, project_key),
    FOREIGN KEY (organization_id, repository_kind, repository_id)
        REFERENCES organization_configuration (organization_id, kind, id)
);
CREATE INDEX jira_repository_mapping_repository_idx
    ON jira_repository_mapping (organization_id, repository_kind, repository_id);
CREATE INDEX jira_issue_inbox_project_idx ON jira_issue_inbox(organization_id, project_key);

ALTER TABLE engineering_task
    DROP CONSTRAINT engineering_task_mode_check,
    DROP CONSTRAINT engineering_task_status_check,
    ALTER COLUMN issue_key TYPE varchar(120),
    ALTER COLUMN decision DROP NOT NULL,
    ADD COLUMN jira_issue_id varchar(64),
    ADD COLUMN repository_id uuid,
    ADD COLUMN repository_name varchar(120),
    ADD CONSTRAINT engineering_task_jira_issue_unique UNIQUE (organization_id, jira_issue_id),
    ADD CONSTRAINT engineering_task_jira_issue_fk FOREIGN KEY (organization_id, jira_issue_id)
        REFERENCES jira_issue_inbox (organization_id, issue_id),
    ADD CONSTRAINT engineering_task_mode_state CHECK (
        (mode = 'MOCK' AND status IN ('COMPLETED', 'FAILED', 'BLOCKED') AND decision IS NOT NULL
            AND jira_issue_id IS NULL AND repository_id IS NULL AND repository_name IS NULL)
        OR
        (mode = 'JIRA' AND status = 'QUEUED' AND decision IS NULL
            AND jira_issue_id IS NOT NULL AND repository_id IS NOT NULL AND repository_name IS NOT NULL)
    );
