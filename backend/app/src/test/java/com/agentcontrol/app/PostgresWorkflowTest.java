package com.agentcontrol.app;

import com.agentcontrol.app.organization.application.OrganizationAccess;

import com.agentcontrol.app.organization.application.OrganizationAudit;
import com.agentcontrol.app.organization.persistence.OrganizationAuditStore;

import com.agentcontrol.app.jira.application.JiraIntake;
import com.agentcontrol.app.task.persistence.TaskExecutionReads;
import com.agentcontrol.app.task.persistence.TaskExecutionWrites;
import com.agentcontrol.app.task.persistence.EngineeringTaskEntity;
import com.agentcontrol.app.jira.persistence.JiraIntakeStore;

import com.agentcontrol.core.DocumentationProposal;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.net.http.HttpRequest;
import java.util.ArrayList;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.MapPropertySource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AGENTCONTROL_TEST_POSTGRES_URL", matches = "jdbc:postgresql:.+")
class PostgresWorkflowTest {
    private static OrganizationAccess fixtureOrganizationAccess(JdbcTemplate db) {
        return new OrganizationAccess((organizationId, username) -> db.queryForList("""
                SELECT role FROM organization_member WHERE organization_id = ? AND username = ?
                """, String.class, organizationId, username).stream().findFirst()
                .map(com.agentcontrol.core.organization.OrganizationRole::valueOf));
    }
    private static PGSimpleDataSource testDataSource(String schema) {
        var datasource = new PGSimpleDataSource();
        datasource.setURL(System.getenv("AGENTCONTROL_TEST_POSTGRES_URL"));
        String user = System.getenv("AGENTCONTROL_TEST_POSTGRES_USER");
        String password = System.getenv("AGENTCONTROL_TEST_POSTGRES_PASSWORD");
        if (user != null) datasource.setUser(user);
        if (password != null) datasource.setPassword(password);
        datasource.setCurrentSchema(schema);
        return datasource;
    }

    @Test
    void upgradesExistingDeliveryAndTestEvidenceFromVersion72() {
        String schema = "agentcontrol_test_" + UUID.randomUUID().toString().replace("-", "");
        var datasource = testDataSource(schema);
        var flyway = Flyway.configure().dataSource(datasource).schemas(schema).defaultSchema(schema)
                .cleanDisabled(false).load();
        try {
            var old = Flyway.configure().dataSource(datasource).schemas(schema).defaultSchema(schema)
                    .target("72").load();
            old.migrate();
            assertEquals("72", old.info().current().getVersion().getVersion());
            var db = new JdbcTemplate(datasource);
            UUID org = UUID.randomUUID();
            UUID task = UUID.randomUUID();
            UUID repository = UUID.randomUUID();
            UUID source = UUID.randomUUID();
            UUID proposal = UUID.randomUUID();
            db.update("INSERT INTO organization (id, name) VALUES (?, 'Upgrade fixture')", org);
            db.update("""
                    INSERT INTO jira_issue_inbox (organization_id, issue_id, issue_key, project_key, jira_event)
                    VALUES (?, '19901', 'UPGRADE-1', 'UPGRADE', 'jira:issue_created')
                    """, org);
            db.update("""
                    INSERT INTO engineering_task (organization_id, id, issue_key, mode, status, jira_issue_id,
                        repository_id, repository_name)
                    VALUES (?, ?, 'UPGRADE-1', 'JIRA', 'QUEUED', '19901', ?, 'Upgrade repository')
                    """, org, task, repository);
            db.update("""
                    INSERT INTO jira_code_proposal_job (organization_id, task_id, provider, status, started_at, attempt_count)
                    VALUES (?, ?, 'GEMINI', 'RUNNING', now(), 1)
                    """, org, task);
            db.update("""
                    INSERT INTO task_code_source_snapshot (organization_id, task_id, id, repository_id, repository_name,
                        branch, file_path, commit_sha, blob_sha, content, captured_by)
                    VALUES (?, ?, ?, ?, 'example/project', 'main', 'Example.java', ?, ?, 'before', 'operator')
                    """, org, task, source, repository, "a".repeat(40), "b".repeat(40));
            db.update("""
                    INSERT INTO task_code_proposal (organization_id, task_id, snapshot_id, id, model, replacement,
                        replacement_sha256, requested_by, maven_test_status, maven_test_sha256, maven_test_at, maven_test_by)
                    VALUES (?, ?, ?, ?, 'fixture', 'after', ?, 'operator', 'PASSED', ?, now(), 'tester')
                    """, org, task, source, proposal, "c".repeat(64), "c".repeat(64));

            db.update("""
                    INSERT INTO jira_result_comment (organization_id, task_id, cloud_id, requested_by, status,
                        delivery_kind, delivery_id, pull_request, finished_at, provider_comment_id)
                    VALUES (?, ?, ?, 'operator', 'POSTED', 'PUBLICATION', ?,
                        'https://github.com/example/project/pull/17', now(), '12345')
                    """, org, task, UUID.randomUUID(), proposal);

            flyway.migrate();
            flyway.validate();
            assertTrue(flyway.info().current().getVersion().compareTo(
                    MigrationVersion.fromVersion("79")) >= 0);
            var job = db.queryForMap("SELECT status, model_request_reserved FROM jira_code_proposal_job WHERE task_id = ?", task);
            assertEquals("RUNNING", job.get("status"));
            assertNull(job.get("model_request_reserved"));
            var result = db.queryForMap("SELECT maven_test_status, maven_test_commit_sha FROM task_code_proposal WHERE id = ?", proposal);
            assertEquals("PASSED", result.get("maven_test_status"));
            assertNull(result.get("maven_test_commit_sha"));
            var comment = db.queryForMap("""
                    SELECT provider_comment_id, published_commit_sha, checks_state
                    FROM jira_result_comment WHERE task_id = ?
                    """, task);
            assertEquals("12345", comment.get("provider_comment_id"));
            assertNull(comment.get("published_commit_sha"));
            assertNull(comment.get("checks_state"));
        } finally {
            flyway.clean();
        }
    }

