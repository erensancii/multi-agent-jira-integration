CREATE TABLE jira_claude_usage (
    organization_id uuid NOT NULL,
    issue_id varchar(64) NOT NULL,
    reservation_number integer NOT NULL CHECK (reservation_number > 0),
    task_id uuid NOT NULL,
    model varchar(120) NOT NULL,
    input_tokens bigint NOT NULL CHECK (input_tokens >= 0),
    output_tokens bigint NOT NULL CHECK (output_tokens >= 0),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, issue_id, reservation_number),
    FOREIGN KEY (organization_id, issue_id) REFERENCES jira_issue_inbox (organization_id, issue_id),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);
