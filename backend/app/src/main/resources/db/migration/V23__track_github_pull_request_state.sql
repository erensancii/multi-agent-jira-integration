ALTER TABLE documentation_publication
    ADD COLUMN remote_state varchar(16) CHECK (remote_state IN ('DRAFT', 'OPEN', 'CLOSED', 'MERGED', 'DIVERGED')),
    ADD COLUMN remote_head_sha varchar(40) CHECK (remote_head_sha ~ '^[a-f0-9]{40}$'),
    ADD COLUMN remote_checked_at timestamptz,
    ADD CONSTRAINT publication_remote_observation CHECK (
        (remote_state IS NULL AND remote_head_sha IS NULL AND remote_checked_at IS NULL)
        OR (status = 'POSTED' AND remote_state IS NOT NULL AND remote_head_sha IS NOT NULL AND remote_checked_at IS NOT NULL)
    );
