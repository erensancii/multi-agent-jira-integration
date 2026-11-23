package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAudit;

import com.agentcontrol.core.MockTaskOutcome.ReviewStage;
import com.agentcontrol.core.PolicyDecision;
import com.agentcontrol.core.TaskReadiness;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class MockTaskExecution {
    private final JdbcTemplate db;
    private final MockPolicies policies;
    private final FixtureExecution fixture;
    private final OrganizationAudit audit;

    MockTaskExecution(JdbcTemplate db, MockPolicies policies, FixtureExecution fixture, OrganizationAudit audit) {
        this.db = db;
        this.policies = policies;
        this.fixture = fixture;
        this.audit = audit;
    }

    @Transactional
    public void completeNext() {
        var next = db.query("""
                SELECT organization_id, id, agent_id, repository_id, issue_summary, issue_description FROM engineering_task t
                WHERE mode = 'JIRA' AND status = 'ASSIGNED' AND %s
                ORDER BY priority_rank, created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """.formatted(MockPolicies.JIRA_EXECUTION_NOT_PAUSED), (row, index) -> new Claim(row.getObject("organization_id", UUID.class),
                row.getObject("id", UUID.class), row.getObject("agent_id", UUID.class),
                row.getObject("repository_id", UUID.class), row.getString("issue_summary"),
                row.getString("issue_description"))).stream().findFirst();
        if (next.isEmpty()) {
            return;
        }
        Claim task = next.get();
        if (policies.jiraExecutionPaused(task.organizationId())) return;
        boolean repositoryAllowed = !db.queryForList("""
                SELECT a.id FROM repository_agent_grant g
                JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                    (g.organization_id, g.agent_kind, g.agent_id)
                WHERE g.organization_id = ? AND g.repository_id = ? AND g.agent_id = ? AND a.value = 'MOCK'
                    AND g.read_source AND g.run_fixture AND a.agent_role = 'DEVELOPER'
                FOR SHARE OF g, a
                """, UUID.class, task.organizationId(), task.repositoryId(), task.agentId()).isEmpty();

        var policy = policies.evaluate(task.organizationId());
        boolean eligible = repositoryAllowed && policy.decision() == PolicyDecision.ALLOW;
        var readinessPolicy = eligible ? policies.readinessGate(task.organizationId()).orElse(null) : null;
        var readinessStatus = readinessPolicy == null ? TaskReadiness.Status.READY
                : TaskReadiness.analyze(task.summary(), task.description()).status();
        boolean readinessBlocked = readinessStatus != TaskReadiness.Status.READY;
        var handoffPolicy = eligible && !readinessBlocked
                ? policies.reviewHandoff(task.organizationId()).orElse(null) : null;
        var reviewers = handoffPolicy != null ? reviewers(task) : Map.<ReviewStage, FixtureExecution.Reviewer>of();
        String missingRoles = handoffPolicy == null ? "" : Arrays.stream(ReviewStage.values())
                .filter(stage -> !reviewers.containsKey(stage)).map(Enum::name).collect(Collectors.joining(","));
        var run = fixture.run(repositoryAllowed && !readinessBlocked && missingRoles.isEmpty(), policy.decision(), reviewers);
        var outcome = run.outcome();
        var result = outcome.result();
        var artifact = run.artifact();
        db.update("""
                UPDATE engineering_task SET status = ?, decision = ?, diff = ?, fixture_passed = ?,
                    execution_provider = 'MOCK', evaluated_policy_id = ?, evaluated_policy_version = ?,
                    artifact_sha256 = ?, handoff_policy_id = ?, handoff_policy_version = ?, handoff_missing_roles = ?,
                    readiness_block_reason = ?, readiness_policy_id = ?, readiness_policy_version = ?
                WHERE organization_id = ? AND id = ?
                """, outcome.status().name(), outcome.decision().name(), artifact == null ? null : artifact.content(),
                result == null ? null : result.fixturePassed(), policy.policyId(), policy.version(),
                artifact == null ? null : artifact.sha256(), handoffPolicy == null ? null : handoffPolicy.id(),
                handoffPolicy == null ? null : handoffPolicy.version(), missingRoles.isEmpty() ? null : missingRoles,
                readinessBlocked ? readinessStatus.name() : null,
                readinessBlocked ? readinessPolicy.id() : null, readinessBlocked ? readinessPolicy.version() : null,
                task.organizationId(), task.taskId());
        fixture.record(task.organizationId(), task.taskId(), run);
        db.update("""
                INSERT INTO task_state_event (organization_id, task_id, sequence, status)
                VALUES (?, ?, 3, ?)
                """, task.organizationId(), task.taskId(), outcome.status().name());
        String auditOutcome = readinessBlocked ? "BLOCKED_" + readinessStatus.name()
                : missingRoles.isEmpty() ? outcome.status().name() : "BLOCKED_MISSING_REVIEW_AGENTS";
        audit.record(task.organizationId(), MockWorker.AUDIT_ACTOR, "TASK_EXECUTION_FINISHED",
                task.taskId().toString(), auditOutcome);
    }

    private Map<ReviewStage, FixtureExecution.Reviewer> reviewers(Claim task) {
        var reviewers = new EnumMap<ReviewStage, FixtureExecution.Reviewer>(ReviewStage.class);
        for (var stage : ReviewStage.values()) {
            db.query("""
                    SELECT a.id, a.name FROM repository_agent_grant g
                    JOIN organization_configuration a ON (a.organization_id, a.kind, a.id) =
                        (g.organization_id, g.agent_kind, g.agent_id)
                    WHERE g.organization_id = ? AND g.repository_id = ? AND a.agent_role = ?
                        AND a.value = 'MOCK' AND a.agent_active AND g.read_source AND g.run_fixture
                    ORDER BY a.name, a.id LIMIT 1 FOR SHARE OF g, a
                    """, (row, index) -> new FixtureExecution.Reviewer(row.getObject("id", UUID.class),
                    row.getString("name"), stage), task.organizationId(), task.repositoryId(), stage.name())
                    .stream().findFirst().ifPresent(reviewer -> reviewers.put(stage, reviewer));
        }
        return reviewers;
    }


    private record Claim(UUID organizationId, UUID taskId, UUID agentId, UUID repositoryId,
                         String summary, String description) {}
}
