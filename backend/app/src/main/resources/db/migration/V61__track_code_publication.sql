ALTER TABLE task_code_proposal
    ADD COLUMN publication_status text CHECK (publication_status IN
        ('PREPARING', 'COMMIT_CREATED', 'BRANCH_CREATED', 'POSTED', 'STALE_BASE', 'UNCERTAIN')),
    ADD COLUMN publication_commit varchar(40) CHECK (publication_commit ~ '^[a-f0-9]{40}$'),
    ADD COLUMN publication_pr text,
    ADD COLUMN publication_by text,
    ADD COLUMN publication_at timestamptz,
    ADD CHECK ((publication_status IS NULL) = (publication_at IS NULL)),
    ADD CHECK ((publication_status IS NULL) = (publication_by IS NULL)),
    ADD CHECK ((publication_status IS NOT DISTINCT FROM 'POSTED') = (publication_pr IS NOT NULL)),
    ADD CHECK (publication_pr IS NULL OR publication_commit IS NOT NULL);
