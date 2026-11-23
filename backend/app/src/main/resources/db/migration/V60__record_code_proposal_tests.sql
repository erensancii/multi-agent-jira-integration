ALTER TABLE task_code_proposal
    ADD COLUMN maven_test_status text,
    ADD COLUMN maven_test_at timestamptz,
    ADD COLUMN maven_test_by text,
    ADD COLUMN maven_test_sha256 varchar(64),
    ADD CHECK (maven_test_status IN ('PASSED', 'FAILED', 'TIMED_OUT', 'UNAVAILABLE')),
    ADD CHECK ((maven_test_status IS NULL) = (maven_test_at IS NULL)),
    ADD CHECK ((maven_test_status IS NULL) = (maven_test_by IS NULL)),
    ADD CHECK ((maven_test_status IS NULL) = (maven_test_sha256 IS NULL)),
    ADD CHECK (maven_test_sha256 IS NULL OR maven_test_sha256 = replacement_sha256);
