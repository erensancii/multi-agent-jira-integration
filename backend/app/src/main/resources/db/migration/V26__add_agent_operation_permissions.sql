ALTER TABLE repository_agent_grant
    ADD COLUMN read_source boolean NOT NULL DEFAULT true,
    ADD COLUMN run_fixture boolean NOT NULL DEFAULT true;
