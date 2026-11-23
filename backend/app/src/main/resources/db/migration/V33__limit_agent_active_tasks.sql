ALTER TABLE organization_configuration ADD COLUMN max_active_tasks integer NOT NULL DEFAULT 0
    CHECK (max_active_tasks BETWEEN 0 AND 1000 AND (kind = 'agents' OR max_active_tasks = 0));
