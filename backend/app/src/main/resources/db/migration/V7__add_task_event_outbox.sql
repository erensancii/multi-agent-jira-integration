ALTER TABLE task_state_event
    ADD COLUMN event_id uuid NOT NULL DEFAULT gen_random_uuid() UNIQUE,
    ADD COLUMN published_at timestamptz,
    ADD COLUMN next_publish_attempt_at timestamptz NOT NULL DEFAULT now();

CREATE INDEX task_state_event_outbox_idx
    ON task_state_event (next_publish_attempt_at, organization_id, task_id, sequence)
    WHERE published_at IS NULL;
