CREATE TABLE task_source_snapshot (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    id uuid NOT NULL,
    repository_name varchar(200) NOT NULL,
    branch text NOT NULL,
    commit_sha varchar(40) NOT NULL CHECK (commit_sha ~ '^[a-f0-9]{40}$'),
    blob_sha varchar(40) NOT NULL CHECK (blob_sha ~ '^[a-f0-9]{40}$'),
    content text NOT NULL CHECK (octet_length(content) <= 65536),
    requested_by varchar(120) NOT NULL,
    captured_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, id),
    UNIQUE (organization_id, task_id, commit_sha),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);
