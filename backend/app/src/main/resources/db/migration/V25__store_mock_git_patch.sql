ALTER TABLE mock_publication
    ADD COLUMN local_commit_sha varchar(40) CHECK (local_commit_sha ~ '^[a-f0-9]{40}$'),
    ADD COLUMN local_patch text CHECK (octet_length(local_patch) <= 16384),
    ADD CONSTRAINT mock_publication_git_artifact CHECK ((local_commit_sha IS NULL) = (local_patch IS NULL));
