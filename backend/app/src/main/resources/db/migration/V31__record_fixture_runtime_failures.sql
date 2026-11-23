ALTER TABLE task_execution
    ALTER COLUMN artifact_sha256 DROP NOT NULL,
    ADD COLUMN runtime_failed boolean NOT NULL DEFAULT false,
    ADD CONSTRAINT task_execution_runtime_failure_check CHECK (
        (NOT runtime_failed AND artifact_sha256 IS NOT NULL)
        OR (runtime_failed AND status = 'FAILED' AND artifact_sha256 IS NULL AND fixture_checks IS NULL)
    );
