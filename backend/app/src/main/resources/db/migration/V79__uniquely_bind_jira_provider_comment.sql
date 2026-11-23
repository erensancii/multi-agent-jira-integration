CREATE UNIQUE INDEX jira_result_comment_provider_identity
    ON jira_result_comment (cloud_id, provider_comment_id)
    WHERE provider_comment_id IS NOT NULL;
