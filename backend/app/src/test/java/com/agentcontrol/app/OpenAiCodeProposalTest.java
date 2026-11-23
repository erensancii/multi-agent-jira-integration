package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OpenAiCodeProposalTest {
    @Test
    void sendsDeepSeekParametersOnlyToDeepSeek(@org.junit.jupiter.api.io.TempDir java.nio.file.Path directory) throws Exception {
        var key = java.nio.file.Files.writeString(directory.resolve("key"), "fixture-key");
        var client = new OpenAiCodeProposal(new ObjectMapper(), "fixture-model", key.toString(), true);
        var request = client.request("Update greeting", "Example.java", "class Example {}");
        var body = GitHubPublicationFlowTest.requestBody(request);
        assertEquals("https://api.deepseek.com/chat/completions", request.uri().toString());
        assertEquals(8192, body.path("max_tokens").intValue());
        assertEquals("json_object", body.path("response_format").path("type").textValue());
        assertFalse(body.has("store"));
        assertFalse(body.has("max_completion_tokens"));
    }
    @Test
    void acceptsCompleteReplacementAndRejectsTruncatedOutput() throws Exception {
        var json = new ObjectMapper();
        var response = json.createObjectNode();
        var choice = response.putArray("choices").addObject().put("finish_reason", "stop");
        choice.putObject("message").put("content", "{\"replacement\":\"class Example {}\"}").putNull("refusal");
        assertEquals("class Example {}", OpenAiCodeProposal.parse(json, json.writeValueAsBytes(response)));
        choice.put("finish_reason", "length");
        assertThrows(IOException.class, () -> OpenAiCodeProposal.parse(json, json.writeValueAsBytes(response)));
    }
}
