package com.agentcontrol.app;

import com.agentcontrol.core.task.ProposalSourcePath;
import com.agentcontrol.app.organization.application.OrganizationAudit;

import com.agentcontrol.core.ExecutionArtifact;
import com.agentcontrol.core.TaskReadiness;
import com.agentcontrol.core.task.AutomaticProposalRecovery;
import com.agentcontrol.core.task.PublicationChecks;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
class CodeSourceSnapshots {
    private static final int MAX_CLAUDE_REQUESTS = 3;
    private static final int MAX_MODEL_REQUESTS = 3;
    private final JdbcTemplate db;
    private final OrganizationAudit audit;
    private final ObjectMapper json;

    CodeSourceSnapshots(JdbcTemplate db, OrganizationAudit audit, ObjectMapper json) {
        this.db = db;
        this.audit = audit;
        this.json = json;
    }

    @Transactional
    public Snapshot capture(UUID organization, UUID task, UUID repository, String path,
                            GitHubReadClient.Source source, String actor) {
        if (!ProposalSourcePath.isValid(path) ||
                !source.blobSha().equals(GitHubTextBlob.gitHash(source.content().getBytes(StandardCharsets.UTF_8)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub code source is invalid");
        }
        lockTaskRepository(organization, task, repository);
        var head = source.head();
        db.update("""
                INSERT INTO task_code_source_snapshot
                    (organization_id, task_id, id, repository_id, repository_name, branch,
                     file_path, commit_sha, blob_sha, content, captured_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, repository_id, file_path, commit_sha) DO NOTHING
                """, organization, task, UUID.randomUUID(), repository, head.repository(), head.branch(),
                path, head.sha(), source.blobSha(), source.content(), actor);
        UUID id = db.queryForObject("""
                SELECT id FROM task_code_source_snapshot
                WHERE organization_id = ? AND task_id = ? AND repository_id = ? AND file_path = ? AND commit_sha = ?
                """, UUID.class, organization, task, repository, path, head.sha());
        Snapshot snapshot = read(organization, task, repository, id);
        if (!snapshot.blobSha().equals(source.blobSha())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "GitHub code source differs from the existing snapshot");
        }
        return snapshot;
    }

    @Transactional
    public Proposal saveProposal(UUID organization, UUID task, UUID repository, UUID snapshotId,
                                 String model, String replacement, String actor) {
        return saveProposal(organization, task, repository, snapshotId, Provider.CLAUDE, model, replacement, actor);
    }

    @Transactional
    public Proposal saveProposal(UUID organization, UUID task, UUID repository, UUID snapshotId,
                                 Provider provider, String model, String replacement, String actor) {
        lockTaskRepository(organization, task, repository);
        return persistProposal(organization, task, repository, snapshotId, provider, model, replacement, actor);
    }

    private Proposal persistProposal(UUID organization, UUID task, UUID repository, UUID snapshotId,
                                     Provider provider, String model, String replacement, String actor) {
        var snapshot = read(organization, task, repository, snapshotId);
        var artifact = ExecutionArtifact.fromDiff(replacement);
        UUID id = UUID.randomUUID();
        int inserted = db.update("""
                INSERT INTO task_code_proposal (organization_id, task_id, snapshot_id, id, provider, model, replacement,
                    replacement_sha256, requested_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, snapshot_id, provider, model, replacement_sha256) DO NOTHING
                """, organization, task, snapshotId, id, provider.name(), model, artifact.content(), artifact.sha256(), actor);
        if (inserted > 0) {
            audit.record(organization, actor, provider.name() + "_CODE_PROPOSAL_SAVED", id.toString(), artifact.sha256());
        } else {
            id = db.queryForObject("""
                    SELECT id FROM task_code_proposal
                    WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND provider = ?
                        AND model = ? AND replacement_sha256 = ?
                    """, UUID.class, organization, task, snapshotId, provider.name(), model, artifact.sha256());
        }
        return readProposal(organization, task, snapshot, id);
    }

    @Transactional
    public Proposal saveAutomaticProposal(UUID organization, UUID task, UUID repository, UUID snapshotId,
                                          Provider provider, String model, String replacement, int attempt) {
        lockTaskRepository(organization, task, repository);
        checkAutomaticJob(organization, task, provider, attempt);
        var proposal = persistProposal(organization, task, repository, snapshotId, provider, model, replacement,
                JiraCodeProposalQueue.AUDIT_ACTOR);
        int completed = db.update("""
                UPDATE jira_code_proposal_job SET status = 'COMPLETED', finished_at = now(),
                    snapshot_id = ?, proposal_id = ?
                WHERE organization_id = ? AND task_id = ? AND provider = ? AND status = 'RUNNING' AND attempt_count = ?
                    AND EXISTS (SELECT 1 FROM engineering_task t
                        WHERE (t.organization_id, t.id) = (jira_code_proposal_job.organization_id, jira_code_proposal_job.task_id)
                            AND t.status = 'QUEUED')
                """, snapshotId, proposal.id(), organization, task, provider.name(), attempt);
        if (completed != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The automatic proposal job is no longer eligible");
        }
        return proposal;
    }

    Proposal readProposal(UUID organization, UUID task, UUID repository, UUID snapshotId, UUID proposalId) {
        return readProposal(organization, task, read(organization, task, repository, snapshotId), proposalId);
    }

    private Proposal readProposal(UUID organization, UUID task, Snapshot snapshot, UUID proposalId) {
        return db.query("""
                SELECT provider, model, replacement, replacement_sha256, requested_by, created_at,
                       syntax_result::text AS syntax_result, syntax_checked_at, review_decision, reviewed_by, reviewed_at,
                       checkout_checked_at, checkout_checked_by, maven_test_status, maven_test_at, maven_test_by, maven_test_commit_sha
                FROM task_code_proposal WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                """, (row, index) -> {
                    String replacement = row.getString("replacement");
                    String hash = row.getString("replacement_sha256");
                    if (!ExecutionArtifact.fromDiff(replacement).sha256().equals(hash)) {
                        throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored proposal failed checksum verification");
                    }
                    return new Proposal(proposalId, row.getString("provider"), row.getString("model"), snapshot.id(), snapshot.path(),
                            snapshot.commitSha(), snapshot.blobSha(), !snapshot.content().equals(replacement),
                            replacement, hash, row.getString("requested_by"),
                            row.getObject("created_at", OffsetDateTime.class),
                            readSyntax(proposalId, hash, row.getString("syntax_result"),
                                    row.getObject("syntax_checked_at", OffsetDateTime.class)),
                            row.getString("review_decision"), row.getString("reviewed_by"),
                            row.getObject("reviewed_at", OffsetDateTime.class),
                            CodeProposalPatch.create(snapshot.path(), snapshot.content(), replacement),
                            checkoutCheck(proposalId, snapshot.commitSha(), hash,
                                    row.getObject("checkout_checked_at", OffsetDateTime.class),
                                    row.getString("checkout_checked_by")),
                            mavenTest(proposalId, row.getString("maven_test_commit_sha"), hash, row.getString("maven_test_status"),
                                    row.getObject("maven_test_at", OffsetDateTime.class), row.getString("maven_test_by")));
                }, organization, task, snapshot.id(), proposalId).stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Code proposal not found"));
    }

    @Transactional
    public Proposal review(UUID organization, UUID task, UUID repository, UUID snapshotId, UUID proposalId,
                           String hash, String decision, String actor) {
        lockTaskRepository(organization, task, repository);
        var proposal = readProposal(organization, task, repository, snapshotId, proposalId);
        if (!hash.equals(proposal.replacementSha256())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Proposal hash does not match the reviewed content");
        }
        if (actor.equals(proposal.requestedBy())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A different reviewer is required");
        }
        if (proposal.reviewDecision() != null) {
            if (decision.equals(proposal.reviewDecision()) && actor.equals(proposal.reviewedBy())) return proposal;
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Code proposal already has a review decision");
        }
        db.update("""
                UPDATE task_code_proposal SET review_decision = ?, reviewed_by = ?, reviewed_at = now(), reviewed_sha256 = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                """, decision, actor, hash, organization, task, snapshotId, proposalId);
        audit.record(organization, actor, proposal.provider() + "_CODE_PROPOSAL_REVIEWED", proposalId.toString(), decision);
        return readProposal(organization, task, repository, snapshotId, proposalId);
    }

    @Transactional
    public CheckoutCheck saveCheckoutCheck(UUID organization, UUID task, UUID repository, Proposal proposal, String actor) {
        lockTaskRepository(organization, task, repository);
        var checked = db.query("""
                UPDATE task_code_proposal SET checkout_checked_at = now(), checkout_checked_by = ?,
                    checkout_replacement_sha256 = replacement_sha256
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ? AND replacement_sha256 = ?
                RETURNING checkout_checked_at
                """, (row, index) -> checkoutCheck(proposal.id(), proposal.commitSha(), proposal.replacementSha256(),
                        row.getObject("checkout_checked_at", OffsetDateTime.class), actor),
                actor, organization, task, proposal.snapshotId(), proposal.id(), proposal.replacementSha256())
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.CONFLICT, "Code proposal changed before the check was saved"));
        audit.record(organization, actor, "CODE_PROPOSAL_CHECKOUT_APPLIED", proposal.id().toString(),
                proposal.replacementSha256());
        return checked;
    }

    @Transactional
    public MavenTest saveMavenTest(UUID organization, UUID task, UUID repository, Proposal proposal,
                                   DockerProposalTests.Result result, String actor) {
        lockTaskRepository(organization, task, repository);
        var run = db.query("""
                UPDATE task_code_proposal SET maven_test_status = ?, maven_test_at = now(), maven_test_by = ?,
                    maven_test_sha256 = replacement_sha256, maven_test_commit_sha = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ? AND replacement_sha256 = ?
                    AND review_decision = 'APPROVED'
                RETURNING maven_test_at
                """, (row, index) -> mavenTest(proposal.id(), proposal.commitSha(), proposal.replacementSha256(),
                        result.name(), row.getObject("maven_test_at", OffsetDateTime.class), actor),
                result.name(), actor, proposal.commitSha(), organization, task, proposal.snapshotId(), proposal.id(), proposal.replacementSha256())
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.CONFLICT, "The approved proposal is no longer available"));
        audit.record(organization, actor, "CODE_PROPOSAL_MAVEN_TESTED", proposal.id().toString(), result.name());
        return run;
    }

    private static MavenTest mavenTest(UUID id, String commit, String hash, String status, OffsetDateTime time, String actor) {
        return status == null ? null : new MavenTest(id, status, commit, hash, time, actor);
    }

    private static CheckoutCheck checkoutCheck(UUID proposalId, String commit, String hash,
                                                OffsetDateTime time, String actor) {
        return time == null ? null : new CheckoutCheck(proposalId, "APPLIED", commit, hash, time, actor);
    }

    List<Map<String, Object>> acceptanceEvidence(UUID organization, UUID task, Proposal proposal) {
        return db.queryForList("""
                SELECT criterion_number, result, evidence, reviewed_by, reviewed_at
                FROM code_proposal_acceptance_evidence
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                ORDER BY criterion_number
                """, organization, task, proposal.snapshotId(), proposal.id());
    }

    @Transactional
    public void recordAcceptanceEvidence(UUID organization, UUID task, UUID repository, Proposal proposal,
                                         int criterion, String hash, String result, String evidence, String actor) {
        lockTaskRepository(organization, task, repository);
        if (criterion < 1 || criterion > acceptanceCriterionCount(organization, task)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Jira acceptance criterion not found");
        }
        if (actor.equals(proposal.requestedBy())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A different reviewer is required");
        }
        if (!proposal.replacementSha256().equals(hash) || publication(organization, task, proposal).get("status") != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Expected the checksum of an unpublished proposal");
        }
        db.update("""
                INSERT INTO code_proposal_acceptance_evidence
                    (organization_id, task_id, snapshot_id, proposal_id, criterion_number, result, evidence, reviewed_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (organization_id, task_id, snapshot_id, proposal_id, criterion_number)
                DO UPDATE SET result = EXCLUDED.result, evidence = EXCLUDED.evidence,
                    reviewed_by = EXCLUDED.reviewed_by, reviewed_at = now()
                """, organization, task, proposal.snapshotId(), proposal.id(), criterion, result, evidence.strip(), actor);
        audit.record(organization, actor, "CODE_PROPOSAL_ACCEPTANCE_EVIDENCE", proposal.id().toString(),
                "AC-" + criterion + ":" + result);
    }

    private int acceptanceCriterionCount(UUID organization, UUID task) {
        String description = db.queryForObject("""
                SELECT issue_description FROM engineering_task WHERE organization_id = ? AND id = ?
                """, String.class, organization, task);
        return TaskReadiness.criteria(description).size();
    }

    record AcceptanceReadiness(boolean required, int expected, int passed) {
        boolean satisfied() {
            return !required || (expected > 0 && expected == passed);
        }
    }

    AcceptanceReadiness acceptanceReadiness(UUID organization, UUID task, Proposal proposal) {
        var policy = db.queryForList("""
                SELECT value FROM organization_configuration WHERE organization_id = ? AND kind = 'policies'
                    AND name = 'REQUIRE_JIRA_ACCEPTANCE_EVIDENCE' FOR SHARE
                """, String.class, organization);
        if (!policy.contains("ALLOW")) return new AcceptanceReadiness(false, 0, 0);
        int expected = acceptanceCriterionCount(organization, task);
        int passed = db.queryForObject("""
                SELECT count(*) FROM code_proposal_acceptance_evidence
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND proposal_id = ?
                    AND result = 'PASS' AND criterion_number BETWEEN 1 AND ?
                """, Integer.class, organization, task, proposal.snapshotId(), proposal.id(), expected);
        return new AcceptanceReadiness(true, expected, passed);
    }

    @Transactional
    public void reservePublication(UUID organization, UUID task, UUID repository, Proposal proposal, String actor) {
        reservePublication(organization, task, repository, proposal, actor, false);
    }

    @Transactional
    public void reservePublication(UUID organization, UUID task, UUID repository, Proposal proposal, String actor, boolean commitOnly) {
        if ("CANCELLED".equals(lockTaskRepository(organization, task, repository))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cancelled Jira tasks cannot publish code proposals");
        }
        if (!acceptanceReadiness(organization, task, proposal).satisfied()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Passing evidence is required for every Jira acceptance criterion");
        }
        if (!proposal.changed() || db.update("""
                UPDATE task_code_proposal SET publication_status = 'PREPARING', publication_by = ?, publication_at = now(),
                    publication_mode = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                    AND replacement_sha256 = ? AND reviewed_sha256 = replacement_sha256
                    AND review_decision = 'APPROVED' AND maven_test_status = 'PASSED'
                    AND maven_test_sha256 = replacement_sha256 AND maven_test_commit_sha = ?
                    AND EXISTS (SELECT 1 FROM task_code_source_snapshot source
                        WHERE (source.organization_id, source.task_id, source.id) =
                            (task_code_proposal.organization_id, task_code_proposal.task_id, task_code_proposal.snapshot_id)
                            AND source.commit_sha = task_code_proposal.maven_test_commit_sha)
                    AND (publication_status IS NULL OR
                         (publication_status = 'UNCERTAIN' AND publication_commit IS NULL))
                """, actor, commitOnly ? "COMMIT_ONLY" : "DRAFT_PR", organization, task,
                proposal.snapshotId(), proposal.id(), proposal.replacementSha256(), proposal.commitSha()) != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Publication requires an approved, tested change and an available attempt");
        }
        audit.record(organization, actor, "CODE_PUBLICATION_RESERVED", proposal.id().toString(), proposal.replacementSha256());
    }

    @Transactional
    public boolean publicationProgress(UUID organization, UUID task, Proposal proposal, GitHubReadClient.Progress progress) {
        var publishers = db.queryForList("""
                UPDATE task_code_proposal SET publication_status = incoming.status,
                    publication_commit = COALESCE(incoming.commit_sha, publication_commit), publication_pr = incoming.pull_request,
                    publication_remote_state = CASE WHEN incoming.status = 'POSTED' THEN 'DRAFT' ELSE publication_remote_state END,
                    publication_remote_head_sha = CASE WHEN incoming.status = 'POSTED' THEN incoming.commit_sha ELSE publication_remote_head_sha END,
                    publication_remote_at = CASE WHEN incoming.status = 'POSTED' THEN now() ELSE publication_remote_at END
                FROM (VALUES (CAST(? AS text), CAST(? AS text), CAST(? AS text))) incoming(status, commit_sha, pull_request)
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                    AND publication_status IN ('PREPARING', 'COMMIT_CREATED', 'BRANCH_CREATED')
                    AND CASE incoming.status
                        WHEN 'PREPARING' THEN publication_status = 'PREPARING'
                        WHEN 'STALE_BASE' THEN publication_status = 'PREPARING'
                        WHEN 'COMMIT_CREATED' THEN publication_status = 'PREPARING' AND incoming.commit_sha IS NOT NULL
                        WHEN 'BRANCH_CREATED' THEN publication_status = 'COMMIT_CREATED'
                            AND incoming.commit_sha = publication_commit
                        WHEN 'POSTED' THEN publication_mode = 'DRAFT_PR' AND publication_status = 'BRANCH_CREATED'
                            AND incoming.commit_sha = publication_commit AND incoming.pull_request IS NOT NULL
                        WHEN 'UNCERTAIN' THEN true
                        ELSE false
                    END
                RETURNING publication_by
                """, String.class, progress.status(), progress.commit(), progress.pullRequest(),
                organization, task, proposal.snapshotId(), proposal.id());
        if (publishers.isEmpty()) return false;
        if (!"PREPARING".equals(progress.status())) {
            audit.record(organization, publishers.getFirst(), "CODE_PUBLICATION_PROGRESS", proposal.id().toString(),
                    progress.status());
        }
        return true;
    }

    Map<String, Object> publication(UUID organization, UUID task, Proposal proposal) {
        return db.queryForMap("""
                SELECT CASE WHEN publication_mode = 'DRAFT_PR'
                            AND publication_status IN ('COMMIT_CREATED', 'BRANCH_CREATED')
                            AND publication_at <= now() - interval '2 minutes'
                        THEN 'UNCERTAIN' ELSE publication_status END AS status,
                       publication_commit AS commit_sha, publication_pr AS pull_request,
                       publication_by AS requested_by, publication_at AS requested_at,
                       publication_remote_state AS remote_state, publication_remote_at AS remote_checked_at,
                       publication_remote_head_sha AS remote_head_sha, publication_mode AS mode,
                       publication_checks_state AS checks_state, publication_checks_at AS checks_checked_at
                FROM task_code_proposal WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                """, organization, task, proposal.snapshotId(), proposal.id());
    }

    OffsetDateTime publicationObservationStartedAt() {
        return db.queryForObject("SELECT clock_timestamp()", (row, index) -> row.getObject(1, OffsetDateTime.class));
    }

    void observePublication(UUID organization, UUID task, Proposal proposal, String commit,
                            OffsetDateTime startedAt, GitHubReadClient.Observation observation) {
        db.update("""
                UPDATE task_code_proposal SET publication_remote_state = ?, publication_remote_at = ?,
                    publication_remote_head_sha = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                    AND publication_status = 'POSTED' AND publication_commit = ?
                    AND (publication_remote_at IS NULL OR publication_remote_at < ?)
                """, observation.status(), startedAt, observation.headSha(),
                organization, task, proposal.snapshotId(), proposal.id(), commit, startedAt);
    }

    void observeChecks(UUID organization, UUID task, Proposal proposal, String commit,
                       OffsetDateTime startedAt, PublicationChecks checks) {
        db.update("""
                UPDATE task_code_proposal SET publication_checks_state = ?, publication_checks_at = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                    AND publication_status = 'POSTED' AND publication_commit = ?
                    AND (publication_checks_at IS NULL OR publication_checks_at < ?)
                """, checks.state().name(), startedAt, organization, task, proposal.snapshotId(), proposal.id(), commit, startedAt);
    }

    @Transactional
    public void reconcilePublication(UUID organization, UUID task, Proposal proposal, OffsetDateTime startedAt,
                                     GitHubReadClient.ReconciledPull pull, String actor) {
        int reconciled = db.update("""
                UPDATE task_code_proposal SET publication_status = 'POSTED', publication_pr = ?,
                    publication_remote_state = ?, publication_remote_head_sha = ?, publication_remote_at = ?
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ?
                    AND publication_mode = 'DRAFT_PR' AND publication_commit = ?
                    AND (publication_status = 'UNCERTAIN' OR
                        (publication_status IN ('COMMIT_CREATED', 'BRANCH_CREATED')
                            AND publication_at <= now() - interval '2 minutes'))
                """, pull.url(), pull.observation().status(), pull.observation().headSha(), startedAt,
                organization, task, proposal.snapshotId(), proposal.id(), pull.observation().headSha());
        if (reconciled == 1) {
            audit.record(organization, actor, "CODE_PUBLICATION_RECONCILED", proposal.id().toString(),
                    pull.observation().status());
        }
    }

    SyntaxCheck saveSyntax(UUID organization, UUID task, Proposal proposal, JavaProposalSyntax.Result result)
            throws JsonProcessingException {
        var checkedAt = db.query("""
                UPDATE task_code_proposal SET syntax_result = CAST(? AS jsonb), syntax_checked_at = now(),
                    syntax_replacement_sha256 = replacement_sha256
                WHERE organization_id = ? AND task_id = ? AND snapshot_id = ? AND id = ? AND replacement_sha256 = ?
                RETURNING syntax_checked_at
                """, (row, index) -> row.getObject("syntax_checked_at", OffsetDateTime.class), json.writeValueAsString(result),
                organization, task, proposal.snapshotId(), proposal.id(), proposal.replacementSha256())
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.CONFLICT, "Code proposal changed before the check was saved"));
        return new SyntaxCheck(proposal.id(), proposal.replacementSha256(), "JAVA_21_SYNTAX", result, checkedAt);
    }

    private SyntaxCheck readSyntax(UUID proposalId, String hash, String value, OffsetDateTime checkedAt) {
        if (value == null) return null;
        try {
            return new SyntaxCheck(proposalId, hash, "JAVA_21_SYNTAX",
                    json.readValue(value, JavaProposalSyntax.Result.class), checkedAt);
        } catch (JsonProcessingException invalid) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored syntax check is invalid");
        }
    }

    private String lockTaskRepository(UUID organization, UUID task, UUID repository) {
        return db.queryForList("""
                SELECT status FROM engineering_task
                WHERE organization_id = ? AND id = ? AND repository_id = ? AND mode = 'JIRA'
                FOR NO KEY UPDATE
                """, String.class, organization, task, repository).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "GitHub task repository changed"));
    }

    @Transactional
    public int reserveClaudeRequest(UUID organization, UUID task, UUID repository, String actor, Integer attempt) {
        lockTaskRepository(organization, task, repository);
        reserveAutomaticModelRequest(organization, task, Provider.CLAUDE, attempt);
        int reserved = db.query("""
                UPDATE jira_issue_inbox i SET claude_request_count = i.claude_request_count + 1
                FROM engineering_task t
                WHERE (i.organization_id, i.issue_id) = (t.organization_id, t.jira_issue_id)
                    AND t.organization_id = ? AND t.id = ? AND i.claude_request_count < ?
                RETURNING i.claude_request_count
                """, (row, index) -> row.getInt(1), organization, task, MAX_CLAUDE_REQUESTS)
                .stream().findFirst().orElse(0);
        if (reserved == 0) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Claude request limit reached for this Jira issue");
        }
        audit.record(organization, actor, "CLAUDE_CODE_REQUEST_RESERVED", task.toString(), "CLAUDE");
        return reserved;
    }

    void recordClaudeUsage(UUID organization, UUID task, int reservation, String model, ClaudeCodeProposal.Usage usage) {
        db.update("""
                INSERT INTO jira_claude_usage (organization_id, issue_id, reservation_number, task_id, model,
                    input_tokens, output_tokens)
                SELECT t.organization_id, t.jira_issue_id, ?, t.id, ?, ?, ?
                FROM engineering_task t JOIN jira_issue_inbox i
                    ON (t.organization_id, t.jira_issue_id) = (i.organization_id, i.issue_id)
                WHERE t.organization_id = ? AND t.id = ? AND i.claude_request_count >= ?
                ON CONFLICT (organization_id, issue_id, reservation_number) DO NOTHING
                """, reservation, model, usage.inputTokens(), usage.outputTokens(), organization, task, reservation);
    }

    @Transactional
    public void reserveModelRequest(UUID organization, UUID task, UUID repository, String actor, Provider provider, Integer attempt) {
        lockTaskRepository(organization, task, repository);
        reserveAutomaticModelRequest(organization, task, provider, attempt);
        if (provider == Provider.CLAUDE) throw new IllegalArgumentException("Claude uses numbered reservations");
        String column = requestCountColumn(provider);
        int updated = db.update("""
                UPDATE jira_issue_inbox i SET %1$s = i.%1$s + 1
                FROM engineering_task t
                WHERE (i.organization_id, i.issue_id) = (t.organization_id, t.jira_issue_id)
                    AND t.organization_id = ? AND t.id = ? AND i.%1$s < ?
                """.formatted(column), organization, task, MAX_MODEL_REQUESTS);
        if (updated != 1) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Provider request limit reached for this Jira issue");
        audit.record(organization, actor, provider.name() + "_CODE_REQUEST_RESERVED", task.toString(), provider.name());
    }

    private void reserveAutomaticModelRequest(UUID organization, UUID task, Provider provider, Integer attempt) {
        if (attempt == null) return;
        checkAutomaticJob(organization, task, provider, attempt);
        int reserved = db.update("""
                UPDATE jira_code_proposal_job SET model_request_reserved = true
                WHERE organization_id = ? AND task_id = ? AND provider = ? AND status = 'RUNNING' AND attempt_count = ?
                    AND model_request_reserved IS FALSE
                    AND started_at >= now() - make_interval(secs => ?)
                """, organization, task, provider.name(), attempt, AutomaticProposalRecovery.MAX_RUNNING_TIME.toSeconds());
        if (reserved != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Automatic model request already reserved or expired");
        }
    }

    private void checkAutomaticJob(UUID organization, UUID task, Provider provider, int attempt) {
        var allowed = db.queryForList("""
                SELECT name FROM organization_configuration
                WHERE organization_id = ? AND kind = 'policies' AND value = 'ALLOW'
                    AND name IN ('AUTO_GENERATE_JIRA_CODE_PROPOSAL', 'READ_GITHUB_CODE_SOURCE', ?)
                FOR SHARE
                """, String.class, organization, "GENERATE_" + provider.name() + "_CODE_PROPOSAL");
        if (allowed.stream().distinct().count() != 3) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Automatic code proposal is no longer permitted");
        }
        if (db.queryForList("""
                SELECT j.task_id FROM jira_code_proposal_job j JOIN engineering_task t
                    ON (t.organization_id, t.id) = (j.organization_id, j.task_id)
                WHERE j.organization_id = ? AND j.task_id = ? AND j.provider = ?
                    AND j.status = 'RUNNING' AND t.status = 'QUEUED' AND j.attempt_count = ?
                """, UUID.class, organization, task, provider.name(), attempt).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Automatic code proposal is no longer active");
        }
    }

    Map<String, Object> claudeUsage(UUID organization, UUID task, UUID repository) {
        return db.queryForMap("""
                SELECT count(u.reservation_number) AS measured_requests,
                       COALESCE(sum(u.input_tokens), 0) AS input_tokens,
                       COALESCE(sum(u.output_tokens), 0) AS output_tokens
                FROM engineering_task t LEFT JOIN jira_claude_usage u
                    ON (u.organization_id, u.issue_id) = (t.organization_id, t.jira_issue_id)
                WHERE t.organization_id = ? AND t.id = ? AND t.repository_id = ?
                """, organization, task, repository);
    }

    RequestQuota claudeQuota(UUID organization, UUID task, UUID repository) {
        return requestQuota(organization, task, repository, Provider.CLAUDE);
    }

    RequestQuota openAiQuota(UUID organization, UUID task, UUID repository) {
        return requestQuota(organization, task, repository, Provider.OPENAI);
    }

    RequestQuota requestQuota(UUID organization, UUID task, UUID repository, Provider provider) {
        int limit = provider == Provider.CLAUDE ? MAX_CLAUDE_REQUESTS : MAX_MODEL_REQUESTS;
        int used = db.query("""
                SELECT i.%s
                FROM jira_issue_inbox i JOIN engineering_task t
                    ON (i.organization_id, i.issue_id) = (t.organization_id, t.jira_issue_id)
                WHERE t.organization_id = ? AND t.id = ? AND t.repository_id = ? AND t.mode = 'JIRA'
                """.formatted(requestCountColumn(provider)), (row, index) -> row.getInt(1), organization, task, repository)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "GitHub task not configured"));
        return new RequestQuota(limit, Math.max(0, limit - used));
    }

    static String requestCountColumn(Provider provider) {
        return switch (provider) {
            case CLAUDE -> "claude_request_count";
            case OPENAI -> "openai_request_count";
            case DEEPSEEK -> "deepseek_request_count";
            case GEMINI -> "gemini_request_count";
        };
    }

    record RequestQuota(int limit, int remaining) {}

    Map<String, Object> automaticJob(UUID organization, UUID task) {
        return db.queryForList("""
                SELECT provider, ?::integer AS max_attempts, CASE WHEN status = 'RUNNING' AND started_at < now() - make_interval(secs => ?)
                    THEN 'INTERRUPTED' ELSE status END AS status, snapshot_id, proposal_id,
                    attempt_count, failure_reason, model_request_reserved, started_at, finished_at,
                    CASE WHEN status = 'QUEUED' AND attempt_count > 0 THEN queued_at END AS retry_available_at,
                    status = 'FAILED' AND attempt_count < ?
                        AND failure_reason IS DISTINCT FROM 'QUOTA_EXHAUSTED'
                        AND (failure_reason IS DISTINCT FROM ? OR model_request_reserved IS FALSE) AS retry_eligible
                FROM jira_code_proposal_job WHERE organization_id = ? AND task_id = ?
                """, AutomaticProposalRecovery.MAX_ATTEMPTS, AutomaticProposalRecovery.MAX_RUNNING_TIME.toSeconds(),
                AutomaticProposalRecovery.MAX_ATTEMPTS, AutomaticProposalRecovery.INTERRUPTED,
                organization, task).stream().findFirst().orElseGet(() -> Map.of("status", "NOT_QUEUED"));
    }

    Snapshot read(UUID organization, UUID task, UUID repository, UUID id) {
        var snapshot = db.query("""
                SELECT id, repository_name, branch, file_path, commit_sha, blob_sha, content, captured_by, captured_at
                FROM task_code_source_snapshot
                WHERE organization_id = ? AND task_id = ? AND repository_id = ? AND id = ?
                """, (row, index) -> new Snapshot(row.getObject("id", UUID.class), row.getString("repository_name"),
                        row.getString("branch"), row.getString("file_path"), row.getString("commit_sha"),
                        row.getString("blob_sha"), row.getString("content"), row.getString("captured_by"),
                        row.getObject("captured_at", OffsetDateTime.class)), organization, task, repository, id)
                .stream().findFirst().orElseThrow(() ->
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Code source snapshot not found"));
        if (!snapshot.blobSha().equals(GitHubTextBlob.gitHash(snapshot.content().getBytes(StandardCharsets.UTF_8)))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stored code source failed checksum verification");
        }
        return snapshot;
    }

    List<Map<String, Object>> list(UUID organization, UUID task, UUID repository) {
        return db.queryForList("""
                SELECT id, repository_name, branch, file_path, commit_sha, blob_sha, captured_at
                FROM task_code_source_snapshot WHERE organization_id = ? AND task_id = ? AND repository_id = ?
                ORDER BY captured_at DESC, id DESC LIMIT 30
                """, organization, task, repository);
    }

    List<Map<String, Object>> proposals(UUID organization, UUID task, UUID repository, UUID snapshotId) {
        return db.queryForList("""
                SELECT p.id, p.provider, p.model, p.replacement_sha256, p.created_at
                FROM task_code_proposal p JOIN task_code_source_snapshot s
                    ON (p.organization_id, p.task_id, p.snapshot_id) = (s.organization_id, s.task_id, s.id)
                WHERE p.organization_id = ? AND p.task_id = ? AND s.repository_id = ? AND p.snapshot_id = ?
                ORDER BY p.created_at DESC, p.id DESC LIMIT 30
                """, organization, task, repository, snapshotId);
    }

    record Snapshot(UUID id, String repository, String branch, String path, String commitSha,
                    String blobSha, String content, String capturedBy, OffsetDateTime capturedAt) {}

    enum Provider { CLAUDE, OPENAI, GEMINI, DEEPSEEK }

    record Proposal(UUID id, String provider, String model, UUID snapshotId, String path, String commitSha,
                    String blobSha, boolean changed, String replacement, String replacementSha256,
                    String requestedBy, OffsetDateTime createdAt, SyntaxCheck syntax, String reviewDecision,
                    String reviewedBy, OffsetDateTime reviewedAt, String patch, CheckoutCheck checkoutCheck, MavenTest mavenTest) {}

    record MavenTest(UUID proposalId, String status, String commitSha, String replacementSha256,
                     OffsetDateTime testedAt, String testedBy) {}

    record CheckoutCheck(UUID proposalId, String status, String commitSha, String replacementSha256,
                         OffsetDateTime checkedAt, String checkedBy) {}

    record SyntaxCheck(UUID proposalId, String replacementSha256, String check, JavaProposalSyntax.Result result,
                       OffsetDateTime checkedAt) {}
}
