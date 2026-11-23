ALTER TABLE organization_configuration ADD COLUMN agent_active boolean NOT NULL DEFAULT true
    CHECK (kind = 'agents' OR agent_active);
