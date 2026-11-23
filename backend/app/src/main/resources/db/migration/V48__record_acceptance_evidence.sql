CREATE TABLE task_acceptance_evidence (
    organization_id uuid NOT NULL,
    task_id uuid NOT NULL,
    artifact_sha256 varchar(64) NOT NULL,
    criterion_number integer NOT NULL CHECK (criterion_number >= 1),
    result varchar(4) NOT NULL CHECK (result IN ('PASS', 'FAIL')),
    evidence varchar(1000) NOT NULL CHECK (btrim(evidence) <> ''),
    reviewed_by varchar(120) NOT NULL,
    reviewed_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, task_id, artifact_sha256, criterion_number),
    FOREIGN KEY (organization_id, task_id, artifact_sha256)
        REFERENCES engineering_task (organization_id, id, artifact_sha256)
);
