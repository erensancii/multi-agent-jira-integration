ALTER TABLE documentation_publication_review ADD COLUMN automated_checks_at timestamptz;
ALTER TABLE documentation_publication_review ADD COLUMN automated_checks_version integer CHECK (automated_checks_version > 0);
ALTER TABLE documentation_publication_review ADD CONSTRAINT publication_review_evidence_pair
    CHECK ((automated_checks_at IS NULL) = (automated_checks_version IS NULL));
