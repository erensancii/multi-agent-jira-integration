CREATE TABLE documentation_publication (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    snapshot_id uuid NOT NULL,
    proposal_id uuid NOT NULL,
    review_id uuid NOT NULL,
    requested_by varchar(120) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    updated_at timestamptz NOT NULL DEFAULT now(),
    status varchar(24) NOT NULL CHECK (status IN ('PREPARING', 'COMMIT_CREATED', 'BRANCH_CREATED',
        'POSTED', 'STALE_BASE', 'UNCERTAIN')),
    branch varchar(80) NOT NULL,
    commit_sha varchar(40),
    pull_request text,
    PRIMARY KEY (organization_id, task_id, snapshot_id, proposal_id),
    FOREIGN KEY (organization_id, task_id, snapshot_id, proposal_id, review_id)
        REFERENCES documentation_publication_review (organization_id, task_id, snapshot_id, proposal_id, id),
    CHECK (status <> 'POSTED' OR (commit_sha IS NOT NULL AND pull_request IS NOT NULL))
);
