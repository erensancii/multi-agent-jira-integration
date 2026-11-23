package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAccess;
import com.agentcontrol.app.organization.application.OrganizationAudit;

import com.agentcontrol.core.organization.OrganizationRole;
import com.agentcontrol.core.task.PublicationChecks;
import java.time.OffsetDateTime;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "agentcontrol.jira.comments-enabled", havingValue = "true")
@RequestMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/jira-comment", headers = "X-AgentControl=1")
class JiraWritebackApi {
    private final OrganizationAccess access;
    private final UUID owner;
    private final UUID cloudId;
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final JiraCommentClient client;
    private final OrganizationAudit audit;

    JiraWritebackApi(JdbcTemplate db, PlatformTransactionManager manager, OrganizationAccess access,
                     @Value("${agentcontrol.jira.organization-id}") UUID owner, @Value("${agentcontrol.jira.cloud-id}") UUID cloudId, JiraCommentClient client, OrganizationAudit audit) {
        this.owner = Objects.requireNonNull(owner, "Set JIRA_WEBHOOK_ORGANIZATION_ID");
        this.cloudId = Objects.requireNonNull(cloudId, "Set JIRA_CLOUD_ID");
        this.db = db;
        this.access = access;
        this.transaction = new TransactionTemplate(manager);
        this.client = client;
        this.audit = audit;
    }

    @GetMapping
    Map<String, Object> get(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                            @RequestParam(required = false) UUID proposalId) {
        authorize(actor, organizationId);
        var target = target(organizationId, taskId, proposalId);
        return db.queryForList("""
                SELECT cloud_id,
                    CASE WHEN status = 'SENDING' AND requested_at <= now() - interval '2 minutes'
                        THEN 'UNCERTAIN' ELSE status END AS status,
                    requested_by, requested_at, finished_at, pull_request, policy_id, policy_version, provider_comment_id,
                    published_commit_sha, checks_state, checks_at
                FROM jira_result_comment
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = ? AND delivery_id = ?
                """, organizationId, taskId, target.kind(), target.deliveryId()).stream().findFirst()
                .orElseGet(() -> Map.of("status", "NOT_STARTED"));
    }

    @PostMapping
    Map<String, Object> post(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                             @RequestParam(required = false) UUID proposalId) {
        authorize(actor, organizationId);
        var claimed = transaction.execute(state -> claim(actor.getName(), organizationId, taskId, proposalId));
        var target = claimed.target();
        var result = client.post(target.issueId(), taskId, target.publication());
        try {
            finishDelivery(organizationId, taskId, target, result);
        } catch (DuplicateKeyException duplicate) {
            if (result.commentId() == null) throw duplicate;
            // Jira confirmed creation, but this ID already belongs to another delivery.
            result = new JiraCommentClient.Delivery(result.status(), null);
            finishDelivery(organizationId, taskId, target, result);
        }
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("status", result.status().name());
        evidence.put("policy_id", claimed.policyId());
        evidence.put("policy_version", claimed.policyVersion());
        evidence.put("provider_comment_id", result.commentId());
        if (target.publication() != null) {
            var feedback = target.publication();
            evidence.put("published_commit_sha", feedback.commit());
            evidence.put("checks_state", feedback.checks() == null ? null : feedback.checks().name());
            evidence.put("checks_at", feedback.checkedAt());
        }
        return evidence;
    }

    private void finishDelivery(UUID organizationId, UUID taskId, Target target,
                                JiraCommentClient.Delivery result) {
        db.update("""
                UPDATE jira_result_comment SET status = ?, provider_comment_id = ?, finished_at = now()
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = ? AND delivery_id = ? AND status = 'SENDING'
                """, result.status().name(), result.commentId(), organizationId, taskId, target.kind(), target.deliveryId());
    }

