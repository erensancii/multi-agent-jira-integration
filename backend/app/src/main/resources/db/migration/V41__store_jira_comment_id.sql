ALTER TABLE jira_result_comment ADD COLUMN provider_comment_id varchar(64)
    CHECK (provider_comment_id IS NULL OR (status = 'POSTED' AND provider_comment_id ~ '^[0-9]{1,64}$'));
