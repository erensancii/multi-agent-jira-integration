CREATE TABLE task_execution (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    id uuid NOT NULL,
    provider varchar(16) NOT NULL CHECK (provider = 'MOCK'),
    status varchar(16) NOT NULL CHECK (status IN ('COMPLETED', 'FAILED')),
    artifact_sha256 varchar(64) NOT NULL,
    fixture_passed boolean NOT NULL,
    duration_ms bigint NOT NULL CHECK (duration_ms >= 0),
    recorded_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, id),
    FOREIGN KEY (organization_id, task_id, artifact_sha256)
        REFERENCES engineering_task (organization_id, id, artifact_sha256),
    CHECK ((status = 'COMPLETED') = fixture_passed)
);
CREATE INDEX task_execution_history_idx ON task_execution (organization_id, task_id, recorded_at DESC);
