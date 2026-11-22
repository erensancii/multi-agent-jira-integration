CREATE TABLE jira_issue_inbox (
    organization_id uuid NOT NULL REFERENCES organization(id),
    issue_id varchar(64) NOT NULL,
    issue_key varchar(120) NOT NULL,
    project_key varchar(64) NOT NULL,
    jira_event varchar(32) NOT NULL CHECK (jira_event IN ('jira:issue_created', 'jira:issue_updated')),
    received_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, issue_id)
);

CREATE INDEX jira_issue_inbox_recent_idx ON jira_issue_inbox(organization_id, received_at DESC);
