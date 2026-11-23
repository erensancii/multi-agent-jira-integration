CREATE OR REPLACE VIEW organization_audit_event AS
SELECT organization_id, actor, event_type, target_id, outcome, occurred_at, 'change:' || id::text AS event_key
FROM organization_change_event
UNION ALL
SELECT organization_id, requested_by, 'PUBLICATION_REVIEW_REQUESTED', id::text, 'PENDING', requested_at,
    concat_ws(':', 'review-request', task_id, snapshot_id, proposal_id, id)
FROM documentation_publication_review
UNION ALL
SELECT organization_id, decided_by, 'PUBLICATION_REVIEW_DECIDED', id::text, status, decided_at,
    concat_ws(':', 'review-decision', task_id, snapshot_id, proposal_id, id)
FROM documentation_publication_review WHERE decided_at IS NOT NULL
UNION ALL
SELECT organization_id, requested_by, 'GITHUB_PUBLICATION_REQUESTED', proposal_id::text, 'REQUESTED', requested_at,
    concat_ws(':', 'publication-request', task_id, snapshot_id, proposal_id)
FROM documentation_publication
UNION ALL
SELECT organization_id, requested_by, 'GITHUB_PUBLICATION_STATUS', proposal_id::text, status, updated_at,
    concat_ws(':', 'publication-status', task_id, snapshot_id, proposal_id)
FROM documentation_publication WHERE status <> 'PREPARING'
UNION ALL
SELECT organization_id, requested_by, 'JIRA_COMMENT_REQUESTED', delivery_id::text, delivery_kind, requested_at,
    concat_ws(':', 'comment-request', task_id, delivery_kind, delivery_id)
FROM jira_result_comment
UNION ALL
SELECT organization_id, requested_by, 'JIRA_COMMENT_RESULT', delivery_id::text, status, finished_at,
    concat_ws(':', 'comment-result', task_id, delivery_kind, delivery_id)
FROM jira_result_comment WHERE finished_at IS NOT NULL
UNION ALL
SELECT organization_id, requested_by, 'ARTIFACT_REVIEW_REQUESTED', id::text, 'PENDING', requested_at,
    concat_ws(':', 'artifact-review-request', task_id, id)
FROM artifact_review
UNION ALL
SELECT organization_id, decided_by, 'ARTIFACT_REVIEW_DECIDED', id::text, status, decided_at,
    concat_ws(':', 'artifact-review-decision', task_id, id)
FROM artifact_review WHERE decided_at IS NOT NULL;
