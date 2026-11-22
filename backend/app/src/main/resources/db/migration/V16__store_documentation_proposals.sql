CREATE TABLE documentation_proposal (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    snapshot_id uuid NOT NULL,
    id uuid NOT NULL,
    model varchar(120) NOT NULL,
    content text NOT NULL CHECK (octet_length(content) <= 68000),
    sha256 varchar(64) NOT NULL CHECK (sha256 = encode(sha256(convert_to(content, 'UTF8')), 'hex')),
    requested_by varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, id),
    UNIQUE (organization_id, task_id, snapshot_id, sha256),
    FOREIGN KEY (organization_id, task_id, snapshot_id)
        REFERENCES task_source_snapshot (organization_id, task_id, id)
);
