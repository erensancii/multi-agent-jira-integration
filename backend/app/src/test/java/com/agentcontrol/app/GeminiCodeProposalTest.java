package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

class GeminiCodeProposalTest {
    @Test
    void requestsJsonAndRejectsIncompleteResponses(@TempDir Path directory) throws Exception {
        var json = new ObjectMapper();
        var key = Files.writeString(directory.resolve("key"), "fixture-key");
        var client = new GeminiCodeProposal(json, "fixture-model", key.toString());
        var request = client.request("Update code", "Example.java", "class Example {}");
        assertEquals("https://generativelanguage.googleapis.com/v1beta/models/fixture-model:generateContent",
                request.uri().toString());
        assertEquals("fixture-key", request.headers().firstValue("x-goog-api-key").orElseThrow());
        assertEquals("application/json", GitHubPublicationFlowTest.requestBody(request)
                .path("generationConfig").path("responseMimeType").textValue());
        var response = json.createObjectNode();
        var candidate = response.putArray("candidates").addObject().put("finishReason", "STOP");
        candidate.putObject("content").putArray("parts").addObject().put("text", "{\"replacement\":\"class Example {}\"}");
        assertEquals("class Example {}", GeminiCodeProposal.parse(json, json.writeValueAsBytes(response)));
        candidate.put("finishReason", "MAX_TOKENS");
        assertThrows(IOException.class, () -> GeminiCodeProposal.parse(json, json.writeValueAsBytes(response)));
    }
}