    @Test
    void migratesAndRunsJiraTasksAndPublicationReviewsWithRealTransactions() throws Exception {
        String schema = "agentcontrol_test_" + UUID.randomUUID().toString().replace("-", "");
        var datasource = testDataSource(schema);
        var flyway = Flyway.configure().dataSource(datasource).schemas(schema).defaultSchema(schema)
                .cleanDisabled(false).load();
        String isolation = "true".equals(System.getenv("AGENTCONTROL_TEST_DOCKER")) ? "DOCKER" : "IN_PROCESS";

        try {
            flyway.migrate();
            try (var context = new AnnotationConfigApplicationContext()) {
                context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",
                        Map.of("agentcontrol.worker.fixture-isolation", isolation)));
                context.registerBean(DataSource.class, () -> datasource);
                context.registerBean(JdbcTemplate.class, () -> new JdbcTemplate(datasource));

                context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
                context.register(Transactions.class, TaskExecutionReads.class, TaskExecutionWrites.class, JiraIntake.class, JiraIntakeStore.class, JiraTaskAssignment.class, MockPolicies.class,
                        IntegrationConfiguration.class, MockTaskExecution.class, DocumentationPublicationReviews.class,
                        OrganizationAudit.class, OrganizationAuditStore.class, CodeSourceSnapshots.class,
                        com.agentcontrol.app.task.persistence.TaskLifecycleStore.class,
                        com.agentcontrol.app.agent.persistence.RepositoryAgentGrantStore.class,
                        com.agentcontrol.app.agent.application.RepositoryAgentGrants.class);
                context.refresh();
                exerciseWorkflow(context, isolation);
            }
            verifyOrganizationDirectoryOverHttp(datasource);
        } finally {
            flyway.clean();
        }
    }

    private static void verifyOrganizationDirectoryOverHttp(DataSource datasource) {
        String password = "directory-test-password";
        try (var app = new org.springframework.boot.builder.SpringApplicationBuilder(AgentControl.class)
                .initializers(context -> context.getBeanFactory().registerSingleton("dataSource", datasource))
                .run("--server.port=0", "--spring.flyway.enabled=false", "--AGENTCONTROL_PASSWORD=" + password,
                        "--agentcontrol.worker.enabled=false", "--agentcontrol.outbox.enabled=false")) {
            int port = ((org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext) app)
                    .getWebServer().getPort();
            var uri = java.net.URI.create("http://127.0.0.1:" + port + "/api/organizations");
            String authorization = "Basic " + java.util.Base64.getEncoder().encodeToString(
                    ("operator:" + password).getBytes(StandardCharsets.UTF_8));
            var orgRequest = HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(10))
                    .header("Authorization", authorization).header("X-AgentControl", "1");
            try (var client = java.net.http.HttpClient.newHttpClient()) {
                var created = client.send(orgRequest.copy().header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\" Directory test \"}")).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, created.statusCode(), created.body());
                var json = new ObjectMapper();
                var response = json.readTree(created.body());
                assertEquals("Directory test", response.path("name").asText());
                assertEquals("ORGANIZATION_ADMIN", response.path("role").asText());
                assertTrue(response.path("permissions").isArray());
                var listed = client.send(orgRequest.GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, listed.statusCode(), listed.body());
                assertTrue(json.readTree(listed.body()).valueStream().anyMatch(response::equals));
                UUID id = UUID.fromString(response.path("id").asText());
                var policies = orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/policies"))
                        .header("Content-Type", "application/json");
                var policy = client.send(policies.POST(HttpRequest.BodyPublishers.ofString("""
                        {"name":"RUN_MOCK","value":"DENY"}
                        """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, policy.statusCode(), policy.body());
                var policyUri = uri + "/" + id + "/policies/" + json.readTree(policy.body()).path("id").asText();
                var policyChange = client.send(policies.copy().uri(java.net.URI.create(policyUri))
                        .PUT(HttpRequest.BodyPublishers.ofString("""
                                {"name":"RUN_MOCK","value":"ALLOW"}
                                """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, policyChange.statusCode(), policyChange.body());
                var revisions = client.send(orgRequest.copy().uri(java.net.URI.create(policyUri + "/revisions"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, revisions.statusCode(), revisions.body());
                var history = json.readTree(revisions.body());
                assertEquals(2, history.size());
                assertEquals(1, history.path(0).path("version").asInt());
                assertEquals("DENY", history.path(0).path("decision").asText());
                assertEquals(2, history.path(1).path("version").asInt());
                assertEquals("ALLOW", history.path(1).path("decision").asText());
                assertFalse(history.path(1).path("created_at").asText().isBlank());
                var overview = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/jira-overview"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, overview.statusCode(), overview.body());
                assertEquals(0, json.readTree(overview.body()).path("completed").asInt(-1));
                var tasks = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/tasks?mode=JIRA&status=COMPLETED"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, tasks.statusCode(), tasks.body());
                assertTrue(json.readTree(tasks.body()).isEmpty());
                var store = new JdbcTemplate(datasource);
                var repositoryRequest = orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/repositories"))
                        .header("Content-Type", "application/json");
                var createRepository = repositoryRequest.copy().POST(HttpRequest.BodyPublishers.ofString("""
                        {"name":"Directory repository","value":"https://github.com/example/directory"}
                        """)).build();
                var repositoryResponse = client.send(createRepository, java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, repositoryResponse.statusCode(), repositoryResponse.body());
                var repositoryJson = json.readTree(repositoryResponse.body());
                UUID repository = UUID.fromString(repositoryJson.path("id").asText());
                assertEquals(409, client.send(createRepository, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                var repositories = client.send(repositoryRequest.GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, repositories.statusCode(), repositories.body());
                assertEquals(repositoryJson, json.readTree(repositories.body()).path(0));
                var jira = app.getBean(JiraIntake.class);
                var mappingRequest = orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/jira-mappings/DIR"))
                        .header("Content-Type", "application/json");
                var mapping = client.send(mappingRequest.PUT(HttpRequest.BodyPublishers.ofString(
                        json.writeValueAsString(Map.of("repositoryId", repository)))).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, mapping.statusCode(), mapping.body());
                assertEquals(repository.toString(), json.readTree(mapping.body()).path("repositoryId").asText());
                var repositoryById = repositoryRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/repositories/" + repository));
                var renamed = client.send(repositoryById.copy().PUT(HttpRequest.BodyPublishers.ofString("""
                        {"name":"Renamed directory repository","value":"https://github.com/example/directory"}
                        """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, renamed.statusCode(), renamed.body());
                assertEquals("Renamed directory repository", json.readTree(renamed.body()).path("name").asText());
                assertEquals(409, client.send(repositoryById.DELETE().build(), java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                jira.receive(id, "88001", "DIR-1", "DIR", "jira:issue_created", null, 2,
                        "Update label", "Acceptance criteria:\n- Show the product name");
                var inbox = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/jira-issues"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, inbox.statusCode(), inbox.body());
                var jiraIssue = json.readTree(inbox.body()).path(0);
                assertEquals("88001", jiraIssue.path("issue_id").asText());
                assertEquals("DIR-1", jiraIssue.path("issue_key").asText());
                assertEquals("DIR", jiraIssue.path("project_key").asText());
                assertEquals("jira:issue_created", jiraIssue.path("jira_event").asText());
                assertFalse(jiraIssue.path("received_at").asText().isBlank());
                UUID taskId = store.queryForObject("SELECT id FROM engineering_task WHERE organization_id = ? AND issue_key = 'DIR-1'",
                        UUID.class, id);
                var task = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/tasks/" + taskId))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, task.statusCode(), task.body());
                var taskJson = json.readTree(task.body());
                assertEquals("DIR-1", taskJson.path("issue_key").asText());
                assertEquals("Show the product name", taskJson.path("acceptance_criteria").path(0).path("text").asText());
                assertFalse(taskJson.has("evidence_statuses"));
                var filtered = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/tasks?search=DIR-1"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, filtered.statusCode(), filtered.body());
                assertEquals(taskJson, json.readTree(filtered.body()).path(0));
                String taskEndpoint = uri + "/" + id + "/tasks/" + taskId;
                var candidates = client.send(orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/repository-candidates"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, candidates.statusCode(), candidates.body());
                assertEquals(repository.toString(), json.readTree(candidates.body()).path(0).path("id").asText());
                assertEquals("TASK_REPOSITORY", json.readTree(candidates.body()).path(0).path("reason").asText());
                var selectRepository = orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/repository?repositoryId=" + repository))
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                assertEquals(204, client.send(selectRepository, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                var alternateRepository = client.send(repositoryRequest.copy().POST(HttpRequest.BodyPublishers.ofString("""
                        {"name":"Update label","value":"https://github.com/example/alternate"}
                        """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, alternateRepository.statusCode(), alternateRepository.body());
                String alternateId = json.readTree(alternateRepository.body()).path("id").asText();
                var selectAlternate = orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/repository?repositoryId=" + alternateId))
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                assertEquals(204, client.send(selectAlternate, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                var updatedTask = client.send(orgRequest.copy().uri(java.net.URI.create(taskEndpoint)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, updatedTask.statusCode(), updatedTask.body());
                assertEquals(alternateId, json.readTree(updatedTask.body()).path("repository_id").asText());
                assertEquals(204, client.send(selectRepository, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                var reviewsRequest = orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/reviews"));
                var reviews = client.send(reviewsRequest.copy().GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, reviews.statusCode(), reviews.body());
                assertTrue(json.readTree(reviews.body()).isEmpty());
                var requestReview = client.send(reviewsRequest.POST(HttpRequest.BodyPublishers.noBody()).build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(404, requestReview.statusCode(), requestReview.body());
                var executions = client.send(orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/executions"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, executions.statusCode(), executions.body());
                assertTrue(json.readTree(executions.body()).isEmpty());
                var missingExecutions = orgRequest.copy().uri(java.net.URI.create(
                        uri + "/" + id + "/tasks/" + UUID.randomUUID() + "/executions")).GET().build();
                assertEquals(404, client.send(missingExecutions, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                var cancelled = client.send(orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/cancel"))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(204, cancelled.statusCode(), cancelled.body());
                var events = client.send(orgRequest.copy().uri(java.net.URI.create(taskEndpoint + "/events"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, events.statusCode(), events.body());
                assertEquals("CANCELLED", json.readTree(events.body()).path(1).path("status").asText());
                var agents = orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/agents"))
                        .header("Content-Type", "application/json");
                var agentResponse = client.send(agents.POST(HttpRequest.BodyPublishers.ofString("""
                        {"name":"Directory agent","value":"MOCK"}
                        """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, agentResponse.statusCode(), agentResponse.body());
                var demo = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/demo"))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, demo.statusCode(), demo.body());
                var demoTask = json.readTree(demo.body());
                assertEquals("COMPLETED", demoTask.path("status").asText());
                String demoReviews = uri + "/" + id + "/tasks/" + demoTask.path("id").asText() + "/reviews";
                var openReview = orgRequest.copy().uri(java.net.URI.create(demoReviews))
                        .POST(HttpRequest.BodyPublishers.noBody()).build();
                var opened = client.send(openReview, java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, opened.statusCode(), opened.body());
                var review = json.readTree(opened.body());
                assertEquals("PENDING", review.path("status").asText());
                assertEquals(review, json.readTree(client.send(openReview, java.net.http.HttpResponse.BodyHandlers.ofString()).body()));
                var decision = client.send(orgRequest.copy()
                        .uri(java.net.URI.create(demoReviews + "/" + review.path("id").asText() + "/decision"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                                "artifactSha256", review.path("artifact_sha256").asText(), "decision", "APPROVED"))))
                        .build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(204, decision.statusCode(), decision.body());
                var reviewed = client.send(orgRequest.copy().uri(java.net.URI.create(demoReviews)).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, reviewed.statusCode(), reviewed.body());
                assertEquals("APPROVED", json.readTree(reviewed.body()).path(0).path("status").asText());
                var audit = client.send(orgRequest.copy().uri(java.net.URI.create(
                        uri + "/" + id + "/audit/page?eventType=CONFIGURATION_CREATED&limit=2"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, audit.statusCode(), audit.body());
                var auditEvents = json.readTree(audit.body()).path("events");
                assertEquals(2, auditEvents.size());
                assertEquals("CONFIGURATION_CREATED", auditEvents.path(0).path("eventType").asText());
                var members = client.send(orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/members"))
                        .GET().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, members.statusCode(), members.body());
                var member = json.readTree(members.body()).path(0);
                assertEquals("operator", member.path("username").asText());
                assertEquals("ORGANIZATION_ADMIN", member.path("role").asText());
                assertTrue(member.path("current_account").asBoolean());
                var memberRequest = orgRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/members"))
                        .header("Content-Type", "application/json");
                var registration = memberRequest.copy().POST(HttpRequest.BodyPublishers.ofString("""
                        {"username":"directory-viewer","password":"viewer-test-password","role":"VIEWER"}
                        """)).build();
                var added = client.send(registration, java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(201, added.statusCode(), added.body());
                assertEquals(409, client.send(registration, java.net.http.HttpResponse.BodyHandlers.ofString()).statusCode());
                String viewerAuthorization = "Basic " + java.util.Base64.getEncoder().encodeToString(
                        "directory-viewer:viewer-test-password".getBytes(StandardCharsets.UTF_8));
                var viewerList = client.send(orgRequest.copy().setHeader("Authorization", viewerAuthorization).GET().build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(200, viewerList.statusCode(), viewerList.body());
                assertEquals("VIEWER", json.readTree(viewerList.body()).path(0).path("role").asText());
                var target = memberRequest.copy().uri(java.net.URI.create(uri + "/" + id + "/members/directory-viewer"));
                var changed = client.send(target.copy().method("PATCH", HttpRequest.BodyPublishers.ofString("""
                        {"role":"DEVELOPER"}
                        """)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(204, changed.statusCode(), changed.body());
                var removed = client.send(target.DELETE().build(), java.net.http.HttpResponse.BodyHandlers.ofString());
                assertEquals(204, removed.statusCode(), removed.body());
                var db = new JdbcTemplate(datasource);
                assertEquals(1, db.queryForObject("""
                        SELECT count(*) FROM organization_member WHERE organization_id = ? AND username = 'operator'
                        """, Integer.class, id));
            }
        } catch (java.io.IOException failure) {
            throw new AssertionError("Organization HTTP smoke failed", failure);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Organization HTTP smoke interrupted", interrupted);
        }
    }

    private static void exerciseWorkflow(AnnotationConfigApplicationContext context, String isolation) throws Exception {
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

        intake.receive(org, "10001", "FIX-1", "FIX", "jira:issue_created", null, 2, null);
        assertEquals(0, db.queryForObject("SELECT count(*) FROM engineering_task", Integer.class));
        assertEquals(1, intake.mapProject(org, "FIX", repository).get("queuedTasks"));
        intake.receive(org, "10001", "FIX-1", "FIX", "jira:issue_updated", null, 2, null);
        assertEquals(1, db.queryForObject("SELECT count(*) FROM engineering_task", Integer.class));
        UUID task = db.queryForObject("SELECT id FROM engineering_task", UUID.class);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, task, "operator", null)).getStatusCode());

        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).grant(org, repository, agent);
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).updateGrant(org, repository, agent, true, false);
        assignment.assignNext();
        assertEquals(List.of("QUEUED"), assignment.events(org, task).stream().map(event -> event.get("status")).toList());
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).updateGrant(org, repository, agent, true, true);
        assignment.assignNext();
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, task).stream()
                .map(event -> event.get("status")).toList());
        var runs = context.getBean(TaskExecutionReads.class).list(org, task);
        assertEquals(1, runs.size());
        assertEquals(true, runs.getFirst().get("fixture_passed"));
        assertEquals(isolation, runs.getFirst().get("isolation_mode"));
        assertEquals("PASSED", runs.getFirst().get("fixture_checks"));
        assertEquals(db.queryForObject("""
                SELECT artifact_sha256 FROM engineering_task WHERE organization_id = ? AND id = ?
                """, String.class, org, task), runs.getFirst().get("artifact_sha256"));
        assertNotNull(runs.getFirst().get("artifact_sha256"));
        assertEquals(List.of(), context.getBean(TaskExecutionReads.class).list(foreignOrg, task));

        intake.receive(org, "10002", "FIX-2", "FIX", "jira:issue_created", null, 1, "Improve project setup");
        UUID blockedTask = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10002'", UUID.class);
        assignment.assignNext();
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).updateGrant(org, repository, agent, false, true);
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "BLOCKED"), assignment.events(org, blockedTask).stream()
                .map(event -> event.get("status")).toList());
        assertTrue(context.getBean(TaskExecutionReads.class).list(org, blockedTask).isEmpty());

        var retry = assignment.retry(org, blockedTask, "operator");
        UUID retryId = (UUID) retry.get("id");
        assertEquals(blockedTask, retry.get("retry_of"));
        assertEquals("Improve project setup", db.queryForObject("SELECT issue_summary FROM engineering_task WHERE id = ?", String.class, retryId));
        assertEquals(1, db.queryForObject("SELECT priority_rank FROM engineering_task WHERE id = ?", Integer.class, retryId));
        assertEquals(retryId, assignment.retry(org, blockedTask, "operator").get("id"));
        intake.receive(org, "10002", "FIX-2", "FIX", "jira:issue_updated", null, 2, null);
        assertEquals(2, db.queryForObject("SELECT count(*) FROM engineering_task WHERE jira_issue_id = '10002'", Integer.class));
        assertEquals(List.of("QUEUED"), assignment.events(org, retryId).stream().map(event -> event.get("status")).toList());
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).updateGrant(org, repository, agent, true, true);
        assignment.assignNext();
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, retryId).stream()
                .map(event -> event.get("status")).toList());
        assertEquals("BLOCKED", db.queryForObject("SELECT status FROM engineering_task WHERE id = ?", String.class, blockedTask));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.retry(org, retryId, "operator")).getStatusCode());

        intake.receive(org, "10003", "FIX-3", "FIX", "jira:issue_created", null, 2, null);
        UUID failedTask = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10003'", UUID.class);
        assignment.assignNext();
        var unavailableFixture = new FixtureExecution(context.getBean(TaskExecutionWrites.class), FixtureExecution.IsolationMode.DOCKER, original -> {
            throw new DockerFixtureRuntime.SandboxFailure();
        });
        var failedExecution = new MockTaskExecution(db, context.getBean(MockPolicies.class), unavailableFixture, context.getBean(OrganizationAudit.class));
        var transaction = new TransactionTemplate(context.getBean(JpaTransactionManager.class));
        transaction.executeWithoutResult(status -> failedExecution.completeNext());
        assertEquals(List.of("QUEUED", "ASSIGNED", "FAILED"), assignment.events(org, failedTask).stream()
                .map(event -> event.get("status")).toList());
        var failedRun = context.getBean(TaskExecutionReads.class).list(org, failedTask).getFirst();
        assertEquals(true, failedRun.get("runtime_failed"));
        assertEquals(false, failedRun.get("fixture_passed"));
        assertNull(failedRun.get("artifact_sha256"));
        assertNull(failedRun.get("fixture_checks"));
        assertTrue(context.getBean(TaskExecutionReads.class).list(foreignOrg, failedTask).isEmpty());
        var failedAudit = context.getBean(OrganizationAudit.class)
                .page(org, "TASK_EXECUTION_FINISHED", MockWorker.AUDIT_ACTOR, null, 10).events();
        assertEquals(List.of("FAILED"), failedAudit.stream()
                .filter(event -> event.targetId().equals(failedTask.toString()))
                .map(OrganizationAuditStore.Event::outcome).toList());

        UUID secondAgent = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'agents', ?, 'Second fixture agent', 'MOCK')
                """, org, secondAgent);
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).grant(org, repository, secondAgent);
        intake.receive(org, "10004", "FIX-4", "FIX", "jira:issue_created", null, 2, null);
        intake.receive(org, "10005", "FIX-5", "FIX", "jira:issue_created", null, 2, null);
        UUID firstQueued = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10004'", UUID.class);
        UUID secondQueued = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10005'", UUID.class);
        assertEquals(agent, assignment.assign(org, firstQueued, "operator", null).get("agentId"));
        assertEquals(secondAgent, assignment.assign(org, secondQueued, "operator", null).get("agentId"));
        assertEquals(secondAgent, assignment.assign(org, secondQueued, "operator", null).get("agentId"));
        assignment.cancel(org, firstQueued, "operator");
        assignment.cancel(org, secondQueued, "operator");

        intake.receive(org, "10006", "FIX-6", "FIX", "jira:issue_created", null, 2, null);
        intake.receive(org, "10007", "FIX-7", "FIX", "jira:issue_created", null, 2, null);
        UUID concurrentFirst = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10006'", UUID.class);
        UUID concurrentSecond = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10007'", UUID.class);
        var firstAssignment = CompletableFuture.supplyAsync(() -> assignment.assign(org, concurrentFirst, "operator", null).get("agentId"));
        var secondAssignment = CompletableFuture.supplyAsync(() -> assignment.assign(org, concurrentSecond, "operator", null).get("agentId"));
        CompletableFuture.allOf(firstAssignment, secondAssignment).orTimeout(5, TimeUnit.SECONDS).join();
        assertNotEquals(firstAssignment.join(), secondAssignment.join());
        db.update("UPDATE organization_configuration SET max_active_tasks = 1 WHERE organization_id = ? AND kind = 'agents'", org);
        intake.receive(org, "10008", "FIX-8", "FIX", "jira:issue_created", null, 2, null);
        UUID waiting = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10008'", UUID.class);
        assignment.assignNext();
        assertEquals(List.of("QUEUED"), assignment.events(org, waiting).stream().map(event -> event.get("status")).toList());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, waiting, "operator", null)).getStatusCode());
        assignment.cancel(org, concurrentFirst, "operator");
        assignment.assignNext();
        assertEquals(firstAssignment.join(), assignment.assign(org, waiting, "operator", null).get("agentId"));
        assignment.cancel(org, waiting, "operator");
        assignment.cancel(org, concurrentSecond, "operator");

        intake.receive(org, "10009", "FIX-9", "FIX", "jira:issue_created", null, 4, null);
        intake.receive(org, "10010", "FIX-10", "FIX", "jira:issue_created", null, 0, null);
        UUID lowPriority = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10009'", UUID.class);
        UUID highPriority = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10010'", UUID.class);
        assignment.assignNext();
        assertEquals(List.of("QUEUED"), assignment.events(org, lowPriority).stream().map(event -> event.get("status")).toList());
        assertEquals(List.of("QUEUED", "ASSIGNED"), assignment.events(org, highPriority).stream()
                .map(event -> event.get("status")).toList());
        assignment.assignNext();
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, highPriority).stream()
                .map(event -> event.get("status")).toList());
        assertEquals(List.of("QUEUED", "ASSIGNED"), assignment.events(org, lowPriority).stream()
                .map(event -> event.get("status")).toList());
        assignment.cancel(org, lowPriority, "operator");

        db.update("UPDATE organization_configuration SET agent_active = false WHERE organization_id = ? AND kind = 'agents'", org);
        intake.receive(org, "10011", "FIX-11", "FIX", "jira:issue_created", null, 2, null);
        UUID pausedTask = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10011'", UUID.class);
        assignment.assignNext();
        assertEquals(List.of("QUEUED"), assignment.events(org, pausedTask).stream().map(event -> event.get("status")).toList());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, pausedTask, "operator", null)).getStatusCode());
        db.update("UPDATE organization_configuration SET agent_active = true WHERE organization_id = ? AND id = ?", org, secondAgent);
        assignment.assignNext();
        assertEquals(secondAgent, assignment.assign(org, pausedTask, "operator", null).get("agentId"));
        db.update("UPDATE organization_configuration SET agent_active = false WHERE organization_id = ? AND id = ?", org, secondAgent);
        context.getBean(MockTaskExecution.class).completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, pausedTask).stream()
                .map(event -> event.get("status")).toList());

        db.update("UPDATE organization_configuration SET agent_active = true WHERE organization_id = ? AND kind = 'agents'", org);
        intake.receive(org, "10012", "FIX-12", "FIX", "jira:issue_created", null, 2, null);
        UUID manualTask = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10012'", UUID.class);
        db.update("UPDATE organization_configuration SET agent_role = 'QA' WHERE organization_id = ? AND id = ?", org, secondAgent);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, manualTask, "operator", secondAgent)).getStatusCode());
        db.update("UPDATE organization_configuration SET agent_role = 'DEVELOPER' WHERE organization_id = ? AND id = ?", org, secondAgent);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, manualTask, "operator", UUID.randomUUID())).getStatusCode());
        assertEquals(secondAgent, assignment.assign(org, manualTask, "operator", secondAgent).get("agentId"));
        assertEquals(secondAgent, assignment.assign(org, manualTask, "operator", secondAgent).get("agentId"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, manualTask, "operator", agent)).getStatusCode());
        assignment.cancel(org, manualTask, "operator");

        db.update("INSERT INTO organization_member (organization_id, username, role) VALUES (?, 'operator', 'ORGANIZATION_ADMIN')", org);
        var mockPublication = new MockPublicationApi(db, fixtureOrganizationAccess(db),
                context.getBean(OrganizationAudit.class), new MockGitCommit("unused"), context.getBean(MockPolicies.class));
        transaction.executeWithoutResult(status -> {
            status.setRollbackOnly();
            db.execute("ALTER TABLE engineering_task DROP CONSTRAINT engineering_task_artifact_integrity");
            db.update("UPDATE engineering_task SET diff = 'changed after validation' WHERE id = ?", task);
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> mockPublication.preview(() -> "operator", org, task)).getStatusCode());
            assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                    () -> mockPublication.simulate(() -> "operator", org, task, UUID.randomUUID())).getStatusCode());
        });

        verifyReviewHandoff(context, org, repository);
        verifyDispatchPause(context, org, foreignOrg, repository);
        var metrics = new SimpleMeterRegistry();
        try {
            new JiraQueueMetrics(db).bindTo(metrics);
            double before = metrics.get("agentcontrol.jira.task.outcomes").tag("state", "blocked").gauge().value();
            double beforeReservations = metrics.get("agentcontrol.jira.claude.requests.reserved").gauge().value();
            verifyReadinessGate(context, org);
            assertEquals(before + 4,
                    metrics.get("agentcontrol.jira.task.outcomes").tag("state", "blocked").gauge().value());
            assertEquals(beforeReservations + 3,
                    metrics.get("agentcontrol.jira.claude.requests.reserved").gauge().value());
        } finally {
            metrics.close();
        }

        verifyCodeSnapshots(db, context.getBean(CodeSourceSnapshots.class), org, foreignOrg, task, repository);
        var codeQueue = new JiraCodeProposalQueue(db, context.getBean(JpaTransactionManager.class));
        intake.mapProject(org, "AUTO", repository);
        intake.receive(org, "59001", "AUTO-1", "AUTO", "jira:issue_created", null, 2, "Update greeting",
                "Acceptance criteria:\n- The greeting includes the product name");
        intake.receive(org, "59002", "AUTO-2", "AUTO", "jira:issue_created", null, 2, "Incomplete",
                "Update the code");
        assertEquals(0, codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI));
        for (String name : List.of("AUTO_GENERATE_JIRA_CODE_PROPOSAL", "READ_GITHUB_CODE_SOURCE", "GENERATE_GEMINI_CODE_PROPOSAL")) {
            db.update("""
                    INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                    VALUES (?, 'policies', ?, ?, 'ALLOW') ON CONFLICT DO NOTHING
                    """, org, UUID.randomUUID(), name);
        }
        codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI);
        assertEquals(0, codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI));
        assertEquals(List.of("AUTO-1"), db.queryForList("""
                SELECT t.issue_key FROM jira_code_proposal_job j JOIN engineering_task t
                    ON (t.organization_id, t.id) = (j.organization_id, j.task_id)
                WHERE j.organization_id = ? AND t.issue_key LIKE 'AUTO-%' AND j.provider = 'GEMINI'
                """, String.class, org));
        db.update("UPDATE organization_configuration SET value = 'DENY' WHERE organization_id = ? AND kind = 'policies' AND name = 'AUTO_GENERATE_JIRA_CODE_PROPOSAL'", org);
        assertTrue(codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).isEmpty());
        db.update("UPDATE organization_configuration SET value = 'ALLOW' WHERE organization_id = ? AND kind = 'policies' AND name = 'AUTO_GENERATE_JIRA_CODE_PROPOSAL'", org);
        intake.receive(org, "59007", "AUTO-7", "AUTO", "jira:issue_created", null, 4, "Update sidebar",
                "Acceptance criteria:\n- The sidebar includes the product name");
        assertEquals(1, codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI));
        db.update("""
                UPDATE jira_code_proposal_job SET queued_at = now() - interval '1 second'
                WHERE organization_id = ? AND task_id IN (
                    SELECT id FROM engineering_task WHERE organization_id = ? AND issue_key IN ('AUTO-1', 'AUTO-7'))
                """, org, org);
        db.update("""
                UPDATE jira_code_proposal_job SET queued_at = now() - interval '1 minute'
                WHERE organization_id = ? AND task_id = (
                    SELECT id FROM engineering_task WHERE organization_id = ? AND issue_key = 'AUTO-7')
                """, org, org);
        var claim = claimWithTwoWorkers(codeQueue, org, repository);
        UUID claimedTask = claim.taskId();
        assertEquals("AUTO-1", db.queryForObject("SELECT issue_key FROM engineering_task WHERE organization_id = ? AND id = ?",
                String.class, org, claimedTask));
        assertTrue(codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).isEmpty());
        UUID waitingProposalTask = db.queryForObject("SELECT id FROM engineering_task WHERE organization_id = ? AND issue_key = 'AUTO-7'",
                UUID.class, org);
        assignment.cancel(org, waitingProposalTask, "operator");
        assertEquals(0, codeQueue.cancelIneligible(org, repository));
        assertFalse(codeQueue.retryFailed(org, claimedTask, repository, CodeSourceSnapshots.Provider.GEMINI));
        for (int attempt = 2; attempt <= 3; attempt++) {
            codeQueue.fail(org, claim, JiraCodeProposalQueue.Failure.UPSTREAM_ERROR);
            assertFalse(codeQueue.retryFailed(foreignOrg, claimedTask, repository, CodeSourceSnapshots.Provider.GEMINI));
            assertTrue(codeQueue.retryFailed(org, claimedTask, repository, CodeSourceSnapshots.Provider.GEMINI));
            assertFalse(codeQueue.retryFailed(org, claimedTask, repository, CodeSourceSnapshots.Provider.GEMINI));
            var previousClaim = claim;
            claim = codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).orElseThrow();
            assertEquals(claimedTask, claim.taskId());
            codeQueue.fail(org, previousClaim, JiraCodeProposalQueue.Failure.UPSTREAM_ERROR);
            assertEquals("RUNNING", db.queryForObject(
                    "SELECT status FROM jira_code_proposal_job WHERE organization_id = ? AND task_id = ?",
                    String.class, org, claimedTask));
        }
        var codeSnapshots = context.getBean(CodeSourceSnapshots.class);
        assertEquals("RUNNING", codeSnapshots.automaticJob(org, claimedTask).get("status"));
        assertEquals(3, codeSnapshots.automaticJob(org, claimedTask).get("attempt_count"));
        db.update("""
                UPDATE jira_code_proposal_job SET started_at = now() - interval '11 minutes'
                WHERE organization_id = ? AND task_id = ?
                """, org, claimedTask);
        assertEquals("INTERRUPTED", codeSnapshots.automaticJob(org, claimedTask).get("status"));
        assertEquals("NOT_QUEUED", codeSnapshots.automaticJob(foreignOrg, claimedTask).get("status"));
        String originalSource = "class Greeting {}";
        var recoveredSource = codeSnapshots.capture(org, claimedTask, repository, "Greeting.java",
                new GitHubReadClient.Source(new GitHubReadClient.Head("example/project", "main", "a".repeat(40)),
                        GitHubTextBlob.gitHash(originalSource.getBytes(StandardCharsets.UTF_8)), originalSource), "operator");
        codeSnapshots.saveProposal(org, claimedTask, repository, recoveredSource.id(), CodeSourceSnapshots.Provider.GEMINI,
                "fixture-gemini", "class Greeting { int manual; }", "operator");
        assertEquals(0, codeQueue.recoverSavedProposals(org, repository));
        var savedAutomatic = codeSnapshots.saveProposal(org, claimedTask, repository, recoveredSource.id(),
                CodeSourceSnapshots.Provider.GEMINI, "fixture-gemini", "class Greeting { int automatic; }",
                JiraCodeProposalQueue.AUDIT_ACTOR);
        assertEquals(0, codeQueue.recoverSavedProposals(foreignOrg, repository));
        assertEquals(1, codeQueue.recoverSavedProposals(org, repository));
        assertEquals(0, codeQueue.recoverSavedProposals(org, repository));
        assertEquals("COMPLETED", codeSnapshots.automaticJob(org, claimedTask).get("status"));
        assertEquals(savedAutomatic.id(), codeSnapshots.automaticJob(org, claimedTask).get("proposal_id"));
        assertThrows(ResponseStatusException.class, () -> codeSnapshots.saveAutomaticProposal(org, claimedTask, repository,
                recoveredSource.id(), CodeSourceSnapshots.Provider.GEMINI, "fixture-gemini", "class Greeting { int rolledBack; }", 3));
        assertEquals(2, codeSnapshots.proposals(org, claimedTask, repository, recoveredSource.id()).size());
        intake.receive(org, "59003", "AUTO-3", "AUTO", "jira:issue_created", null, 2, "Update label",
                "Acceptance criteria:\n- The label includes the product name");
        codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI);
        UUID cancelledTask = db.queryForObject("SELECT id FROM engineering_task WHERE organization_id = ? AND issue_key = 'AUTO-3'",
                UUID.class, org);
        assignment.cancel(org, cancelledTask, "operator");
        assertTrue(codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).isEmpty());
        assertEquals(0, codeQueue.cancelIneligible(org, repository));
        assertEquals("CANCELLED", codeSnapshots.automaticJob(org, cancelledTask).get("status"));
        intake.receive(org, "59004", "AUTO-4", "AUTO", "jira:issue_created", null, 2, "Update caption",
                "Acceptance criteria:\n- The caption includes the product name");
        codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI);
        var runningClaim = codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).orElseThrow();
        UUID runningTask = runningClaim.taskId();
        assertEquals("AUTO-4", db.queryForObject("SELECT issue_key FROM engineering_task WHERE organization_id = ? AND id = ?",
                String.class, org, runningTask));
        var runningSource = codeSnapshots.capture(org, runningTask, repository, recoveredSource.path(),
                new GitHubReadClient.Source(new GitHubReadClient.Head(recoveredSource.repository(), recoveredSource.branch(),
                        recoveredSource.commitSha()), recoveredSource.blobSha(), recoveredSource.content()), "operator");
        db.update("UPDATE organization_configuration SET value = 'DENY' WHERE organization_id = ? AND kind = 'policies' AND name = 'GENERATE_GEMINI_CODE_PROPOSAL'", org);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class, () ->
                codeSnapshots.reserveModelRequest(org, runningTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                        CodeSourceSnapshots.Provider.GEMINI, runningClaim.attempt())).getStatusCode());
        assertEquals(3, codeSnapshots.requestQuota(org, runningTask, repository, CodeSourceSnapshots.Provider.GEMINI).remaining());
        db.update("UPDATE organization_configuration SET value = 'ALLOW' WHERE organization_id = ? AND kind = 'policies' AND name = 'GENERATE_GEMINI_CODE_PROPOSAL'", org);
        codeSnapshots.reserveModelRequest(org, runningTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                CodeSourceSnapshots.Provider.GEMINI, runningClaim.attempt());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                codeSnapshots.reserveModelRequest(org, runningTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                        CodeSourceSnapshots.Provider.GEMINI, runningClaim.attempt())).getStatusCode());
        assertEquals(true, codeSnapshots.automaticJob(org, runningTask).get("model_request_reserved"));
        assertEquals(2, codeSnapshots.requestQuota(org, runningTask, repository, CodeSourceSnapshots.Provider.GEMINI).remaining());
        assignment.cancel(org, runningTask, "operator");
        assertEquals("CANCELLED", codeSnapshots.automaticJob(org, runningTask).get("status"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                codeSnapshots.reserveModelRequest(org, runningTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                        CodeSourceSnapshots.Provider.GEMINI, runningClaim.attempt())).getStatusCode());
        assertThrows(ResponseStatusException.class, () -> codeSnapshots.saveAutomaticProposal(org, runningTask, repository,
                runningSource.id(), CodeSourceSnapshots.Provider.GEMINI, "fixture-gemini", "class Greeting { int late; }", runningClaim.attempt()));
        codeQueue.fail(org, runningClaim, JiraCodeProposalQueue.Failure.TASK_NOT_ELIGIBLE);
        assertEquals("CANCELLED", codeSnapshots.automaticJob(org, runningTask).get("status"));
        assertTrue(codeSnapshots.proposals(org, runningTask, repository, runningSource.id()).isEmpty());
        var cancelledProposal = codeSnapshots.saveProposal(org, runningTask, repository, runningSource.id(),
                "fixture", "class Greeting { int cancelled; }", "operator");
        var cancelledApproved = codeSnapshots.review(org, runningTask, repository, runningSource.id(),
                cancelledProposal.id(), cancelledProposal.replacementSha256(), "APPROVED", "reviewer");
        codeSnapshots.saveMavenTest(org, runningTask, repository, cancelledApproved, DockerProposalTests.Result.PASSED, "tester");
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> codeSnapshots.reservePublication(org, runningTask, repository, cancelledApproved, "publisher")).getStatusCode());
        assertNull(codeSnapshots.publication(org, runningTask, cancelledApproved).get("status"));
        intake.receive(org, "59005", "AUTO-5", "AUTO", "jira:issue_created", null, 2, "Update dashboard label",
                "Acceptance criteria:\n- The dashboard label includes the product name");
        assertEquals(1, codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI));
        var successfulClaim = codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).orElseThrow();
        UUID successfulTask = successfulClaim.taskId();
        assertEquals("AUTO-5", db.queryForObject("SELECT issue_key FROM engineering_task WHERE organization_id = ? AND id = ?",
                String.class, org, successfulTask));
        var successfulSource = codeSnapshots.capture(org, successfulTask, repository, recoveredSource.path(),
                new GitHubReadClient.Source(new GitHubReadClient.Head(recoveredSource.repository(), recoveredSource.branch(),
                        recoveredSource.commitSha()), recoveredSource.blobSha(), recoveredSource.content()),
                JiraCodeProposalQueue.AUDIT_ACTOR);
        codeSnapshots.reserveModelRequest(org, successfulTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                CodeSourceSnapshots.Provider.GEMINI, successfulClaim.attempt());
        db.update("""
                UPDATE organization_configuration SET value = 'DENY'
                WHERE organization_id = ? AND kind = 'policies' AND name = 'GENERATE_GEMINI_CODE_PROPOSAL'
                """, org);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> codeSnapshots.saveAutomaticProposal(org, successfulTask, repository, successfulSource.id(),
                        CodeSourceSnapshots.Provider.GEMINI, "fixture-gemini", "class Greeting { int forbidden; }", successfulClaim.attempt()))
                .getStatusCode());
        assertTrue(codeSnapshots.proposals(org, successfulTask, repository, successfulSource.id()).isEmpty());
        db.update("""
                UPDATE organization_configuration SET value = 'ALLOW'
                WHERE organization_id = ? AND kind = 'policies' AND name = 'GENERATE_GEMINI_CODE_PROPOSAL'
                """, org);
        var generated = codeSnapshots.saveAutomaticProposal(org, successfulTask, repository, successfulSource.id(),
                CodeSourceSnapshots.Provider.GEMINI, "fixture-gemini", "class Greeting { int dashboardLabel; }", successfulClaim.attempt());
        var completedJob = codeSnapshots.automaticJob(org, successfulTask);
        assertEquals("COMPLETED", completedJob.get("status"));
        assertEquals(successfulSource.id(), completedJob.get("snapshot_id"));
        assertEquals(generated.id(), completedJob.get("proposal_id"));
        assertEquals(generated, codeSnapshots.readProposal(org, successfulTask, repository, successfulSource.id(), generated.id()));
        var reviewedCode = codeSnapshots.review(org, successfulTask, repository, successfulSource.id(), generated.id(),
                generated.replacementSha256(), "APPROVED", "reviewer");
        codeSnapshots.saveMavenTest(org, successfulTask, repository, reviewedCode, DockerProposalTests.Result.PASSED, "tester");
        UUID evidencePolicy = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'policies', ?, 'REQUIRE_JIRA_ACCEPTANCE_EVIDENCE', 'ALLOW')
                """, org, evidencePolicy);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> codeSnapshots.reservePublication(org, successfulTask, repository, reviewedCode, "publisher")).getStatusCode());
        assertEquals(new CodeSourceSnapshots.AcceptanceReadiness(true, 1, 0),
                codeSnapshots.acceptanceReadiness(org, successfulTask, reviewedCode));
        codeSnapshots.recordAcceptanceEvidence(org, successfulTask, repository, reviewedCode, 1,
                reviewedCode.replacementSha256(), "PASS", "Dashboard label verified", "reviewer");
        assertEquals(new CodeSourceSnapshots.AcceptanceReadiness(true, 1, 1),
                codeSnapshots.acceptanceReadiness(org, successfulTask, reviewedCode));
        codeSnapshots.reservePublication(org, successfulTask, repository, reviewedCode, "publisher");
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                codeSnapshots.recordAcceptanceEvidence(org, successfulTask, repository, reviewedCode, 1,
                        reviewedCode.replacementSha256(), "FAIL", "Evidence changed", "reviewer")).getStatusCode());
        db.update("DELETE FROM organization_configuration WHERE organization_id = ? AND id = ?", org, evidencePolicy);
        assertEquals(2, codeSnapshots.requestQuota(org, successfulTask, repository, CodeSourceSnapshots.Provider.GEMINI).remaining());
        intake.receive(org, "59006", "AUTO-6", "AUTO", "jira:issue_created", null, 2, "Update footer",
                "Acceptance criteria:\n- The footer includes the product name");
        assertEquals(1, codeQueue.enqueue(org, repository, CodeSourceSnapshots.Provider.GEMINI));
        var interruptedClaim = codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).orElseThrow();
        UUID interruptedTask = interruptedClaim.taskId();
        assertEquals(0, codeQueue.expireInterrupted(org, repository));
        db.update("UPDATE jira_code_proposal_job SET started_at = now() - interval '11 minutes' WHERE organization_id = ? AND task_id = ?",
                org, interruptedTask);
        assertEquals(0, codeQueue.expireInterrupted(foreignOrg, repository));
        assertEquals(1, codeQueue.expireInterrupted(org, repository));
        assertEquals(0, codeQueue.expireInterrupted(org, repository));
        var interruptedJob = codeSnapshots.automaticJob(org, interruptedTask);
        assertEquals("QUEUED", interruptedJob.get("status"));
        assertNotNull(interruptedJob.get("retry_available_at"));
        assertNull(interruptedJob.get("started_at"));
        assertNull(interruptedJob.get("finished_at"));
        assertNull(interruptedJob.get("failure_reason"));
        assertEquals(false, interruptedJob.get("model_request_reserved"));
        assertEquals(false, interruptedJob.get("retry_eligible"));
        assertTrue(codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).isEmpty());
        db.update("UPDATE jira_code_proposal_job SET queued_at = now() WHERE organization_id = ? AND task_id = ?",
                org, interruptedTask);
        var retryClaim = codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).orElseThrow();
        assertEquals(interruptedTask, retryClaim.taskId());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                codeSnapshots.reserveModelRequest(org, interruptedTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                        CodeSourceSnapshots.Provider.GEMINI, interruptedClaim.attempt())).getStatusCode());
        codeSnapshots.reserveModelRequest(org, interruptedTask, repository, JiraCodeProposalQueue.AUDIT_ACTOR,
                CodeSourceSnapshots.Provider.GEMINI, retryClaim.attempt());
        db.update("UPDATE jira_code_proposal_job SET started_at = now() - interval '11 minutes' WHERE organization_id = ? AND task_id = ?",
                org, interruptedTask);
        assertEquals(1, codeQueue.expireInterrupted(org, repository));
        assertEquals("WORKER_INTERRUPTED", codeSnapshots.automaticJob(org, interruptedTask).get("failure_reason"));
        assertFalse(codeQueue.retryFailed(org, interruptedTask, repository, CodeSourceSnapshots.Provider.GEMINI));
        assertTrue(codeQueue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI).isEmpty());
        var proposal = seedProposal(db, org, task);
        var firstReview = reviews.request(proposal, "operator");
        UUID reviewId = (UUID) firstReview.get("id");
        String commit = (String) firstReview.get("base_commit_sha");
        String hash = (String) firstReview.get("proposal_sha256");
        assertEquals(reviewId, reviews.request(proposal, "operator").get("id"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                reviews.decide(proposal, reviewId, commit, "0".repeat(64), "APPROVED", null, "operator")).getStatusCode());

        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                reviews.decide(proposal, reviewId, commit, hash, "APPROVED", null, "operator")).getStatusCode());
        db.update("UPDATE documentation_publication_review SET status = 'APPROVED', decided_by = 'operator', decided_at = now() WHERE id = ?", reviewId);
        assertEquals(false, reviews.list(proposal).getFirst().get("reviewer_eligible"));
        var guardedPublisher = new DocumentationPublisher(db, transaction);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> guardedPublisher.publish(proposal, reviewId, "operator", null, null)).getStatusCode());
        UUID separateReviewId = (UUID) reviews.request(proposal, "review-requester").get("id");
        assertNotEquals(reviewId, separateReviewId);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class, () ->
                reviews.decide(proposal, separateReviewId, commit, hash, "APPROVED", null, "operator")).getStatusCode());
        reviews.decide(proposal, separateReviewId, commit, hash, "APPROVED", null, "security-reviewer");
        assertEquals(true, reviews.list(proposal).getFirst().get("reviewer_eligible"));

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
        var revisedReview = reviews.request(revisedProposal, "operator");
        assertEquals("PENDING", revisedReview.get("status"));
        UUID revisedReviewId = (UUID) revisedReview.get("id");
        var fixtureGitHub = GitHubPublicationFlowTest.fixtureClient(revisedId, revisedArtifact.content());
        String fixtureUrl = "https://github.com/example/project";
        var integrationPublisher = new DocumentationPublisher(db, transaction);
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> integrationPublisher.publish(revisedProposal, revisedReviewId, "operator", fixtureGitHub, fixtureUrl))
                .getStatusCode());
        reviews.decide(revisedProposal, revisedReviewId, (String) revisedReview.get("base_commit_sha"),
                revisedArtifact.sha256(), "APPROVED", null, "security-reviewer");
        var publication = integrationPublisher.publish(revisedProposal, revisedReviewId, "operator", fixtureGitHub, fixtureUrl);
        assertEquals("POSTED", publication.get("status"));
        assertEquals(fixtureUrl + "/pull/42", publication.get("pull_request"));
        assertEquals(GitHubReadClient.publicationBranch(revisedId), publication.get("branch"));
        assertEquals("d".repeat(40), publication.get("commit_sha"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> integrationPublisher.publish(revisedProposal, revisedReviewId, "operator", fixtureGitHub, fixtureUrl))
                .getStatusCode());

        verifyJiraWriteback(db, context.getBean(JpaTransactionManager.class), context.getBean(OrganizationAudit.class), revisedProposal, fixtureUrl + "/pull/42");

        var publisher = new DocumentationPublisher(db, new TransactionTemplate(context.getBean(JpaTransactionManager.class)));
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

    private static void verifyCodeSnapshots(JdbcTemplate db, CodeSourceSnapshots snapshots, UUID org, UUID foreignOrg, UUID task,
                                            UUID repository) {
        String path = "src/Greeting.java";
        String content = "class Greeting {}\n";
        String blob = GitHubTextBlob.gitHash(content.getBytes(StandardCharsets.UTF_8));
        var head = new GitHubReadClient.Head("fixture/project", "main", "a".repeat(40));
        var source = new GitHubReadClient.Source(head, blob, content);
        var snapshot = snapshots.capture(org, task, repository, path, source, "operator");
        assertEquals(snapshot, snapshots.capture(org, task, repository, path, source, "other operator"));
        assertEquals(content, snapshots.read(org, task, repository, snapshot.id()).content());
        assertEquals(path, snapshot.path());
        assertEquals(head.sha(), snapshot.commitSha());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> snapshots.read(foreignOrg, task, repository, snapshot.id())).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.capture(org, task, UUID.randomUUID(), path, source, "operator")).getStatusCode());
        var changed = new GitHubReadClient.Source(head,
                GitHubTextBlob.gitHash("other".getBytes(StandardCharsets.UTF_8)), "other");
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.capture(org, task, repository, path, changed, "operator")).getStatusCode());

        String replacement = "class Greeting { String greet() { return \"Hello\"; } }\n";
        var proposal = snapshots.saveProposal(org, task, repository, snapshot.id(), "claude-fixture", replacement, "operator");
        assertEquals(proposal, snapshots.saveProposal(org, task, repository, snapshot.id(),
                "claude-fixture", replacement, "other operator"));
        assertEquals(proposal, snapshots.readProposal(org, task, repository, snapshot.id(), proposal.id()));
        assertEquals(snapshot.id(), snapshots.list(org, task, repository).getFirst().get("id"));
        assertEquals(proposal.id(), snapshots.proposals(org, task, repository, snapshot.id()).getFirst().get("id"));
        var otherProvider = snapshots.saveProposal(org, task, repository, snapshot.id(),
                CodeSourceSnapshots.Provider.OPENAI, "claude-fixture", replacement, "operator");
        assertNotEquals(proposal.id(), otherProvider.id());
        assertEquals("CLAUDE", proposal.provider());
        assertEquals("OPENAI", otherProvider.provider());
        assertEquals(2, snapshots.proposals(org, task, repository, snapshot.id()).size());
        assertTrue(snapshots.list(foreignOrg, task, repository).isEmpty());
        assertTrue(snapshots.proposals(foreignOrg, task, repository, snapshot.id()).isEmpty());
        assertEquals(snapshot.blobSha(), proposal.blobSha());
        assertEquals(snapshot.commitSha(), proposal.commitSha());
        assertTrue(proposal.changed());
        assertEquals(com.agentcontrol.core.ExecutionArtifact.fromDiff(replacement).sha256(), proposal.replacementSha256());
        assertNull(proposal.syntax());
        var parsed = assertDoesNotThrow(() -> JavaProposalSyntax.check(replacement));
        var syntax = assertDoesNotThrow(() -> snapshots.saveSyntax(org, task, proposal, parsed));
        assertEquals("PASS", syntax.result().status());
        assertEquals(proposal.replacementSha256(), syntax.replacementSha256());
        assertEquals(syntax, snapshots.readProposal(org, task, repository, snapshot.id(), proposal.id()).syntax());
        var checkout = snapshots.saveCheckoutCheck(org, task, repository, proposal, "checkout-operator");
        assertEquals(snapshot.commitSha(), checkout.commitSha());
        assertEquals(proposal.replacementSha256(), checkout.replacementSha256());
        assertEquals(checkout, snapshots.readProposal(org, task, repository, snapshot.id(), proposal.id()).checkoutCheck());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> snapshots.review(org, task, repository, snapshot.id(), proposal.id(),
                        proposal.replacementSha256(), "APPROVED", "operator")).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.review(org, task, repository, snapshot.id(), proposal.id(),
                        "0".repeat(64), "APPROVED", "reviewer")).getStatusCode());
        var approved = snapshots.review(org, task, repository, snapshot.id(), proposal.id(),
                proposal.replacementSha256(), "APPROVED", "reviewer");
        assertEquals("APPROVED", approved.reviewDecision());
        assertEquals("reviewer", approved.reviewedBy());
        assertEquals(approved, snapshots.review(org, task, repository, snapshot.id(), proposal.id(),
                proposal.replacementSha256(), "APPROVED", "reviewer"));
        db.update("""
                UPDATE task_code_proposal SET maven_test_status = 'PASSED', maven_test_at = now(),
                    maven_test_by = 'legacy tester', maven_test_sha256 = replacement_sha256
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, org, task, proposal.id());
        var legacyTest = snapshots.readProposal(org, task, repository, snapshot.id(), proposal.id()).mavenTest();
        assertEquals("PASSED", legacyTest.status());
        assertNull(legacyTest.commitSha());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.reservePublication(org, task, repository, approved, "publisher")).getStatusCode());
        var testRun = snapshots.saveMavenTest(org, task, repository, approved, DockerProposalTests.Result.PASSED, "tester");
        assertEquals("PASSED", testRun.status());
        assertEquals(snapshot.commitSha(), testRun.commitSha());
        assertEquals(proposal.replacementSha256(), testRun.replacementSha256());
        assertEquals(testRun, snapshots.readProposal(org, task, repository, snapshot.id(), proposal.id()).mavenTest());
        db.update("""
                UPDATE task_code_proposal SET maven_test_commit_sha = ?
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, "f".repeat(40), org, task, proposal.id());
        assertThrows(ResponseStatusException.class,
                () -> snapshots.reservePublication(org, task, repository, approved, "publisher"));
        snapshots.saveMavenTest(org, task, repository, approved, DockerProposalTests.Result.PASSED, "tester");
        snapshots.reservePublication(org, task, repository, approved, "publisher");
        assertThrows(ResponseStatusException.class,
                () -> snapshots.reservePublication(org, task, repository, approved, "publisher"));
        assertTrue(snapshots.publicationProgress(org, task, approved, new GitHubReadClient.Progress("UNCERTAIN", null, null)));
        snapshots.reservePublication(org, task, repository, approved, "publisher");
        snapshots.publicationProgress(org, task, approved, new GitHubReadClient.Progress("COMMIT_CREATED", "a".repeat(40), null));
        assertEquals("COMMIT_CREATED", snapshots.publication(org, task, approved).get("status"));
        var reconcileAt = snapshots.publicationObservationStartedAt();
        var matchingPull = new GitHubReadClient.ReconciledPull("https://github.com/example/project/pull/43",
                new GitHubReadClient.Observation("DRAFT", "a".repeat(40)));
        snapshots.reconcilePublication(org, task, approved, reconcileAt, matchingPull, "reconciler");
        assertEquals("COMMIT_CREATED", snapshots.publication(org, task, approved).get("status"));
        db.update("""
                UPDATE task_code_proposal SET publication_at = now() - interval '3 minutes'
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, org, task, approved.id());
        assertEquals("UNCERTAIN", snapshots.publication(org, task, approved).get("status"));
        assertEquals("a".repeat(40), snapshots.publication(org, task, approved).get("commit_sha"));
        assertThrows(ResponseStatusException.class,
                () -> snapshots.reservePublication(org, task, repository, approved, "publisher"));
        String pullRequest = "https://github.com/example/project/pull/43";
        snapshots.reconcilePublication(org, task, approved, reconcileAt, new GitHubReadClient.ReconciledPull(pullRequest,
                new GitHubReadClient.Observation("DRAFT", "b".repeat(40))), "reconciler");
        assertEquals("UNCERTAIN", snapshots.publication(org, task, approved).get("status"));
        snapshots.reconcilePublication(org, task, approved, reconcileAt, matchingPull, "reconciler");
        assertEquals("POSTED", snapshots.publication(org, task, approved).get("status"));
        assertEquals(pullRequest, snapshots.publication(org, task, approved).get("pull_request"));
        snapshots.reconcilePublication(org, task, approved, reconcileAt, matchingPull, "reconciler");
        assertEquals(List.of("DRAFT"), db.queryForList("""
                SELECT outcome FROM organization_change_event
                WHERE organization_id = ? AND target_id = ? AND event_type = 'CODE_PUBLICATION_RECONCILED'
                    AND actor = 'reconciler'
                """, String.class, org, approved.id().toString()));
        var observedAt = snapshots.publicationObservationStartedAt();
        snapshots.observePublication(org, task, approved, "b".repeat(40), observedAt,
                new GitHubReadClient.Observation("MERGED", "b".repeat(40)));
        assertEquals("DRAFT", snapshots.publication(org, task, approved).get("remote_state"));
        assertEquals("a".repeat(40), snapshots.publication(org, task, approved).get("remote_head_sha"));
        assertNotNull(snapshots.publication(org, task, approved).get("remote_checked_at"));
        snapshots.observePublication(org, task, approved, "a".repeat(40), observedAt,
                new GitHubReadClient.Observation("DIVERGED", "b".repeat(40)));
        snapshots.observePublication(org, task, approved, "a".repeat(40), observedAt.minusSeconds(1),
                new GitHubReadClient.Observation("DRAFT", "a".repeat(40)));
        var observation = snapshots.publication(org, task, approved);
        assertEquals("DIVERGED", observation.get("remote_state"));
        assertEquals("b".repeat(40), observation.get("remote_head_sha"));
        assertEquals("a".repeat(40), observation.get("commit_sha"));
        var checks = new com.agentcontrol.core.task.PublicationChecks(1, 0, 1, 1);
        snapshots.observeChecks(org, task, approved, "b".repeat(40), observedAt, checks);
        assertNull(snapshots.publication(org, task, approved).get("checks_state"));
        snapshots.observeChecks(org, task, approved, "a".repeat(40), observedAt, checks);
        snapshots.observeChecks(org, task, approved, "a".repeat(40), observedAt.minusSeconds(1),
                new com.agentcontrol.core.task.PublicationChecks(1, 0, 0, 1));
        var checkedPublication = snapshots.publication(org, task, approved);
        assertEquals("UNSUCCESSFUL", checkedPublication.get("checks_state"));
        assertNotNull(checkedPublication.get("checks_checked_at"));
        var otherApproved = snapshots.review(org, task, repository, snapshot.id(), otherProvider.id(),
                otherProvider.replacementSha256(), "APPROVED", "reviewer");
        snapshots.saveMavenTest(org, task, repository, otherApproved, DockerProposalTests.Result.PASSED, "tester");
        snapshots.reservePublication(org, task, repository, otherApproved, "publisher");
        var posted = new GitHubReadClient.Progress("POSTED", "d".repeat(40), "https://github.com/example/project/pull/44");
        assertFalse(snapshots.publicationProgress(org, task, otherApproved, posted));
        assertFalse(snapshots.publicationProgress(org, task, otherApproved,
                new GitHubReadClient.Progress("BRANCH_CREATED", posted.commit(), null)));
        assertTrue(snapshots.publicationProgress(org, task, otherApproved,
                new GitHubReadClient.Progress("COMMIT_CREATED", posted.commit(), null)));
        assertTrue(snapshots.publicationProgress(org, task, otherApproved,
                new GitHubReadClient.Progress("BRANCH_CREATED", posted.commit(), null)));
        assertFalse(snapshots.publicationProgress(org, task, otherApproved,
                new GitHubReadClient.Progress("COMMIT_CREATED", "e".repeat(40), null)));
        assertFalse(snapshots.publicationProgress(org, task, otherApproved,
                new GitHubReadClient.Progress("POSTED", "e".repeat(40), posted.pullRequest())));
        assertTrue(snapshots.publicationProgress(org, task, otherApproved, posted));
        var verifiedDraft = snapshots.publication(org, task, otherApproved);
        assertEquals("DRAFT", verifiedDraft.get("remote_state"));
        assertEquals(posted.commit(), verifiedDraft.get("remote_head_sha"));
        assertNotNull(verifiedDraft.get("remote_checked_at"));
        assertEquals(List.of("BRANCH_CREATED", "COMMIT_CREATED", "POSTED"), db.queryForList("""
                SELECT outcome FROM organization_change_event
                WHERE organization_id = ? AND target_id = ? AND event_type = 'CODE_PUBLICATION_PROGRESS'
                    AND actor = 'publisher' ORDER BY outcome
                """, String.class, org, otherProvider.id().toString()));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.review(org, task, repository, snapshot.id(), proposal.id(),
                        proposal.replacementSha256(), "REJECTED", "reviewer")).getStatusCode());
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> snapshots.readProposal(foreignOrg, task, repository, snapshot.id(), proposal.id())).getStatusCode());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> snapshots.saveProposal(org, task, UUID.randomUUID(), snapshot.id(),
                        "claude-fixture", replacement, "operator")).getStatusCode());
    }

    private static void verifyDispatchPause(AnnotationConfigApplicationContext context, UUID org, UUID foreignOrg,
                                            UUID repository) {
        var db = context.getBean(JdbcTemplate.class);
        var intake = context.getBean(JiraIntake.class);
        var assignment = context.getBean(JiraTaskAssignment.class);
        var worker = context.getBean(MockTaskExecution.class);
        UUID policy = UUID.randomUUID();
        intake.receive(org, "10017", "FIX-17", "FIX", "jira:issue_created", null, 0, "Already assigned");
        assignment.assignNext();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'policies', ?, 'PAUSE_JIRA_EXECUTION', 'ALLOW')
                """, org, policy);
        intake.receive(org, "10018", "FIX-18", "FIX", "jira:issue_created", null, 0, "Queued while paused");
        UUID queued = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10018'", UUID.class);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> assignment.assign(org, queued, "operator", null)).getStatusCode());

        UUID otherRepository = UUID.randomUUID();
        UUID otherAgent = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'repositories', ?, 'Other repository', 'https://github.com/fixture/other'),
                       (?, 'agents', ?, 'Other developer', 'MOCK'),
                       (?, 'policies', ?, 'RUN_MOCK', 'ALLOW')
                """, foreignOrg, otherRepository, foreignOrg, otherAgent, foreignOrg, UUID.randomUUID());
        intake.mapProject(foreignOrg, "OTHER", otherRepository);
        context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).grant(foreignOrg, otherRepository, otherAgent);
        intake.receive(foreignOrg, "10019", "OTHER-19", "OTHER", "jira:issue_created", null, 2, "Other task");
        assignment.assignNext();
        worker.completeNext();
        assertEquals(List.of("ASSIGNED", "QUEUED", "COMPLETED"), db.queryForList("""
                SELECT status FROM engineering_task WHERE jira_issue_id IN ('10017', '10018', '10019')
                ORDER BY jira_issue_id
                """, String.class));

        db.update("DELETE FROM organization_configuration WHERE organization_id = ? AND id = ?", org, policy);
        assignment.assignNext();
        worker.completeNext();
        worker.completeNext();
        assertEquals(2, db.queryForObject("""
                SELECT count(*) FROM engineering_task WHERE organization_id = ? AND status = 'COMPLETED'
                    AND repository_id = ? AND jira_issue_id IN ('10017', '10018')
                """, Integer.class, org, repository));
    }

    private static void verifyReadinessGate(AnnotationConfigApplicationContext context, UUID org) {
        var db = context.getBean(JdbcTemplate.class);
        var intake = context.getBean(JiraIntake.class);
        var assignment = context.getBean(JiraTaskAssignment.class);
        var worker = context.getBean(MockTaskExecution.class);
        UUID policy = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'policies', ?, 'REQUIRE_READY_JIRA_TASK', 'ALLOW')
                """, org, policy);
        var expected = Map.of("10014", "NEEDS_CLARIFICATION", "10015", "REQUIRES_REVIEW");
        intake.receive(org, "10014", "FIX-14", "FIX", "jira:issue_created", null, 2, "Fix greeting", null);
        intake.receive(org, "10015", "FIX-15", "FIX", "jira:issue_created", null, 2,
                "Payment refund", "Acceptance criteria: refund is idempotent.");
        for (int i = 0; i < expected.size(); i++) {
            assignment.assignNext();
            worker.completeNext();
        }
        for (var entry : expected.entrySet()) {
            var task = db.queryForMap("""
                    SELECT id, status, readiness_block_reason, readiness_policy_id, readiness_policy_version
                    FROM engineering_task WHERE organization_id = ? AND jira_issue_id = ?
                    """, org, entry.getKey());
            assertEquals("BLOCKED", task.get("status"));
            assertEquals(entry.getValue(), task.get("readiness_block_reason"));
            assertEquals(policy, task.get("readiness_policy_id"));
            assertEquals(1, task.get("readiness_policy_version"));
            assertTrue(context.getBean(TaskExecutionReads.class).list(org, (UUID) task.get("id")).isEmpty());
        }
        UUID original = db.queryForObject("""
                SELECT id FROM engineering_task WHERE organization_id = ? AND jira_issue_id = '10014'
                """, UUID.class, org);
        UUID last = original;
        for (int attempt = 2; attempt <= 3; attempt++) {
            var retry = assignment.retry(org, last, "operator");
            UUID child = (UUID) retry.get("id");
            assertEquals(child, assignment.retry(org, last, "operator").get("id"));
            assertEquals(attempt, retry.get("attempt_number"));
            assignment.assignNext();
            worker.completeNext();
            last = child;
        }
        UUID exhausted = last;
        var rejection = assertThrows(ResponseStatusException.class,
                () -> assignment.retry(org, exhausted, "operator"));
        assertEquals(HttpStatus.CONFLICT, rejection.getStatusCode());
        assertEquals("Jira task attempt limit reached", rejection.getReason());
        UUID repository = db.queryForObject("""
                SELECT repository_id FROM engineering_task WHERE organization_id = ? AND id = ?
                """, UUID.class, org, original);
        var snapshots = context.getBean(CodeSourceSnapshots.class);
        assertEquals(new CodeSourceSnapshots.RequestQuota(3, 3), snapshots.claudeQuota(org, original, repository));
        int firstReservation = snapshots.reserveClaudeRequest(org, original, repository, "operator", null);
        int secondReservation = snapshots.reserveClaudeRequest(org, exhausted, repository, "operator", null);
        snapshots.reserveClaudeRequest(org, original, repository, "operator", null);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ResponseStatusException.class,
                () -> snapshots.reserveClaudeRequest(org, exhausted, repository, "operator", null)).getStatusCode());
        assertEquals(new CodeSourceSnapshots.RequestQuota(3, 0), snapshots.claudeQuota(org, exhausted, repository));
        assertEquals(new CodeSourceSnapshots.RequestQuota(3, 3), snapshots.openAiQuota(org, original, repository));
        snapshots.reserveModelRequest(org, original, repository, "operator", CodeSourceSnapshots.Provider.OPENAI, null);
        snapshots.reserveModelRequest(org, exhausted, repository, "operator", CodeSourceSnapshots.Provider.OPENAI, null);
        snapshots.reserveModelRequest(org, original, repository, "operator", CodeSourceSnapshots.Provider.OPENAI, null);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ResponseStatusException.class,
                () -> snapshots.reserveModelRequest(org, exhausted, repository, "operator", CodeSourceSnapshots.Provider.OPENAI, null)).getStatusCode());
        assertEquals(new CodeSourceSnapshots.RequestQuota(3, 0), snapshots.openAiQuota(org, exhausted, repository));
        for (var provider : List.of(CodeSourceSnapshots.Provider.DEEPSEEK, CodeSourceSnapshots.Provider.GEMINI)) {
            assertEquals(new CodeSourceSnapshots.RequestQuota(3, 3), snapshots.requestQuota(org, original, repository, provider));
            snapshots.reserveModelRequest(org, original, repository, "operator", provider, null);
            snapshots.reserveModelRequest(org, exhausted, repository, "operator", provider, null);
            snapshots.reserveModelRequest(org, original, repository, "operator", provider, null);
            assertEquals(HttpStatus.TOO_MANY_REQUESTS, assertThrows(ResponseStatusException.class,
                    () -> snapshots.reserveModelRequest(org, exhausted, repository, "operator", provider, null)).getStatusCode());
            assertEquals(new CodeSourceSnapshots.RequestQuota(3, 0), snapshots.requestQuota(org, exhausted, repository, provider));
        }
        snapshots.recordClaudeUsage(org, original, firstReservation, "claude-fixture", new ClaudeCodeProposal.Usage(42, 19));
        snapshots.recordClaudeUsage(org, original, firstReservation, "claude-fixture", new ClaudeCodeProposal.Usage(42, 19));
        snapshots.recordClaudeUsage(org, exhausted, secondReservation, "claude-fixture", new ClaudeCodeProposal.Usage(8, 1));
        var usage = snapshots.claudeUsage(org, exhausted, repository);
        assertEquals(2L, usage.get("measured_requests"));
        assertEquals(50L, ((Number) usage.get("input_tokens")).longValue());
        assertEquals(20L, ((Number) usage.get("output_tokens")).longValue());
        assertEquals(0L, snapshots.claudeUsage(UUID.randomUUID(), exhausted, repository).get("measured_requests"));
        assertEquals(3, db.queryForObject("""
                SELECT claude_request_count FROM jira_issue_inbox WHERE organization_id = ? AND issue_id = '10014'
                """, Integer.class, org));
        intake.receive(org, "10016", "FIX-16", "FIX", "jira:issue_created", null, 2,
                "Fix greeting", "Acceptance criteria: Return Hello.");
        assignment.assignNext();
        worker.completeNext();
        assertEquals("COMPLETED", db.queryForObject("""
                SELECT status FROM engineering_task WHERE organization_id = ? AND jira_issue_id = '10016'
                """, String.class, org));
    }

    private static void verifyReviewHandoff(AnnotationConfigApplicationContext context, UUID org, UUID repository) {
        var db = context.getBean(JdbcTemplate.class);
        var intake = context.getBean(JiraIntake.class);
        var assignment = context.getBean(JiraTaskAssignment.class);
        var worker = context.getBean(MockTaskExecution.class);
        var fixture = context.getBean(FixtureExecution.class);
        UUID handoffPolicy = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'policies', ?, 'RUN_MOCK_HANDOFF', 'ALLOW')
                """, org, handoffPolicy);
        intake.receive(org, "10013", "FIX-13", "FIX", "jira:issue_created", null, 2, null);
        UUID task = db.queryForObject("SELECT id FROM engineering_task WHERE jira_issue_id = '10013'", UUID.class);
        assignment.assignNext();
        worker.completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "BLOCKED"), assignment.events(org, task).stream()
                .map(event -> event.get("status")).toList());
        assertTrue(context.getBean(TaskExecutionReads.class).list(org, task).isEmpty());
        assertEquals(Map.of("handoff_policy_id", handoffPolicy, "handoff_policy_version", 1,
                "handoff_missing_roles", "QA,CODE_REVIEW,SECURITY"), db.queryForMap("""
                SELECT handoff_policy_id, handoff_policy_version, handoff_missing_roles
                FROM engineering_task WHERE organization_id = ? AND id = ?
                """, org, task));

        var agents = new java.util.LinkedHashMap<String, UUID>();
        for (String role : List.of("QA", "CODE_REVIEW", "SECURITY")) {
            UUID reviewer = UUID.randomUUID();
            db.update("""
                    INSERT INTO organization_configuration (organization_id, kind, id, name, value, agent_role)
                    VALUES (?, 'agents', ?, ?, 'MOCK', ?)
                    """, org, reviewer, "Fixture " + role, role);
            context.getBean(com.agentcontrol.app.agent.application.RepositoryAgentGrants.class).grant(org, repository, reviewer);
            agents.put(role, reviewer);
        }
        UUID retry = (UUID) assignment.retry(org, task, "operator").get("id");
        assignment.assignNext();
        worker.completeNext();
        assertEquals(List.of("QUEUED", "ASSIGNED", "COMPLETED"), assignment.events(org, retry).stream()
                .map(event -> event.get("status")).toList());
        var stages = db.queryForList("""
                SELECT stage, agent_id, passed FROM task_execution_review
                WHERE organization_id = ? AND task_id = ? ORDER BY sequence
                """, org, retry);
        assertEquals(agents.entrySet().stream().map(entry -> Map.of(
                "stage", entry.getKey(), "agent_id", entry.getValue(), "passed", true)).toList(), stages);
        assertEquals(3, ((List<?>) context.getBean(TaskExecutionReads.class).list(org, retry).getFirst().get("review_stages")).size());
        var evidence = db.queryForMap("""
                SELECT handoff_policy_id, handoff_policy_version, handoff_missing_roles
                FROM engineering_task WHERE organization_id = ? AND id = ?
                """, org, retry);
        assertEquals(handoffPolicy, evidence.get("handoff_policy_id"));
        assertEquals(1, evidence.get("handoff_policy_version"));
        assertNull(evidence.get("handoff_missing_roles"));
    }


    private static JiraCodeProposalQueue.Claim claimWithTwoWorkers(JiraCodeProposalQueue queue, UUID org,
                                                                   UUID repository) throws Exception {
        var ready = new CountDownLatch(2);
        var go = new CountDownLatch(1);
        java.util.concurrent.Callable<java.util.Optional<JiraCodeProposalQueue.Claim>> claim = () -> {
            ready.countDown();
            assertTrue(go.await(5, TimeUnit.SECONDS));
            return queue.claim(org, repository, CodeSourceSnapshots.Provider.GEMINI);
        };
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = workers.submit(claim);
            var second = workers.submit(claim);
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            var firstResult = first.get(10, TimeUnit.SECONDS);
            var secondResult = second.get(10, TimeUnit.SECONDS);
            assertNotEquals(firstResult.isPresent(), secondResult.isPresent());
            return firstResult.or(() -> secondResult).orElseThrow();
        }
    }

    private static void verifyJiraWriteback(JdbcTemplate db, JpaTransactionManager manager, OrganizationAudit audit,
            DocumentationPublicationReviews.Proposal proposal, String pullRequest) {
        UUID cloud = UUID.randomUUID();
        db.update("UPDATE jira_issue_inbox SET source_cloud_id = ? WHERE organization_id = ? AND issue_id = '10002'",
                cloud, proposal.organizationId());
        var requests = new ArrayList<HttpRequest>();
        var jira = new JiraCommentClient(new ObjectMapper(), cloud, "fixture-token", request -> {
            if ("GET".equals(request.method())) {
                var sent = GitHubPublicationFlowTest.requestBody(requests.getLast()).path("body");
                return new JiraCommentClient.Reply(200, new ObjectMapper().writeValueAsBytes(
                        Map.of("id", "123457", "body", sent)));
            }
            requests.add(request);
            if (requests.size() == 2) return new JiraCommentClient.Reply(503, new byte[0]);
            return new JiraCommentClient.Reply(201, "{\"id\":\"123456\"}".getBytes(StandardCharsets.UTF_8));
        });
        var writeback = new JiraWritebackApi(db, manager, fixtureOrganizationAccess(db), proposal.organizationId(), cloud, jira, audit);
        UUID org = proposal.organizationId();
        UUID task = proposal.taskId();
        UUID id = proposal.proposalId();
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, UUID.randomUUID())).getStatusCode());
        assertEquals(HttpStatus.FORBIDDEN, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, id)).getStatusCode());
        assertTrue(requests.isEmpty());
        UUID commentPolicy = UUID.randomUUID();
        db.update("""
                INSERT INTO organization_configuration (organization_id, kind, id, name, value)
                VALUES (?, 'policies', ?, 'POST_JIRA_RESULT', 'DENY')
                """, org, commentPolicy);
        db.update("UPDATE organization_configuration SET value = 'ALLOW' WHERE organization_id = ? AND id = ?",
                org, commentPolicy);

        assertEquals("NOT_STARTED", writeback.get(() -> "operator", org, task, id).get("status"));
        var sentResult = writeback.post(() -> "operator", org, task, id);
        assertEquals("POSTED", sentResult.get("status"));
        assertEquals(commentPolicy, sentResult.get("policy_id"));
        assertEquals(2, sentResult.get("policy_version"));
        assertEquals("123456", sentResult.get("provider_comment_id"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, id)).getStatusCode());
        assertEquals(1, requests.size());
        assertEquals(1, audit.page(org, "JIRA_COMMENT_REQUESTED", "operator", null, 10).events().size());
        assertEquals(1, audit.page(org, "JIRA_COMMENT_RESULT", "operator", null, 10).events().size());
        var sent = requests.getFirst();
        assertEquals("https://api.atlassian.com/ex/jira/" + cloud + "/rest/api/3/issue/10002/comment", sent.uri().toString());
        assertEquals("POST", sent.method());
        assertEquals(pullRequest, GitHubPublicationFlowTest.requestBody(sent)
                .at("/body/content/0/content/1/marks/0/attrs/href").asText());
        db.update("""
                INSERT INTO jira_result_comment
                    (organization_id, task_id, cloud_id, requested_by, status, delivery_kind, delivery_id)
                VALUES (?, ?, ?, 'operator', 'SENDING', 'FIXTURE', ?)
                """, org, task, cloud, task);
        assertEquals("SENDING", writeback.get(() -> "operator", org, task, null).get("status"));
        db.update("""
                UPDATE jira_result_comment SET requested_at = now() - interval '3 minutes'
                WHERE organization_id = ? AND task_id = ? AND delivery_kind = 'FIXTURE'
                """, org, task);
        assertEquals("UNCERTAIN", writeback.get(() -> "operator", org, task, null).get("status"));
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, null)).getStatusCode());
        assertEquals(1, requests.size());

        UUID source = UUID.randomUUID();
        UUID code = UUID.randomUUID();
        db.update("""
                INSERT INTO task_code_source_snapshot (organization_id, task_id, id, repository_id,
                    repository_name, branch, file_path, commit_sha, blob_sha, content, captured_by)
                VALUES (?, ?, ?, ?, 'example/project', 'main', 'Greeting.java', ?, ?, 'before', 'operator')
                """, org, task, source, UUID.randomUUID(), "a".repeat(40), "b".repeat(40));
        db.update("""
                INSERT INTO task_code_proposal (organization_id, task_id, snapshot_id, id, model, replacement,
                    replacement_sha256, requested_by, publication_status, publication_commit, publication_pr,
                    publication_by, publication_at)
                VALUES (?, ?, ?, ?, 'test', 'after', ?, 'operator', 'POSTED', ?, ?, 'operator', now())
                """, org, task, source, code, "c".repeat(64), "d".repeat(40), "https://github.com/example/project/pull/43");
        db.update("""
                UPDATE task_code_proposal SET publication_checks_state = 'PENDING', publication_checks_at = now()
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, org, task, code);
        assertEquals("NOT_STARTED", writeback.get(() -> "operator", org, task, code).get("status"));
        db.update("""
                UPDATE task_code_proposal SET publication_remote_state = 'DIVERGED', publication_remote_at = now()
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, org, task, code);
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, code)).getStatusCode());
        assertEquals(1, requests.size());
        assertEquals("NOT_STARTED", writeback.get(() -> "operator", org, task, code).get("status"));
        db.update("""
                UPDATE task_code_proposal SET publication_remote_state = 'DRAFT', publication_remote_at = now()
                WHERE organization_id = ? AND task_id = ? AND id = ?
                """, org, task, code);
        assertEquals("UNCERTAIN", writeback.post(() -> "operator", org, task, code).get("status"));
        var verifiedCode = writeback.verifyComment(() -> "operator", org, task, code, "123457");
        assertEquals("POSTED", verifiedCode.get("status"));
        assertEquals("123457", verifiedCode.get("provider_comment_id"));
        assertThrows(org.springframework.dao.DuplicateKeyException.class, () -> db.update("""
                UPDATE jira_result_comment SET provider_comment_id = '123457'
                WHERE organization_id = ? AND task_id = ? AND delivery_id = ?
                """, org, task, id));
        db.update("UPDATE task_code_proposal SET publication_checks_state = 'SUCCESS' WHERE organization_id = ? AND task_id = ? AND id = ?",
                org, task, code);
        var deliveredCode = writeback.get(() -> "operator", org, task, code);
        assertEquals("https://github.com/example/project/pull/43", deliveredCode.get("pull_request"));
        assertEquals("d".repeat(40), deliveredCode.get("published_commit_sha"));
        assertEquals("PENDING", deliveredCode.get("checks_state"));
        assertNotNull(deliveredCode.get("checks_at"));
        assertEquals(2, requests.size());

        String codeComment = GitHubPublicationFlowTest.requestBody(requests.getLast())
                .at("/body/content/0/content/0/text").asText();
        assertTrue(codeComment.contains("reviewed code proposal"));
        assertTrue(codeComment.contains("d".repeat(40)));
        assertTrue(codeComment.contains("PENDING"));

        UUID duplicateIdentityProposal = UUID.randomUUID();
        db.update("""
                INSERT INTO task_code_proposal (organization_id, task_id, snapshot_id, id, model, replacement,
                    replacement_sha256, requested_by, publication_status, publication_commit, publication_pr,
                    publication_by, publication_at)
                VALUES (?, ?, ?, ?, 'test', 'second change', ?, 'operator', 'POSTED', ?, ?, 'operator', now())
                """, org, task, source, duplicateIdentityProposal, "e".repeat(64), "f".repeat(40),
                    "https://github.com/example/project/pull/44");
        var collision = writeback.post(() -> "operator", org, task, duplicateIdentityProposal);
        assertEquals("POSTED", collision.get("status"));
        assertNull(collision.get("provider_comment_id"));
        var storedCollision = writeback.get(() -> "operator", org, task, duplicateIdentityProposal);
        assertEquals("POSTED", storedCollision.get("status"));
        assertNull(storedCollision.get("provider_comment_id"));
        assertEquals(3, requests.size());
        assertEquals(HttpStatus.CONFLICT, assertThrows(ResponseStatusException.class,
                () -> writeback.post(() -> "operator", org, task, duplicateIdentityProposal)).getStatusCode());
        assertEquals(3, requests.size());

        db.update("DELETE FROM organization_configuration WHERE organization_id = ? AND id = ?", org, commentPolicy);
        var confirmed = writeback.get(() -> "operator", org, task, id);
        assertEquals("POSTED", confirmed.get("status"));
        assertEquals(pullRequest, confirmed.get("pull_request"));
        assertEquals(commentPolicy, confirmed.get("policy_id"));
        assertEquals(2, confirmed.get("policy_version"));
        assertEquals("123456", confirmed.get("provider_comment_id"));
    }


    private static DocumentationPublicationReviews.Proposal seedProposal(JdbcTemplate db, UUID org, UUID task) {
        UUID snapshot = UUID.randomUUID();
        UUID proposal = UUID.randomUUID();
        String source = "A fixture project.";
        String blob = GitHubTextBlob.gitHash(source.getBytes(StandardCharsets.UTF_8));
        db.update("""
                INSERT INTO task_source_snapshot (organization_id, task_id, id, repository_name, branch,
                    commit_sha, blob_sha, content, requested_by)
                VALUES (?, ?, ?, 'example/project', 'main', ?, ?, ?, 'operator')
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
    @EnableJpaRepositories(basePackageClasses = EngineeringTaskEntity.class, enableDefaultTransactions = false)
    static class Transactions {
        @Bean
        JpaTransactionManager transactionManager(jakarta.persistence.EntityManagerFactory factory) {
            return new JpaTransactionManager(factory);
        }

        @Bean
        LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource datasource) {
            var factory = new LocalContainerEntityManagerFactoryBean();
            factory.setDataSource(datasource);
            factory.setPackagesToScan(EngineeringTaskEntity.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            return factory;
        }
    }
}
