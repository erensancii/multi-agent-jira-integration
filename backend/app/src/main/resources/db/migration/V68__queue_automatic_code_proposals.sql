CREATE TABLE jira_code_proposal_job (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    provider text NOT NULL CHECK (provider IN ('CLAUDE', 'OPENAI', 'DEEPSEEK', 'GEMINI')),
    status text NOT NULL DEFAULT 'QUEUED' CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    queued_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);
