ALTER TABLE task_source_snapshot ADD CONSTRAINT task_source_revision_identity
    UNIQUE (organization_id, task_id, id, commit_sha);

ALTER TABLE documentation_proposal ADD CONSTRAINT documentation_proposal_content_identity
    UNIQUE (organization_id, task_id, snapshot_id, id, sha256);

CREATE TABLE documentation_publication_review (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    snapshot_id uuid NOT NULL,
    proposal_id uuid NOT NULL,
    id uuid NOT NULL,
    base_commit_sha varchar(40) NOT NULL,
    proposal_sha256 varchar(64) NOT NULL,
    policy_id uuid NOT NULL,
    policy_version integer NOT NULL,
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    requested_by varchar(120) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT (now() + interval '24 hours'),
    decided_by varchar(120),
    decided_at timestamptz,
    PRIMARY KEY (organization_id, task_id, snapshot_id, proposal_id, id),
    FOREIGN KEY (organization_id, task_id, snapshot_id, proposal_id, proposal_sha256)
        REFERENCES documentation_proposal (organization_id, task_id, snapshot_id, id, sha256),
    FOREIGN KEY (organization_id, task_id, snapshot_id, base_commit_sha)
        REFERENCES task_source_snapshot (organization_id, task_id, id, commit_sha),
    FOREIGN KEY (organization_id, policy_id, policy_version)
        REFERENCES policy_revision (organization_id, policy_id, version),
    CHECK ((status = 'PENDING' AND decided_by IS NULL AND decided_at IS NULL)
        OR (status IN ('APPROVED', 'REJECTED') AND decided_by IS NOT NULL AND decided_at IS NOT NULL
            AND decided_at >= requested_at AND decided_at < expires_at))
);

CREATE INDEX documentation_publication_review_history_idx
    ON documentation_publication_review (organization_id, task_id, snapshot_id, proposal_id, requested_at DESC);
