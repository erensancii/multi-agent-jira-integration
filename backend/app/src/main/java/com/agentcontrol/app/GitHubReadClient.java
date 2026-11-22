package com.agentcontrol.app;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

final class GitHubReadClient {
    private static final Map<String, String> CONTENTS_READ = Map.of("contents", "read");
    private static final Map<String, String> PULL_REQUESTS_READ = Map.of("pull_requests", "read");
    private static final Map<String, String> PUBLISH = Map.of("contents", "write", "pull_requests", "write");
    private static final Pattern REPOSITORY = Pattern.compile("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+");
    private final Exchange exchange;
    private final ObjectMapper json;
    private final GitHubAppJwt jwt;
    private final long installationId;
    private final long repositoryId;

    GitHubReadClient(ObjectMapper json, GitHubAppJwt jwt, long installationId, long repositoryId) {
        this(json, jwt, installationId, repositoryId, networkExchange());
    }

    GitHubReadClient(ObjectMapper json, GitHubAppJwt jwt, long installationId, long repositoryId, Exchange exchange) {
        if (installationId <= 0 || repositoryId <= 0) throw new IllegalArgumentException("Invalid GitHub IDs");
        this.json = json;
        this.jwt = jwt;
        this.installationId = installationId;
        this.repositoryId = repositoryId;
        this.exchange = exchange;
    }

    Head head(String configuredUrl) throws IOException, InterruptedException, GeneralSecurityException {
        return resolve(configuredUrl, false).head();
    }

    Source readme(String configuredUrl) throws IOException, InterruptedException, GeneralSecurityException {
        Revision revision = resolve(configuredUrl, false);
        String repository = "/repos/" + revision.head().repository();
        JsonNode tree = send(request(repository + "/git/trees/" + revision.treeSha(), revision.token()).GET().build(), 200);
        if (tree.path("truncated").asBoolean() || !tree.path("tree").isArray()
                || !revision.treeSha().equals(tree.path("sha").asText())) {
            throw new IOException("GitHub root tree could not be verified");
        }
        for (JsonNode entry : tree.path("tree")) {
            if (!"README.md".equals(entry.path("path").asText())) continue;
            String sha = entry.path("sha").asText();
            if (!"blob".equals(entry.path("type").asText()) || !"100644".equals(entry.path("mode").asText())
                    || !sha.matches("[a-f0-9]{40}")) {
                throw new IOException("README.md is not a regular non-executable file");
            }
            JsonNode blob = send(request(repository + "/git/blobs/" + sha, revision.token()).GET().build(), 200);
            return new Source(revision.head(), sha, GitHubTextBlob.read(blob, sha));
        }
        throw new IOException("README.md is missing from the pinned commit");
    }

    private Revision resolve(String configuredUrl, boolean publication) throws IOException, InterruptedException, GeneralSecurityException {
        String name = repositoryName(configuredUrl);
        String token = installationToken(publication ? PUBLISH : CONTENTS_READ);
        JsonNode metadata = send(request("/repos/" + name, token).GET().build(), 200);
        if (metadata.path("id").asLong() != repositoryId || !name.equalsIgnoreCase(metadata.path("full_name").asText())) {
            throw new IOException("Configured GitHub repository does not match the installation scope");
        }
        String branch = metadata.path("default_branch").asText();
        if (branch.isBlank()) throw new IOException("GitHub did not return a default branch");
        String ref = encode(branch);
        JsonNode commits = send(request("/repos/" + name + "/commits?per_page=1&sha=" + ref, token).GET().build(), 200);
        String sha = commits.path(0).path("sha").asText();
        String tree = commits.path(0).path("commit").path("tree").path("sha").asText();
        if (!sha.matches("[a-f0-9]{40}") || !tree.matches("[a-f0-9]{40}")) {
            throw new IOException("GitHub did not return a commit and root tree");
        }
        return new Revision(new Head(name, branch, sha), tree, token);
    }

    private static String repositoryName(String configuredUrl) throws IOException {
        String prefix = "https://github.com/";
        if (!configuredUrl.startsWith(prefix)) throw new IOException("Expected a GitHub repository URL");
        String name = configuredUrl.substring(prefix.length());
        if (!REPOSITORY.matcher(name).matches() || name.endsWith("/.") || name.endsWith("/..")) {
            throw new IOException("Invalid GitHub repository name");
        }
        return name;
    }

    private String installationToken(Map<String, String> permissions) throws IOException, InterruptedException, GeneralSecurityException {
        String token = send(tokenRequest(jwt.sign(Instant.now()), permissions), 201).path("token").asText();
        if (token.isBlank()) throw new IOException("Empty GitHub installation token");
        return token;
    }

    HttpRequest tokenRequest(String applicationToken) throws IOException {
        return tokenRequest(applicationToken, CONTENTS_READ);
    }

