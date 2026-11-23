ALTER TABLE task_code_proposal
    ADD COLUMN maven_test_commit_sha text
        CHECK (maven_test_commit_sha ~ '^[a-f0-9]{40}$'),
    ADD CHECK (maven_test_commit_sha IS NULL OR maven_test_status IS NOT NULL);
