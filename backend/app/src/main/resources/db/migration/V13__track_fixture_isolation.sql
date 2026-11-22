ALTER TABLE task_execution
    ADD COLUMN isolation_mode varchar(16) NOT NULL DEFAULT 'IN_PROCESS'
    CHECK (isolation_mode IN ('IN_PROCESS', 'DOCKER'));