    private HttpRequest tokenRequest(String applicationToken, Map<String, String> permissions) throws IOException {
        String body = json.writeValueAsString(Map.of("repository_ids", List.of(repositoryId), "permissions", permissions));
        return request("/app/installations/" + installationId + "/access_tokens", applicationToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
    }

    void publish(String url, Publication proposal, java.util.function.Consumer<Progress> checkpoint)
            throws IOException, InterruptedException, GeneralSecurityException {
        Revision revision = resolve(url, true);
        Head head = revision.head();
        if (!head.repository().equalsIgnoreCase(proposal.repository()) || !head.branch().equals(proposal.baseBranch())
                || !head.sha().equals(proposal.baseCommit())) {
            throw new StaleBase();
        }
        String branch = publicationBranch(proposal.id());
        if (branch.equalsIgnoreCase(head.branch())) throw new StaleBase();
        String repositoryPath = "/repos/" + head.repository();
        checkpoint.accept(new Progress("PREPARING", null, null));
        var createdTree = post(repositoryPath + "/git/trees", revision.token(), Map.of(
                "base_tree", revision.treeSha(),
                "tree", List.of(Map.of("path", "README.md", "mode", "100644", "type", "blob",
                        "content", proposal.content()))));
        String tree = createdSha(createdTree);
        String blob = GitHubTextBlob.gitHash(proposal.content().getBytes(java.nio.charset.StandardCharsets.UTF_8));
        verifyPublishedReadme(createdTree, blob);
        var createdCommit = post(repositoryPath + "/git/commits", revision.token(), Map.of(
                "message", "docs: add README project summary", "tree", tree, "parents", List.of(head.sha())));
        if (!tree.equals(createdCommit.path("tree").path("sha").asText())
                || createdCommit.path("parents").size() != 1
                || !head.sha().equals(createdCommit.path("parents").path(0).path("sha").asText())) {
            throw new IOException("GitHub commit identity could not be verified");
        }
        String commit = createdSha(createdCommit);
        checkpoint.accept(new Progress("COMMIT_CREATED", commit, null));
        String ref = "refs/heads/" + branch;
        var created = post(repositoryPath + "/git/refs", revision.token(), Map.of("ref", ref, "sha", commit));
        if (!ref.equals(created.path("ref").asText()) || !commit.equals(created.path("object").path("sha").asText())) {
            throw new IOException("GitHub branch identity could not be verified");
        }
        checkpoint.accept(new Progress("BRANCH_CREATED", commit, null));
        var pull = post(repositoryPath + "/pulls", revision.token(), Map.of(
                "head", branch, "base", head.branch(), "draft", true,
                "title", "docs: add README project summary",
                "body", "AgentControl reviewed README proposal " + proposal.id()));
        long number = pull.path("number").asLong();
        if (number <= 0 || !pull.path("draft").asBoolean() || !commit.equals(pull.path("head").path("sha").asText())) {
            throw new IOException("GitHub pull request identity could not be verified");
        }
        checkpoint.accept(new Progress("POSTED", commit, "https://github.com/" + head.repository() + "/pull/" + number));
    }

    static void verifyPublishedReadme(JsonNode tree, String expectedBlob) throws IOException {
        for (JsonNode entry : tree.path("tree")) {
            if ("README.md".equals(entry.path("path").asText()) && "100644".equals(entry.path("mode").asText())
                    && "blob".equals(entry.path("type").asText()) && expectedBlob.equals(entry.path("sha").asText())) {
                return;
            }
        }
        throw new IOException("GitHub README blob did not match the approved proposal");
    }

    Observation observe(String configuredUrl, PublishedPull pull)
            throws IOException, InterruptedException, GeneralSecurityException {
        String repo = repositoryName(configuredUrl);
        String prefix = "https://github.com/" + repo + "/pull/";
        if (!repo.equalsIgnoreCase(pull.repository()) || !pull.url().regionMatches(true, 0, prefix, 0, prefix.length())) {
            throw new IOException("Pull request does not belong to the configured repository");
        }
        String number = pull.url().substring(prefix.length());
        if (!number.matches("[1-9][0-9]{0,8}")) throw new IOException("Invalid stored pull request number");
        var result = send(request("/repos/" + repo + "/pulls/" + number, installationToken(CONTENTS_READ)).GET().build(), 200);
        return classifyPull(result, pull, Integer.parseInt(number), repositoryId);
    }

    Optional<ReconciledPull> reconcile(String configuredUrl, ReconciliationTarget target)
            throws IOException, InterruptedException, GeneralSecurityException {
        String repo = repositoryName(configuredUrl);
        if (!repo.equalsIgnoreCase(target.repository()) || !target.branch().matches("agentcontrol-readme-[a-f0-9-]{36}")) {
            throw new IOException("Stored publication identity does not match the configured repository");
        }
        String token = installationToken(PULL_REQUESTS_READ);
        String owner = repo.substring(0, repo.indexOf('/'));
        String head = encode(owner + ":" + target.branch());
        String base = encode(target.baseBranch());
        String path = "/repos/" + repo + "/pulls";
        var candidates = send(request(path + "?state=all&head=" + head + "&base=" + base + "&per_page=2", token)
                .GET().build(), 200);
        if (!candidates.isArray() || candidates.size() > 1) {
            throw new IOException("Could not identify a unique pull request for the publication");
        }
        if (candidates.isEmpty()) return Optional.empty();
        int number = candidates.path(0).path("number").asInt();
        if (number <= 0) throw new IOException("Invalid pull request number");
        String url = "https://github.com/" + repo + "/pull/" + number;
        var pull = new PublishedPull(repo, url, target.branch(), target.baseBranch(), target.commit());
        var response = send(request(path + "/" + number, token).GET().build(), 200);
        var observation = classifyPull(response, pull, number, repositoryId);
        if ("DIVERGED".equals(observation.status())) throw new IOException("Pull request differs from the stored commit");
        return Optional.of(new ReconciledPull(url, observation));
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value, java.nio.charset.StandardCharsets.UTF_8);
    }

