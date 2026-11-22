package com.agentcontrol.app;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MockTaskExecution {
    private final JdbcTemplate db;
    private final MockPolicies policies;
    private final FixtureExecution fixture;

    MockTaskExecution(JdbcTemplate db, MockPolicies policies, FixtureExecution fixture) {
        this.db = db;
        this.policies = policies;
        this.fixture = fixture;
    }

    @Transactional
    public void completeNext() {
        var next = db.query("""
                SELECT organization_id, id, agent_id, repository_id FROM engineering_task
                WHERE mode = 'JIRA' AND status = 'ASSIGNED'
                ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new Claim(row.getObject("organization_id", UUID.class),
                row.getObject("id", UUID.class), row.getObject("agent_id", UUID.class),
                row.getObject("repository_id", UUID.class))).stream().findFirst();
        if (next.isEmpty()) {
            return;
        }
        Claim task = next.get();
        boolean repositoryAllowed = !db.queryForList("""
                SELECT a.id FROM repository_agent_grant g
                JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                    (g.organization_id, g.agent_kind, g.agent_id)
                WHERE g.organization_id = ? AND g.repository_id = ? AND g.agent_id = ? AND a.value = 'MOCK'
                    AND g.read_source AND g.run_fixture
                FOR SHARE OF g, a
                """, UUID.class, task.organizationId(), task.repositoryId(), task.agentId()).isEmpty();

        var policy = policies.evaluate(task.organizationId());
        var run = fixture.run(repositoryAllowed, policy.decision());
        var outcome = run.outcome();
        var result = outcome.result();
        var artifact = run.artifact();
        db.update("""
                UPDATE engineering_task SET status = ?, decision = ?, diff = ?, fixture_passed = ?,
                    execution_provider = 'MOCK', evaluated_policy_id = ?, evaluated_policy_version = ?,
                    artifact_sha256 = ?
                WHERE organization_id = ? AND id = ?
                """, outcome.status().name(), outcome.decision().name(), artifact == null ? null : artifact.content(),
                result == null ? null : result.fixturePassed(), policy.policyId(), policy.version(),
                artifact == null ? null : artifact.sha256(), task.organizationId(), task.taskId());
        fixture.record(task.organizationId(), task.taskId(), run);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, 3, ?)
                """, task.organizationId(), task.taskId(), outcome.status().name());
    }

    private record Claim(UUID organizationId, UUID taskId, UUID agentId, UUID repositoryId) {}
}
