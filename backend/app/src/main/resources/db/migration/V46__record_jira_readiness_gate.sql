ALTER TABLE engineering_task
    ADD COLUMN readiness_block_reason varchar(24),
    ADD COLUMN readiness_policy_id uuid,
    ADD COLUMN readiness_policy_version integer,
    ADD FOREIGN KEY (organization_id, readiness_policy_id, readiness_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CHECK (
        (readiness_block_reason IS NULL AND readiness_policy_id IS NULL AND readiness_policy_version IS NULL)
        OR (readiness_block_reason IS NOT NULL AND readiness_block_reason IN ('NEEDS_CLARIFICATION', 'REQUIRES_REVIEW')
            AND readiness_policy_id IS NOT NULL AND readiness_policy_version IS NOT NULL
            AND mode = 'JIRA' AND status = 'BLOCKED')
    );
