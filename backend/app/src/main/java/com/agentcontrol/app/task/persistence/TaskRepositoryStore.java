package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TaskRepositoryStore {
    private final JdbcTemplate db;

    TaskRepositoryStore(JdbcTemplate db) {
        this.db = db;
    }

    public List<RepositoryReference> list(UUID organizationId, Scope scope) {
        return db.query("""
                SELECT id, name FROM organization_configuration
                WHERE organization_id = ? AND kind = 'repositories'
                ORDER BY id IS DISTINCT FROM ?, id IS DISTINCT FROM ?, name, id
                """, (row, index) -> new RepositoryReference(
                        row.getObject("id", UUID.class), row.getString("name")),
                organizationId, scope.repositoryId(), scope.mappedRepositoryId());
    }

    public Optional<String> lockRepositoryName(UUID organizationId, UUID repositoryId) {
        return db.queryForList("""
                SELECT name FROM organization_configuration
                WHERE organization_id = ? AND kind = 'repositories' AND id = ? FOR SHARE
                """, String.class, organizationId, repositoryId).stream().findFirst();
    }

    public boolean hasConflictingStandards(UUID organizationId, UUID taskId, UUID repositoryId) {
        return Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM task_engineering_standard s JOIN engineering_standard_revision r
                        ON (s.organization_id, s.standard_id, s.version) = (r.organization_id, r.standard_id, r.version)
                    WHERE s.organization_id = ? AND s.task_id = ?
                        AND r.repository_id IS NOT NULL AND r.repository_id <> ?
                )
                """, Boolean.class, organizationId, taskId, repositoryId));
    }

    public void select(UUID organizationId, UUID taskId, UUID repositoryId, String name) {
        db.update("""
                UPDATE engineering_task SET repository_id = ?, repository_name = ?
                WHERE organization_id = ? AND id = ?
                """, repositoryId, name, organizationId, taskId);
    }

    public Optional<Scope> scope(UUID organizationId, UUID taskId, boolean lock) {
        return db.query("""
                SELECT t.status, t.repository_id, m.repository_id AS mapped_repository_id,
                       concat_ws(E'\\n', t.issue_summary, t.issue_description) AS context
                FROM engineering_task t
                JOIN jira_issue_inbox i ON (i.organization_id, i.issue_id) = (t.organization_id, t.jira_issue_id)
                LEFT JOIN jira_repository_mapping m ON (m.organization_id, m.project_key) = (i.organization_id, i.project_key)
                WHERE t.organization_id = ? AND t.id = ? AND t.mode = 'JIRA'
                """ + (lock ? " FOR UPDATE OF t" : ""),
                (row, index) -> new Scope(row.getString("status"),
                        row.getObject("repository_id", UUID.class), row.getObject("mapped_repository_id", UUID.class),
                        row.getString("context")), organizationId, taskId).stream().findFirst();
    }

    public record RepositoryReference(UUID id, String name) {}
    public record Scope(String status, UUID repositoryId, UUID mappedRepositoryId, String context) {}
}
