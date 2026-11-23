package com.agentcontrol.app.task.persistence;

import java.util.UUID;
import org.springframework.stereotype.Repository;

@Repository
public class TaskExecutionWrites {
    private final TaskExecutionJpaRepository repository;

    TaskExecutionWrites(TaskExecutionJpaRepository repository) {
        this.repository = repository;
    }

    public void recordExecution(UUID organizationId, UUID taskId, UUID executionId, String status, String artifactHash,
                                boolean fixturePassed, long durationMs, String isolation, String checks, boolean runtimeFailed) {
        repository.recordExecution(organizationId, taskId, executionId, status, artifactHash, fixturePassed,
                durationMs, isolation, checks, runtimeFailed);
    }

    public void recordReview(UUID organizationId, UUID taskId, UUID executionId, String stage, int sequence,
                             UUID agentId, String agentName, boolean passed) {
        repository.recordReview(organizationId, taskId, executionId, stage, sequence, agentId, agentName, passed);
    }
}
