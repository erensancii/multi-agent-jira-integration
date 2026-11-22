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
class JiraTaskAssignment {
    private final JdbcTemplate db;
    private final OrganizationAudit audit;

    JiraTaskAssignment(JdbcTemplate db, OrganizationAudit audit) {
        this.db = db;
        this.audit = audit;
    }

    List<Map<String, Object>> grants(UUID organizationId) {
        return db.queryForList("""
                SELECT repository_id, agent_id, read_source, run_fixture FROM repository_agent_grant
                WHERE organization_id = ? ORDER BY repository_id, agent_id
                """, organizationId);
    }

    void grant(UUID organizationId, UUID repositoryId, UUID agentId) {
        int available = db.queryForObject("""
                WITH eligible AS (
                    SELECT r.organization_id, r.id AS repository_id, a.id AS agent_id
                    FROM organization_configuration r
                    JOIN organization_configuration a ON a.organization_id = r.organization_id
                    WHERE r.organization_id = ? AND r.kind = 'repositories' AND r.id = ?
                        AND a.kind = 'agents' AND a.id = ? AND a.value = 'MOCK'
                    FOR KEY SHARE OF r, a
                ), inserted AS (
                    INSERT INTO repository_agent_grant (organization_id, repository_id, agent_id)
                    SELECT organization_id, repository_id, agent_id FROM eligible
                    ON CONFLICT DO NOTHING
                )
                SELECT count(*) FROM eligible
                """, Integer.class, organizationId, repositoryId, agentId);
        if (available == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository or mock agent not found");
        }
    }

    void updateGrant(UUID organizationId, UUID repositoryId, UUID agentId, boolean readSource, boolean runFixture) {
        if (db.update("""
                UPDATE repository_agent_grant SET read_source = ?, run_fixture = ?
                WHERE organization_id = ? AND repository_id = ? AND agent_id = ?
                """, readSource, runFixture, organizationId, repositoryId, agentId) == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Repository agent grant not found");
        }
    }

    void revoke(UUID organizationId, UUID repositoryId, UUID agentId) {
        db.update("""
                DELETE FROM repository_agent_grant WHERE organization_id = ? AND repository_id = ? AND agent_id = ?
                """, organizationId, repositoryId, agentId);
    }

    @Transactional
    public void assignNext() {
        var available = db.query("""
                SELECT t.organization_id, t.id FROM engineering_task t
                WHERE t.mode = 'JIRA' AND t.status = 'QUEUED' AND EXISTS (
                    SELECT 1 FROM repository_agent_grant g
                    WHERE g.organization_id = t.organization_id AND g.repository_id = t.repository_id
                        AND g.read_source AND g.run_fixture
                )
                ORDER BY t.created_at, t.id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new QueuedTask(row.getObject("organization_id", UUID.class),
                row.getObject("id", UUID.class))).stream().findFirst();
        available.ifPresent(task -> assign(task.organizationId(), task.taskId()));
    }

    @Transactional
    public Map<String, Object> assign(UUID organizationId, UUID taskId) {
        var task = lockTask(organizationId, taskId);
        if ("CANCELLED".equals(task.get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled tasks cannot be assigned");
        }
        if (!"QUEUED".equals(task.get("status"))) {
            return assignment(task.get("status"), task.get("agent_id"), task.get("agent_name"));
        }

        var agent = db.queryForList("""
                SELECT a.id, a.name FROM repository_agent_grant g
                JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                    (g.organization_id, g.agent_kind, g.agent_id)
                WHERE g.organization_id = ? AND g.repository_id = ? AND a.value = 'MOCK'
                    AND g.read_source AND g.run_fixture
                ORDER BY a.name, a.id LIMIT 1
                FOR SHARE OF g, a
                """, organizationId, task.get("repository_id")).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Grant a mock agent source-read and fixture-run permissions before assigning the task"));
        db.update("""
                UPDATE engineering_task SET status = 'ASSIGNED', agent_id = ?, agent_name = ?
                WHERE organization_id = ? AND id = ?
                """, agent.get("id"), agent.get("name"), organizationId, taskId);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, 2, 'ASSIGNED')
                """, organizationId, taskId);
        return assignment("ASSIGNED", agent.get("id"), agent.get("name"));
    }

    @Transactional
    public void cancel(UUID organizationId, UUID taskId) {
        String status = (String) lockTask(organizationId, taskId).get("status");
        if ("CANCELLED".equals(status)) return;
        if (!"QUEUED".equals(status) && !"ASSIGNED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only queued or assigned tasks can be cancelled");
        }
        db.update("""
                UPDATE engineering_task SET status = 'CANCELLED' WHERE organization_id = ? AND id = ?
                """, organizationId, taskId);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, ?, 'CANCELLED')
                """, organizationId, taskId, "QUEUED".equals(status) ? 2 : 3);
    }

    @Transactional
    public Map<String, Object> retry(UUID organizationId, UUID taskId, String actor) {
        String status = (String) lockTask(organizationId, taskId).get("status");
        if (!"FAILED".equals(status) && !"BLOCKED".equals(status)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only failed or blocked Jira tasks can be retried");
        }
        var existing = db.queryForList("""
                SELECT id, status, retry_of FROM engineering_task WHERE organization_id = ? AND retry_of = ?
                """, organizationId, taskId);
        if (!existing.isEmpty()) return existing.getFirst();

        UUID next = UUID.randomUUID();
        db.update("""
                WITH queued AS (
                    INSERT INTO engineering_task (organization_id, id, issue_key, mode, status, jira_issue_id,
                        repository_id, repository_name, retry_of)
                    SELECT organization_id, ?, issue_key, 'JIRA', 'QUEUED', jira_issue_id,
                        repository_id, repository_name, id
                    FROM engineering_task WHERE organization_id = ? AND id = ?
                    RETURNING organization_id, id, created_at
                )
                INSERT INTO task_state_event (organization_id, task_id, sequence, status, occurred_at)
                SELECT organization_id, id, 1, 'QUEUED', created_at FROM queued
                """, next, organizationId, taskId);
        audit.record(organizationId, actor, "TASK_RETRY_REQUESTED", next.toString(), taskId.toString());
        return Map.of("id", next, "status", "QUEUED", "retry_of", taskId);
    }

    private Map<String, Object> lockTask(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT status, repository_id, agent_id, agent_name FROM engineering_task
                WHERE organization_id = ? AND id = ? AND mode = 'JIRA' FOR UPDATE
                """, organizationId, taskId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira task not found"));
    }

    List<Map<String, Object>> events(UUID organizationId, UUID taskId) {
        if (db.queryForList("SELECT id FROM engineering_task WHERE organization_id = ? AND id = ?",
                UUID.class, organizationId, taskId).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Task not found");
        }
        return db.queryForList("""
                SELECT sequence, status, occurred_at FROM task_state_event
                WHERE organization_id = ? AND task_id = ? ORDER BY sequence
                """, organizationId, taskId);
    }

    private static Map<String, Object> assignment(Object status, Object agentId, Object agentName) {
        return Map.of("status", status, "agentId", agentId, "agentName", agentName);
    }

    private record QueuedTask(UUID organizationId, UUID taskId) {}
}
