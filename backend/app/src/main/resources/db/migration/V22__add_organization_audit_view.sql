CREATE TABLE organization_change_event (
    organization_id uuid NOT NULL REFERENCES organization(id),
    id uuid NOT NULL DEFAULT gen_random_uuid(),
    actor varchar(120) NOT NULL,
    event_type varchar(64) NOT NULL,
    target_id text NOT NULL,
    outcome text NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, id)
);
CREATE INDEX organization_change_event_recent_idx ON organization_change_event(organization_id, occurred_at DESC);

CREATE VIEW organization_audit_event AS
SELECT organization_id, actor, event_type, target_id, outcome, occurred_at
FROM organization_change_event
UNION ALL
SELECT organization_id, requested_by, 'PUBLICATION_REVIEW_REQUESTED', id::text, 'PENDING', requested_at
FROM documentation_publication_review
UNION ALL
SELECT organization_id, decided_by, 'PUBLICATION_REVIEW_DECIDED', id::text, status, decided_at
FROM documentation_publication_review WHERE decided_at IS NOT NULL
UNION ALL
SELECT organization_id, requested_by, 'GITHUB_PUBLICATION_REQUESTED', proposal_id::text, 'REQUESTED', requested_at
FROM documentation_publication
UNION ALL
SELECT organization_id, requested_by, 'GITHUB_PUBLICATION_STATUS', proposal_id::text, status, updated_at
FROM documentation_publication WHERE status <> 'PREPARING'
UNION ALL
SELECT organization_id, requested_by, 'JIRA_COMMENT_REQUESTED', delivery_id::text, delivery_kind, requested_at
FROM jira_result_comment
UNION ALL
SELECT organization_id, requested_by, 'JIRA_COMMENT_RESULT', delivery_id::text, status, finished_at
FROM jira_result_comment WHERE finished_at IS NOT NULL;
