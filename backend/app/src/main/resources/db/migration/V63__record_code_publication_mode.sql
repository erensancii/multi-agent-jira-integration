ALTER TABLE task_code_proposal
    ADD COLUMN publication_mode text NOT NULL DEFAULT 'DRAFT_PR'
        CHECK (publication_mode IN ('DRAFT_PR', 'COMMIT_ONLY')),
    ADD CHECK (publication_mode <> 'COMMIT_ONLY' OR publication_pr IS NULL);