    @PostMapping("/verify")
    Map<String, Object> verifyComment(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @RequestParam UUID proposalId, @RequestParam String commentId) {
        authorize(actor, organizationId);
        if (!commentId.matches("[0-9]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a numeric Jira comment ID");
        }
        var target = target(organizationId, taskId, proposalId);
        var saved = get(actor, organizationId, taskId, proposalId);
        if (!java.util.Set.of("POSTED", "UNCERTAIN").contains(saved.get("status"))
                || saved.get("provider_comment_id") != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Expected a posted or uncertain delivery without a comment ID");
        }
        String checksState = (String) saved.get("checks_state");
        var checks = checksState == null ? null : PublicationChecks.State.valueOf(checksState);
        var checkedAt = checks == null ? null : db.queryForObject("""
                SELECT checks_at FROM jira_result_comment
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = 'PUBLICATION' AND delivery_id = ?
                """, (row, n) -> row.getObject(1, OffsetDateTime.class), organizationId, taskId, proposalId);
        String commit = (String) saved.get("published_commit_sha");
        if (commit == null && target.publication().commit() != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The original code comment evidence is unavailable");
        }
        var feedback = new JiraCommentClient.PublicationFeedback((String) saved.get("pull_request"), commit, checks, checkedAt);
        try {
            if (!client.matchesComment(target.issueId(), commentId, taskId, feedback)) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "The Jira comment does not match the recorded delivery");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Jira comment verification interrupted");
        } catch (java.io.IOException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Jira comment verification failed");
        }
        try {
            transaction.executeWithoutResult(state -> {
                if (db.update("""
                        UPDATE jira_result_comment SET provider_comment_id = ?, status = 'POSTED',
                            finished_at = COALESCE(finished_at, now())
                        WHERE organization_id = ? AND task_id = ? AND delivery_kind = 'PUBLICATION' AND delivery_id = ?
                            AND provider_comment_id IS NULL
                            AND (status IN ('POSTED', 'UNCERTAIN') OR
                                (status = 'SENDING' AND requested_at <= now() - interval '2 minutes'))
                        """, commentId, organizationId, taskId, proposalId) == 1) {
                    audit.record(organizationId, actor.getName(), "JIRA_COMMENT_VERIFIED", proposalId.toString(), "POSTED");
                }
            });
        } catch (DuplicateKeyException duplicate) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The Jira comment is already linked to another delivery");
        }
        return get(actor, organizationId, taskId, proposalId);
    }

    private Claim claim(String actor, UUID organizationId, UUID taskId, UUID proposalId) {
        if (proposalId != null) {
            db.queryForList("""
                    SELECT id FROM task_code_proposal WHERE organization_id = ? AND task_id = ? AND id = ? FOR SHARE
                    """, UUID.class, organizationId, taskId, proposalId);
        }
        var target = target(organizationId, taskId, proposalId);
        if (target.diverged()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The pull request differs from the published revision");
        }
        var policy = db.queryForList("""
                SELECT id, policy_version FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = 'POST_JIRA_RESULT' AND value = 'ALLOW' FOR SHARE
                """, organizationId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Jira comment policy does not allow sending"));
        var claim = new Claim(target, (UUID) policy.get("id"), (Integer) policy.get("policy_version"));
        var feedback = target.publication();
        if (db.update("""
                INSERT INTO jira_result_comment
                    (organization_id, task_id, cloud_id, requested_by, status, delivery_kind, delivery_id, pull_request, policy_id, policy_version,
                     published_commit_sha, checks_state, checks_at)
                VALUES (?, ?, ?, ?, 'SENDING', ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, organizationId, taskId, cloudId, actor, target.kind(), target.deliveryId(), target.pullRequest(),
                    claim.policyId(), claim.policyVersion(), feedback == null ? null : feedback.commit(),
                    feedback == null || feedback.checks() == null ? null : feedback.checks().name(),
                    feedback == null ? null : feedback.checkedAt()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A Jira comment attempt already exists for this task");
        }
        return claim;
    }

    private Target target(UUID organizationId, UUID taskId, UUID proposalId) {
        String issueId = db.queryForList("""
                SELECT t.jira_issue_id FROM engineering_task t JOIN jira_issue_inbox i
                    ON i.organization_id = t.organization_id AND i.issue_id = t.jira_issue_id
                WHERE t.organization_id = ? AND t.id = ? AND i.source_cloud_id = ? AND t.mode = 'JIRA'
                    AND t.jira_issue_id ~ '^[0-9]{1,64}$'
                    AND (? OR (t.status = 'COMPLETED' AND t.fixture_passed = true))
                """, String.class, organizationId, taskId, cloudId, proposalId != null).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Eligible Jira result not found"));
        if (proposalId == null) return new Target(issueId, "FIXTURE", taskId, null, false);
        var publications = db.query("""
                SELECT pull_request, NULL AS commit_sha, NULL AS checks_state, NULL AS checks_at, false AS diverged
                FROM documentation_publication
                WHERE organization_id = ? AND task_id = ? AND proposal_id = ? AND status = 'POSTED'
                UNION ALL
                SELECT publication_pr, publication_commit, publication_checks_state, publication_checks_at,
                       publication_remote_state IS NOT DISTINCT FROM 'DIVERGED'
                FROM task_code_proposal
                WHERE organization_id = ? AND task_id = ? AND id = ? AND publication_status = 'POSTED'
                """, (row, index) -> {
                    String checks = row.getString("checks_state");
                    return new PublicationRow(row.getString("pull_request"), row.getString("commit_sha"), checks,
                            row.getObject("checks_at", OffsetDateTime.class), row.getBoolean("diverged"));
                }, organizationId, taskId, proposalId, organizationId, taskId, proposalId);
        if (publications.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub publication not confirmed");
        }
        if (publications.size() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub publication identity is ambiguous");
        }
        var publication = publications.getFirst();
        try {
            var checks = publication.checks() == null ? null : PublicationChecks.State.valueOf(publication.checks());
            var feedback = new JiraCommentClient.PublicationFeedback(publication.pullRequest(), publication.commit(),
                    checks, publication.checkedAt());
            return new Target(issueId, "PUBLICATION", proposalId, feedback, publication.diverged());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored publication feedback is invalid");
        }
    }

    private record Claim(Target target, UUID policyId, int policyVersion) {}

    private record PublicationRow(String pullRequest, String commit, String checks, OffsetDateTime checkedAt, boolean diverged) {}

    private record Target(String issueId, String kind, UUID deliveryId,
                          JiraCommentClient.PublicationFeedback publication, boolean diverged) {
        String pullRequest() {
            return publication == null ? null : publication.pullRequest();
        }
    }

    private void authorize(Principal actor, UUID organizationId) {
        access.require(actor.getName(), organizationId, OrganizationRole.Permission.WRITEBACK);
        if (!owner.equals(organizationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira writeback is unavailable for this organization");
        }
    }
}
