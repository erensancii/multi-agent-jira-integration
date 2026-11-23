ALTER TABLE jira_code_proposal_job
    ADD COLUMN failure_reason text CHECK (failure_reason IN
        ('PERMISSION_DENIED', 'QUOTA_EXHAUSTED', 'TASK_NOT_ELIGIBLE', 'UPSTREAM_ERROR', 'TEMPORARILY_UNAVAILABLE', 'INTERNAL_ERROR')),
    ADD CHECK (failure_reason IS NULL OR status = 'FAILED');
