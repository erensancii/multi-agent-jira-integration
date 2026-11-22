ALTER TABLE engineering_task
    ADD COLUMN agent_id uuid,
    ADD COLUMN agent_name varchar(120),
    ADD CONSTRAINT engineering_task_agent_snapshot
        CHECK ((agent_id IS NULL) = (agent_name IS NULL));
