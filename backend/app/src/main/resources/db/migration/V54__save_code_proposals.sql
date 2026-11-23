CREATE TABLE task_code_proposal (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    snapshot_id uuid NOT NULL,
    id uuid NOT NULL,
    model varchar(120) NOT NULL,
    replacement text NOT NULL CHECK (char_length(replacement) <= 24000),
    replacement_sha256 varchar(64) NOT NULL CHECK (replacement_sha256 ~ '^[a-f0-9]{64}$'),
    requested_by varchar(120) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, snapshot_id, id),
    UNIQUE (organization_id, task_id, snapshot_id, model, replacement_sha256),
    FOREIGN KEY (organization_id, task_id, snapshot_id)
        REFERENCES task_code_source_snapshot (organization_id, task_id, id)
);
