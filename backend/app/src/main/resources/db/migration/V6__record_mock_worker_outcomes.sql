ALTER TABLE task_state_event
    DROP CONSTRAINT task_state_event_status_check,
    ADD CONSTRAINT task_state_event_status_check
        CHECK (status IN ('QUEUED', 'ASSIGNED', 'BLOCKED', 'COMPLETED', 'FAILED'));

ALTER TABLE engineering_task
    ADD COLUMN execution_provider varchar(16) CHECK (execution_provider = 'MOCK'),
    DROP CONSTRAINT engineering_task_mode_state,
    ADD CONSTRAINT engineering_task_mode_state CHECK (
        (mode = 'MOCK' AND status IN ('COMPLETED', 'FAILED', 'BLOCKED') AND decision IS NOT NULL
            AND jira_issue_id IS NULL AND repository_id IS NULL AND repository_name IS NULL
            AND execution_provider IS NULL)
        OR
        (mode = 'JIRA' AND jira_issue_id IS NOT NULL AND repository_id IS NOT NULL AND repository_name IS NOT NULL
            AND (
                (status = 'QUEUED' AND agent_id IS NULL AND decision IS NULL AND execution_provider IS NULL)
                OR
                (status = 'ASSIGNED' AND agent_id IS NOT NULL AND decision IS NULL AND execution_provider IS NULL)
                OR
                (status IN ('BLOCKED', 'COMPLETED', 'FAILED') AND agent_id IS NOT NULL AND decision IS NOT NULL
                    AND execution_provider IS NOT NULL)
            ))
    );

CREATE INDEX engineering_task_worker_idx ON engineering_task (created_at, id)
    WHERE mode = 'JIRA' AND status IN ('QUEUED', 'ASSIGNED');
