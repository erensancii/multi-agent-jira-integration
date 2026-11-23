ALTER TABLE mock_publication
    ADD COLUMN commit_policy_id uuid,
    ADD COLUMN commit_policy_version integer,
    ADD COLUMN simulation_policy_id uuid,
    ADD COLUMN simulation_policy_version integer,
    ADD FOREIGN KEY (organization_id, commit_policy_id, commit_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD FOREIGN KEY (organization_id, simulation_policy_id, simulation_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CHECK ((commit_policy_id IS NULL) = (commit_policy_version IS NULL)),
    ADD CHECK ((simulation_policy_id IS NULL) = (simulation_policy_version IS NULL));
