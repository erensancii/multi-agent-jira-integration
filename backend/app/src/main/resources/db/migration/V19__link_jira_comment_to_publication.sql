ALTER TABLE jira_result_comment
    ADD COLUMN delivery_kind varchar(16) NOT NULL DEFAULT 'FIXTURE'
        CHECK (delivery_kind IN ('FIXTURE', 'PUBLICATION')),
    ADD COLUMN delivery_id uuid,
    ADD COLUMN pull_request text;
UPDATE jira_result_comment SET delivery_id = task_id;

ALTER TABLE jira_result_comment
    ALTER COLUMN delivery_id SET NOT NULL,
    DROP CONSTRAINT jira_result_comment_pkey,
    ADD PRIMARY KEY (organization_id, task_id, delivery_kind, delivery_id),
    ADD CHECK ((delivery_kind = 'FIXTURE' AND delivery_id = task_id AND pull_request IS NULL)
        OR (delivery_kind = 'PUBLICATION' AND pull_request IS NOT NULL));
