ALTER TABLE engineering_task ADD COLUMN artifact_sha256 varchar(64);

UPDATE engineering_task
SET artifact_sha256 = encode(sha256(convert_to(diff, 'UTF8')), 'hex')
WHERE diff IS NOT NULL;

ALTER TABLE engineering_task
    ADD CONSTRAINT engineering_task_artifact_integrity CHECK (
        (diff IS NULL AND artifact_sha256 IS NULL)
        OR (diff IS NOT NULL AND artifact_sha256 IS NOT NULL
            AND artifact_sha256 = encode(sha256(convert_to(diff, 'UTF8')), 'hex'))
    ),
    ADD CONSTRAINT engineering_task_artifact_identity UNIQUE (organization_id, id, artifact_sha256);
