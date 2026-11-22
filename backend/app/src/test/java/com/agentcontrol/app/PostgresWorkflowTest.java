package com.agentcontrol.app;

import com.agentcontrol.core.DocumentationProposal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_POSTGRES_URL", matches = "jdbc:postgresql:.+")
class PostgresWorkflowTest {
    @Test
    void migratesAndRunsJiraTasksAndPublicationReviewsWithRealTransactions() {
        var datasource = new PGSimpleDataSource();
        datasource.setURL(System.getenv("AGENTCONTROL_TEST_POSTGRES_URL"));
        String user = System.getenv("AGENTCONTROL_TEST_POSTGRES_USER");
        String password = System.getenv("AGENTCONTROL_TEST_POSTGRES_PASSWORD");
        if (user != null) datasource.setUser(user);
        if (password != null) datasource.setPassword(password);
        String schema = "agentcontrol_test_" + UUID.randomUUID().toString().replace("-", "");
        datasource.setCurrentSchema(schema);
        var flyway = Flyway.configure().dataSource(datasource).schemas(schema).defaultSchema(schema)
                .cleanDisabled(false).load();

        try {
            flyway.migrate();
            try (var context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",
                        Map.of("agentcontrol.worker.fixture-isolation", "IN_PROCESS")));
                context.registerBean(DataSource.class, () -> datasource);
                context.registerBean(JdbcTemplate.class, () -> new JdbcTemplate(datasource));
                context.registerBean(JdbcTransactionManager.class, () -> new JdbcTransactionManager(datasource));
                context.register(Transactions.class, JiraIntake.class, JiraTaskAssignment.class, MockPolicies.class,
                        FixtureExecution.class, MockTaskExecution.class, DocumentationPublicationReviews.class,
                        OrganizationAudit.class);
                context.refresh();
                exerciseWorkflow(context);
            }
        } finally {
            flyway.clean();
        }
    }

    private static void exerciseWorkflow(AnnotationConfigApplicationContext context) {
        var db = context.getBean(JdbcTemplate.class);
        var intake = context.getBean(JiraIntake.class);
        var assignment = context.getBean(JiraTaskAssignment.class);
        var reviews = context.getBean(DocumentationPublicationReviews.class);
        UUID org = UUID.randomUUID();
        UUID foreignOrg = UUID.randomUUID();
        UUID repository = UUID.randomUUID();
        UUID agent = UUID.randomUUID();
        UUID publicationPolicy = UUID.randomUUID();
        db.update("INSERT INTO organization (id, name) VALUES (?, 'Fixture'), (?, 'Other fixture')", org, foreignOrg);
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'repositories', ?, 'Fixture repo', 'https://github.com/fixture/project'),
                       (?, 'agents', ?, 'Fixture agent', 'MOCK'),
                       (?, 'policies', ?, 'RUN_MOCK', 'ALLOW'),
                       (?, 'policies', ?, 'PUBLISH_GITHUB_README', 'REQUIRE_APPROVAL')
                """, org, repository, org, agent, org, UUID.randomUUID(), org, publicationPolicy);

        intake.receive(org, "10001", "FIX-1", "FIX", "jira:issue_created", null);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM engineering_task", Integer.class));
        assertEquals(1, intake.mapProject(org, "FIX", repository).get("queuedTasks"));
        intake.receive(org, "10001", "FIX-1", "FIX", "jira:issue_updated", null);
        assertEquals(1, db.queryForObject("SELECT count(*) FROM engineering_task", Integer.class));
        UUID task = db.queryForObject("SELECT id FROM engineering_task", UUID.class);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, task)).getStatusCode());

        assignment.grant(org, repository, agent);
        assignment.updateGrant(org, repository, agent, true, false);
        assignment.assignNext();
        assertEquals(List.of("QUEUED"), assignment.events(org, task).stream().map(event -> event.get("status")).toList());
        assignment.updateGrant(org, repository, agent, true, true);
        assignment.assignNext();
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, task).stream()
                .map(event -> event.get("status")).toList());
        var runs = context.getBean(FixtureExecution.class).list(org, task);
        assertEquals(1, runs.size());
        assertEquals(true, runs.getFirst().get("fixture_passed"));
        assertNotNull(runs.getFirst().get("artifact_sha256"));
        assertEquals(List.of(), context.getBean(FixtureExecution.class).list(foreignOrg, task));

        intake.receive(org, "10002", "FIX-2", "FIX", "jira:issue_created", null);
        UUID blockedTask = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10002'", UUID.class);
        assignment.assignNext();
        assignment.updateGrant(org, repository, agent, false, true);
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "BLOCKED"), assignment.events(org, blockedTask).stream()
                .map(event -> event.get("status")).toList());
        assertTrue(context.getBean(FixtureExecution.class).list(org, blockedTask).isEmpty());

        var retry = assignment.retry(org, blockedTask, "operator");
        UUID retryId = (UUID) retry.get("id");
        assertEquals(blockedTask, retry.get("retry_of"));
        assertEquals(retryId, assignment.retry(org, blockedTask, "operator").get("id"));
        intake.receive(org, "10002", "FIX-2", "FIX", "jira:issue_updated", null);
        assertEquals(2, db.queryForObject("SELECT count(*) FROM engineering_task WHERE jira_issue_id = '10002'", Integer.class));
        assertEquals(List.of("QUEUED"), assignment.events(org, retryId).stream().map(event -> event.get("status")).toList());
        assignment.updateGrant(org, repository, agent, true, true);
        assignment.assignNext();
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, retryId).stream()
                .map(event -> event.get("status")).toList());
        assertEquals("BLOCKED", db.queryForObject("SELECT status FROM engineering_task WHERE id = ?", String.class, blockedTask));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.retry(org, retryId, "operator")).getStatusCode());

        var proposal = seedProposal(db, org, task);
        var firstReview = reviews.request(proposal, "operator");
        UUID reviewId = (UUID) firstReview.get("id");
        String commit = (String) firstReview.get("base_commit_sha");
        String hash = (String) firstReview.get("proposal_sha256");
        assertEquals(reviewId, reviews.request(proposal, "operator").get("id"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                reviews.decide(proposal, reviewId, commit, "0".repeat(64), "APPROVED", null, "operator")).getStatusCode());

        db.update("UPDATE organization_configuration SET value = 'ALLOW' WHERE organization_id = ? AND id = ?",
                org, publicationPolicy);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                reviews.decide(proposal, reviewId, commit, hash, "APPROVED", null, "operator")).getStatusCode());
        UUID replacement = (UUID) reviews.request(proposal, "operator").get("id");
        assertNotEquals(reviewId, replacement);
        reviews.decide(proposal, replacement, commit, hash, "APPROVED", null, "operator");
        assertTrue(reviews.list(proposal).stream().anyMatch(review -> replacement.equals(review.get("id"))
                && "APPROVED".equals(review.get("status")) && Boolean.TRUE.equals(review.get("policy_current"))));
        db.update("""
                UPDATE documentation_publication_review SET automated_checks_at = NULL, automated_checks_version = NULL
                WHERE organization_id = ? AND id = ?
                """, org, replacement);
        assertTrue(reviews.list(proposal).stream().anyMatch(review -> replacement.equals(review.get("id"))
                && Boolean.FALSE.equals(review.get("automated_checks_current"))));
        assertEquals(replacement, reviews.request(proposal, "operator").get("id"));
        assertTrue(reviews.list(proposal).stream().anyMatch(review -> replacement.equals(review.get("id"))
                && "APPROVED".equals(review.get("status")) && Boolean.TRUE.equals(review.get("automated_checks_current"))
                && review.get("automated_checks_at") != null));
        assertEquals(List.of(), reviews.list(new DocumentationPublicationReviews.Proposal(
                foreignOrg, task, proposal.snapshotId(), proposal.proposalId())));

        var revisionProposal = seedProposal(db, org, retryId);
        var revisionReview = reviews.request(revisionProposal, "operator");
        UUID revisionReviewId = (UUID) revisionReview.get("id");
        reviews.decide(revisionProposal, revisionReviewId, (String) revisionReview.get("base_commit_sha"),
                (String) revisionReview.get("proposal_sha256"), "REJECTED", "Clarify the setup summary.", "operator");
        assertEquals("Clarify the setup summary.", reviews.list(revisionProposal).getFirst().get("revision_note"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> reviews.request(revisionProposal, "operator")).getStatusCode());

        UUID revisedId = UUID.randomUUID();
        var revisedArtifact = DocumentationProposal.appendSummary("A fixture project.",
                "This fixture project includes a short README setup summary.");
        db.update("""
                INSERT INTO documentation_proposal (organization_id, task_id, snapshot_id, id, model,
                    content, sha256, requested_by, revises_proposal_id)
                VALUES (?, ?, ?, ?, 'fixture', ?, ?, 'operator', ?)
                """, org, retryId, revisionProposal.snapshotId(), revisedId, revisedArtifact.content(),
                revisedArtifact.sha256(), revisionProposal.proposalId());
        var revisedProposal = new DocumentationPublicationReviews.Proposal(org, retryId, revisionProposal.snapshotId(), revisedId);
        assertEquals("PENDING", reviews.request(revisedProposal, "operator").get("status"));

        var publisher = new DocumentationPublisher(db, new TransactionTemplate(context.getBean(JdbcTransactionManager.class)));
        db.update("""
                INSERT INTO documentation_publication (organization_id, task_id, snapshot_id, proposal_id,
                    review_id, requested_by, status, branch, commit_sha)
                VALUES (?, ?, ?, ?, ?, 'operator', 'BRANCH_CREATED', ?, ?)
                """, org, task, proposal.snapshotId(), proposal.proposalId(), replacement,
                GitHubReadClient.publicationBranch(proposal.proposalId()), "c".repeat(40));
        assertEquals(false, publisher.status(proposal).get("reconcile_eligible"));
        db.update("UPDATE documentation_publication SET updated_at = now() - interval '3 minutes' WHERE proposal_id = ?",
                proposal.proposalId());
        assertEquals(true, publisher.status(proposal).get("reconcile_eligible"));
    }

    private static DocumentationPublicationReviews.Proposal seedProposal(JdbcTemplate db, UUID org, UUID task) {
        UUID snapshot = UUID.randomUUID();
        UUID proposal = UUID.randomUUID();
        String source = "A fixture project.";
        String blob = GitHubTextBlob.gitHash(source.getBytes(StandardCharsets.UTF_8));
        db.update("""
                INSERT INTO task_source_snapshot (organization_id, task_id, id, repository_name, branch,
                    commit_sha, blob_sha, content, requested_by)
                VALUES (?, ?, ?, 'fixture/project', 'main', ?, ?, ?, 'operator')
                """, org, task, snapshot, "a".repeat(40), blob, source);
        var artifact = DocumentationProposal.appendSummary(source, "A fixture project with the revised documentation.");
        db.update("""
                INSERT INTO documentation_proposal (organization_id, task_id, snapshot_id, id, model,
                    content, sha256, requested_by)
                VALUES (?, ?, ?, ?, 'fixture', ?, ?, 'operator')
                """, org, task, snapshot, proposal, artifact.content(), artifact.sha256());
        return new DocumentationPublicationReviews.Proposal(org, task, snapshot, proposal);
    }

    @EnableTransactionManagement
    static class Transactions {}
}
