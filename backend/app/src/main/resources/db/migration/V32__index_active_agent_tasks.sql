CREATE INDEX engineering_task_active_agent_idx ON engineering_task (organization_id, agent_id)
    WHERE mode = 'JIRA' AND status = 'ASSIGNED';
