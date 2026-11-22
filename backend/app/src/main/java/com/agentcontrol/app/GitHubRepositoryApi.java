package com.agentcontrol.app;

import com.agentcontrol.core.DocumentationProposal;
import com.agentcontrol.core.ExecutionArtifact;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.util.List;
import static com.agentcontrol.app.OrganizationRole.Permission.*;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "agentcontrol.github.enabled", havingValue = "true")
class GitHubRepositoryApi {
    private static final String PROPOSAL_PATH =
            "/api/organizations/{organizationId}/tasks/{taskId}/github-source/{snapshotId}/proposals/{proposalId}";
    private final JdbcTemplate db;
    private final GitHubReadClient github;
    private final UUID owner;
    private final UUID repository;
    private final ObjectProvider<OllamaDocumentation> model;
    private final DocumentationPublicationReviews publicationReviews;
    private final DocumentationPublisher publisher;
    private final boolean publicationEnabled;
    private final OrganizationAccess access;

    GitHubRepositoryApi(JdbcTemplate db, ObjectMapper json, ObjectProvider<OllamaDocumentation> model,
                       DocumentationPublicationReviews publicationReviews, DocumentationPublisher publisher, OrganizationAccess access,
                       @Value("${agentcontrol.github.publication-enabled}") boolean publicationEnabled,
                       @Value("${agentcontrol.github.organization-id}") UUID owner,
                       @Value("${agentcontrol.github.local-repository-id}") UUID repository,
                       @Value("${agentcontrol.github.client-id}") String clientId,
                       @Value("${agentcontrol.github.private-key-file}") String keyFile,
                       @Value("${agentcontrol.github.installation-id}") long installationId,
                       @Value("${agentcontrol.github.repository-id}") long repositoryId) {
        this.owner = Objects.requireNonNull(owner, "Set GITHUB_APP_ORGANIZATION_ID");
        this.repository = Objects.requireNonNull(repository, "Set GITHUB_APP_LOCAL_REPOSITORY_ID");
        this.db = db;
        this.model = model;
        this.publicationReviews = publicationReviews;
        this.publisher = publisher;
        this.publicationEnabled = publicationEnabled;
        this.access = access;
        try {
            var jwt = new GitHubAppJwt(json, clientId, GitHubAppJwt.readKey(Files.readString(Path.of(keyFile))));
            this.github = new GitHubReadClient(json, jwt, installationId, repositoryId);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid GitHub App configuration");
        }
    }

