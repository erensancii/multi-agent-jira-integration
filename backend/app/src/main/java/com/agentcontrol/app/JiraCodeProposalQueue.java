package com.agentcontrol.app;

import com.agentcontrol.core.task.AutomaticProposalRecovery;
import com.agentcontrol.core.TaskReadiness;
import java.util.UUID;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
class JiraCodeProposalQueue {
    static final String AUDIT_ACTOR = "system:jira-code-proposal";
    private final JdbcTemplate db;

    private final TransactionTemplate transaction;

    JiraCodeProposalQueue(JdbcTemplate db, PlatformTransactionManager manager) {
        this.db = db;
        this.transaction = new TransactionTemplate(manager);
    }

    record Claim(UUID taskId, int attempt) {}

    Optional<Claim> claim(UUID organization, UUID repository, CodeSourceSnapshots.Provider provider) {
        return transaction.execute(status -> {
            var locked = db.queryForList("""
                    SELECT id FROM organization_configuration
                    WHERE organization_id = ? AND kind = 'repositories' AND id = ?
                    FOR NO KEY UPDATE
                    """, UUID.class, organization, repository);
            if (locked.isEmpty()) return Optional.empty();
            return claimAvailableJob(organization, repository, provider);
        });
    }

    private Optional<Claim> claimAvailableJob(UUID organization, UUID repository, CodeSourceSnapshots.Provider provider) {
        return db.query("""
                WITH next_job AS (
                    SELECT j.task_id FROM jira_code_proposal_job j JOIN engineering_task t
                        ON (t.organization_id, t.id) = (j.organization_id, j.task_id)
                    WHERE j.organization_id = ? AND t.repository_id = ? AND j.provider = ?
                        AND j.status = 'QUEUED' AND j.attempt_count < ? AND t.status = 'QUEUED'
                        AND j.queued_at <= now()
                        AND NOT EXISTS (
                            SELECT 1 FROM jira_code_proposal_job active JOIN engineering_task active_task
                                ON (active_task.organization_id, active_task.id) = (active.organization_id, active.task_id)
                            WHERE active.organization_id = j.organization_id AND active_task.repository_id = t.repository_id
                                AND active.status = 'RUNNING')
                        AND (SELECT count(DISTINCT p.name) FROM organization_configuration p
                            WHERE p.organization_id = j.organization_id AND p.kind = 'policies' AND p.value = 'ALLOW'
                                AND p.name IN ('AUTO_GENERATE_JIRA_CODE_PROPOSAL', 'READ_GITHUB_CODE_SOURCE',
                                    'GENERATE_' || j.provider || '_CODE_PROPOSAL')) = 3
                    ORDER BY t.priority_rank, j.queued_at, j.task_id LIMIT 1 FOR UPDATE OF t, j SKIP LOCKED
                )
                UPDATE jira_code_proposal_job j SET status = 'RUNNING', started_at = now(),
                    attempt_count = j.attempt_count + 1, model_request_reserved = false
                FROM next_job n WHERE j.organization_id = ? AND j.task_id = n.task_id
                RETURNING j.task_id, j.attempt_count
                """, (row, index) -> new Claim(row.getObject(1, UUID.class), row.getInt(2)),
                organization, repository, provider.name(), AutomaticProposalRecovery.MAX_ATTEMPTS, organization)
                .stream().findFirst();
    }

    int cancelIneligible(UUID organization, UUID repository) {
        return db.update("""
                UPDATE jira_code_proposal_job j SET status = 'CANCELLED', finished_at = now()
                FROM engineering_task t WHERE (t.organization_id, t.id) = (j.organization_id, j.task_id)
                    AND j.organization_id = ? AND t.repository_id = ? AND t.status <> 'QUEUED'
                    AND j.status = 'QUEUED'
                """, organization, repository);
    }

    boolean retryFailed(UUID organization, UUID task, UUID repository, CodeSourceSnapshots.Provider provider) {
        return db.update("""
                UPDATE jira_code_proposal_job j SET status = 'QUEUED', started_at = NULL, finished_at = NULL,
                    queued_at = now(), failure_reason = NULL
                FROM engineering_task t WHERE (t.organization_id, t.id) = (j.organization_id, j.task_id)
                    AND j.organization_id = ? AND j.task_id = ? AND t.repository_id = ? AND t.status = 'QUEUED'
                    AND j.provider = ? AND j.status = 'FAILED' AND j.attempt_count < ?
                    AND j.failure_reason IS DISTINCT FROM 'QUOTA_EXHAUSTED'
                    AND (j.failure_reason IS DISTINCT FROM ? OR j.model_request_reserved IS FALSE)
                """, organization, task, repository, provider.name(),
                AutomaticProposalRecovery.MAX_ATTEMPTS, AutomaticProposalRecovery.INTERRUPTED) == 1;
    }

    void fail(UUID organization, Claim claim, Failure reason) {
        db.update("""
                UPDATE jira_code_proposal_job j
                SET status = CASE WHEN t.status = 'QUEUED' THEN 'FAILED' ELSE 'CANCELLED' END,
                    failure_reason = CASE WHEN t.status = 'QUEUED' THEN ? ELSE NULL END, finished_at = now()
                FROM engineering_task t WHERE (t.organization_id, t.id) = (j.organization_id, j.task_id)
                    AND j.organization_id = ? AND j.task_id = ? AND j.status = 'RUNNING' AND j.attempt_count = ?
                """, reason.name(), organization, claim.taskId(), claim.attempt());
    }

    enum Failure {
        PERMISSION_DENIED, QUOTA_EXHAUSTED, TASK_NOT_ELIGIBLE, UPSTREAM_ERROR, TEMPORARILY_UNAVAILABLE, INTERNAL_ERROR;

