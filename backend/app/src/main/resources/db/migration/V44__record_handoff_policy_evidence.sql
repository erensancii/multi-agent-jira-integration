ALTER TABLE engineering_task
    ADD COLUMN handoff_policy_id uuid,
    ADD COLUMN handoff_policy_version integer,
    ADD COLUMN handoff_missing_roles varchar(48),
    ADD FOREIGN KEY (organization_id, handoff_policy_id, handoff_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CHECK ((handoff_policy_id IS NULL) = (handoff_policy_version IS NULL)),
    ADD CHECK (handoff_missing_roles IS NULL OR (
        handoff_policy_id IS NOT NULL AND status = 'BLOCKED' AND handoff_missing_roles <> ''
    ));
