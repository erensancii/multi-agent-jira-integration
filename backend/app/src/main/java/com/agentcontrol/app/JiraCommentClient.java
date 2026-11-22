package com.agentcontrol.app;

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
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final ObjectMapper json;
    private final UUID cloudId;
    private final String accessToken;

    JiraCommentClient(ObjectMapper json, UUID cloudId, String accessToken) {
        if (accessToken.isBlank()) throw new IllegalArgumentException("Set JIRA_COMMENT_ACCESS_TOKEN");
        this.json = json;
        this.cloudId = cloudId;
        this.accessToken = accessToken;
    }

    Result post(String issueId, UUID taskId, String pullRequest) {
        try {
            int status = BoundedHttp.send(client, request(issueId, taskId, pullRequest), 64 * 1024).statusCode();
            if (status == 201) return Result.POSTED;
            if (status >= 400 && status < 500) return Result.REJECTED;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException failure) {
            // A timeout or connection failure can occur after Jira commits the comment.
        }
        return Result.UNCERTAIN;
    }

    HttpRequest request(String issueId, UUID taskId, String pullRequest) throws JsonProcessingException {
        if (!issueId.matches("[0-9]{1,64}")) throw new IllegalArgumentException("Expected a numeric Jira issue ID");
        URI uri = URI.create("https://api.atlassian.com/ex/jira/" + cloudId + "/rest/api/3/issue/" + issueId + "/comment");
        var paragraph = Map.of("type", "paragraph", "content", commentText(taskId, pullRequest));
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

    static List<Map<String, Object>> commentText(UUID taskId, String pullRequest) {
        if (pullRequest == null) {
            return List.of(Map.of("type", "text", "text", "AgentControl mock fixture passed. Task: " + taskId));
        }
        if (!validPullRequest(pullRequest)) throw new IllegalArgumentException("Invalid GitHub pull request URL");
        return List.of(
                Map.of("type", "text", "text", "AgentControl published a reviewed README proposal as a draft pull request. Task: " + taskId + ". "),
                Map.of("type", "text", "text", "Open GitHub draft pull request",
                        "marks", List.of(Map.of("type", "link", "attrs", Map.of("href", pullRequest)))));
    }

    enum Result { POSTED, REJECTED, UNCERTAIN }
}
