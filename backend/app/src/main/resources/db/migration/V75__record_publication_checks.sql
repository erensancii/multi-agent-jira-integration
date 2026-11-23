ALTER TABLE task_code_proposal
    ADD COLUMN publication_checks_state text CHECK (publication_checks_state IN
        ('NO_CHECKS', 'INCOMPLETE', 'UNSUCCESSFUL', 'PENDING', 'SUCCESS')),
    ADD COLUMN publication_checks_at timestamptz,
    ADD CHECK ((publication_checks_state IS NULL) = (publication_checks_at IS NULL));
