package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TaskLifecycleStore {
    private final JdbcTemplate db;

    TaskLifecycleStore(JdbcTemplate db) {
        this.db = db;
    }

    private static final String AGENT_LOAD = """
            (SELECT count(*) FROM engineering_task active
             WHERE active.organization_id = a.organization_id AND active.agent_id = a.id
                 AND active.mode = 'JIRA' AND active.status = 'ASSIGNED')
            """;
    public Optional<QueuedTask> lockNext(String executionNotPaused) {
        return db.query("""
                SELECT t.organization_id, t.id FROM engineering_task t
                WHERE t.mode = 'JIRA' AND t.status = 'QUEUED' AND %s AND EXISTS (
                    SELECT 1 FROM repository_agent_grant g
                    JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                        (g.organization_id, g.agent_kind, g.agent_id)
                    WHERE g.organization_id = t.organization_id AND g.repository_id = t.repository_id
                        AND a.value = 'MOCK' AND a.agent_role = 'DEVELOPER' AND a.agent_active AND (a.max_active_tasks = 0 OR %s < a.max_active_tasks)
                        AND g.read_source AND g.run_fixture
                )
                ORDER BY t.priority_rank, t.created_at, t.id LIMIT 1 FOR UPDATE SKIP LOCKED
                """.formatted(executionNotPaused, AGENT_LOAD),
                (row, index) -> new QueuedTask(row.getObject("organization_id", UUID.class),
                        row.getObject("id", UUID.class))).stream().findFirst();
    }

    public void lockOrganization(UUID organizationId) {
        db.queryForObject("SELECT id FROM organization WHERE id = ? FOR NO KEY UPDATE", UUID.class, organizationId);
    }

    public Optional<AgentCandidate> selectAgent(UUID organizationId, UUID repositoryId, UUID requestedAgentId) {
        return db.query("""
                SELECT a.id, a.name FROM repository_agent_grant g
                JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                    (g.organization_id, g.agent_kind, g.agent_id)
                WHERE g.organization_id = ? AND g.repository_id = ? AND a.value = 'MOCK'
                    AND g.read_source AND g.run_fixture AND a.agent_active AND a.agent_role = 'DEVELOPER'
                    AND (CAST(? AS uuid) IS NULL OR a.id = ?)
                    AND (a.max_active_tasks = 0 OR %s < a.max_active_tasks)
                ORDER BY %s, a.name, a.id LIMIT 1
                FOR SHARE OF g, a
                """.formatted(AGENT_LOAD, AGENT_LOAD),
                (row, index) -> new AgentCandidate(row.getObject("id", UUID.class), row.getString("name")),
                organizationId, repositoryId, requestedAgentId, requestedAgentId).stream().findFirst();
    }

    public void assign(UUID organizationId, UUID taskId, AgentCandidate agent) {
        db.update("""
                UPDATE engineering_task SET status = 'ASSIGNED', agent_id = ?, agent_name = ?
                WHERE organization_id = ? AND id = ?
                """, agent.id(), agent.name(), organizationId, taskId);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, 2, 'ASSIGNED')
                """, organizationId, taskId);
    }

    public record QueuedTask(UUID organizationId, UUID taskId) {}

    public record AgentCandidate(UUID id, String name) {}

    public Optional<Map<String, Object>> lockJiraTask(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT status, repository_id, agent_id, agent_name, attempt_number FROM engineering_task
                WHERE organization_id = ? AND id = ? AND mode = 'JIRA' FOR UPDATE
                """, organizationId, taskId).stream().findFirst();
    }

    public void cancel(UUID organizationId, UUID taskId, int sequence) {
        db.update("""
                UPDATE engineering_task SET status = 'CANCELLED' WHERE organization_id = ? AND id = ?
                """, organizationId, taskId);
        db.update("""
                UPDATE jira_code_proposal_job SET status = 'CANCELLED', finished_at = now()
                WHERE organization_id = ? AND task_id = ? AND status IN ('QUEUED', 'RUNNING')
                """, organizationId, taskId);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, ?, 'CANCELLED')
                """, organizationId, taskId, sequence);
    }

    public Optional<Map<String, Object>> findRetry(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT id, status, retry_of, attempt_number FROM engineering_task WHERE organization_id = ? AND retry_of = ?
                """, organizationId, taskId).stream().findFirst();
    }

    public void enqueueRetry(UUID organizationId, UUID taskId, UUID next) {
        db.update("""
                WITH queued AS (
                    INSERT INTO engineering_task (organization_id, id, issue_key, mode, status, jira_issue_id,
                        repository_id, repository_name, retry_of, priority_rank, issue_summary, issue_description, attempt_number)
                    SELECT organization_id, ?, issue_key, 'JIRA', 'QUEUED', jira_issue_id,
                        repository_id, repository_name, id, priority_rank, issue_summary, issue_description, attempt_number + 1
                    FROM engineering_task WHERE organization_id = ? AND id = ?
                    RETURNING organization_id, id, created_at
                ), copied_standards AS (
                    INSERT INTO task_engineering_standard (organization_id, task_id, standard_id, version)
                    SELECT q.organization_id, q.id, s.standard_id, s.version FROM queued q
                    JOIN task_engineering_standard s ON s.organization_id = q.organization_id AND s.task_id = ?
                )
                INSERT INTO task_state_event (organization_id, task_id, sequence, status, occurred_at)
                SELECT organization_id, id, 1, 'QUEUED', created_at FROM queued
                """, next, organizationId, taskId, taskId);
    }

    public boolean exists(UUID organizationId, UUID taskId) {
        return !db.queryForList("SELECT id FROM engineering_task WHERE organization_id = ? AND id = ?",
                UUID.class, organizationId, taskId).isEmpty();
    }

    public List<Map<String, Object>> events(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT sequence, status, occurred_at FROM task_state_event
                WHERE organization_id = ? AND task_id = ? ORDER BY sequence
                """, organizationId, taskId);
    }
}