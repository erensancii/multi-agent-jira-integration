package com.agentcontrol.app;

import com.agentcontrol.core.PolicyDecision;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import static com.agentcontrol.app.OrganizationRole.Permission.*;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping(value = "/api/organizations", headers = "X-AgentControl=1")
class OrganizationApi {
    private final JdbcTemplate db;
    private final JiraIntake jira;

    private final JiraTaskAssignment assignment;
    private final MockPolicies policies;
    private final ArtifactReviews reviews;
    private final FixtureExecution fixture;
    private final OrganizationAccess access;
    private final OrganizationAudit audit;

    OrganizationApi(JdbcTemplate db, JiraIntake jira, JiraTaskAssignment assignment, MockPolicies policies,
                    ArtifactReviews reviews, FixtureExecution fixture, OrganizationAccess access,
                    OrganizationAudit audit) {
        this.db = db;
        this.jira = jira;
        this.assignment = assignment;
        this.policies = policies;
        this.reviews = reviews;
        this.fixture = fixture;
        this.access = access;
        this.audit = audit;
    }

    @GetMapping
    List<Map<String, Object>> organizations(Principal actor) {
        var memberships = db.queryForList("""
                SELECT o.id, o.name, m.role FROM organization o JOIN organization_member m
                ON m.organization_id = o.id WHERE m.username = ? ORDER BY o.name, o.id
                """, actor.getName());
        memberships.forEach(row -> row.put("permissions", OrganizationRole.valueOf((String) row.get("role")).permissions()));
        return memberships;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> createOrganization(Principal actor, @Valid @RequestBody OrganizationInput input) {
        UUID id = UUID.randomUUID();
        db.update("INSERT INTO organization (id, name) VALUES (?, ?)", id, input.name().strip());
        db.update("""
                INSERT INTO organization_member (organization_id, username, role)
                VALUES (?, ?, 'ORGANIZATION_ADMIN')
                """, id, actor.getName());
        audit.record(id, actor.getName(), "ORGANIZATION_CREATED", id.toString(), "CREATED");
        return Map.of("id", id, "name", input.name().strip(), "role", "ORGANIZATION_ADMIN",
                "permissions", OrganizationRole.ORGANIZATION_ADMIN.permissions());
    }

    @GetMapping("/{organizationId}/audit")
    List<Map<String, Object>> audit(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, AUDIT);
        return audit.recent(organizationId);
    }

