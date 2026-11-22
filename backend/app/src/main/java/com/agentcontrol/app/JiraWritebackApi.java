package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.Principal;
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

    JiraWritebackApi(JdbcTemplate db, PlatformTransactionManager manager, ObjectMapper json, OrganizationAccess access,
                     @Value("${agentcontrol.jira.organization-id}") UUID owner,
                     @Value("${agentcontrol.jira.cloud-id}") UUID cloudId,
                     @Value("${agentcontrol.jira.comment-access-token}") String token) {
        this.owner = Objects.requireNonNull(owner, "Set JIRA_WEBHOOK_ORGANIZATION_ID");
        this.cloudId = Objects.requireNonNull(cloudId, "Set JIRA_CLOUD_ID");
        this.db = db;
        this.access = access;
        this.transaction = new TransactionTemplate(manager);
        this.client = new JiraCommentClient(json, cloudId, token);
    }

    @GetMapping
    Map<String, Object> get(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                            @RequestParam(required = false) UUID proposalId) {
        authorize(actor, organizationId);
        var target = target(organizationId, taskId, proposalId);
        return db.queryForList("""
                SELECT cloud_id, status, requested_by, requested_at, finished_at, pull_request FROM jira_result_comment
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = ? AND delivery_id = ?
                """, organizationId, taskId, target.kind(), target.deliveryId()).stream().findFirst()
                .orElseGet(() -> Map.of("status", "NOT_STARTED"));
    }

    @PostMapping
    Map<String, String> post(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                             @RequestParam(required = false) UUID proposalId) {
        authorize(actor, organizationId);
        var target = transaction.execute(state -> claim(actor.getName(), organizationId, taskId, proposalId));
        var result = client.post(target.issueId(), taskId, target.pullRequest());
        db.update("""
                UPDATE jira_result_comment SET status = ?, finished_at = now()
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = ? AND delivery_id = ? AND status = 'SENDING'
                """, result.name(), organizationId, taskId, target.kind(), target.deliveryId());
        return Map.of("status", result.name());
    }

    private Target claim(String actor, UUID organizationId, UUID taskId, UUID proposalId) {
        var target = target(organizationId, taskId, proposalId);
        boolean allowed = !db.queryForList("""
                SELECT id FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = 'POST_JIRA_RESULT' AND value = 'ALLOW' FOR SHARE
                """, UUID.class, organizationId).isEmpty();
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Jira comment policy does not allow sending");
        if (db.update("""
                INSERT INTO jira_result_comment
                    (organization_id, task_id, cloud_id, requested_by, status, delivery_kind, delivery_id, pull_request)
                VALUES (?, ?, ?, ?, 'SENDING', ?, ?, ?) ON CONFLICT DO NOTHING
                """, organizationId, taskId, cloudId, actor, target.kind(), target.deliveryId(), target.pullRequest()) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A Jira comment attempt already exists for this task");
        }
        return target;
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
        String pullRequest = db.queryForList("""
                SELECT pull_request FROM documentation_publication
                WHERE organization_id = ? AND task_id = ? AND proposal_id = ? AND status = 'POSTED'
                """, String.class, organizationId, taskId, proposalId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub publication not confirmed"));
        if (!JiraCommentClient.validPullRequest(pullRequest)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored pull request URL is invalid");
        }
        return new Target(issueId, "PUBLICATION", proposalId, pullRequest);
    }

    private record Target(String issueId, String kind, UUID deliveryId, String pullRequest) {}

    private void authorize(Principal actor, UUID organizationId) {
        access.require(actor.getName(), organizationId, OrganizationRole.Permission.WRITEBACK);
        if (!owner.equals(organizationId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira writeback is unavailable for this organization");
        }
    }
}
