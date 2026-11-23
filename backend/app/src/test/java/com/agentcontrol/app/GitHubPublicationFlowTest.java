package com.agentcontrol.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.net.http.HttpRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class GitHubPublicationFlowTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String REPO = "/repos/example/project";
    private static final String URL = "https://github.com/example/project";
    private static final UUID PROPOSAL = UUID.fromString("12345678-1234-1234-1234-123456789abc");
    private static final String BASE = "a".repeat(40);
    private static final String BASE_TREE = "b".repeat(40);
    private static final String NEW_TREE = "c".repeat(40);
    private static final String COMMIT = "d".repeat(40);
    private static final String CONTENT = "# Fixture\n\n## Project summary\n\nA reviewed summary.\n";
    private static GitHubAppJwt jwt;

    @BeforeAll
    static void generateSigningKey() {
        jwt = signingKey();
    }

    private static GitHubAppJwt signingKey() {
        return assertDoesNotThrow(() -> {
            var generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return new GitHubAppJwt(JSON, "publication-test-app", generator.generateKeyPair().getPrivate());
        });
    }

    @Test
    void publishesOnlyTheApprovedFileThroughTheVerifiedCommitAndDraftBranch() throws Exception {
        var requests = successfulRequests(PROPOSAL, CONTENT);
        var history = new ArrayList<GitHubReadClient.Progress>();

        client(requests).publish(URL, proposal(), history::add);

        assertTrue(requests.isEmpty());
        assertEquals(List.of("PREPARING", "COMMIT_CREATED", "BRANCH_CREATED", "POSTED"),
                history.stream().map(GitHubReadClient.Progress::status).toList());
        assertEquals(COMMIT, history.getLast().commit());
        assertEquals(URL + "/pull/42", history.getLast().pullRequest());
    }

    @Test
    void rejectsAnAdvancedBaseBeforeCreatingAnyGitObjectOrBranch() {
        var requests = providerReads("e".repeat(40));
        assertThrows(GitHubReadClient.StaleBase.class, () ->
                client(requests).publish(URL, proposal(), checkpoint -> fail("Publication progressed on a stale base")));
        assertTrue(requests.isEmpty());
    }

    @Test
    void failedApprovalRecheckStopsBeforeCreatingTheBranch() {
        var requests = providerReads(BASE);
        requests.addAll(commitRequests(CONTENT));
        assertThrows(IllegalStateException.class, () -> client(requests).publish(URL, proposal(), checkpoint -> {
            if ("COMMIT_CREATED".equals(checkpoint.status())) throw new IllegalStateException("Approval revoked");
        }));
        assertTrue(requests.isEmpty());
    }

    @Test
    void observesTheSameDraftAndDetectsAChangedHeadWithReadOnlyPermissions() throws Exception {
        String branch = "agentcontrol-readme-" + PROPOSAL;
        var pull = new GitHubReadClient.PublishedPull("example/project", URL + "/pull/42", branch, "main", COMMIT);
        var contentsReadToken = post("/app/installations/81/access_tokens",
                Map.of("repository_ids", List.of(527), "permissions", Map.of("contents", "read")),
                Map.of("token", "fixture-installation-token"));
        var responses = new ArrayDeque<Step>();
        responses.add(contentsReadToken);
        responses.add(get(REPO + "/pulls/42", pullResponse(branch, COMMIT, false)));
        responses.add(contentsReadToken);
        responses.add(get(REPO + "/pulls/42", pullResponse(branch, "f".repeat(40), false)));
        responses.add(contentsReadToken);
        responses.add(get(REPO + "/pulls/42", pullResponse(branch, COMMIT, true)));
        var github = client(responses);
        assertEquals("DRAFT", github.observe(URL, pull).status());
        assertEquals("DIVERGED", github.observe(URL, pull).status());
        assertEquals("MERGED", github.observe(URL, pull).status());
        assertTrue(responses.isEmpty());
    }

    @Test
    void reconcilesAnExistingPullRequestByReadingItsExactBranchAndCommit() throws Exception {
        String branch = "agentcontrol-readme-" + PROPOSAL;
        var target = new GitHubReadClient.ReconciliationTarget("example/project", branch, "main", COMMIT);
        var token = post("/app/installations/81/access_tokens",
                Map.of("repository_ids", List.of(527), "permissions", Map.of("pull_requests", "read")),
                Map.of("token", "fixture-installation-token"));
        String query = REPO + "/pulls?state=all&head=example%3A" + branch + "&base=main&per_page=2";
        var requests = new ArrayDeque<Step>(List.of(
                token, get(query, List.of(Map.of("number", 42))),
                get(REPO + "/pulls/42", pullResponse(branch, COMMIT, false)),
                token, get(query, List.of()),
                token, get(query, List.of(Map.of("number", 42))),
                get(REPO + "/pulls/42", pullResponse(branch, "e".repeat(40), false))));
        var github = client(requests);
        var reconciled = github.reconcile(URL, target).orElseThrow();
        assertEquals(URL + "/pull/42", reconciled.url());
        assertEquals(COMMIT, reconciled.observation().headSha());
        assertTrue(github.reconcile(URL, target).isEmpty());
        assertThrows(java.io.IOException.class, () -> github.reconcile(URL, target));
        assertTrue(requests.isEmpty());
    }

    @Test
    void readsRepositoryScopedChecksForThePublishedCommit() throws Exception {
        var token = post("/app/installations/81/access_tokens",
                Map.of("repository_ids", List.of(527), "permissions", Map.of("checks", "read")),
                Map.of("token", "fixture-installation-token"));
        String path = REPO + "/commits/" + COMMIT + "/check-runs?per_page=20&page=";
        var run = Map.of("id", 17, "head_sha", COMMIT, "status", "completed", "conclusion", "success");
        var firstPage = java.util.stream.IntStream.rangeClosed(1, 20)
                .mapToObj(id -> Map.of("id", id, "head_sha", COMMIT, "status", "completed", "conclusion", "success"))
                .toList();
        var failed = Map.of("id", 21, "head_sha", COMMIT, "status", "completed", "conclusion", "failure");
        var requests = new ArrayDeque<Step>(List.of(
                token, get(path + "1", Map.of("total_count", 21, "check_runs", firstPage)),
                get(path + "2", Map.of("total_count", 21, "check_runs", List.of(failed))),
                token, get(path + "1", Map.of("total_count", 2, "check_runs", List.of(run))),
                token, get(path + "1", Map.of("total_count", 1, "check_runs", List.of(run))),
                token, get(path + "1", Map.of("total_count", 1, "check_runs", List.of(
                        Map.of("id", 17, "head_sha", "f".repeat(40), "status", "completed", "conclusion", "success"))))));
        var github = client(requests);
        assertEquals("UNSUCCESSFUL", github.checks(URL, COMMIT).state().name());
        assertEquals("INCOMPLETE", github.checks(URL, COMMIT).state().name());
        assertEquals("SUCCESS", github.checks(URL, COMMIT).state().name());
        assertThrows(java.io.IOException.class, () -> github.checks(URL, COMMIT));
        assertTrue(requests.isEmpty());
    }

    private static Map<String, ?> pullResponse(String branch, String sha, boolean merged) {
        var repository = Map.of("id", 527);
        return Map.of("number", 42, "state", merged ? "closed" : "open", "draft", !merged, "merged", merged,
                "head", Map.of("sha", sha, "ref", branch, "repo", repository),
                "base", Map.of("ref", "main", "repo", repository));
    }

    @Test
    void readsNestedSourceFromTheVerifiedCommitWithReadOnlyCredentials() throws Exception {
        var requests = sourceRequests();
        byte[] bytes = "class Greeting {}\n".getBytes(StandardCharsets.UTF_8);
        String hash = GitHubTextBlob.gitHash(bytes);
        requests.add(get(REPO + "/git/trees/" + NEW_TREE, Map.of("sha", NEW_TREE, "tree",
                List.of(Map.of("path", "Greeting.java", "type", "blob", "mode", "100644", "sha", hash)))));
        requests.add(get(REPO + "/git/blobs/" + hash, Map.of("sha", hash, "size", bytes.length,
                "encoding", "base64", "content", java.util.Base64.getEncoder().encodeToString(bytes))));
        var source = client(requests).sourceFile(URL, "src/Greeting.java");
        assertEquals(BASE, source.head().sha());
        assertEquals(hash, source.blobSha());
        assertEquals(new String(bytes, StandardCharsets.UTF_8), source.content());
        assertTrue(requests.isEmpty());
    }

    @Test
    void rejectsSymbolicLinksAndUnexpectedPathComponents() {
        var requests = sourceRequests();
        requests.add(get(REPO + "/git/trees/" + NEW_TREE, Map.of("sha", NEW_TREE, "tree",
                List.of(Map.of("path", "Greeting.java", "type", "blob", "mode", "120000", "sha", COMMIT)))));
        var github = client(requests);
        assertThrows(IllegalArgumentException.class, () -> github.sourceFile(URL, "src/../Greeting.java"));
        assertThrows(java.io.IOException.class, () -> github.sourceFile(URL, "src/Greeting.java"));
        assertTrue(requests.isEmpty());
    }

    @Test
    void rereadsTheSavedCommitDirectlyWithoutUsingCurrentBranchHead() throws Exception {
        var requests = sourceRequests();
        var token = requests.removeFirst();
        var metadata = requests.removeFirst();
        requests.removeFirst();
        requests.addFirst(get(REPO + "/git/commits/" + BASE,
                Map.of("sha", BASE, "tree", Map.of("sha", BASE_TREE))));
        requests.addFirst(metadata);
        requests.addFirst(token);
        byte[] bytes = "class Greeting {}\n".getBytes(StandardCharsets.UTF_8);
        String hash = GitHubTextBlob.gitHash(bytes);
        requests.add(get(REPO + "/git/trees/" + NEW_TREE, Map.of("sha", NEW_TREE, "tree",
                List.of(Map.of("path", "Greeting.java", "type", "blob", "mode", "100644", "sha", hash)))));
        requests.add(get(REPO + "/git/blobs/" + hash, Map.of("sha", hash, "size", bytes.length,
                "encoding", "base64", "content", java.util.Base64.getEncoder().encodeToString(bytes))));
        var result = client(requests).sourceFileAtCommit(URL, "src/Greeting.java", BASE, "main");
        assertEquals(BASE, result.head().sha());
        assertEquals(hash, result.blobSha());
        assertTrue(requests.isEmpty());
    }

    private static ArrayDeque<Step> sourceRequests() {
        var requests = providerReads(BASE);
        requests.removeFirst();
        requests.addFirst(post("/app/installations/81/access_tokens",
                Map.of("repository_ids", List.of(527), "permissions", Map.of("contents", "read")),
                Map.of("token", "fixture-installation-token")));
        requests.add(get(REPO + "/git/trees/" + BASE_TREE, Map.of("sha", BASE_TREE, "tree",
                List.of(Map.of("path", "src", "type", "tree", "mode", "040000", "sha", NEW_TREE)))));
        return requests;
    }

    private static GitHubReadClient.Publication proposal() {
        return new GitHubReadClient.Publication(PROPOSAL, "example/project", "main", BASE, CONTENT);
    }

    private static ArrayDeque<Step> providerReads(String head) {
        var requests = new ArrayDeque<Step>();
        requests.add(post("/app/installations/81/access_tokens",
                Map.of("repository_ids", List.of(527), "permissions", Map.of("contents", "write", "pull_requests", "write")),
                Map.of("token", "fixture-installation-token")));
        requests.add(get(REPO, Map.of("id", 527, "full_name", "example/project", "default_branch", "main")));
        requests.add(get(REPO + "/commits?per_page=1&sha=main", List.of(Map.of("sha", head,
                "commit", Map.of("tree", Map.of("sha", BASE_TREE))))));
        return requests;
    }

    static GitHubReadClient fixtureClient(UUID proposalId, String content) {
        return client(successfulRequests(proposalId, content), signingKey());
    }

    private static ArrayDeque<Step> successfulRequests(UUID proposalId, String content) {
        var requests = providerReads(BASE);
        requests.addAll(commitRequests(content));
        String branch = "agentcontrol-readme-" + proposalId;
        String ref = "refs/heads/" + branch;
        requests.add(post(REPO + "/git/refs", Map.of("ref", ref, "sha", COMMIT),
                Map.of("ref", ref, "object", Map.of("sha", COMMIT))));
        requests.add(post(REPO + "/pulls", Map.of("head", branch, "base", "main", "draft", true,
                "title", "docs: add README project summary", "body", "AgentControl reviewed README proposal " + proposalId),
                Map.of("number", 42, "draft", true, "head", Map.of("sha", COMMIT))));
        return requests;
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"draft", "wrong-target", "commit-only"})
    void validatesTheCreatedCodeDraftBeforeConfirmingPublication(String mode) throws Exception {
        boolean commitOnly = mode.equals("commit-only");
        boolean matchingTarget = !mode.equals("wrong-target");
        String path = "Greeting.java";
        String original = "class Greeting {}\n";
        String replacement = "class Greeting { int version = 2; }\n";
        var requests = providerReads(BASE);
        if (commitOnly) {
            requests.removeFirst();
            requests.addFirst(post("/app/installations/81/access_tokens",
                    Map.of("repository_ids", List.of(527), "permissions", Map.of("contents", "write")),
                    Map.of("token", "fixture-installation-token")));
        }
        String originalBlob = addCodeBlobRead(requests, BASE_TREE, path, original);
        requests.add(post(REPO + "/git/trees", Map.of("base_tree", BASE_TREE, "tree",
                        List.of(Map.of("path", path, "mode", "100644", "type", "blob", "content", replacement))),
                Map.of("sha", NEW_TREE)));
        addCodeBlobRead(requests, NEW_TREE, path, replacement);
        String title = "Apply reviewed code proposal";
        requests.add(post(REPO + "/git/commits", Map.of("message", title, "tree", NEW_TREE, "parents", List.of(BASE)),
                Map.of("sha", COMMIT, "tree", Map.of("sha", NEW_TREE), "parents", List.of(Map.of("sha", BASE)))));
        String branch = "agentcontrol-code-" + PROPOSAL;
        String ref = "refs/heads/" + branch;
        requests.add(post(REPO + "/git/refs", Map.of("ref", ref, "sha", COMMIT),
                Map.of("ref", ref, "object", Map.of("sha", COMMIT))));
        if (!commitOnly) requests.add(post(REPO + "/pulls", Map.of("head", branch, "base", "main", "draft", true,
                        "title", title, "body", "AgentControl reviewed code proposal " + PROPOSAL),
                Map.of("number", 43, "state", "open", "draft", true,
                        "head", Map.of("sha", COMMIT, "ref", branch, "repo", Map.of("id", 527)),
                        "base", Map.of("ref", matchingTarget ? "main" : "wrong", "repo", Map.of("id", 527)))));
        var history = new java.util.ArrayList<GitHubReadClient.Progress>();
        var github = client(requests);
        var proposal = new GitHubReadClient.Publication(PROPOSAL, "example/project", "main", BASE, replacement);
        if (commitOnly) {
            github.publishCode(URL, proposal, path, originalBlob, true, history::add);
            assertEquals("BRANCH_CREATED", history.getLast().status());
            assertNull(history.getLast().pullRequest());
        } else if (matchingTarget) {
            github.publishCode(URL, proposal, path, originalBlob, history::add);
            assertEquals("https://github.com/example/project/pull/43", history.getLast().pullRequest());
        } else {
            assertThrows(java.io.IOException.class,
                    () -> github.publishCode(URL, proposal, path, originalBlob, history::add));
            assertEquals("BRANCH_CREATED", history.getLast().status());
        }
        assertTrue(requests.isEmpty());
    }

    private static String addCodeBlobRead(ArrayDeque<Step> requests, String tree, String path, String content) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        String hash = GitHubTextBlob.gitHash(bytes);
        requests.add(get(REPO + "/git/trees/" + tree, Map.of("sha", tree, "tree",
                List.of(Map.of("path", path, "type", "blob", "mode", "100644", "sha", hash)))));
        requests.add(get(REPO + "/git/blobs/" + hash, Map.of("sha", hash, "size", bytes.length,
                "encoding", "base64", "content", java.util.Base64.getEncoder().encodeToString(bytes))));
        return hash;
    }

    private static List<Step> commitRequests(String content) {
        String hash = GitHubTextBlob.gitHash(content.getBytes(StandardCharsets.UTF_8));
        return List.of(post(REPO + "/git/trees", Map.of("base_tree", BASE_TREE, "tree",
                        List.of(Map.of("path", "README.md", "mode", "100644", "type", "blob", "content", content))),
                        Map.of("sha", NEW_TREE, "tree",
                                List.of(Map.of("path", "README.md", "mode", "100644", "type", "blob", "sha", hash)))),
                post(REPO + "/git/commits", Map.of("message", "docs: add README project summary",
                                "tree", NEW_TREE, "parents", List.of(BASE)),
                        Map.of("sha", COMMIT, "tree", Map.of("sha", NEW_TREE), "parents", List.of(Map.of("sha", BASE)))));
    }

    private static GitHubReadClient client(ArrayDeque<Step> requests) {
        return client(requests, jwt);
    }

    private static GitHubReadClient client(ArrayDeque<Step> requests, GitHubAppJwt signingKey) {
        return new GitHubReadClient(JSON, signingKey, 81, 527, request -> {
            var expected = requests.pollFirst();
            assertNotNull(expected, () -> "Unexpected outgoing request: " + request.uri());
            assertEquals(expected.method(), request.method());
            assertEquals("https://api.github.com" + expected.path(), request.uri().toString());
            if (expected.body() != null) assertEquals(expected.body(), requestBody(request));
            return new GitHubReadClient.Reply(expected.status(), new ByteArrayInputStream(JSON.writeValueAsBytes(expected.response())));
        });
    }

    static JsonNode requestBody(HttpRequest request) {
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
        return assertDoesNotThrow(() -> JSON.readTree(body.get(1, TimeUnit.SECONDS)));
    }

    private static Step get(String path, Object response) {
        return new Step("GET", path, null, 200, response);
    }

    private static Step post(String path, Object body, Object response) {
        return new Step("POST", path, JSON.valueToTree(body), 201, response);
    }

    private record Step(String method, String path, JsonNode body, int status, Object response) {}
}
