CREATE TABLE artifact_review (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    id uuid NOT NULL,
    artifact_sha256 varchar(64) NOT NULL,
    requested_by varchar(120) NOT NULL,
    requested_at timestamptz NOT NULL DEFAULT now(),
    expires_at timestamptz NOT NULL DEFAULT (now() + interval '24 hours'),
    status varchar(16) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'EXPIRED')),
    decided_by varchar(120),
    decided_at timestamptz,
    CONSTRAINT artifact_review_decision_fields CHECK (
        (status IN ('PENDING', 'EXPIRED') AND decided_by IS NULL AND decided_at IS NULL)
        OR (status IN ('APPROVED', 'REJECTED') AND decided_by IS NOT NULL AND decided_at IS NOT NULL)
    ),
    PRIMARY KEY (organization_id, task_id, id),
    FOREIGN KEY (organization_id, task_id, artifact_sha256)
        REFERENCES engineering_task (organization_id, id, artifact_sha256)
);

CREATE UNIQUE INDEX artifact_review_pending_idx
    ON artifact_review (organization_id, task_id) WHERE status = 'PENDING';
