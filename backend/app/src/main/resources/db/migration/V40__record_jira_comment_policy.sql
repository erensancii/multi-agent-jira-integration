ALTER TABLE jira_result_comment
    ADD COLUMN policy_id uuid,
    ADD COLUMN policy_version integer,
    ADD FOREIGN KEY (organization_id, policy_id, policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    ADD CHECK ((policy_id IS NULL) = (policy_version IS NULL));
