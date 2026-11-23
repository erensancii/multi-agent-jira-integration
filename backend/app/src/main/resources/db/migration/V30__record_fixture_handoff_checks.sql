ALTER TABLE task_execution ADD COLUMN fixture_checks varchar(16)
    CHECK (fixture_checks IN ('QA_FAILED', 'REVIEW_FAILED', 'SECURITY_FAILED', 'PASSED')
        AND (fixture_checks = 'PASSED') = fixture_passed);