        static Failure from(RuntimeException failure) {
            if (!(failure instanceof org.springframework.web.server.ResponseStatusException status)) return INTERNAL_ERROR;
            return switch (status.getStatusCode().value()) {
                case 403 -> PERMISSION_DENIED;
                case 429 -> QUOTA_EXHAUSTED;
                case 404, 409, 422 -> TASK_NOT_ELIGIBLE;
                case 502 -> UPSTREAM_ERROR;
                case 503 -> TEMPORARILY_UNAVAILABLE;
                default -> INTERNAL_ERROR;
            };
        }
    }

    int recoverSavedProposals(UUID organization, UUID repository) {
        return db.update("""
                WITH matches AS (
                    SELECT j.task_id, p.snapshot_id, p.id,
                           count(*) OVER (PARTITION BY j.task_id) AS matching_proposals
                    FROM jira_code_proposal_job j JOIN task_code_proposal p
                        ON (p.organization_id, p.task_id, p.provider) = (j.organization_id, j.task_id, j.provider)
                    JOIN task_code_source_snapshot s
                        ON (s.organization_id, s.task_id, s.id) = (p.organization_id, p.task_id, p.snapshot_id)
                    WHERE j.organization_id = ? AND s.repository_id = ?
                        AND j.status = 'RUNNING' AND j.started_at < now() - make_interval(secs => ?)
                        AND p.requested_by = ? AND p.created_at >= j.started_at
                )
                UPDATE jira_code_proposal_job j SET status = 'COMPLETED', finished_at = now(),
                    snapshot_id = m.snapshot_id, proposal_id = m.id
                FROM matches m WHERE j.organization_id = ? AND j.task_id = m.task_id
                    AND j.status = 'RUNNING' AND m.matching_proposals = 1
                """, organization, repository, AutomaticProposalRecovery.MAX_RUNNING_TIME.toSeconds(),
                AUDIT_ACTOR, organization);
    }

    int expireInterrupted(UUID organization, UUID repository) {
        return db.update("""
                WITH expired AS (
                    SELECT j.task_id, t.status = 'QUEUED' AS eligible,
                           (t.status = 'QUEUED' AND j.model_request_reserved IS FALSE
                               AND j.attempt_count < ?) AS retry
                    FROM jira_code_proposal_job j JOIN engineering_task t
                        ON (t.organization_id, t.id) = (j.organization_id, j.task_id)
                    WHERE j.organization_id = ? AND t.repository_id = ?
                        AND j.status = 'RUNNING' AND j.started_at < now() - make_interval(secs => ?)
                    FOR UPDATE OF j SKIP LOCKED
                )
                UPDATE jira_code_proposal_job j
                SET status = CASE WHEN e.retry THEN 'QUEUED' WHEN e.eligible THEN 'FAILED' ELSE 'CANCELLED' END,
                    failure_reason = CASE WHEN e.eligible AND NOT e.retry THEN ? ELSE NULL END,
                    started_at = CASE WHEN e.retry THEN NULL ELSE j.started_at END,
                    queued_at = CASE WHEN e.retry THEN now() + make_interval(secs => ?) ELSE j.queued_at END,
                    finished_at = CASE WHEN e.retry THEN NULL ELSE now() END
                FROM expired e WHERE j.organization_id = ? AND j.task_id = e.task_id
                """, AutomaticProposalRecovery.MAX_ATTEMPTS, organization, repository,
                AutomaticProposalRecovery.MAX_RUNNING_TIME.toSeconds(), AutomaticProposalRecovery.INTERRUPTED,
                AutomaticProposalRecovery.RETRY_DELAY.toSeconds(), organization);
    }

    int enqueue(UUID organization, UUID repository, CodeSourceSnapshots.Provider provider) {
        String providerPolicy = "GENERATE_" + provider.name() + "_CODE_PROPOSAL";
        var candidates = db.query("""
                SELECT t.id, t.issue_summary, t.issue_description
                FROM engineering_task t
                WHERE t.organization_id = ? AND t.repository_id = ? AND t.mode = 'JIRA' AND t.status = 'QUEUED'
                    AND t.retry_of IS NULL AND t.issue_summary IS NOT NULL AND t.issue_description IS NOT NULL
                    AND NOT EXISTS (SELECT 1 FROM jira_code_proposal_job j
                        WHERE (j.organization_id, j.task_id) = (t.organization_id, t.id))
                    AND (SELECT count(DISTINCT p.name) FROM organization_configuration p
                        WHERE p.organization_id = t.organization_id AND p.kind = 'policies' AND p.value = 'ALLOW'
                            AND p.name IN ('AUTO_GENERATE_JIRA_CODE_PROPOSAL', 'READ_GITHUB_CODE_SOURCE', ?)) = 3
                ORDER BY t.priority_rank, t.created_at, t.id
                """, (row, index) -> new Candidate(row.getObject("id", UUID.class),
                row.getString("issue_summary"), row.getString("issue_description")), organization, repository, providerPolicy);
        int queued = 0;
        for (var candidate : candidates) {
            if (TaskReadiness.analyze(candidate.summary(), candidate.description()).status() != TaskReadiness.Status.READY) {
                continue;
            }
            queued += db.update("""
                    INSERT INTO jira_code_proposal_job (organization_id, task_id, provider)
                    SELECT organization_id, id, ? FROM engineering_task
                    WHERE organization_id = ? AND id = ? AND repository_id = ? AND status = 'QUEUED'
                        AND issue_summary = ? AND issue_description = ?
                    ON CONFLICT DO NOTHING
                    """, provider.name(), organization, candidate.id(), repository, candidate.summary(), candidate.description());
            if (queued == 20) break;
        }
        return queued;
    }

    private record Candidate(UUID id, String summary, String description) {}
}
