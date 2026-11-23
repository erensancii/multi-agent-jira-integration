ALTER TABLE organization_configuration ADD COLUMN agent_role varchar(24) NOT NULL DEFAULT 'DEVELOPER'
    CHECK (agent_role IN ('DEVELOPER', 'QA', 'CODE_REVIEW', 'SECURITY')
        AND (kind = 'agents' OR agent_role = 'DEVELOPER'));
