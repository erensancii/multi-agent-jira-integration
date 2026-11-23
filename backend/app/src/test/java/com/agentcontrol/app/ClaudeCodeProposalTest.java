package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ClaudeCodeProposalTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void submitsJiraContextAndReturnsReplacementText() throws Exception {
        var client = new ClaudeCodeProposal(json, "claude-test", "test-key", (request, payload) -> {
            assertEquals("https://api.anthropic.com/v1/messages", request.uri().toString());
            assertEquals("test-key", request.headers().firstValue("x-api-key").orElseThrow());
            var body = json.readTree(payload);
            assertEquals("claude-test", body.path("model").textValue());
            var context = json.readTree(body.path("messages").get(0).path("content").textValue());
            assertEquals("Return a greeting", context.path("jiraDescription").textValue());
            assertEquals("src/Greeting.java", context.path("path").textValue());
            assertEquals("class Greeting {}", context.path("source").textValue());
            return reply(200, "end_turn", "{\"replacement\":\"class Greeting { String hello() { return \\\"Hello\\\"; } }\"}");
        });
        var result = client.propose("Return a greeting", "src/Greeting.java", "class Greeting {}");
        assertEquals("class Greeting { String hello() { return \"Hello\"; } }", result.replacement());
        assertEquals(new ClaudeCodeProposal.Usage(42, 19), result.usage());
    }

    @Test
    void rejectsTruncatedResponsesAndAvoidsExposingProviderErrors() {
        var truncated = new ClaudeCodeProposal(json, "claude-test", "test-key",
                (request, payload) -> reply(200, "max_tokens", "{\"replacement\":\"incomplete\"}"));
        var rejected = assertThrows(ClaudeCodeProposal.UnusableResponse.class,
                () -> truncated.propose("Change greeting", "src/Greeting.java", "old"));
        assertEquals(new ClaudeCodeProposal.Usage(42, 19), rejected.usage());
        var denied = new ClaudeCodeProposal(json, "claude-test", "test-key",
                (request, payload) -> reply(401, "end_turn", "private provider detail"));
        var failure = assertThrows(IOException.class, () -> denied.propose("Change greeting", "src/Greeting.java", "old"));
        assertFalse(failure.getMessage().contains("private provider detail"));
    }

    private ClaudeCodeProposal.Reply reply(int status, String reason, String text) throws IOException {
        var body = json.createObjectNode().put("stop_reason", reason);
        body.putObject("usage").put("input_tokens", 42).put("output_tokens", 19);
        body.putArray("content").addObject().put("type", "text").put("text", text);
        return new ClaudeCodeProposal.Reply(status, body.toString().getBytes(StandardCharsets.UTF_8));
    }
}