    @GetMapping("/{organizationId}/{kind:agents|repositories|policies}")
    List<Map<String, Object>> configurations(Principal actor, @PathVariable UUID organizationId,
                                             @PathVariable String kind) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT id, name, value FROM organization_configuration
                WHERE organization_id = ? AND kind = ? ORDER BY name, id
                """, organizationId, kind);
    }

    @GetMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    Map<String, Object> configuration(Principal actor, @PathVariable UUID organizationId,
                                      @PathVariable String kind, @PathVariable UUID id) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT id, name, value FROM organization_configuration
                WHERE organization_id = ? AND kind = ? AND id = ?
                """, organizationId, kind, id).stream().findFirst().orElseThrow(OrganizationApi::notFound);
    }

    @PostMapping("/{organizationId}/{kind:agents|repositories|policies}")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    Map<String, Object> createConfiguration(Principal actor, @PathVariable UUID organizationId,
                                            @PathVariable String kind, @Valid @RequestBody ConfigurationInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        UUID id = UUID.randomUUID();
        String value = validatedValue(kind, input.value());
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, ?, ?, ?, ?)
                """, organizationId, kind, id, input.name().strip(), value);
        audit.record(organizationId, actor.getName(), "CONFIGURATION_CREATED", id.toString(), kind);
        return Map.of("id", id, "name", input.name().strip(), "value", value);
    }

    @PutMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    @Transactional
    Map<String, Object> updateConfiguration(Principal actor, @PathVariable UUID organizationId,
                                            @PathVariable String kind, @PathVariable UUID id,
                                            @Valid @RequestBody ConfigurationInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        String value = validatedValue(kind, input.value());
        if (db.update("""
                UPDATE organization_configuration SET name = ?, value = ?
                WHERE organization_id = ? AND kind = ? AND id = ?
                """, input.name().strip(), value, organizationId, kind, id) == 0) {
            throw notFound();
        }
        audit.record(organizationId, actor.getName(), "CONFIGURATION_UPDATED", id.toString(), kind);
        return Map.of("id", id, "name", input.name().strip(), "value", value);
    }

    @DeleteMapping("/{organizationId}/{kind:agents|repositories|policies}/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteConfiguration(Principal actor, @PathVariable UUID organizationId,
                             @PathVariable String kind, @PathVariable UUID id) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        try {
            if (db.update("""
                    DELETE FROM organization_configuration WHERE organization_id = ? AND kind = ? AND id = ?
                    """, organizationId, kind, id) == 0) {
                throw notFound();
            }
        } catch (DataIntegrityViolationException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Remove the Jira project mapping before deleting the repository");
        }
        audit.record(organizationId, actor.getName(), "CONFIGURATION_DELETED", id.toString(), kind);
    }

    @GetMapping("/{organizationId}/policies/{policyId}/revisions")
    List<Map<String, Object>> policyRevisions(Principal actor, @PathVariable UUID organizationId,
                                            @PathVariable UUID policyId) {
        access.require(actor.getName(), organizationId, READ);
        var revisions = db.queryForList("""
                SELECT version, action, decision, created_at FROM policy_revision
                WHERE organization_id = ? AND policy_id = ? ORDER BY version
                """, organizationId, policyId);
        if (revisions.isEmpty()) throw notFound();
        return revisions;
    }

    @GetMapping("/{organizationId}/jira-mappings")
    List<Map<String, Object>> jiraMappings(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return jira.mappings(organizationId);
    }

    @PutMapping("/{organizationId}/jira-mappings/{projectKey}")
    Map<String, Object> mapJiraProject(Principal actor, @PathVariable UUID organizationId,
                                     @PathVariable String projectKey, @Valid @RequestBody JiraMappingInput input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        return jira.mapProject(organizationId, validatedProjectKey(projectKey), input.repositoryId());
    }

    @DeleteMapping("/{organizationId}/jira-mappings/{projectKey}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void removeJiraMapping(Principal actor, @PathVariable UUID organizationId, @PathVariable String projectKey) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        jira.removeMapping(organizationId, validatedProjectKey(projectKey));
    }

    @GetMapping("/{organizationId}/jira-issues")
    List<Map<String, Object>> jiraIssues(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT issue_id, issue_key, project_key, jira_event, received_at
                FROM jira_issue_inbox WHERE organization_id = ?
                ORDER BY received_at DESC, issue_id DESC LIMIT 50
                """, organizationId);
    }

    @GetMapping("/{organizationId}/repository-agent-grants")
    List<Map<String, Object>> repositoryGrants(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return assignment.grants(organizationId);
    }

    @PutMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void grantRepositoryAccess(Principal actor, @PathVariable UUID organizationId,
                               @PathVariable UUID repositoryId, @PathVariable UUID agentId) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        assignment.grant(organizationId, repositoryId, agentId);
    }

    @PatchMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Transactional
    void updateRepositoryGrant(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID repositoryId,
            @PathVariable UUID agentId, @Valid @RequestBody GrantPermissions input) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        assignment.updateGrant(organizationId, repositoryId, agentId, input.readSource(), input.runFixture());
        audit.record(organizationId, actor.getName(), "AGENT_PERMISSIONS_CHANGED", repositoryId + "/" + agentId,
                "readSource=" + input.readSource() + ", runFixture=" + input.runFixture());
    }

    record GrantPermissions(@NotNull Boolean readSource, @NotNull Boolean runFixture) {}

    @DeleteMapping("/{organizationId}/repositories/{repositoryId}/agent-grants/{agentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revokeRepositoryAccess(Principal actor, @PathVariable UUID organizationId,
                                @PathVariable UUID repositoryId, @PathVariable UUID agentId) {
        access.require(actor.getName(), organizationId, ADMINISTER);
        assignment.revoke(organizationId, repositoryId, agentId);
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/assign")
    Map<String, Object> assignTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        return assignment.assign(organizationId, taskId);
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/retry")
    Map<String, Object> retryTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        return assignment.retry(organizationId, taskId, actor.getName());
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/cancel")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void cancelTask(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, DISPATCH);
        assignment.cancel(organizationId, taskId);
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/events")
    List<Map<String, Object>> taskEvents(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return assignment.events(organizationId, taskId);
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/executions")
    List<Map<String, Object>> taskExecutions(Principal actor, @PathVariable UUID organizationId,
                                             @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        if (db.queryForList("SELECT id FROM engineering_task WHERE organization_id = ? AND id = ?",
                UUID.class, organizationId, taskId).isEmpty()) throw notFound();
        return fixture.list(organizationId, taskId);
    }

    @GetMapping("/{organizationId}/tasks/{taskId}/reviews")
    List<Map<String, Object>> reviews(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, READ);
        return reviews.list(organizationId, taskId);
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/reviews")
    Map<String, Object> requestReview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        return reviews.request(organizationId, taskId, actor.getName());
    }

    @PostMapping("/{organizationId}/tasks/{taskId}/reviews/{reviewId}/decision")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decideReview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                      @PathVariable UUID reviewId, @Valid @RequestBody ReviewDecisionInput input) {
        access.require(actor.getName(), organizationId, REVIEW);
        reviews.decide(organizationId, taskId, reviewId, input.artifactSha256(), input.decision().name(),
                actor.getName());
    }

    @GetMapping("/{organizationId}/tasks")
    List<Map<String, Object>> tasks(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, READ);
        return db.queryForList("""
                SELECT id, issue_key, mode, status, decision, diff, fixture_passed, created_at,
                       agent_id, agent_name, jira_issue_id, repository_id, repository_name, execution_provider,
                       evaluated_policy_id, evaluated_policy_version, artifact_sha256, retry_of,
                       EXISTS (SELECT 1 FROM engineering_task child
                           WHERE child.organization_id = t.organization_id AND child.retry_of = t.id) AS has_retry
                FROM engineering_task t WHERE organization_id = ? ORDER BY created_at DESC, id DESC LIMIT 50
                """, organizationId);
    }

    @PostMapping("/{organizationId}/demo")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    Map<String, Object> demo(Principal actor, @PathVariable UUID organizationId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var agent = db.query("""
                SELECT id, name FROM organization_configuration
                WHERE organization_id = ? AND kind = 'agents' AND value = 'MOCK'
                ORDER BY name, id LIMIT 1
                """, (row, index) -> new AgentSnapshot(row.getObject("id", UUID.class), row.getString("name")),
                organizationId).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.CONFLICT, "Configure a mock agent before starting a demo."));
        var policy = policies.evaluate(organizationId);
        var run = fixture.run(true, policy.decision());
        var outcome = run.outcome();
        var result = outcome.result();
        var artifact = run.artifact();
        String status = outcome.status().name();
        UUID id = UUID.randomUUID();
        db.update("""
                INSERT INTO engineering_task
                    (organization_id, id, issue_key, mode, status, decision, diff, fixture_passed, agent_id, agent_name,
                     evaluated_policy_id, evaluated_policy_version, artifact_sha256)
                VALUES (?, ?, 'DEMO-1', 'MOCK', ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, organizationId, id, status, outcome.decision().name(),
                artifact == null ? null : artifact.content(), result == null ? null : result.fixturePassed(),
                agent.id(), agent.name(), policy.policyId(), policy.version(), artifact == null ? null : artifact.sha256());
        fixture.record(organizationId, id, run);
        return Map.of("id", id, "status", status, "mode", "MOCK");
    }

    @ExceptionHandler(DuplicateKeyException.class)
    ProblemDetail duplicateConfiguration() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "That configuration name already exists.");
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND);
    }

    private static String validatedValue(String kind, String rawValue) {
        String value = rawValue.strip();
        try {
            switch (kind) {
                case "agents" -> {
                    if (!value.equals("MOCK")) throw new IllegalArgumentException();
                }
                case "policies" -> PolicyDecision.valueOf(value);
                case "repositories" -> {
                    URI uri = URI.create(value);
                    if (!"https".equals(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null
                            || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                        throw new IllegalArgumentException();
                    }
                }
                default -> throw new IllegalArgumentException();
            }
            return value;
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid configuration value for " + kind);
        }
    }

    private static String validatedProjectKey(String value) {
        if (!value.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid Jira project key");
        }
        return value;
    }

    record JiraMappingInput(@NotNull UUID repositoryId) {}
    enum ReviewDecision { APPROVED, REJECTED }
    record ReviewDecisionInput(@NotNull @Pattern(regexp = "[a-f0-9]{64}") String artifactSha256,
                               @NotNull ReviewDecision decision) {}

    private record AgentSnapshot(UUID id, String name) {}

    record OrganizationInput(@NotBlank @Size(max = 120) String name) {}
    record ConfigurationInput(@NotBlank @Size(max = 120) String name,
                              @NotBlank @Size(max = 500) String value) {}
}
