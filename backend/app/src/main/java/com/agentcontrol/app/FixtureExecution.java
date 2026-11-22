package com.agentcontrol.app;

import com.agentcontrol.core.AgentRuntime;
import com.agentcontrol.core.ExecutionArtifact;
import com.agentcontrol.core.MockAgent;
import com.agentcontrol.core.MockTaskOutcome;
import com.agentcontrol.core.PolicyDecision;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class FixtureExecution {
    private final JdbcTemplate db;
    private final AgentRuntime runtime;
    private final IsolationMode isolation;

    FixtureExecution(JdbcTemplate db, @Value("${agentcontrol.worker.fixture-isolation}") IsolationMode isolation) {
        this.db = db;
        this.isolation = isolation;
        this.runtime = isolation == IsolationMode.DOCKER ? new DockerFixtureRuntime() : new MockAgent();
    }

    Run run(boolean allowed, PolicyDecision decision) {
        long start = System.nanoTime();
        MockTaskOutcome outcome;
        try {
            outcome = MockTaskOutcome.evaluate(allowed, decision, runtime);
        } catch (DockerFixtureRuntime.SandboxFailure failure) {
            outcome = new MockTaskOutcome(MockTaskOutcome.Status.FAILED, decision, null);
        }
        long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        var artifact = outcome.result() == null ? null : ExecutionArtifact.fromDiff(outcome.result().diff());
        return new Run(outcome, artifact, duration);
    }

    void record(UUID organizationId, UUID taskId, Run run) {
        if (run.artifact() == null) {
            return;
        }
        db.update("""
                INSERT INTO task_execution
                    (organization_id, task_id, id, provider, status, artifact_sha256, fixture_passed, duration_ms, isolation_mode)
                VALUES (?, ?, ?, 'MOCK', ?, ?, ?, ?, ?)
                """, organizationId, taskId, UUID.randomUUID(), run.outcome().status().name(), run.artifact().sha256(),
                run.outcome().result().fixturePassed(), run.durationMs(), isolation.name());
    }

    List<Map<String, Object>> list(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT id, provider, status, artifact_sha256, fixture_passed, duration_ms, recorded_at, isolation_mode
                FROM task_execution WHERE organization_id = ? AND task_id = ?
                ORDER BY recorded_at DESC, id DESC LIMIT 50
                """, organizationId, taskId);
    }

    enum IsolationMode { IN_PROCESS, DOCKER }

    record Run(MockTaskOutcome outcome, ExecutionArtifact artifact, long durationMs) {}
}
