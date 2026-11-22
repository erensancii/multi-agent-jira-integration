package com.agentcontrol.app;

import static com.agentcontrol.app.OrganizationRole.Permission.*;

import java.io.IOException;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/mock-publication", headers = "X-AgentControl=1")
class MockPublicationApi {
    private final JdbcTemplate db;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;
    private final MockGitCommit git;

    MockPublicationApi(JdbcTemplate db, OrganizationAccess access, OrganizationAudit audit, MockGitCommit git) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.git = git;
    }

    @GetMapping
    Map<String, Object> status(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return read(organizationId, taskId);
    }

    @PostMapping("/preview")
    @Transactional
    Map<String, Object> preview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var task = lockTask(organizationId, taskId);
        requirePolicy(organizationId, "CREATE_MOCK_COMMIT", false);
        var current = read(organizationId, taskId);
        if (current.get("local_commit_sha") != null) return current;
        MockGitCommit.Result commit;
        try {
            commit = git.create((String) task.get("diff"));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Mock Git commit interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local Git could not create the fixture commit");
        }
        db.update("""
                INSERT INTO mock_publication (organization_id, task_id, artifact_sha256, local_commit_sha, local_patch)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (organization_id, task_id)
                DO UPDATE SET local_commit_sha = EXCLUDED.local_commit_sha, local_patch = EXCLUDED.local_patch
                """, organizationId, taskId, task.get("artifact_sha256"), commit.sha(), commit.patch());
        audit.record(organizationId, actor.getName(), "MOCK_COMMIT_PREVIEW", taskId.toString(), commit.sha());
        return read(organizationId, taskId);
    }

    @GetMapping("/patch")
    ResponseEntity<String> patch(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        String patch = db.queryForList("""
                SELECT local_patch FROM mock_publication WHERE organization_id = ? AND task_id = ? AND local_patch IS NOT NULL
                """, String.class, organizationId, taskId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Mock commit patch not found"));
        return ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN)
                .header("Content-Disposition", "attachment; filename=agentcontrol-fixture.patch").body(patch);
    }

    @PostMapping("/reviews/{reviewId}/simulate")
    @Transactional
    Map<String, Object> simulate(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                                 @PathVariable UUID reviewId) {
        access.require(actor.getName(), organizationId, PUBLISH);
        var task = lockTask(organizationId, taskId);
        var current = read(organizationId, taskId);
        if (current.get("local_commit_sha") == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Create a mock commit preview first");
        }
        if ("SIMULATED".equals(current.get("status"))) return current;
        requirePolicy(organizationId, "PUBLISH_MOCK_RESULT", true);
        if (db.update("""
                UPDATE mock_publication m SET review_id = r.id, simulated_branch = ?,
                    simulated_pull_request_id = gen_random_uuid(), simulated_jira_update = ?, simulated_at = now()
                FROM artifact_review r
                WHERE m.organization_id = ? AND m.task_id = ?
                    AND r.organization_id = m.organization_id AND r.task_id = m.task_id AND r.id = ?
                    AND r.artifact_sha256 = m.artifact_sha256 AND r.status = 'APPROVED' AND r.expires_at > now()
                """, "mock/" + taskId, "JIRA".equals(task.get("mode")), organizationId, taskId, reviewId) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A current approval for this mock artifact is required");
        }
        audit.record(organizationId, actor.getName(), "MOCK_PUBLICATION_SIMULATED", taskId.toString(), "MOCK");
        return read(organizationId, taskId);
    }

    private Map<String, Object> lockTask(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT mode, artifact_sha256, diff FROM engineering_task
                WHERE organization_id = ? AND id = ? AND status = 'COMPLETED' AND fixture_passed = true
                    AND artifact_sha256 IS NOT NULL AND (mode = 'MOCK' OR execution_provider = 'MOCK')
                FOR NO KEY UPDATE
                """, organizationId, taskId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Completed mock artifact not found"));
    }

    private void requirePolicy(UUID organizationId, String action, boolean reviewed) {
        boolean allowed = !db.queryForList("""
                SELECT id FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = ?
                    AND (value = 'ALLOW' OR (? AND value = 'REQUIRE_APPROVAL'))
                FOR SHARE
                """, UUID.class, organizationId, action, reviewed).isEmpty();
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Mock operation is blocked by policy");
    }

    private Map<String, Object> read(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT 'MOCK' AS mode, preview_id, artifact_sha256, preview_at, local_commit_sha, simulated_branch,
                    simulated_pull_request_id, simulated_jira_update, simulated_at,
                    CASE WHEN simulated_at IS NULL THEN 'PREVIEW' ELSE 'SIMULATED' END AS status
                FROM mock_publication WHERE organization_id = ? AND task_id = ?
                """, organizationId, taskId).stream().findFirst()
                .orElseGet(() -> Map.of("mode", "MOCK", "status", "NOT_STARTED"));
    }
}
