package com.agentcontrol.app;

import com.agentcontrol.core.task.ProposalSourcePath;
import com.agentcontrol.app.organization.application.OrganizationAccess;

import com.agentcontrol.core.DocumentationProposal;
import com.agentcontrol.core.ExecutionArtifact;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.util.List;
import static com.agentcontrol.core.organization.OrganizationRole.Permission.*;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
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
    private final String codeSourcePath;
    private final Path codeMirror;
    private final String gitExecutable;
    private final boolean proposalTestsEnabled;
    private final boolean jiraCommentsEnabled;
    private final Semaphore checkoutSlot = new Semaphore(1);
    private final CodeSourceSnapshots codeSnapshots;
    private final ObjectProvider<ClaudeCodeProposal> codeModel;
    private final ObjectProvider<OpenAiCodeProposal> openAiCodeModel;
    private final ObjectProvider<DeepSeekCodeProposal> deepSeekCodeModel;
    private final ObjectProvider<GeminiCodeProposal> geminiCodeModel;
    private final JiraCodeProposalQueue automaticQueue;
    private final boolean automaticProposalsEnabled;
    private final CodeSourceSnapshots.Provider automaticProvider;

    GitHubRepositoryApi(JdbcTemplate db, ObjectMapper json, ObjectProvider<OllamaDocumentation> model,
                       DocumentationPublicationReviews publicationReviews, DocumentationPublisher publisher, OrganizationAccess access,
                       CodeSourceSnapshots codeSnapshots, ObjectProvider<ClaudeCodeProposal> codeModel,
                       ObjectProvider<OpenAiCodeProposal> openAiCodeModel,
                       ObjectProvider<DeepSeekCodeProposal> deepSeekCodeModel,
                       ObjectProvider<GeminiCodeProposal> geminiCodeModel,
                       JiraCodeProposalQueue automaticQueue,
                       @Value("${agentcontrol.github.auto-proposals-enabled:false}") boolean automaticProposalsEnabled,
                       @Value("${agentcontrol.github.auto-proposal-provider:CLAUDE}") CodeSourceSnapshots.Provider automaticProvider,
                       @Value("${agentcontrol.github.publication-enabled}") boolean publicationEnabled,
                       @Value("${agentcontrol.github.organization-id}") UUID owner,
                       @Value("${agentcontrol.github.local-repository-id}") UUID repository,
                       @Value("${agentcontrol.github.code-source-path}") String codeSourcePath,
                       @Value("${agentcontrol.github.code-mirror-path:}") String codeMirrorPath,
                       @Value("${agentcontrol.worker.git-executable}") String gitExecutable,
                       @Value("${agentcontrol.github.proposal-tests-enabled:false}") boolean proposalTestsEnabled,
                       @Value("${agentcontrol.jira.comments-enabled:false}") boolean jiraCommentsEnabled,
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
        this.codeSnapshots = codeSnapshots;
        this.codeModel = codeModel;
        this.openAiCodeModel = openAiCodeModel;
        this.deepSeekCodeModel = deepSeekCodeModel;
        this.geminiCodeModel = geminiCodeModel;
        this.automaticQueue = automaticQueue;
        this.automaticProposalsEnabled = automaticProposalsEnabled;
        this.automaticProvider = automaticProvider;
        if (!codeSourcePath.isEmpty() && !ProposalSourcePath.isValid(codeSourcePath)) {
            throw new IllegalArgumentException("Invalid GitHub code source path");
        }
        this.codeSourcePath = codeSourcePath;
        this.codeMirror = codeMirrorPath.isBlank() ? null : Path.of(codeMirrorPath).toAbsolutePath();
        this.gitExecutable = gitExecutable;
        this.proposalTestsEnabled = proposalTestsEnabled;
        this.jiraCommentsEnabled = jiraCommentsEnabled;
        try {
            var jwt = new GitHubAppJwt(json, clientId, GitHubAppJwt.readKey(Files.readString(Path.of(keyFile))));
            this.github = new GitHubReadClient(json, jwt, installationId, repositoryId);
        } catch (IOException | GeneralSecurityException | IllegalArgumentException failure) {
            throw new IllegalArgumentException("Invalid GitHub App configuration");
        }
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source",
            headers = "X-AgentControl=1")
    Map<String, Object> codeSource(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        var source = readConfiguredCodeSource(actor, organizationId, taskId);
        return Map.of("path", codeSourcePath, "repository", source.head().repository(),
                "branch", source.head().branch(), "commitSha", source.head().sha(),
                "blobSha", source.blobSha(), "content", source.content());
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Snapshot captureCodeSource(Principal actor, @PathVariable UUID organizationId,
                                                    @PathVariable UUID taskId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var source = readConfiguredCodeSource(actor, organizationId, taskId);
        return codeSnapshots.capture(organizationId, taskId, repository, codeSourcePath, source, actor.getName());
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/snapshots",
            headers = "X-AgentControl=1")
    Map<String, Object> codeSnapshots(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        boolean testsConfigured = codeMirror != null && proposalTestsEnabled;
        return Map.ofEntries(
                Map.entry("snapshots", codeSnapshots.list(organizationId, taskId, repository)),
                Map.entry("automaticJob", codeSnapshots.automaticJob(organizationId, taskId)),
                Map.entry("captureEnabled", !codeSourcePath.isEmpty()),
                Map.entry("configuredSourcePath", codeSourcePath),
                Map.entry("claudeEnabled", codeModel.getIfAvailable() != null),
                Map.entry("openAiEnabled", openAiCodeModel.getIfAvailable() != null
                        && policyAllows(organizationId, "GENERATE_OPENAI_CODE_PROPOSAL")),
                Map.entry("openAiQuota", codeSnapshots.openAiQuota(organizationId, taskId, repository)),
                Map.entry("deepSeekQuota", codeSnapshots.requestQuota(organizationId, taskId, repository, CodeSourceSnapshots.Provider.DEEPSEEK)),
                Map.entry("geminiQuota", codeSnapshots.requestQuota(organizationId, taskId, repository, CodeSourceSnapshots.Provider.GEMINI)),
                Map.entry("deepSeekEnabled", deepSeekCodeModel.getIfAvailable() != null
                        && policyAllows(organizationId, "GENERATE_DEEPSEEK_CODE_PROPOSAL")),
                Map.entry("geminiEnabled", geminiCodeModel.getIfAvailable() != null
                        && policyAllows(organizationId, "GENERATE_GEMINI_CODE_PROPOSAL")),
                Map.entry("claudeQuota", codeSnapshots.claudeQuota(organizationId, taskId, repository)),
                Map.entry("claudeUsage", codeSnapshots.claudeUsage(organizationId, taskId, repository)),
                Map.entry("checkoutEnabled", codeMirror != null),
                Map.entry("proposalTestsEnabled", testsConfigured),
                Map.entry("proposalTestsAllowed", testsConfigured && policyAllows(organizationId, "RUN_CODE_PROPOSAL_TESTS")),
                Map.entry("codePublicationAllowed", publicationEnabled && policyAllows(organizationId, "PUBLISH_GITHUB_CODE_PROPOSAL")),
                Map.entry("codeCommitAllowed", publicationEnabled && policyAllows(organizationId, "COMMIT_GITHUB_CODE_PROPOSAL")),
                Map.entry("codePublicationObservationAllowed", policyAllows(organizationId, "READ_GITHUB_PUBLICATION")),
                Map.entry("codeWritebackAllowed", jiraCommentsEnabled && policyAllows(organizationId, "POST_JIRA_RESULT")));
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{provider:openai|deepseek|gemini}",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Proposal proposeWithProvider(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable String provider) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        var identity = CodeSourceSnapshots.Provider.valueOf(provider.toUpperCase(java.util.Locale.ROOT));
        checkPolicy(organizationId, "GENERATE_" + identity.name() + "_CODE_PROPOSAL");
        return requestModelProposal(actor, organizationId, taskId, snapshot, identity, null);
    }

    private CodeProposalModel proposalModel(CodeSourceSnapshots.Provider identity) {
        return switch (identity) {
            case OPENAI -> openAiCodeModel.getIfAvailable();
            case DEEPSEEK -> deepSeekCodeModel.getIfAvailable();
            case GEMINI -> geminiCodeModel.getIfAvailable();
            case CLAUDE -> null;
        };
    }

    private CodeSourceSnapshots.Proposal requestModelProposal(Principal actor, UUID organizationId, UUID taskId,
            CodeSourceSnapshots.Snapshot snapshot, CodeSourceSnapshots.Provider identity, Integer attempt) {
        var model = proposalModel(identity);
        if (model == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Code proposal provider is disabled");
        String description = proposalDescription(organizationId, taskId, snapshot);
        codeSnapshots.reserveModelRequest(organizationId, taskId, repository, actor.getName(), identity, attempt);
        try {
            return saveGeneratedProposal(organizationId, taskId, snapshot.id(),
                    identity, model.model(), model.propose(description, snapshot.path(), snapshot.content()), actor.getName(), attempt);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Code proposal interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The provider could not generate a code proposal");
        }
    }

    boolean automaticProviderAvailable(CodeSourceSnapshots.Provider provider) {
        return !codeSourcePath.isEmpty() && (provider == CodeSourceSnapshots.Provider.CLAUDE
                ? codeModel.getIfAvailable() != null : proposalModel(provider) != null);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/automatic-retry",
            headers = "X-AgentControl=1")
    Map<String, Object> retryAutomaticProposal(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId) {
        context(actor.getName(), organizationId, taskId);
        access.require(actor.getName(), organizationId, PROPOSE);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        checkPolicy(organizationId, "AUTO_GENERATE_JIRA_CODE_PROPOSAL");
        checkPolicy(organizationId, "GENERATE_" + automaticProvider.name() + "_CODE_PROPOSAL");
        if (!automaticProposalsEnabled || !automaticProviderAvailable(automaticProvider)) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Automatic proposals are disabled");
        }
        if (!automaticQueue.retryFailed(organizationId, taskId, repository, automaticProvider)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The automatic proposal cannot be retried");
        }
        return codeSnapshots.automaticJob(organizationId, taskId);
    }

    CodeSourceSnapshots.Proposal generateQueuedProposal(UUID organizationId, JiraCodeProposalQueue.Claim claim, CodeSourceSnapshots.Provider provider) {
        UUID taskId = claim.taskId();
        String actor = JiraCodeProposalQueue.AUDIT_ACTOR;
        checkPolicy(organizationId, "AUTO_GENERATE_JIRA_CODE_PROPOSAL");
        checkPolicy(organizationId, "GENERATE_" + provider.name() + "_CODE_PROPOSAL");
        boolean ready = db.query("""
                SELECT issue_summary, issue_description FROM engineering_task
                WHERE organization_id = ? AND id = ? AND repository_id = ? AND mode = 'JIRA' AND status = 'QUEUED'
                """, (row, index) -> com.agentcontrol.core.TaskReadiness.analyze(
                row.getString("issue_summary"), row.getString("issue_description")).status()
                        == com.agentcontrol.core.TaskReadiness.Status.READY, organizationId, taskId, repository)
                .stream().findFirst().orElse(false);
        if (!ready) throw new ResponseStatusException(HttpStatus.CONFLICT, "Jira task is no longer ready for automation");
        var source = readConfiguredCodeSource(organizationId);
        var snapshot = codeSnapshots.capture(organizationId, taskId, repository, codeSourcePath, source, actor);
        if (provider == CodeSourceSnapshots.Provider.CLAUDE) {
            var claude = codeModel.getIfAvailable();
            if (claude == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Claude proposals are disabled");
            return requestClaudeProposal(() -> actor, organizationId, taskId, snapshot, claude,
                    proposalDescription(organizationId, taskId, snapshot), claim.attempt());
        }
        return requestModelProposal(() -> actor, organizationId, taskId, snapshot, provider, claim.attempt());
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal",
            headers = "X-AgentControl=1")
    List<Map<String, Object>> codeProposals(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        return codeSnapshots.proposals(organizationId, taskId, repository, snapshotId);
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Snapshot codeSnapshot(Principal actor, @PathVariable UUID organizationId,
                                               @PathVariable UUID taskId, @PathVariable UUID snapshotId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        return codeSnapshots.read(organizationId, taskId, repository, snapshotId);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Proposal proposeCode(Principal actor, @PathVariable UUID organizationId,
                                     @PathVariable UUID taskId, @PathVariable UUID snapshotId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        checkPolicy(organizationId, "GENERATE_CLAUDE_CODE_PROPOSAL");
        var provider = codeModel.getIfAvailable();
        if (provider == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Claude code proposals are disabled");
        }
        String description = proposalDescription(organizationId, taskId, snapshot);
        return requestClaudeProposal(actor, organizationId, taskId, snapshot, provider, description, null);
    }

    private String proposalDescription(UUID organizationId, UUID taskId, CodeSourceSnapshots.Snapshot snapshot) {
        requireConfiguredSource(snapshot);
        var task = db.queryForList("""
                SELECT issue_description FROM engineering_task
                WHERE organization_id = ? AND id = ? AND repository_id = ? AND mode = 'JIRA'
                """, organizationId, taskId, repository).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub task not configured"));
        String description = (String) task.get("issue_description");
        try {
            ClaudeCodeProposal.validateInput(description, snapshot.path(), snapshot.content());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Jira description or source is unsuitable for a proposal");
        }
        return description;
    }

    private CodeSourceSnapshots.Proposal requestClaudeProposal(Principal actor, UUID organizationId, UUID taskId,
            CodeSourceSnapshots.Snapshot snapshot, ClaudeCodeProposal provider, String description, Integer attempt) {
        int reservation = codeSnapshots.reserveClaudeRequest(organizationId, taskId, repository, actor.getName(), attempt);
        try {
            var result = provider.propose(description, snapshot.path(), snapshot.content());
            if (result.usage() != null) {
                codeSnapshots.recordClaudeUsage(organizationId, taskId, reservation, provider.model(), result.usage());
            }
            return saveGeneratedProposal(organizationId, taskId, snapshot.id(),
                    CodeSourceSnapshots.Provider.CLAUDE, provider.model(), result.replacement(), actor.getName(), attempt);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "Jira description or source is unsuitable for a proposal");
        } catch (ClaudeCodeProposal.UnusableResponse failure) {
            if (failure.usage() != null) {
                codeSnapshots.recordClaudeUsage(organizationId, taskId, reservation, provider.model(), failure.usage());
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not generate a code proposal");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Claude proposal interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Claude could not generate a code proposal");
        }
    }

    private CodeSourceSnapshots.Proposal saveGeneratedProposal(UUID organizationId, UUID taskId, UUID snapshotId,
            CodeSourceSnapshots.Provider provider, String model, String replacement, String actor, Integer attempt) {
        if (attempt != null) {
            return codeSnapshots.saveAutomaticProposal(organizationId, taskId, repository, snapshotId, provider, model, replacement, attempt);
        }
        return codeSnapshots.saveProposal(organizationId, taskId, repository, snapshotId, provider, model, replacement, actor);
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Proposal codeProposal(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        context(actor.getName(), organizationId, taskId);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        return codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/review",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.Proposal reviewCodeProposal(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId,
            @Valid @RequestBody CodeReviewInput input) {
        context(actor.getName(), organizationId, taskId);
        access.require(actor.getName(), organizationId, REVIEW);
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        return codeSnapshots.review(organizationId, taskId, repository, snapshotId, proposalId,
                input.replacementSha256(), input.decision(), actor.getName());
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/acceptance-evidence", headers = "X-AgentControl=1")
    List<Map<String, Object>> codeAcceptanceEvidence(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        var proposal = codeProposal(actor, organizationId, taskId, snapshotId, proposalId);
        return codeSnapshots.acceptanceEvidence(organizationId, taskId, proposal);
    }

    @PutMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/acceptance-evidence/{criterion}", headers = "X-AgentControl=1")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void recordCodeAcceptanceEvidence(Principal actor, @PathVariable UUID organizationId, @PathVariable UUID taskId,
            @PathVariable UUID snapshotId, @PathVariable UUID proposalId, @PathVariable int criterion,
            @Valid @RequestBody CodeAcceptanceInput input) {
        access.require(actor.getName(), organizationId, REVIEW);
        var proposal = codeProposal(actor, organizationId, taskId, snapshotId, proposalId);
        codeSnapshots.recordAcceptanceEvidence(organizationId, taskId, repository, proposal, criterion,
                input.replacementSha256(), input.result(), input.evidence(), actor.getName());
    }

    record CodeAcceptanceInput(@NotNull @Pattern(regexp = "[a-f0-9]{64}") String replacementSha256,
                               @NotNull @Pattern(regexp = "PASS|FAIL|NOT_VERIFIED") String result,
                               @NotBlank @Size(max = 1000) String evidence) {}

    record CodeReviewInput(@NotNull @Pattern(regexp = "[a-f0-9]{64}") String replacementSha256,
                           @NotNull @Pattern(regexp = "APPROVED|REJECTED") String decision) {}

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/checkout-check",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.CheckoutCheck checkCodeProposalCheckout(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        requireConfiguredSource(snapshot);
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        if (codeMirror == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub code mirror is not configured");
        }
        if (!proposal.changed()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The code proposal contains no changes");
        }
        if (!checkoutSlot.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "A code checkout check is already running");
        }
        try {
            CodeProposalWorkspace.withAppliedCheckout(gitExecutable, codeMirror, snapshot.commitSha(),
                    snapshot.path(), snapshot.content(), proposal.replacement(), checkout -> {
                        String applied = Files.readString(checkout.resolve(snapshot.path()));
                        if (!ExecutionArtifact.fromDiff(applied).sha256().equals(proposal.replacementSha256())) {
                            throw new IOException("Applied content did not match the stored proposal");
                        }
                    });
            return codeSnapshots.saveCheckoutCheck(organizationId, taskId, repository, proposal, actor.getName());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Code checkout check interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The proposal could not be applied to the configured mirror");
        } finally {
            checkoutSlot.release();
        }
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/maven-tests",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.MavenTest runCodeProposalTests(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        requireConfiguredSource(snapshot);
        checkPolicy(organizationId, "RUN_CODE_PROPOSAL_TESTS");
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        if (codeMirror == null || !proposalTestsEnabled) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Code proposal tests are disabled");
        }
        if (!proposal.changed() || !"APPROVED".equals(proposal.reviewDecision())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An approved code change is required");
        }
        if (!checkoutSlot.tryAcquire()) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "A code checkout is already in use");
        }
        try {
            verifyPinnedSource(organizationId, snapshot);
            var result = new java.util.concurrent.atomic.AtomicReference<DockerProposalTests.Result>();
            CodeProposalWorkspace.withAppliedCheckout(gitExecutable, codeMirror, snapshot.commitSha(),
                    snapshot.path(), snapshot.content(), proposal.replacement(),
                    checkout -> result.set(new DockerProposalTests().run(checkout)));
            return codeSnapshots.saveMavenTest(organizationId, taskId, repository, proposal, result.get(), actor.getName());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Code proposal test interrupted");
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Maven test environment is unavailable");
        } finally {
            checkoutSlot.release();
        }
    }

    private void requireConfiguredSource(CodeSourceSnapshots.Snapshot snapshot) {
        if (!snapshot.path().equals(codeSourcePath)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Source path is no longer configured");
        }
    }

    private void verifyPinnedSource(UUID organizationId, CodeSourceSnapshots.Snapshot snapshot)
            throws InterruptedException {
        try {
            var pinned = github.sourceFileAtCommit(scopedUrl(organizationId, repository), snapshot.path(),
                    snapshot.commitSha(), snapshot.branch());
            if (!snapshot.repository().equalsIgnoreCase(pinned.head().repository())
                    || !snapshot.blobSha().equals(pinned.blobSha())
                    || !snapshot.content().equals(pinned.content())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub source no longer matches the task snapshot");
            }
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The saved source could not be verified on GitHub");
        }
    }

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication-readiness",
            headers = "X-AgentControl=1")
    CodePublicationReadiness codePublicationReadiness(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        requireConfiguredSource(snapshot);
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        try {
            var head = github.head(scopedUrl(organizationId, repository));
            return new CodePublicationReadiness(proposal.id(), proposal.replacementSha256(),
                    snapshot.commitSha(), head.sha(), proposal.changed(), "APPROVED".equals(proposal.reviewDecision()),
                    proposal.mavenTest() != null && "PASSED".equals(proposal.mavenTest().status())
                            && snapshot.commitSha().equals(proposal.mavenTest().commitSha()),
                    snapshot.repository().equalsIgnoreCase(head.repository())
                            && snapshot.branch().equals(head.branch()) && snapshot.commitSha().equals(head.sha()),
                    codeSnapshots.acceptanceReadiness(organizationId, taskId, proposal));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub branch check interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub target branch could not be verified");
        }
    }

    record CodePublicationReadiness(UUID proposalId, String replacementSha256, String baseCommitSha, String currentCommitSha,
                                    boolean changed, boolean approved, boolean mavenPassed, boolean baseCurrent,
                                    CodeSourceSnapshots.AcceptanceReadiness acceptance) {}

    @GetMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication",
            headers = "X-AgentControl=1")
    Map<String, Object> codePublication(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        var proposal = codeProposal(actor, organizationId, taskId, snapshotId, proposalId);
        return codeSnapshots.publication(organizationId, taskId, proposal);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication/refresh",
            headers = "X-AgentControl=1")
    Map<String, Object> observeCodePublication(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        checkPolicy(organizationId, "READ_GITHUB_PUBLICATION");
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        var publication = codeSnapshots.publication(organizationId, taskId, proposal);
        if (!"POSTED".equals(publication.get("status")) || !(publication.get("commit_sha") instanceof String commit)
                || !(publication.get("pull_request") instanceof String pullRequest)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A confirmed code pull request is required");
        }
        try {
            var pull = new GitHubReadClient.PublishedPull(snapshot.repository(), pullRequest,
                    GitHubReadClient.codePublicationBranch(proposalId), snapshot.branch(), commit);
            var startedAt = codeSnapshots.publicationObservationStartedAt();
            var observation = github.observe(scopedUrl(organizationId, repository), pull);
            codeSnapshots.observePublication(organizationId, taskId, proposal, commit, startedAt, observation);
            return codeSnapshots.publication(organizationId, taskId, proposal);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub publication check interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The code pull request state could not be verified");
        }
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication/checks",
            headers = "X-AgentControl=1")
    Map<String, Object> observeCodeChecks(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        var proposal = codeProposal(actor, organizationId, taskId, snapshotId, proposalId);
        checkPolicy(organizationId, "READ_GITHUB_PUBLICATION");
        var publication = codeSnapshots.publication(organizationId, taskId, proposal);
        if (!"POSTED".equals(publication.get("status")) || !(publication.get("commit_sha") instanceof String commit)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "A confirmed code pull request is required");
        }
        try {
            var startedAt = codeSnapshots.publicationObservationStartedAt();
            var checks = github.checks(scopedUrl(organizationId, repository), commit);
            codeSnapshots.observeChecks(organizationId, taskId, proposal, commit, startedAt, checks);
            return codeSnapshots.publication(organizationId, taskId, proposal);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub CI check interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub CI checks could not be verified");
        }
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication",
            headers = "X-AgentControl=1")
    Map<String, Object> publishCodeProposal(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId,
            @RequestParam(defaultValue = "false") boolean commitOnly) {
        if (!publicationEnabled) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub publication disabled");
        access.require(actor.getName(), organizationId, PUBLISH);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        requireConfiguredSource(snapshot);
        checkPolicy(organizationId, commitOnly ? "COMMIT_GITHUB_CODE_PROPOSAL" : "PUBLISH_GITHUB_CODE_PROPOSAL");
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        String url = scopedUrl(organizationId, repository);
        codeSnapshots.reservePublication(organizationId, taskId, repository, proposal, actor.getName(), commitOnly);
        try {
            github.publishCode(url, new GitHubReadClient.Publication(proposal.id(), snapshot.repository(),
                    snapshot.branch(), snapshot.commitSha(), proposal.replacement()), snapshot.path(), snapshot.blobSha(), commitOnly,
                    progress -> {
                        if (!codeSnapshots.publicationProgress(organizationId, taskId, proposal, progress)) {
                            throw new ResponseStatusException(HttpStatus.CONFLICT, "The publication checkpoint could not be saved");
                        }
                    });
        } catch (GitHubReadClient.StaleBase failure) {
            codeSnapshots.publicationProgress(organizationId, taskId, proposal, new GitHubReadClient.Progress("STALE_BASE", null, null));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            codeSnapshots.publicationProgress(organizationId, taskId, proposal, new GitHubReadClient.Progress("UNCERTAIN", null, null));
        } catch (IOException | GeneralSecurityException failure) {
            codeSnapshots.publicationProgress(organizationId, taskId, proposal, new GitHubReadClient.Progress("UNCERTAIN", null, null));
        }
        return codeSnapshots.publication(organizationId, taskId, proposal);
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/publication/reconcile",
            headers = "X-AgentControl=1")
    Map<String, Object> reconcileCodePublication(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        access.require(actor.getName(), organizationId, PUBLISH);
        var snapshot = codeSnapshot(actor, organizationId, taskId, snapshotId);
        checkPolicy(organizationId, "READ_GITHUB_PUBLICATION");
        var proposal = codeSnapshots.readProposal(organizationId, taskId, repository, snapshotId, proposalId);
        var publication = codeSnapshots.publication(organizationId, taskId, proposal);
        if (!"DRAFT_PR".equals(publication.get("mode")) || !"UNCERTAIN".equals(publication.get("status"))
                || !(publication.get("commit_sha") instanceof String commit)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An uncertain publication with a known commit is required");
        }
        try {
            var target = new GitHubReadClient.ReconciliationTarget(snapshot.repository(),
                    GitHubReadClient.codePublicationBranch(proposalId), snapshot.branch(), commit);
            var startedAt = codeSnapshots.publicationObservationStartedAt();
            github.reconcileCode(scopedUrl(organizationId, repository), target).ifPresent(pull ->
                    codeSnapshots.reconcilePublication(organizationId, taskId, proposal, startedAt, pull, actor.getName()));
            return codeSnapshots.publication(organizationId, taskId, proposal);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub publication check interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "The code pull request could not be verified");
        }
    }

    @PostMapping(value = "/api/organizations/{organizationId}/tasks/{taskId}/github-code-source/{snapshotId}/proposal/{proposalId}/java-syntax",
            headers = "X-AgentControl=1")
    CodeSourceSnapshots.SyntaxCheck checkCodeProposalSyntax(Principal actor, @PathVariable UUID organizationId,
            @PathVariable UUID taskId, @PathVariable UUID snapshotId, @PathVariable UUID proposalId) {
        access.require(actor.getName(), organizationId, PROPOSE);
        var proposal = codeProposal(actor, organizationId, taskId, snapshotId, proposalId);
        if (!proposal.path().endsWith(".java")) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, "The Java syntax check requires a .java file");
        }
        try {
            return codeSnapshots.saveSyntax(organizationId, taskId, proposal, JavaProposalSyntax.check(proposal.replacement()));
        } catch (IOException failure) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Java syntax check is unavailable");
        }
    }

    private GitHubReadClient.Source readConfiguredCodeSource(Principal actor, UUID organizationId, UUID taskId) {
        context(actor.getName(), organizationId, taskId);
        return readConfiguredCodeSource(organizationId);
    }

    private GitHubReadClient.Source readConfiguredCodeSource(UUID organizationId) {
        if (codeSourcePath.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub code source is not configured");
        }
        checkPolicy(organizationId, "READ_GITHUB_CODE_SOURCE");
        try {
            return github.sourceFile(scopedUrl(organizationId, repository), codeSourcePath);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "GitHub read interrupted");
        } catch (IOException | GeneralSecurityException failure) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "GitHub code source could not be verified");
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
        if (!policyAllows(organizationId, policy)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Organization policy does not allow this operation");
        }
    }

    private boolean policyAllows(UUID organizationId, String policy) {
        return !db.queryForList("""
                SELECT id FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = ? AND value = 'ALLOW'
                """, UUID.class, organizationId, policy).isEmpty();
    }
}
