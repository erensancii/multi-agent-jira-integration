package com.agentcontrol.app.task.persistence;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface EngineeringTaskJpaRepository extends JpaRepository<EngineeringTaskEntity, EngineeringTaskEntity.Key> {
    @Modifying
    @Query(value = """
            INSERT INTO engineering_task
                (organization_id, id, issue_key, mode, status, decision, diff, fixture_passed, agent_id, agent_name,
                 evaluated_policy_id, evaluated_policy_version, artifact_sha256)
            VALUES (:organizationId, :id, 'DEMO-1', 'MOCK', :status, :decision, :diff, :fixturePassed,
                    :agentId, :agentName, :policyId, :policyVersion, :artifactSha256)
            """, nativeQuery = true)
    void recordDemo(UUID organizationId, UUID id, String status, String decision, String diff, Boolean fixturePassed,
                    UUID agentId, String agentName, UUID policyId, Integer policyVersion, String artifactSha256);

    @Query(value = """
                WITH jira_tasks AS (
                    SELECT organization_id, id, status, retry_of FROM engineering_task
                    WHERE organization_id = :organizationId AND mode = 'JIRA'
                )
                SELECT count(*) FILTER (WHERE status = 'COMPLETED') AS completed,
                       count(*) FILTER (WHERE status = 'ASSIGNED') AS assigned,
                       count(*) FILTER (WHERE status = 'QUEUED') AS queued,
                       count(*) FILTER (WHERE status IN ('BLOCKED', 'FAILED')) AS needs_attention,
                       count(*) FILTER (WHERE status = 'CANCELLED') AS cancelled,
                       count(*) FILTER (WHERE retry_of IS NOT NULL) AS retries,
                       (SELECT COALESCE(sum(e.duration_ms), 0)
                        FROM task_execution e JOIN jira_tasks t ON (e.organization_id, e.task_id) = (t.organization_id, t.id))
                        AS recorded_execution_ms
                FROM jira_tasks
                """, nativeQuery = true)
    Map<String, Object> overview(java.util.UUID organizationId);

    @Query(value = """
                SELECT id, issue_key, mode, status, decision, diff, fixture_passed, created_at, priority_rank,
                       issue_summary, issue_description,
                       agent_id, agent_name, jira_issue_id, repository_id, repository_name, execution_provider,
                       evaluated_policy_id, evaluated_policy_version, artifact_sha256, retry_of,
                       handoff_policy_id, handoff_policy_version, handoff_missing_roles,
                       readiness_block_reason, readiness_policy_id, readiness_policy_version,
                       attempt_number, (mode = 'JIRA' AND attempt_number >= :maxAttempts) AS retry_limit_reached,
                       (SELECT string_agg(e.criterion_number || ':' || e.result, ',')
                           FROM task_acceptance_evidence e WHERE e.organization_id = t.organization_id
                               AND e.task_id = t.id AND e.artifact_sha256 = t.artifact_sha256) AS evidence_statuses,
                       EXISTS (SELECT 1 FROM engineering_task child
                           WHERE child.organization_id = t.organization_id AND child.retry_of = t.id) AS has_retry
                FROM engineering_task t WHERE organization_id = :organizationId
                    AND (CAST(:taskId AS uuid) IS NULL OR id = :taskId)
                    AND (CAST(:mode AS text) IS NULL OR mode = :mode)
                    AND (CAST(:status AS text) IS NULL OR status = :status)
                    AND (strpos(lower(issue_key), lower(:term)) > 0
                        OR strpos(lower(COALESCE(issue_summary, '')), lower(:term)) > 0)
                ORDER BY created_at DESC, id DESC LIMIT 50
                """, nativeQuery = true)
    List<Map<String, Object>> list(java.util.UUID organizationId, java.util.UUID taskId, String mode, String status,
                                   String term, int maxAttempts);
}
