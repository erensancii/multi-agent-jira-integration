ALTER TABLE documentation_publication_review ADD COLUMN revision_note varchar(500);
ALTER TABLE documentation_publication_review ADD CONSTRAINT documentation_review_revision_note
    CHECK (revision_note IS NULL OR (status = 'REJECTED' AND length(btrim(revision_note)) > 0));

ALTER TABLE documentation_proposal ADD COLUMN revises_proposal_id uuid;
ALTER TABLE documentation_proposal ADD CONSTRAINT documentation_proposal_snapshot_identity
    UNIQUE (organization_id, task_id, snapshot_id, id);
ALTER TABLE documentation_proposal ADD CONSTRAINT documentation_proposal_revision_parent
    FOREIGN KEY (organization_id, task_id, snapshot_id, revises_proposal_id)
    REFERENCES documentation_proposal (organization_id, task_id, snapshot_id, id);
ALTER TABLE documentation_proposal ADD CONSTRAINT documentation_proposal_distinct_revision
    CHECK (revises_proposal_id <> id);
