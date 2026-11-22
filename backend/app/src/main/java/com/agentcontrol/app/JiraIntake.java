package com.agentcontrol.app;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class JiraIntake {
    private final JdbcTemplate db;

    JiraIntake(JdbcTemplate db) {
        this.db = db;
    }

    @Transactional
    public void receive(UUID organizationId, String issueId, String issueKey, String projectKey, String event,
                        UUID cloudId) {
        lockOrganization(organizationId);
        db.update("""
                INSERT INTO jira_issue_inbox
                    (organization_id, issue_id, issue_key, project_key, jira_event, source_cloud_id)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (organization_id, issue_id) DO NOTHING
                """, organizationId, issueId, issueKey, projectKey, event, cloudId);
        enqueue(organizationId, projectKey);
    }

    List<Map<String, Object>> mappings(UUID organizationId) {
        return db.queryForList("""
                SELECT m.project_key, m.repository_id, r.name AS repository_name
                FROM jira_repository_mapping m
                JOIN organization_configuration r ON (r.organization_id, r.kind, r.id) =
                    (m.organization_id, m.repository_kind, m.repository_id)
                WHERE m.organization_id = ? ORDER BY m.project_key
                """, organizationId);
    }

    @Transactional
    public Map<String, Object> mapProject(UUID organizationId, String projectKey, UUID repositoryId) {
        lockOrganization(organizationId);
        int mapped = db.update("""
                INSERT INTO jira_repository_mapping (organization_id, project_key, repository_id)
                SELECT organization_id, ?, id FROM organization_configuration
                WHERE organization_id = ? AND kind = 'repositories' AND id = ?
                ON CONFLICT (organization_id, project_key)
                DO UPDATE SET repository_id = EXCLUDED.repository_id
                """, projectKey, organizationId, repositoryId);
        if (mapped == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository not found");
        }
        int queued = enqueue(organizationId, projectKey);
        return Map.of("projectKey", projectKey, "repositoryId", repositoryId, "queuedTasks", queued);
    }

    @Transactional
    public void removeMapping(UUID organizationId, String projectKey) {
        lockOrganization(organizationId);
        if (db.update("DELETE FROM jira_repository_mapping WHERE organization_id = ? AND project_key = ?",
                organizationId, projectKey) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Project mapping not found");
        }
    }

    private int enqueue(UUID organizationId, String projectKey) {
        return db.update("""
                WITH queued AS (
                INSERT INTO engineering_task
                    (organization_id, id, issue_key, mode, status, jira_issue_id, repository_id, repository_name)
                SELECT i.organization_id, gen_random_uuid(), i.issue_key, 'JIRA', 'QUEUED', i.issue_id, r.id, r.name
                FROM jira_issue_inbox i
                JOIN jira_repository_mapping m ON (m.organization_id, m.project_key) =
                    (i.organization_id, i.project_key)
                JOIN organization_configuration r ON (r.organization_id, r.kind, r.id) =
                    (m.organization_id, m.repository_kind, m.repository_id)
                WHERE i.organization_id = ? AND i.project_key = ?
                    AND NOT EXISTS (SELECT 1 FROM engineering_task t
                        WHERE t.organization_id = i.organization_id AND t.jira_issue_id = i.issue_id AND t.retry_of IS NULL)
                ON CONFLICT (organization_id, jira_issue_id) WHERE retry_of IS NULL DO NOTHING
                RETURNING organization_id, id, created_at
                )
                INSERT INTO task_state_event (organization_id, task_id, sequence, status, occurred_at)
                SELECT organization_id, id, 1, 'QUEUED', created_at FROM queued
                """, organizationId, projectKey);
    }

    // Serialize intake and mapping changes within the tenant so neither can miss the other's insert.
    private void lockOrganization(UUID organizationId) {
        if (db.queryForList("SELECT id FROM organization WHERE id = ? FOR NO KEY UPDATE",
                UUID.class, organizationId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Organization not found");
        }
    }
}
