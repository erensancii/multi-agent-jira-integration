ALTER TABLE task_code_proposal
    ADD COLUMN syntax_result jsonb,
    ADD COLUMN syntax_checked_at timestamptz,
    ADD COLUMN syntax_replacement_sha256 varchar(64),
    ADD CHECK ((syntax_result IS NULL) = (syntax_checked_at IS NULL)),
    ADD CHECK ((syntax_result IS NULL) = (syntax_replacement_sha256 IS NULL)),
    ADD CHECK (syntax_replacement_sha256 IS NULL OR syntax_replacement_sha256 = replacement_sha256),
    ADD CHECK (syntax_result IS NULL OR jsonb_typeof(syntax_result) = 'object');
