ALTER TABLE jira_code_proposal_job
    DROP CONSTRAINT jira_code_proposal_job_failure_reason_check;

ALTER TABLE jira_code_proposal_job
    ADD CONSTRAINT jira_code_proposal_job_failure_reason_check
    CHECK (failure_reason IN ('PERMISSION_DENIED', 'QUOTA_EXHAUSTED', 'TASK_NOT_ELIGIBLE',
        'UPSTREAM_ERROR', 'TEMPORARILY_UNAVAILABLE', 'INTERNAL_ERROR', 'WORKER_INTERRUPTED'));
