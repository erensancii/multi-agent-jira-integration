package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAccess;

import com.agentcontrol.core.organization.OrganizationRole;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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

    JiraWritebackApi(JdbcTemplate db, PlatformTransactionManager manager, OrganizationAccess access,
                     @Value("${agentcontrol.jira.organization-id}") UUID owner, @Value("${agentcontrol.jira.cloud-id}") UUID cloudId, JiraCommentClient client) {
        this.owner = Objects.requireNonNull(owner, "Set JIRA_WEBHOOK_ORGANIZATION_ID");
        this.cloudId = Objects.requireNonNull(cloudId, "Set JIRA_CLOUD_ID");
        this.db = db;
        this.access = access;
        this.transaction = new TransactionTemplate(manager);
        this.client = client;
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
                    requested_by, requested_at, finished_at, pull_request, policy_id, policy_version, provider_comment_id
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
        var result = client.post(target.issueId(), taskId, target.pullRequest());
        db.update("""
                UPDATE jira_result_comment SET status = ?, provider_comment_id = ?, finished_at = now()
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = ? AND delivery_id = ? AND status = 'SENDING'
                """, result.status().name(), result.commentId(), organizationId, taskId, target.kind(), target.deliveryId());
        var evidence = new LinkedHashMap<String, Object>();
        evidence.put("status", result.status().name());
        evidence.put("policy_id", claimed.policyId());
        evidence.put("policy_version", claimed.policyVersion());
        evidence.put("provider_comment_id", result.commentId());
        return evidence;
    }

    private Claim claim(String actor, UUID organizationId, UUID taskId, UUID proposalId) {
        var target = target(organizationId, taskId, proposalId);
        var policy = db.queryForList("""
                SELECT id, policy_version FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = 'POST_JIRA_RESULT' AND value = 'ALLOW' FOR SHARE
                """, organizationId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Jira comment policy does not allow sending"));
        var claim = new Claim(target, (UUID) policy.get("id"), (Integer) policy.get("policy_version"));
        if (db.update("""
                INSERT INTO jira_result_comment
                    (organization_id, task_id, cloud_id, requested_by, status, delivery_kind, delivery_id, pull_request, policy_id, policy_version)
                VALUES (?, ?, ?, ?, 'SENDING', ?, ?, ?, ?, ?) ON CONFLICT DO NOTHING
                """, organizationId, taskId, cloudId, actor, target.kind(), target.deliveryId(), target.pullRequest(),
                    claim.policyId(), claim.policyVersion()) == 0) {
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
        if (proposalId == null) return new Target(issueId, "FIXTURE", taskId, null);
        var publications = db.queryForList("""
                SELECT pull_request FROM documentation_publication
                WHERE organization_id = ? AND task_id = ? AND proposal_id = ? AND status = 'POSTED'
                UNION ALL
                SELECT publication_pr FROM task_code_proposal
                WHERE organization_id = ? AND task_id = ? AND id = ? AND publication_status = 'POSTED'
                """, String.class, organizationId, taskId, proposalId, organizationId, taskId, proposalId);
        if (publications.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub publication not confirmed");
        }
        if (publications.size() != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub publication identity is ambiguous");
        }
        String pullRequest = publications.getFirst();
        if (!JiraCommentClient.validPullRequest(pullRequest)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored pull request URL is invalid");
        }
        return new Target(issueId, "PUBLICATION", proposalId, pullRequest);
    }

    private record Claim(Target target, UUID policyId, int policyVersion) {}

    private record Target(String issueId, String kind, UUID deliveryId, String pullRequest) {}

    private void authorize(Principal actor, UUID organizationId) {
        access.require(actor.getName(), organizationId, OrganizationRole.Permission.WRITEBACK);
        if (!owner.equals(organizationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira writeback is unavailable for this organization");
        }
    }
}
