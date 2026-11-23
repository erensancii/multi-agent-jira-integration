package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

interface TaskExecutionJpaRepository extends JpaRepository<TaskExecutionEntity, TaskExecutionEntity.Key> {
    @Query(value = """
            SELECT id, provider, status, artifact_sha256, fixture_passed, duration_ms, recorded_at, isolation_mode,
                fixture_checks, runtime_failed
            FROM task_execution WHERE organization_id = :organizationId AND task_id = :taskId
            ORDER BY recorded_at DESC, id DESC LIMIT 50
            """, nativeQuery = true)
    List<Map<String, Object>> recent(UUID organizationId, UUID taskId);

    @Query(value = """
            SELECT execution_id, stage, agent_id, agent_name, passed FROM task_execution_review
            WHERE organization_id = :organizationId AND task_id = :taskId ORDER BY sequence
            """, nativeQuery = true)
    List<Map<String, Object>> reviews(UUID organizationId, UUID taskId);

    @Modifying
    @Query(value = """
            INSERT INTO task_execution
                (organization_id, task_id, id, provider, status, artifact_sha256, fixture_passed,
                 duration_ms, isolation_mode, fixture_checks, runtime_failed)
            VALUES (:organizationId, :taskId, :executionId, 'MOCK', :status, :artifactHash, :fixturePassed,
                    :durationMs, :isolation, :checks, :runtimeFailed)
            """, nativeQuery = true)
    void recordExecution(UUID organizationId, UUID taskId, UUID executionId, String status, String artifactHash,
                         boolean fixturePassed, long durationMs, String isolation, String checks, boolean runtimeFailed);

    @Modifying
    @Query(value = """
            INSERT INTO task_execution_review
                (organization_id, task_id, execution_id, stage, sequence, agent_id, agent_name, passed)
            VALUES (:organizationId, :taskId, :executionId, :stage, :sequence, :agentId, :agentName, :passed)
            """, nativeQuery = true)
    void recordReview(UUID organizationId, UUID taskId, UUID executionId, String stage, int sequence,
                      UUID agentId, String agentName, boolean passed);
}
