ALTER TABLE task_code_proposal
    ADD COLUMN provider text NOT NULL DEFAULT 'CLAUDE'
        CHECK (provider IN ('CLAUDE', 'OPENAI', 'GEMINI', 'DEEPSEEK'));

DO $$
DECLARE
    previous_key text;
BEGIN
    SELECT conname INTO STRICT previous_key
    FROM pg_constraint
    WHERE conrelid = 'task_code_proposal'::regclass AND contype = 'u'
        AND pg_get_constraintdef(oid) = 'UNIQUE (organization_id, task_id, snapshot_id, model, replacement_sha256)';
    EXECUTE format('ALTER TABLE task_code_proposal DROP CONSTRAINT %I', previous_key);
END
$$;

ALTER TABLE task_code_proposal ADD CONSTRAINT task_code_proposal_provider_identity
    UNIQUE (organization_id, task_id, snapshot_id, provider, model, replacement_sha256);
