ALTER TABLE task_code_proposal
    ADD COLUMN review_decision varchar(8) CHECK (review_decision IN ('APPROVED', 'REJECTED')),
    ADD COLUMN reviewed_by varchar(120),
    ADD COLUMN reviewed_at timestamptz,
    ADD COLUMN reviewed_sha256 varchar(64),
    ADD CHECK ((review_decision IS NULL) = (reviewed_by IS NULL)),
    ADD CHECK ((review_decision IS NULL) = (reviewed_at IS NULL)),
    ADD CHECK ((review_decision IS NULL) = (reviewed_sha256 IS NULL)),
    ADD CHECK (reviewed_sha256 IS NULL OR reviewed_sha256 = replacement_sha256),
    ADD CHECK (reviewed_by IS NULL OR reviewed_by <> requested_by);
