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
        var nodes = new ObjectMapper().valueToTree(JiraCommentClient.commentText(UUID.randomUUID(), link));
        assertEquals(link, nodes.path(1).path("marks").path(0).path("attrs").path("href").asText());
        assertFalse(JiraCommentClient.validPullRequest("https://github.com.attacker.invalid/owner/repo/pull/17"));
        assertThrows(IllegalArgumentException.class, () ->
                JiraCommentClient.commentText(UUID.randomUUID(), "https://github.com/owner/../pull/17"));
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
