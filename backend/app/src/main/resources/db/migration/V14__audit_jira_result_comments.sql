ALTER TABLE jira_issue_inbox ADD COLUMN source_cloud_id uuid;

CREATE TABLE jira_result_comment (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    cloud_id uuid NOT NULL,
    requested_by varchar(120) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    finished_at timestamptz,
    status varchar(16) NOT NULL CHECK (status IN ('SENDING', 'POSTED', 'REJECTED', 'UNCERTAIN')),
    PRIMARY KEY (organization_id, task_id),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);
