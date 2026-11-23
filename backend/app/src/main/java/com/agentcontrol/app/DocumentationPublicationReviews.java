package com.agentcontrol.app;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class DocumentationPublicationReviews {
    private final JdbcTemplate db;

    DocumentationPublicationReviews(JdbcTemplate db) {
        this.db = db;
    }

    List<Map<String, Object>> list(Proposal proposal) {
        return db.queryForList("""
                SELECT r.id, r.base_commit_sha, r.proposal_sha256, r.policy_version, r.status, r.requested_by, r.requested_at,
                       expires_at, decided_by, decided_at, revision_note, expires_at <= now() AS expired,
                       automated_checks_at, automated_checks_version,
                       COALESCE(automated_checks_version = ?, false) AS automated_checks_current,
                       EXISTS (SELECT 1 FROM organization_configuration c
                           WHERE c.organization_id = r.organization_id AND c.id = r.policy_id
                               AND c.kind = 'policies' AND c.name = 'PUBLISH_GITHUB_README'
                               AND c.policy_version = r.policy_version
                               AND c.value IN ('ALLOW', 'REQUIRE_APPROVAL')) AS policy_current,
                       (r.status <> 'APPROVED' OR v.decision <> 'REQUIRE_APPROVAL'
                           OR (r.decided_by <> r.requested_by AND r.decided_by <> p.requested_by)) AS reviewer_eligible
                FROM documentation_publication_review r
                JOIN documentation_proposal p ON (p.organization_id, p.task_id, p.snapshot_id, p.id) =
                    (r.organization_id, r.task_id, r.snapshot_id, r.proposal_id)
                JOIN policy_revision v ON (v.organization_id, v.policy_id, v.version) =
                    (r.organization_id, r.policy_id, r.policy_version)
                WHERE r.organization_id = ? AND r.task_id = ? AND r.snapshot_id = ? AND r.proposal_id = ?
                ORDER BY r.requested_at DESC, r.id DESC LIMIT 50
                """, VerifiedReadmeProposal.REVIEW_VERSION, proposal.organizationId(), proposal.taskId(),
                proposal.snapshotId(), proposal.proposalId());
    }

    @Transactional
    public Map<String, Object> request(Proposal proposal, String actor) {
        var identity = lockProposal(proposal);
        verifyProposal(identity);
        var policy = policy(proposal.organizationId());
        if (Boolean.TRUE.equals(db.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM documentation_publication_review
                    WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                        AND revision_note IS NOT NULL)
                """, Boolean.class, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Submit revised content before requesting another review");
        }
        var open = db.queryForList("""
                SELECT id, base_commit_sha, proposal_sha256, policy_version, status, expires_at
                FROM documentation_publication_review
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                    AND status IN ('PENDING', 'APPROVED') AND expires_at > now()
                    AND policy_id = ? AND policy_version = ?
                    AND (NOT ? OR status = 'PENDING' OR (decided_by <> requested_by AND decided_by <> ?))
                ORDER BY requested_at DESC LIMIT 1
                """, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(),
                policy.get("id"), policy.get("policy_version"), "REQUIRE_APPROVAL".equals(policy.get("value")),
                identity.get("proposal_author"));
        if (!open.isEmpty()) {
            var review = open.getFirst();
            db.update("""
                    UPDATE documentation_publication_review SET automated_checks_at = now(), automated_checks_version = ?
                    WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ? AND id = ?
                        AND automated_checks_version IS DISTINCT FROM ?
                    """, VerifiedReadmeProposal.REVIEW_VERSION, proposal.organizationId(), proposal.taskId(),
                    proposal.snapshotId(), proposal.proposalId(), review.get("id"), VerifiedReadmeProposal.REVIEW_VERSION);
            return review;
        }

        return db.queryForMap("""
                INSERT INTO documentation_publication_review (organization_id, task_id, snapshot_id, proposal_id,
                    id, base_commit_sha, proposal_sha256, policy_id, policy_version, requested_by,
                    automated_checks_at, automated_checks_version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, now(), ?)
                RETURNING id, base_commit_sha, proposal_sha256, policy_version, status, expires_at
                """, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId(),
                UUID.randomUUID(), identity.get("commit_sha"), identity.get("sha256"),
                policy.get("id"), policy.get("policy_version"), actor, VerifiedReadmeProposal.REVIEW_VERSION);
    }

    @Transactional
    public void decide(Proposal proposal, UUID reviewId, String baseCommit, String proposalHash, String decision,
                       String revisionNote, String actor) {
        if (revisionNote != null && (!"REJECTED".equals(decision) || revisionNote.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Revision feedback requires a rejection and a nonblank note");
        }
        var identity = lockProposal(proposal);
        boolean approved = "APPROVED".equals(decision);
        if (approved) verifyProposal(identity);
        var policy = policy(proposal.organizationId());
        if (db.update("""
                UPDATE documentation_publication_review SET status = ?, decided_by = ?, decided_at = now(), revision_note = ?,
                    automated_checks_at = CASE WHEN ? THEN now() ELSE automated_checks_at END,
                    automated_checks_version = CASE WHEN ? THEN ? ELSE automated_checks_version END
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                    AND id = ? AND base_commit_sha = ? AND proposal_sha256 = ? AND status = 'PENDING' AND expires_at > now()
                    AND policy_id = ? AND policy_version = ?
                    AND (NOT ? OR (requested_by <> ? AND ? <> ?))
                """, decision, actor, revisionNote, approved, approved, VerifiedReadmeProposal.REVIEW_VERSION,
                proposal.organizationId(), proposal.taskId(), proposal.snapshotId(),
                proposal.proposalId(), reviewId, baseCommit, proposalHash, policy.get("id"), policy.get("policy_version"),
                approved && "REQUIRE_APPROVAL".equals(policy.get("value")), actor, actor, identity.get("proposal_author")) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Review expired, finalized, content or policy changed, or requires a different reviewer");
        }
    }

    private Map<String, Object> policy(UUID organizationId) {
        return db.queryForList("""
                SELECT id, policy_version, value FROM organization_configuration WHERE organization_id = ?
                    AND kind = 'policies' AND name = 'PUBLISH_GITHUB_README'
                    AND value IN ('ALLOW', 'REQUIRE_APPROVAL') FOR SHARE
                """, organizationId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Policy does not permit GitHub publication review"));
    }

    private Map<String, Object> lockProposal(Proposal proposal) {
        return db.queryForList("""
                SELECT p.sha256, p.content AS proposal_content, p.requested_by AS proposal_author,
                       s.commit_sha, s.blob_sha, s.content AS source_content
                FROM documentation_proposal p JOIN task_source_snapshot s
                    ON (s.organization_id, s.task_id, s.id) = (p.organization_id, p.task_id, p.snapshot_id)
                WHERE p.organization_id = ? AND p.task_id = ? AND p.snapshot_id = ? AND p.id = ?
                FOR NO KEY UPDATE OF p
                """, proposal.organizationId(), proposal.taskId(), proposal.snapshotId(), proposal.proposalId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Documentation proposal not found"));
    }

    private void verifyProposal(Map<String, Object> identity) {
        VerifiedReadmeProposal.require((String) identity.get("source_content"), (String) identity.get("blob_sha"),
                (String) identity.get("proposal_content"), (String) identity.get("sha256"));
    }

    record Proposal(UUID organizationId, UUID taskId, UUID snapshotId, UUID proposalId) {}
}
