package com.agentcontrol.app;

import com.agentcontrol.core.task.PublicationChecks;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class JiraCommentClient {
    private final Sender sender;
    private final ObjectMapper json;
    private final UUID cloudId;
    private final String accessToken;

    JiraCommentClient(ObjectMapper json, UUID cloudId, String accessToken) {
        this(json, cloudId, accessToken, httpSender());
    }

    JiraCommentClient(ObjectMapper json, UUID cloudId, String accessToken, Sender sender) {
        if (accessToken.isBlank()) throw new IllegalArgumentException("Set JIRA_COMMENT_ACCESS_TOKEN");
        this.json = json;
        this.cloudId = cloudId;
        this.accessToken = accessToken;
        this.sender = sender;
    }

    Delivery post(String issueId, UUID taskId, PublicationFeedback publication) {
        try {
            var reply = sender.send(request(issueId, taskId, publication));
            if (reply.status() == 201) return new Delivery(Result.POSTED, commentId(reply.body()));
            if (reply.status() >= 400 && reply.status() < 500) return new Delivery(Result.REJECTED, null);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException failure) {
            // A timeout or connection failure can occur after Jira commits the comment.
        }
        return new Delivery(Result.UNCERTAIN, null);
    }

    boolean matchesComment(String issueId, String id, UUID taskId, PublicationFeedback publication)
            throws IOException, InterruptedException {
        if (!issueId.matches("[0-9]{1,64}") || !id.matches("[0-9]{1,64}")) {
            throw new IllegalArgumentException("Expected numeric Jira issue and comment IDs");
        }
        URI uri = URI.create("https://api.atlassian.com/ex/jira/" + cloudId + "/rest/api/3/issue/"
                + issueId + "/comment/" + id);
        var reply = sender.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + accessToken).GET().build());
        if (reply.status() == 404) return false;
        if (reply.status() != 200) throw new IOException("Jira comment could not be read");
        var comment = json.readTree(reply.body());
        var expected = json.valueToTree(Map.of("type", "doc", "version", 1, "content",
                List.of(Map.of("type", "paragraph", "content", commentText(taskId, publication)))));
        return comment != null && id.equals(comment.path("id").asText()) && expected.equals(comment.path("body"));
    }

    private String commentId(byte[] body) {
        try {
            var document = json.readTree(body);
            String id = document == null ? "" : document.path("id").asText("");
            return id.matches("[0-9]{1,64}") ? id : null;
        } catch (IOException invalid) {
            // Jira already confirmed creation. An unreadable body does not make the POST retryable.
            return null;
        }
    }


    HttpRequest request(String issueId, UUID taskId, PublicationFeedback publication) throws JsonProcessingException {
        if (!issueId.matches("[0-9]{1,64}")) throw new IllegalArgumentException("Expected a numeric Jira issue ID");
        URI uri = URI.create("https://api.atlassian.com/ex/jira/" + cloudId + "/rest/api/3/issue/" + issueId + "/comment");
        var paragraph = Map.of("type", "paragraph", "content", commentText(taskId, publication));
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(8))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                        "body", Map.of("type", "doc", "version", 1, "content", List.of(paragraph))))))
                .build();
    }

    static boolean validPullRequest(String url) {
        return url != null && url.matches("https://github\\.com/[A-Za-z0-9-]+/[A-Za-z0-9_.-]+/pull/[1-9][0-9]*")
                && !url.contains("/../") && !url.contains("/./");
    }

    static List<Map<String, Object>> commentText(UUID taskId, PublicationFeedback publication) {
        if (publication == null) {
            return List.of(Map.of("type", "text", "text", "AgentControl mock fixture passed. Task: " + taskId));
        }
        String summary = publication.commit() == null
                ? "AgentControl published a reviewed README proposal as a draft pull request."
                : "AgentControl published a reviewed code proposal as a draft pull request. Published commit: "
                    + publication.commit() + ".";
        if (publication.checks() != null) {
            summary += " GitHub CI at " + publication.checkedAt() + ": " + publication.checks().name() + ".";
        }
        return List.of(
                Map.of("type", "text", "text", summary + " Task: " + taskId + ". "),
                Map.of("type", "text", "text", "Open GitHub draft pull request",
                        "marks", List.of(Map.of("type", "link", "attrs", Map.of("href", publication.pullRequest())))));
    }

    record PublicationFeedback(String pullRequest, String commit, PublicationChecks.State checks,
                               java.time.OffsetDateTime checkedAt) {
        PublicationFeedback {
            if (!validPullRequest(pullRequest) || (commit != null && !commit.matches("[a-f0-9]{40}"))
                    || (checks == null) != (checkedAt == null) || (checks != null && commit == null)) {
                throw new IllegalArgumentException("Invalid publication feedback");
            }
        }
    }

    private static Sender httpSender() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return request -> {
            var response = BoundedHttp.send(client, request, 64 * 1024);
            return new Reply(response.statusCode(), response.body());
        };
    }

    @FunctionalInterface
    interface Sender {
        Reply send(HttpRequest request) throws IOException, InterruptedException;
    }


    record Reply(int status, byte[] body) {}
    record Delivery(Result status, String commentId) {}

    enum Result { POSTED, REJECTED, UNCERTAIN }
}
