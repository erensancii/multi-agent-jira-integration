ALTER TABLE mock_publication
    ADD COLUMN acceptance_policy_id uuid,
    ADD COLUMN acceptance_policy_version integer,
    ADD FOREIGN KEY (organization_id, acceptance_policy_id, acceptance_policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CHECK ((acceptance_policy_id IS NULL) = (acceptance_policy_version IS NULL)),
    ADD CHECK (acceptance_policy_id IS NULL OR simulated_at IS NOT NULL);
