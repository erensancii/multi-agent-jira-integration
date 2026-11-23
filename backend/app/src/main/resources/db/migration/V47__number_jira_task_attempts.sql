ALTER TABLE engineering_task
    ADD COLUMN attempt_number integer NOT NULL DEFAULT 1 CHECK (attempt_number >= 1);

WITH RECURSIVE attempts AS (
    SELECT organization_id, id, 1 AS attempt_number
    FROM engineering_task WHERE mode = 'JIRA' AND retry_of IS NULL
    UNION ALL
    SELECT child.organization_id, child.id, parent.attempt_number + 1
    FROM engineering_task child
    JOIN attempts parent ON (child.organization_id, child.retry_of) = (parent.organization_id, parent.id)
)
UPDATE engineering_task task SET attempt_number = attempts.attempt_number
FROM attempts
WHERE (task.organization_id, task.id) = (attempts.organization_id, attempts.id)
    AND task.attempt_number <> attempts.attempt_number;
