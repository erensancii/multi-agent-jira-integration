ALTER TABLE jira_code_proposal_job
    ADD COLUMN started_at timestamptz,
    ADD COLUMN finished_at timestamptz,
    ADD COLUMN snapshot_id uuid,
    ADD COLUMN proposal_id uuid,
    ADD CHECK ((snapshot_id IS NULL) = (proposal_id IS NULL)),
    ADD FOREIGN KEY (organization_id, task_id, snapshot_id, proposal_id)
        REFERENCES task_code_proposal (organization_id, task_id, snapshot_id, id);
