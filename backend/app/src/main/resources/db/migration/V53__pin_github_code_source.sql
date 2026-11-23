CREATE TABLE task_code_source_snapshot (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    id uuid NOT NULL,
    repository_id uuid NOT NULL,
    repository_name varchar(240) NOT NULL,
    branch varchar(255) NOT NULL,
    file_path varchar(240) NOT NULL,
    commit_sha varchar(40) NOT NULL CHECK (commit_sha ~ '^[a-f0-9]{40}$'),
    blob_sha varchar(40) NOT NULL CHECK (blob_sha ~ '^[a-f0-9]{40}$'),
    content text NOT NULL CHECK (octet_length(content) <= 65536),
    captured_by varchar(120) NOT NULL,
    captured_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, id),
    UNIQUE (organization_id, task_id, repository_id, file_path, commit_sha),
    FOREIGN KEY (organization_id, task_id) REFERENCES engineering_task (organization_id, id)
);
