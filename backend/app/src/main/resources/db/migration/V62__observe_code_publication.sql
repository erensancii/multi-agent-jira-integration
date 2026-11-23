ALTER TABLE task_code_proposal
    ADD COLUMN publication_remote_state text,
    ADD COLUMN publication_remote_at timestamptz,
    ADD CHECK ((publication_remote_state IS NULL) = (publication_remote_at IS NULL));
