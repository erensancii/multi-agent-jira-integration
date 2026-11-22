package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GitHubTextBlobTest {
    private static final String SHA = "ce013625030ba8dba906f756967f9e9ca394464a";
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void decodesRegularGitBlobAndChecksItsIdentity() throws Exception {
        assertEquals("hello\n", GitHubTextBlob.read(json.valueToTree(Map.of(
                "size", 6, "sha", SHA, "encoding", "base64", "content", "aGVs\nbG8K")), SHA));
    }

    @Test
    void rejectsChangedContentEvenIfMetadataSuppliesTheExpectedHash() {
        var changed = json.valueToTree(Map.of(
                "size", 6, "sha", SHA, "encoding", "base64", "content", "d29ybGQK"));
        assertThrows(IOException.class, () -> GitHubTextBlob.read(changed, SHA));
    }

    @Test
    void rejectsOversizedSourcesBeforeDecoding() {
        var oversized = json.valueToTree(Map.of("size", 65_537, "sha", SHA, "encoding", "base64", "content", ""));
        assertThrows(IOException.class, () -> GitHubTextBlob.read(oversized, SHA));
    }
}
