package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JiraCommentClientTest {
    private final UUID cloud = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private final JiraCommentClient client = new JiraCommentClient(new ObjectMapper(), cloud, "test-token");

    @Test
    void sendsOnlyToTheConfiguredCloudSite() throws Exception {
        var request = client.request("10107", UUID.randomUUID(), null);
        assertEquals("POST", request.method());
        assertEquals("https://api.atlassian.com/ex/jira/" + cloud + "/rest/api/3/issue/10107/comment",
                request.uri().toString());
        assertEquals("Bearer test-token", request.headers().firstValue("Authorization").orElseThrow());
        assertTrue(request.bodyPublisher().orElseThrow().contentLength() > 0);
    }

    @Test
    void linksOnlyCanonicalGitHubPullRequests() {
        String link = "https://github.com/agentcontrol/test-repository/pull/17";
        var nodes = new ObjectMapper().valueToTree(JiraCommentClient.commentText(UUID.randomUUID(), new JiraCommentClient.PublicationFeedback(link, null, null, null)));
        assertEquals(link, nodes.path(1).path("marks").path(0).path("attrs").path("href").asText());
        assertFalse(JiraCommentClient.validPullRequest("https://github.com.attacker.invalid/owner/repo/pull/17"));
        assertThrows(IllegalArgumentException.class, () ->
                new JiraCommentClient.PublicationFeedback("https://github.com/owner/../pull/17", null, null, null));
    }

    @Test
    void includesThePublishedCodeCommitAndReviewedCiSnapshot() {
        String sha = "a".repeat(40);
        var feedback = new JiraCommentClient.PublicationFeedback("https://github.com/agentcontrol/test-repository/pull/17",
                sha, com.agentcontrol.core.task.PublicationChecks.State.UNSUCCESSFUL,
                java.time.OffsetDateTime.parse("2026-11-23T15:30:00Z"));
        String summary = JiraCommentClient.commentText(UUID.randomUUID(), feedback).getFirst().get("text").toString();
        assertTrue(summary.contains("reviewed code proposal"));
        assertTrue(summary.contains(sha));
        assertTrue(summary.contains("2026-11-23T15:30Z: UNSUCCESSFUL"));
    }

    @Test
    void verifiesOnlyTheExactCommentOnTheConfiguredJiraIssue() throws Exception {
        var json = new ObjectMapper();
        UUID task = UUID.randomUUID();
        var feedback = new JiraCommentClient.PublicationFeedback(
                "https://github.com/example/project/pull/3", "a".repeat(40), null, null);
        var body = java.util.Map.of("type", "doc", "version", 1, "content", List.of(
                java.util.Map.of("type", "paragraph", "content", JiraCommentClient.commentText(task, feedback))));
        var response = json.writeValueAsBytes(java.util.Map.of("id", "17", "body", body));
        var jira = new JiraCommentClient(json, cloud, "fixture-token", request -> {
            assertEquals("GET", request.method());
            assertEquals("https://api.atlassian.com/ex/jira/" + cloud + "/rest/api/3/issue/10107/comment/17",
                    request.uri().toString());
            return new JiraCommentClient.Reply(200, response);
        });
        assertTrue(jira.matchesComment("10107", "17", task, feedback));
        assertFalse(jira.matchesComment("10107", "17", UUID.randomUUID(), feedback));
    }

    @Test
    void preventsIssueMetadataFromChangingTheRequestPath() {
        assertThrows(IllegalArgumentException.class, () -> client.request("../10107", UUID.randomUUID(), null));
    }
    @Test
    void preservesCreationWhenTheProviderOmitsAUsableCommentId() {
        for (String body : List.of("not JSON", "{}", "{\"id\":\"not-numeric\"}")) {
            var jira = new JiraCommentClient(new ObjectMapper(), UUID.randomUUID(), "fixture-token",
                    request -> new JiraCommentClient.Reply(201, body.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            var delivery = jira.post("10002", UUID.randomUUID(), null);
            assertEquals(JiraCommentClient.Result.POSTED, delivery.status());
            assertNull(delivery.commentId());
        }
    }
}
