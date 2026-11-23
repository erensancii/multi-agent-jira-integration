ALTER TABLE task_code_proposal
    ADD COLUMN checkout_checked_at timestamptz,
    ADD COLUMN checkout_checked_by text,
    ADD COLUMN checkout_replacement_sha256 varchar(64),
    ADD CHECK ((checkout_checked_at IS NULL) = (checkout_checked_by IS NULL)),
    ADD CHECK ((checkout_checked_at IS NULL) = (checkout_replacement_sha256 IS NULL)),
    ADD CHECK (checkout_replacement_sha256 IS NULL OR checkout_replacement_sha256 = replacement_sha256);