    @GetMapping(value = "/api/organizations/{organizationId}/repositories/{repositoryId}/github-head",
            headers = "X-AgentControl=1")
    GitHubReadClient.Head head(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID repositoryId) {
        access.require(actor.getName(), organizationId, SOURCE_READ);
        String url = scopedUrl(organizationId, repositoryId);
        checkPolicy(organizationId, "READ_GITHUB_HEAD");
        try {
            return github.head(url);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub read interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub repository head could not be verified");
        }
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-source",
            headers = "X-AgentControl=1")
    Map<String, Object> sources(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        var snapshots = db.queryForList("""
                SELECT id, repository_name, branch, commit_sha, blob_sha, captured_at
                FROM task_source_snapshot WHERE organization_id = ? AND task_id = ?
                ORDER BY captured_at DESC, id DESC LIMIT 30
                """, organizationId, taskId);
        return Map.of("snapshots", snapshots, "modelEnabled", model.getIfAvailable() != null,
                "publicationEnabled", publicationEnabled);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-source",
            headers = "X-AgentControl=1")
    Map<String, Object> capture(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        context(actor.getName(), organizationId, taskId);
        String url = scopedUrl(organizationId, repository);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        access.require(actor.getName(), organizationId, PROPOSE);
        GitHubReadClient.Source source;
        try {
            source = github.readme(url);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub read interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub source could not be verified");
        }
        var head = source.head();
        db.update("""
                INSERT INTO task_source_snapshot
                    (organization_id, task_id, id, repository_name, branch, commit_sha, blob_sha, content, requested_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, commit_sha) DO NOTHING
                """, organizationId, taskId, UUID.randomUUID(), head.repository(), head.branch(), head.sha(),
                source.blobSha(), source.content(), actor.getName());
        return db.queryForMap("""
                SELECT id, repository_name, branch, commit_sha, blob_sha, captured_at
                FROM task_source_snapshot WHERE organization_id = ? AND task_id = ? AND commit_sha = ?
                """, organizationId, taskId, head.sha());
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-source/{snapshotId}",
            headers = "X-AgentControl=1")
    Map<String, Object> source(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                              @PathVariable UUID snapshotId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        return db.queryForList("""
                SELECT id, repository_name, branch, commit_sha, blob_sha, content, captured_at
                FROM task_source_snapshot WHERE organization_id = ? AND task_id = ? AND id = ?
                """, organizationId, taskId, snapshotId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Source snapshot not found"));
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-source/{snapshotId}/proposals",
            headers = "X-AgentControl=1")
    List<Map<String, Object>> proposals(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                                         @PathVariable UUID snapshotId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        return db.queryForList("""
                SELECT id, model, sha256, created_at, revises_proposal_id FROM documentation_proposal
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ?
                ORDER BY created_at DESC, id DESC LIMIT 30
                """, organizationId, taskId, snapshotId);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-source/{snapshotId}/proposals",
            headers = "X-AgentControl=1")
    Map<String, Object> propose(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                               @PathVariable UUID snapshotId, @RequestParam(required = false) UUID revise) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var snapshot = source(actor, organizationId, taskId, snapshotId);
        checkPolicy(organizationId, "GENERATE_README_PROPOSAL");
        var revision = revise == null ? Map.<String, Object>of() : db.queryForList("""
                SELECT revision_note, proposal_sha256
                FROM documentation_publication_review
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                    AND revision_note IS NOT NULL
                ORDER BY decided_at DESC, id DESC LIMIT 1
                """, organizationId, taskId, snapshotId, revise).stream().findFirst().orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "Proposal revision request not found"));
        var provider = model.getIfAvailable();
        if (provider == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local model not configured");
        String original = (String) snapshot.get("content");
        VerifiedReadmeProposal.requireSource(original, (String) snapshot.get("blob_sha"));
        ExecutionArtifact artifact;
        try {
            String summary = provider.summary(original, (String) revision.get("revision_note"));
            artifact = DocumentationProposal.appendSummary(original, summary);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Local model interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Local model request failed");
        } catch (IllegalArgumentException failure) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "No valid README proposal was produced");
        }
        if (artifact.sha256().equals(revision.get("proposal_sha256"))) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "The revised summary matches the rejected proposal");
        }
        db.update("""
                INSERT INTO documentation_proposal
                    (organization_id, task_id, snapshot_id, id, model, content, sha256, requested_by, revises_proposal_id)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, snapshot_id, sha256) DO NOTHING
                """, organizationId, taskId, snapshotId, UUID.randomUUID(), provider.model(),
                artifact.content(), artifact.sha256(), actor.getName(), revise);
        var generated = db.queryForMap("""
                SELECT id, model, content, sha256, created_at, revises_proposal_id FROM documentation_proposal
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND sha256 = ?
                """, organizationId, taskId, snapshotId, artifact.sha256());
        if (revise != null && !revise.equals(generated.get("revises_proposal_id"))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The revised summary matches an existing proposal");
        }
        return generated;
    }

    @GetMapping(value = PROPOSAL_PATH,
            headers = "X-AgentControl=1")
    Map<String, Object> proposal(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
                                @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        return db.queryForList("""
                SELECT id, model, content, sha256, created_at, revises_proposal_id FROM documentation_proposal
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                """, organizationId, taskId, snapshotId, proposalId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Documentation proposal not found"));
    }

    @GetMapping(value = PROPOSAL_PATH + "/reviews", headers = "X-AgentControl=1")
    List<Map<String, Object>> publicationReviews(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        proposal(actor, organizationId, taskId, snapshotId, proposalId);
        return publicationReviews.list(new DocumentationPublicationReviews.Proposal(organizationId, taskId, snapshotId, proposalId));
    }

    @PostMapping(value = PROPOSAL_PATH + "/reviews", headers = "X-AgentControl=1")
    Map<String, Object> requestPublicationReview(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        access.require(actor.getName(), organizationId, PROPOSE);
        return publicationReviews.request(new DocumentationPublicationReviews.Proposal(
                organizationId, taskId, snapshotId, proposalId), actor.getName());
    }

    @PostMapping(value = PROPOSAL_PATH + "/reviews/{reviewId}/decision", headers = "X-AgentControl=1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void decidePublicationReview(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId, @PathVariable UUID reviewId,
            @Valid @RequestBody PublicationDecision input) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_SOURCE");
        access.require(actor.getName(), organizationId, REVIEW);
        publicationReviews.decide(new DocumentationPublicationReviews.Proposal(organizationId, taskId, snapshotId, proposalId),
                reviewId, input.baseCommitSha(), input.proposalSha256(), input.decision().name(), input.revisionNote(), actor.getName());
    }

    @PostMapping(value = PROPOSAL_PATH + "/reviews/{reviewId}/publish", headers = "X-AgentControl=1")
    Map<String, Object> publish(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId, @PathVariable UUID reviewId) {
        if (!publicationEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub publication disabled");
        context(actor.getName(), organizationId, taskId);
        String url = scopedUrl(organizationId, repository);
        access.require(actor.getName(), organizationId, PUBLISH);
        return publisher.publish(new DocumentationPublicationReviews.Proposal(organizationId, taskId, snapshotId, proposalId),
                reviewId, actor.getName(), github, url);
    }

    @GetMapping(value = PROPOSAL_PATH + "/publication", headers = "X-AgentControl=1")
    Map<String, Object> publication(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        proposal(actor, organizationId, taskId, snapshotId, proposalId);
        return publisher.status(new DocumentationPublicationReviews.Proposal(organizationId, taskId, snapshotId, proposalId));
    }

    @PostMapping(value = PROPOSAL_PATH + "/publication/refresh", headers = "X-AgentControl=1")
    Map<String, Object> refreshPublication(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_PUBLICATION");
        String url = scopedUrl(organizationId, repository);
        return publisher.refresh(new DocumentationPublicationReviews.Proposal(
                organizationId, taskId, snapshotId, proposalId), github, url);
    }

    @PostMapping(value = PROPOSAL_PATH + "/publication/reconcile", headers = "X-AgentControl=1")
    Map<String, Object> reconcilePublication(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        context(actor.getName(), organizationId, taskId);
        access.require(actor.getName(), organizationId, PUBLISH);
        checkPolicy(organizationId, "READ_GITHUB_PUBLICATION");
        return publisher.reconcile(new DocumentationPublicationReviews.Proposal(
                organizationId, taskId, snapshotId, proposalId), github, scopedUrl(organizationId, repository));
    }

    enum Decision { APPROVED, REJECTED }

    record PublicationDecision(@NotNull @Pattern(regexp = "[a-f0-9]{40}") String baseCommitSha,
                               @NotNull @Pattern(regexp = "[a-f0-9]{64}") String proposalSha256,
                               @NotNull Decision decision, @Size(max = 500) String revisionNote) {}

    private void context(String actor, UUID organizationId, UUID taskId) {
        access.require(actor, organizationId, SOURCE_READ);
        if (!owner.equals(organizationId) || db.queryForList("""
                SELECT id FROM engineering_task
                WHERE organization_id = ? AND id = ? AND repository_id = ? AND mode = 'JIRA'
                """, UUID.class, organizationId, taskId, repository).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub task not configured");
        }
    }

    private String scopedUrl(UUID organizationId, UUID repositoryId) {
        if (!owner.equals(organizationId) || !repository.equals(repositoryId)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub repository not configured");
        }
        return db.queryForList("""
                SELECT value FROM organization_configuration WHERE organization_id = ? AND id = ? AND kind = 'repositories'
                """, String.class, organizationId, repositoryId).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub repository not configured"));
    }

    private void checkPolicy(UUID organizationId, String policy) {
        boolean allowed = !db.queryForList("""
                SELECT id FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = ? AND value = 'ALLOW'
                """, UUID.class, organizationId, policy).isEmpty();
        if (!allowed) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "GitHub read policy does not allow access");
    }
}
