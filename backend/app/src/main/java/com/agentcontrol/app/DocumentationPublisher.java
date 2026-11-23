package com.agentcontrol.app;

import com.agentcontrol.app.DocumentationPublicationReviews.Proposal;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@Service
class DocumentationPublisher {
    private static final String RECONCILABLE = """
            (status = 'UNCERTAIN' OR (
                status IN ('COMMIT_CREATED', 'BRANCH_CREATED') AND updated_at <= now() - interval '2 minutes'))
            """;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    DocumentationPublisher(JdbcTemplate db, TransactionTemplate tx) {
        this.db = db;
        this.tx = tx;
    }

    Map<String, Object> publish(Proposal proposal, UUID reviewId, String actor, GitHubReadClient github, String url) {
        var candidate = tx.execute(transaction -> {
            var approved = approved(proposal, reviewId);
            if (db.update("""
                    INSERT INTO documentation_publication (organization_id, task_id, snapshot_id, proposal_id,
                        review_id, requested_by, status, branch)
                    VALUES (?, ?, ?, ?, ?, ?, 'PREPARING', ?)
                    ON CONFLICT (organization_id, task_id, snapshot_id, proposal_id) DO NOTHING
                    """, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(),
                    reviewId, actor, GitHubReadClient.publicationBranch(proposal.proposalId())) == 0) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "A publication attempt already exists");
            }
            return approved;
        });
        try {
            github.publish(url, candidate, progress -> {
                if (!save(proposal, progress)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT, "Publication already settled");
                }
                if (!"POSTED".equals(progress.status())) approved(proposal, reviewId);
            });
        } catch (GitHubReadClient.StaleBase failure) {
            save(proposal, new GitHubReadClient.Progress("STALE_BASE", null, null));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            save(proposal, new GitHubReadClient.Progress("UNCERTAIN", null, null));
        } catch (IOException | GeneralSecurityException | ResponseStatusException failure) {
            save(proposal, new GitHubReadClient.Progress("UNCERTAIN", null, null));
        }
        return status(proposal);
    }

    Map<String, Object> refresh(Proposal proposal, GitHubReadClient github, String url) {
        var pull = db.query("""
                SELECT s.repository_name, s.branch AS base_branch, p.pull_request, p.branch, p.commit_sha
                FROM documentation_publication p JOIN task_source_snapshot s ON
                    (s.organization_id, s.task_id, s.id) = (p.organization_id, p.task_id, p.snapshot_id)
                WHERE p.organization_id = ? AND p.task_id = ? AND p.snapshot_id = ? AND p.proposal_id = ?
                    AND p.status = 'POSTED'
                """, (row, index) -> new GitHubReadClient.PublishedPull(row.getString("repository_name"),
                row.getString("pull_request"), row.getString("branch"), row.getString("base_branch"), row.getString("commit_sha")),
                proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId())
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Confirmed GitHub publication not found"));
        GitHubReadClient.Observation observation;
        try {
            observation = github.observe(url, pull);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub observation interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub pull request state could not be verified");
        }
        db.update("""
                UPDATE documentation_publication SET remote_state = ?, remote_head_sha = ?, remote_checked_at = now()
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ? AND status = 'POSTED'
                """, observation.status(), observation.headSha(), proposal.organizationId(), proposal.taskId(),
                proposal.snapshotId(), proposal.proposalId());
        return status(proposal);
    }

    Map<String, Object> reconcile(Proposal proposal, GitHubReadClient github, String url) {
        var target = db.query("""
                SELECT s.repository_name, s.branch AS base_branch, p.branch, p.commit_sha
                FROM documentation_publication p JOIN task_source_snapshot s ON
                    (s.organization_id, s.task_id, s.id) = (p.organization_id, p.task_id, p.snapshot_id)
                WHERE p.organization_id = ? AND p.task_id = ? AND p.snapshot_id = ? AND p.proposal_id = ?
                    AND p.commit_sha IS NOT NULL AND p.branch = ? AND
                """ + RECONCILABLE, (row, index) -> new GitHubReadClient.ReconciliationTarget(row.getString("repository_name"),
                row.getString("branch"), row.getString("base_branch"), row.getString("commit_sha")),
                proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(),
                GitHubReadClient.publicationBranch(proposal.proposalId())).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT,
                        "Reconciliation requires an uncertain or stalled publication with a recorded commit"));
        try {
            var reconciled = github.reconcile(url, target);
            if (reconciled.isPresent()) {
                var result = reconciled.get();
                db.update("""
                        UPDATE documentation_publication
                        SET status = 'POSTED', pull_request = ?, remote_state = ?, remote_head_sha = ?,
                            remote_checked_at = now(), updated_at = now()
                        WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                            AND commit_sha = ? AND
                        """ + RECONCILABLE, result.url(), result.observation().status(), result.observation().headSha(),
                        proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(), target.commit());
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub reconciliation interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub publication could not be reconciled");
        }
        return status(proposal);
    }

    Map<String, Object> status(Proposal proposal) {
        return db.queryForList("""
                SELECT status, branch, commit_sha, pull_request, requested_at, updated_at,
                       remote_state, remote_head_sha, remote_checked_at,
                       (commit_sha IS NOT NULL AND
                """ + RECONCILABLE + """
                       ) AS reconcile_eligible
                FROM documentation_publication
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                """, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId())
                .stream().findFirst().orElseGet(() -> Map.of("status", "NOT_STARTED"));
    }

    private GitHubReadClient.Publication approved(Proposal proposal, UUID reviewId) {
        return db.query("""
                SELECT s.repository_name, s.branch, r.base_commit_sha, s.content AS source_content, s.blob_sha,
                       p.content, r.proposal_sha256
                FROM documentation_publication_review r JOIN documentation_proposal p ON
                    (p.organization_id, p.task_id, p.snapshot_id, p.id, p.sha256) =
                    (r.organization_id, r.task_id, r.snapshot_id, r.proposal_id, r.proposal_sha256)
                JOIN task_source_snapshot s ON (s.organization_id, s.task_id, s.id, s.commit_sha) =
                    (r.organization_id, r.task_id, r.snapshot_id, r.base_commit_sha)
                JOIN organization_configuration c ON (c.organization_id, c.kind, c.id, c.policy_version) =
                    (r.organization_id, 'policies', r.policy_id, r.policy_version)
                WHERE r.organization_id = ? AND r.task_id = ? AND r.snapshot_id = ? AND r.proposal_id = ?
                    AND r.id = ? AND r.status = 'APPROVED' AND r.expires_at > now()
                    AND r.automated_checks_version = ?
                    AND c.name = 'PUBLISH_GITHUB_README' AND c.value IN ('ALLOW', 'REQUIRE_APPROVAL')
                    AND (c.value = 'ALLOW' OR (r.decided_by <> r.requested_by AND r.decided_by <> p.requested_by))
                """, (row, index) -> {
            var artifact = VerifiedReadmeProposal.require(row.getString("source_content"), row.getString("blob_sha"),
                    row.getString("content"), row.getString("proposal_sha256"));
            return new GitHubReadClient.Publication(proposal.proposalId(), row.getString("repository_name"),
                    row.getString("branch"), row.getString("base_commit_sha"), artifact.content());
        }, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(), reviewId,
                VerifiedReadmeProposal.REVIEW_VERSION)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.FORBIDDEN, "Publication requires a current approval"));
    }

    private boolean save(Proposal proposal, GitHubReadClient.Progress progress) {
        return db.update("""
                UPDATE documentation_publication SET status = ?, commit_sha = coalesce(?, commit_sha),
                    pull_request = coalesce(?, pull_request), updated_at = now()
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                    AND status IN ('PREPARING', 'COMMIT_CREATED', 'BRANCH_CREATED')
                """, progress.status(), progress.commit(), progress.pullRequest(),
                proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId()) == 1;
    }
}
