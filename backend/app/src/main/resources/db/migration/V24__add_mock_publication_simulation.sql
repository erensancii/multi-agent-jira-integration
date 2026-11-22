CREATE TABLE mock_publication (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    artifact_sha256 varchar(64) NOT NULL,
    preview_id uuid NOT NULL DEFAULT gen_random_uuid(),
    preview_at timestamptz NOT NULL DEFAULT now(),
    review_id uuid,
    simulated_branch text,
    simulated_pull_request_id uuid,
    simulated_jira_update boolean,
    simulated_at timestamptz,
    PRIMARY KEY (organization_id, task_id),
    FOREIGN KEY (organization_id, task_id, artifact_sha256)
        REFERENCES engineering_task (organization_id, id, artifact_sha256),
    FOREIGN KEY (organization_id, task_id, review_id)
        REFERENCES artifact_review (organization_id, task_id, id),
    CHECK (
        (review_id IS NULL AND simulated_branch IS NULL AND simulated_pull_request_id IS NULL
            AND simulated_jira_update IS NULL AND simulated_at IS NULL)
        OR (review_id IS NOT NULL AND simulated_branch IS NOT NULL AND simulated_pull_request_id IS NOT NULL
            AND simulated_jira_update IS NOT NULL AND simulated_at IS NOT NULL)
    )
);
