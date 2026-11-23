package com.agentcontrol.app;

import com.agentcontrol.app.task.persistence.TaskExecutionWrites;
import com.agentcontrol.core.AgentRuntime;
import com.agentcontrol.core.ExecutionArtifact;
import com.agentcontrol.core.MockAgent;
import com.agentcontrol.core.MockTaskOutcome;
import com.agentcontrol.core.MockTaskOutcome.ReviewStage;
import com.agentcontrol.core.PolicyDecision;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;


public class FixtureExecution {
    private final TaskExecutionWrites writes;
    private final AgentRuntime runtime;
    private final IsolationMode isolation;

    FixtureExecution(TaskExecutionWrites writes, IsolationMode isolation) {
        this(writes, isolation, isolation == IsolationMode.DOCKER ? new DockerFixtureRuntime() : new MockAgent());
    }

    FixtureExecution(TaskExecutionWrites writes, IsolationMode isolation, AgentRuntime runtime) {
        this.writes = writes;
        this.isolation = isolation;
        this.runtime = runtime;
    }


    public Run run(boolean allowed, PolicyDecision decision) {
        return run(allowed, decision, Map.of());
    }

    Run run(boolean allowed, PolicyDecision decision, Map<ReviewStage, Reviewer> reviewers) {
        var reviews = new ArrayList<Review>();
        long start = System.nanoTime();
        MockTaskOutcome outcome;
        try {
            outcome = MockTaskOutcome.evaluate(allowed, decision, runtime, (stage, content) -> {
                var reviewer = reviewers.get(stage);
                if (reviewer == null) return stage.passes(content);

                boolean passed = reviewer.review(stage, content);
                reviews.add(new Review(stage, reviewer, passed));
                return passed;
            });
        } catch (DockerFixtureRuntime.SandboxFailure failure) {
            outcome = new MockTaskOutcome(MockTaskOutcome.Status.FAILED, decision, null);
        }
        long duration = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        var artifact = outcome.result() == null ? null : ExecutionArtifact.fromDiff(outcome.result().diff());
        return new Run(outcome, artifact, duration, List.copyOf(reviews));
    }

    public void record(UUID organizationId, UUID taskId, Run run) {
        var outcome = run.outcome();
        if (outcome.status() == MockTaskOutcome.Status.BLOCKED) {
            return;
        }
        var result = outcome.result();
        UUID executionId = UUID.randomUUID();
        writes.recordExecution(organizationId, taskId, executionId, outcome.status().name(),
                run.artifact() == null ? null : run.artifact().sha256(),
                result != null && result.fixturePassed(), run.durationMs(), isolation.name(),
                result == null ? null : result.checks().name(), result == null);
        for (var review : run.reviews()) {
            writes.recordReview(organizationId, taskId, executionId, review.stage().name(), review.stage().ordinal() + 1,
                    review.reviewer().id(), review.reviewer().name(), review.passed());
        }
    }


    enum IsolationMode { IN_PROCESS, DOCKER }

    record Reviewer(UUID id, String name, ReviewStage role) {
        boolean review(ReviewStage stage, String content) {
            if (stage != role) throw new IllegalArgumentException("Reviewer role does not match stage");
            return role.passes(content);
        }
    }

    record Review(ReviewStage stage, Reviewer reviewer, boolean passed) {}
    public record Run(MockTaskOutcome outcome, ExecutionArtifact artifact, long durationMs, List<Review> reviews) {}
}
