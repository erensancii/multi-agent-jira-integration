CREATE TABLE repository_agent_grant (
    organization_id uuid NOT NULL,
    repository_id uuid NOT NULL,
    agent_id uuid NOT NULL,
    repository_kind varchar(20) NOT NULL DEFAULT 'repositories' CHECK (repository_kind = 'repositories'),
    agent_kind varchar(20) NOT NULL DEFAULT 'agents' CHECK (agent_kind = 'agents'),
    PRIMARY KEY (organization_id, repository_id, agent_id),
    FOREIGN KEY (organization_id, repository_kind, repository_id)
        REFERENCES organization_configuration (organization_id, kind, id) ON DELETE CASCADE,
    FOREIGN KEY (organization_id, agent_kind, agent_id)
        REFERENCES organization_configuration (organization_id, kind, id) ON DELETE CASCADE
);
CREATE INDEX repository_agent_grant_agent_idx ON repository_agent_grant (organization_id, agent_kind, agent_id);

CREATE TABLE task_state_event (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    sequence integer NOT NULL,
    status varchar(32) NOT NULL CHECK (status IN ('QUEUED', 'ASSIGNED')),
    occurred_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, sequence),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);

INSERT INTO task_state_event (organization_id, task_id, sequence, status, occurred_at)
SELECT organization_id, id, 1, 'QUEUED', created_at FROM engineering_task WHERE mode = 'JIRA';

ALTER TABLE engineering_task
    DROP CONSTRAINT engineering_task_mode_state,
    ADD CONSTRAINT engineering_task_mode_state CHECK (
        (mode = 'MOCK' AND status IN ('COMPLETED', 'FAILED', 'BLOCKED') AND decision IS NOT NULL
            AND jira_issue_id IS NULL AND repository_id IS NULL AND repository_name IS NULL)
        OR
        (mode = 'JIRA' AND decision IS NULL
            AND jira_issue_id IS NOT NULL AND repository_id IS NOT NULL AND repository_name IS NOT NULL
            AND ((status = 'QUEUED' AND agent_id IS NULL) OR (status = 'ASSIGNED' AND agent_id IS NOT NULL)))
    );
