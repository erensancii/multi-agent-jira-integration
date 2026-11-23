ALTER TABLE task_code_proposal
    ADD COLUMN publication_remote_head_sha text
        CHECK (publication_remote_head_sha ~ '^[a-f0-9]{40}$');
