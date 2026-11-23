ALTER TABLE jira_code_proposal_job DROP CONSTRAINT jira_code_proposal_job_status_check;
ALTER TABLE jira_code_proposal_job ADD CONSTRAINT jira_code_proposal_job_status_check
    CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED', 'CANCELLED'));
