package com.agentcontrol.app;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GitHubReadClientTest {
    @Test
    void publicationOnlyAcceptsTheApprovedRegularReadmeBlob() throws Exception {
        var json = new ObjectMapper();
        String hash = "ce013625030ba8dba906f756967f9e9ca394464a";
        var tree = json.readTree("""
                {"tree":[{"path":"README.md","mode":"100644","type":"blob",
                    "sha":"ce013625030ba8dba906f756967f9e9ca394464a"}]}
                """);
        assertDoesNotThrow(() -> GitHubReadClient.verifyPublishedReadme(tree, hash));
        assertThrows(java.io.IOException.class, () -> GitHubReadClient.verifyPublishedReadme(tree, "0".repeat(40)));
        var link = json.readTree(tree.toString().replace("100644", "120000"));
        assertThrows(java.io.IOException.class, () -> GitHubReadClient.verifyPublishedReadme(link, hash));
    }

    @Test
    void publicationBranchIsDerivedOnlyFromTheProposalId() {
        var proposalId = java.util.UUID.fromString("12345678-1234-1234-1234-123456789abc");
        assertEquals("agentcontrol-readme-12345678-1234-1234-1234-123456789abc",
                GitHubReadClient.publicationBranch(proposalId));
    }

    @Test
    void tokenRequestScopesContentsReadToExactlyOneRepository() throws Exception {
        var json = new ObjectMapper();
        var github = new GitHubReadClient(json, null, 482, 6401);
        var request = github.tokenRequest("test-jwt");
        assertEquals("https://api.github.com/app/installations/482/access_tokens", request.uri().toString());
        assertEquals("POST", request.method());
        assertEquals("Bearer test-jwt", request.headers().firstValue("Authorization").orElseThrow());

        var body = new CompletableFuture<byte[]>();
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<>() {
            private final ByteArrayOutputStream output = new ByteArrayOutputStream();

            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            public void onNext(ByteBuffer buffer) {
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                output.writeBytes(bytes);
            }

            public void onError(Throwable error) {
                body.completeExceptionally(error);
            }

            public void onComplete() {
                body.complete(output.toByteArray());
            }
        });
        assertEquals(json.readTree("""
                {"repository_ids":[6401],"permissions":{"contents":"read"}}
                """), json.readTree(body.get(1, TimeUnit.SECONDS)));
    }
}
