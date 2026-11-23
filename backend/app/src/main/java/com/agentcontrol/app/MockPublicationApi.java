package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAccess;

import com.agentcontrol.app.organization.application.OrganizationAudit;

import static com.agentcontrol.core.organization.OrganizationRole.Permission.*;

import com.agentcontrol.core.ExecutionArtifact;
import com.agentcontrol.core.TaskReadiness;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/mock-publication", headers = "X-AgentControl=1")
class MockPublicationApi {
    private final JdbcTemplate db;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;
    private final MockGitCommit git;
    private final MockPolicies policies;

    MockPublicationApi(JdbcTemplate db, OrganizationAccess access, OrganizationAudit audit, MockGitCommit git, MockPolicies policies) {
        this.db = db;
        this.access = access;
        this.audit = audit;
        this.git = git;
        this.policies = policies;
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
        var policy = requirePolicy(organizationId, "CREATE_MOCK_COMMIT", false);
        var current = read(organizationId, taskId);
        if (current.get("local_commit_sha") != null) return current;
        MockGitCommit.Result commit;
        try {
            commit = git.create(task.artifact().content());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Mock Git commit interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local Git could not create the fixture commit");
        }
        db.update("""
                INSERT INTO mock_publication (organization_id, task_id, artifact_sha256, local_commit_sha, local_patch,
                    commit_policy_id, commit_policy_version)
                VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (organization_id, task_id)
                DO UPDATE SET local_commit_sha = EXCLUDED.local_commit_sha, local_patch = EXCLUDED.local_patch,
                    commit_policy_id = EXCLUDED.commit_policy_id, commit_policy_version = EXCLUDED.commit_policy_version
                """, organizationId, taskId, task.artifact().sha256(), commit.sha(), commit.patch(), policy.id(), policy.version());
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
        var policy = requirePolicy(organizationId, "PUBLISH_MOCK_RESULT", true);
        var acceptancePolicy = "JIRA".equals(task.mode())
                ? policies.acceptanceEvidencePolicy(organizationId).orElse(null) : null;
        if (acceptancePolicy != null && !hasPassedCriteria(organizationId, taskId, task)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "All Jira acceptance criteria require passing evidence");
        }
        boolean distinctReviewer = policies.requiresDistinctReviewer(organizationId);
        if (db.update("""
                UPDATE mock_publication m SET review_id = r.id, simulated_branch = ?,
                    simulated_pull_request_id = gen_random_uuid(), simulated_jira_update = ?, simulated_at = now(),
                    simulation_policy_id = ?, simulation_policy_version = ?,
                    acceptance_policy_id = ?, acceptance_policy_version = ?
                FROM artifact_review r
                WHERE m.organization_id = ? AND m.task_id = ?
                    AND r.organization_id = m.organization_id AND r.task_id = m.task_id AND r.id = ?
                    AND r.artifact_sha256 = m.artifact_sha256 AND r.status = 'APPROVED' AND r.expires_at > now()
                    AND (NOT ? OR r.requested_by <> r.decided_by)
                """, "mock/" + taskId, "JIRA".equals(task.mode()), policy.id(), policy.version(),
                acceptancePolicy == null ? null : acceptancePolicy.id(), acceptancePolicy == null ? null : acceptancePolicy.version(),
                    organizationId, taskId, reviewId, distinctReviewer) == 0) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A current approval for this mock artifact is required");
        }
        audit.record(organizationId, actor.getName(), "MOCK_PUBLICATION_SIMULATED", taskId.toString(), "MOCK");
        return read(organizationId, taskId);
    }

    @GetMapping("/acceptance-evidence")
    List<Map<String, Object>> acceptanceEvidence(Principal actor, @PathVariable UUID organizationId,
                                                 @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT e.criterion_number, e.result, e.evidence, e.reviewed_by, e.reviewed_at
                FROM task_acceptance_evidence e JOIN engineering_task t
                    ON (t.organization_id, t.id, t.artifact_sha256) = (e.organization_id, e.task_id, e.artifact_sha256)
                WHERE e.organization_id = ? AND e.task_id = ? ORDER BY e.criterion_number
                """, organizationId, taskId);
    }

    @PutMapping("/acceptance-evidence/{criterion}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void recordAcceptanceEvidence(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                                  @PathVariable int criterion, @Valid @RequestBody AcceptanceEvidence input) {
        access.require(actor.getName(), organizationId, REVIEW);
        var task = lockTask(organizationId, taskId);
        if (!"JIRA".equals(task.mode()) || criterion < 1 || criterion > TaskReadiness.criteria(task.description()).size()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira acceptance criterion not found");
        }
        if (!task.artifact().sha256().equals(input.artifactSha256()) ||
                "SIMULATED".equals(read(organizationId, taskId).get("status"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The result does not match an unpublished artifact");
        }
        db.update("""
                INSERT INTO task_acceptance_evidence
                    (organization_id, task_id, artifact_sha256, criterion_number, result, evidence, reviewed_by)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, artifact_sha256, criterion_number)
                DO UPDATE SET result = EXCLUDED.result, evidence = EXCLUDED.evidence, reviewed_by = EXCLUDED.reviewed_by,
                    reviewed_at = now()
                """, organizationId, taskId, task.artifact().sha256(), criterion, input.result(),
                input.evidence().strip(), actor.getName());
        audit.record(organizationId, actor.getName(), "JIRA_ACCEPTANCE_EVIDENCE", taskId.toString(),
                "AC-" + criterion + ":" + input.result());
    }

    private boolean hasPassedCriteria(UUID organizationId, UUID taskId, TaskArtifact task) {
        int count = TaskReadiness.criteria(task.description()).size();
        return count > 0 && db.queryForObject("""
                SELECT count(*) FROM task_acceptance_evidence
                WHERE organization_id = ? AND task_id = ? AND artifact_sha256 = ?
                    AND result = 'PASS' AND criterion_number BETWEEN 1 AND ?
                """, Integer.class, organizationId, taskId, task.artifact().sha256(), count) == count;
    }

    private TaskArtifact lockTask(UUID organizationId, UUID taskId) {
        var row = db.queryForList("""
                SELECT mode, artifact_sha256, diff, issue_description FROM engineering_task
                WHERE organization_id = ? AND id = ? AND status = 'COMPLETED' AND fixture_passed = true
                    AND artifact_sha256 IS NOT NULL AND (mode = 'MOCK' OR execution_provider = 'MOCK')
                FOR NO KEY UPDATE
                """, organizationId, taskId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Completed mock artifact not found"));
        try {
            String diff = (String) row.get("diff");
            if (diff == null) throw new IllegalArgumentException("Missing fixture diff");
            return new TaskArtifact((String) row.get("mode"), (String) row.get("issue_description"),
                    new ExecutionArtifact(diff, (String) row.get("artifact_sha256")));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Mock artifact failed checksum verification");
        }
    }

    private PolicyRevision requirePolicy(UUID organizationId, String action, boolean reviewed) {
        return db.query("""
                SELECT id, policy_version FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND name = ?
                    AND (value = 'ALLOW' OR (? AND value = 'REQUIRE_APPROVAL'))
                FOR SHARE
                """, (row, index) -> new PolicyRevision(row.getObject("id", UUID.class), row.getInt("policy_version")),
                organizationId, action, reviewed).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.FORBIDDEN, "Mock operation is blocked by policy"));
    }

    record AcceptanceEvidence(@NotBlank @Pattern(regexp = "[0-9a-f]{64}") String artifactSha256,
                              @NotBlank @Pattern(regexp = "PASS|FAIL") String result,
                              @NotBlank @Size(max = 1000) String evidence) {}
    private record TaskArtifact(String mode, String description, ExecutionArtifact artifact) {}
    private record PolicyRevision(UUID id, int version) {}


    private Map<String, Object> read(UUID organizationId, UUID taskId) {
        return db.queryForList("""
                SELECT 'MOCK' AS mode, preview_id, artifact_sha256, preview_at, local_commit_sha, simulated_branch,
                    simulated_pull_request_id, simulated_jira_update, simulated_at,
                    commit_policy_id, commit_policy_version, simulation_policy_id, simulation_policy_version,
                    acceptance_policy_id, acceptance_policy_version,
                    CASE WHEN simulated_at IS NULL THEN 'PREVIEW' ELSE 'SIMULATED' END AS status
                FROM mock_publication WHERE organization_id = ? AND task_id = ?
                """, organizationId, taskId).stream().findFirst()
                .orElseGet(() -> Map.of("mode", "MOCK", "status", "NOT_STARTED"));
    }
}