    static Observation classifyPull(JsonNode response, PublishedPull pull, int number, long repositoryId) throws IOException {
        var head = response.path("head");
        var base = response.path("base");
        String observedSha = head.path("sha").asText();
        String state = response.path("state").asText();
        if (response.path("number").asInt() != number || base.path("repo").path("id").asLong() != repositoryId
                || !observedSha.matches("[a-f0-9]{40}") || (!"open".equals(state) && !"closed".equals(state))) {
            throw new IOException("GitHub pull request response could not be verified");
        }
        if (!observedSha.equals(pull.commit()) || !pull.branch().equals(head.path("ref").asText())
                || head.path("repo").path("id").asLong() != repositoryId || !pull.baseBranch().equals(base.path("ref").asText())) {
            return new Observation("DIVERGED", observedSha);
        }
        String status = response.path("merged").asBoolean() ? "MERGED"
                : "closed".equals(state) ? "CLOSED" : response.path("draft").asBoolean() ? "DRAFT" : "OPEN";
        return new Observation(status, observedSha);
    }

    record PublishedPull(String repository, String url, String branch, String baseBranch, String commit) {}
    record Observation(String status, String headSha) {}
    record ReconciliationTarget(String repository, String branch, String baseBranch, String commit) {}
    record ReconciledPull(String url, Observation observation) {}

    static String publicationBranch(java.util.UUID proposalId) {
        return "agentcontrol-readme-" + proposalId;
    }

    private JsonNode post(String path, String token, Map<String, ?> body) throws IOException, InterruptedException {
        return send(request(path, token).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(), 201);
    }

    private static String createdSha(JsonNode object) throws IOException {
        String sha = object.path("sha").asText();
        if (!sha.matches("[a-f0-9]{40}")) throw new IOException("GitHub object did not return a SHA");
        return sha;
    }

    private static HttpRequest.Builder request(String path, String bearer) {
        return HttpRequest.newBuilder(URI.create("https://api.github.com" + path))
                .timeout(Duration.ofSeconds(8))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2026-03-10")
                .header("Authorization", "Bearer " + bearer);
    }

    private JsonNode send(HttpRequest request, int expected) throws IOException, InterruptedException {
        var response = exchange.send(request);
        try (var body = response.body()) {
            if (response.statusCode() != expected) throw new IOException("Unexpected GitHub API status");
            byte[] bytes = body.readNBytes(256 * 1024 + 1);
            if (bytes.length > 256 * 1024) throw new IOException("GitHub response exceeded its limit");
            JsonNode result = json.readTree(bytes);
            if (result == null) throw new IOException("GitHub returned an empty response");
            return result;
        }
    }

    private static Exchange networkExchange() {
        HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return request -> {
            var response = BoundedHttp.send(http, request, 256 * 1024);
            return new Reply(response.statusCode(), new ByteArrayInputStream(response.body()));
        };
    }

    @FunctionalInterface
    interface Exchange {
        Reply send(HttpRequest request) throws IOException, InterruptedException;
    }

    record Reply(int statusCode, InputStream body) {}
    record Publication(java.util.UUID id, String repository, String baseBranch, String baseCommit, String content) {}
    record Progress(String status, String commit, String pullRequest) {}
    static final class StaleBase extends IOException {}

    private record Revision(Head head, String treeSha, String token) {}
    record Head(String repository, String branch, String sha) {}
    record Source(Head head, String blobSha, String content) {}
}
