import assert from "node:assert/strict";
import { createHash, randomUUID } from "node:crypto";

const origin = "http://127.0.0.1:3000";
const organizations = "/api/organizations";
const password = process.env.AGENTCONTROL_PASSWORD;
assert(password, "Set AGENTCONTROL_PASSWORD to the local Compose operator password.");
const authorization = "Basic " + Buffer.from("operator:" + password).toString("base64");

async function request(path, status, options = {}) {
  const { method = "GET", body, authenticated = true, agentControlHeader = true, credentials = authorization } = options;
  const headers = new Headers();
  if (authenticated) headers.set("Authorization", credentials);
  if (agentControlHeader) headers.set("X-AgentControl", "1");
  if (body) headers.set("Content-Type", "application/json");
  const response = await fetch(origin + path, {
    method,
    headers,
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(15_000),
    redirect: "error",
  });
  if (Array.isArray(status)) {
    assert(status.includes(response.status), method + " " + path + " returned " + response.status);
  } else {
    assert.equal(response.status, status, method + " " + path);
  }
  if (response.ok && response.status !== 204) return response.json();
}

assert.equal((await request("/health", 200, { authenticated: false })).status, "UP");
await request(organizations, 401, { authenticated: false });
await request(organizations, 200);

const suffix = randomUUID().slice(0, 8);
await request(organizations, [404, 405], {
  method: "POST",
  agentControlHeader: false,
  body: { name: "Unexpected organization " + suffix },
});

const create = (path, body) => request(path, 201, { method: "POST", body });
const update = (path, body) => request(path, 200, { method: "PUT", body });
const first = await create(organizations, { name: "Smoke A " + suffix });
const second = await create(organizations, { name: "Smoke B " + suffix });
const firstPath = organizations + "/" + first.id;
const secondPath = organizations + "/" + second.id;
const viewer = { username: "viewer-" + suffix, password: randomUUID(), role: "VIEWER" };
const viewerCredentials = "Basic " + Buffer.from(viewer.username + ":" + viewer.password).toString("base64");
assert.deepEqual(await create(firstPath + "/members", viewer), { username: viewer.username, role: viewer.role });
assert.equal((await request(organizations, 200, { credentials: viewerCredentials }))[0].id, first.id);
await request(firstPath + "/tasks", 200, { credentials: viewerCredentials });
await request(firstPath + "/demo", 403, { credentials: viewerCredentials, method: "POST" });
await request(firstPath + "/audit", 403, { credentials: viewerCredentials });
await request(secondPath + "/tasks", 404, { credentials: viewerCredentials });
await request(firstPath + "/members/" + viewer.username, 204, {
  method: "PATCH", body: { role: "DEVELOPER" },
});
const [developerMembership] = await request(organizations, 200, { credentials: viewerCredentials });
assert.equal(developerMembership.role, "DEVELOPER");
assert(developerMembership.permissions.includes("PROPOSE"));
assert(!developerMembership.permissions.includes("REVIEW"));
await request(firstPath + "/demo", 409, { credentials: viewerCredentials, method: "POST" });
await request(firstPath + "/members/" + viewer.username, 204, { method: "DELETE" });
assert.deepEqual(await request(organizations, 200, { credentials: viewerCredentials }), []);
const audit = await request(firstPath + "/audit", 200);
assert(audit.some((event) => event.event_type === "MEMBER_CREATED" && event.target_id === viewer.username));
assert(audit.some((event) => event.event_type === "MEMBER_ROLE_CHANGED" && event.outcome === "DEVELOPER"));
assert(audit.some((event) => event.event_type === "MEMBER_REVOKED" && event.actor === "operator"));
assert(!(await request(secondPath + "/audit", 200)).some((event) => event.target_id === viewer.username));

await request(organizations + "/" + randomUUID() + "/tasks", 404);
const laterAgent = await create(firstPath + "/agents", { name: "Zulu", value: "MOCK" });
const earlierAgent = await create(firstPath + "/agents", { name: "Alpha", value: "MOCK" });
assert.deepEqual(await request(secondPath + "/agents", 200), []);
await request(secondPath + "/agents/" + earlierAgent.id, 404);
await request(secondPath + "/agents/" + earlierAgent.id, 404, { method: "DELETE" });
await request(secondPath + "/demo", 409, { method: "POST" });

const repository = await create(firstPath + "/repositories", {
  name: "Metadata fixture",
  value: "https://example.invalid/repository",
});
await request(firstPath + "/repositories/" + repository.id, 204, { method: "DELETE" });

const blocked = await create(firstPath + "/demo");
assert.equal(blocked.status, "BLOCKED");
const policy = await create(firstPath + "/policies", { name: "RUN_MOCK", value: "REQUIRE_APPROVAL" });
assert.equal((await create(firstPath + "/demo")).status, "BLOCKED");
await update(firstPath + "/policies/" + policy.id, { name: "RUN_MOCK", value: "ALLOW" });
const completed = await create(firstPath + "/demo");
assert.equal(completed.status, "COMPLETED");

await request(firstPath + "/agents/" + earlierAgent.id, 204, { method: "DELETE" });
const history = await request(firstPath + "/tasks", 200);
const completedTask = history.find((task) => task.id === completed.id);
assert(completedTask, "Completed run is present in persisted task history.");
assert.equal(completedTask.mode, "MOCK");
assert.equal(completedTask.agent_id, earlierAgent.id);
assert.equal(completedTask.agent_name, "Alpha");
assert.equal(completedTask.fixture_passed, true);
assert.equal(completedTask.evaluated_policy_id, policy.id);
assert.equal(completedTask.evaluated_policy_version, 2);
await request(firstPath + "/policies/" + policy.id, 204, { method: "DELETE" });
const revisions = await request(firstPath + "/policies/" + policy.id + "/revisions", 200);
assert.deepEqual(revisions.map(({ version, decision }) => [version, decision]), [
  [1, "REQUIRE_APPROVAL"], [2, "ALLOW"],
]);
assert.match(completedTask.diff, /\+Updated documentation/);
const hash = createHash("sha256").update(completedTask.diff).digest("hex");
assert.equal(completedTask.artifact_sha256, hash);
const executionPath = firstPath + "/tasks/" + completed.id + "/executions";
const [execution] = await request(executionPath, 200);
assert.equal(execution.provider, "MOCK");
assert.equal(execution.artifact_sha256, hash);
assert.equal(execution.fixture_passed, true);
assert(execution.duration_ms >= 0);
assert.deepEqual(await request(firstPath + "/tasks/" + blocked.id + "/executions", 200), []);
await request(secondPath + "/tasks/" + completed.id + "/executions", 404);
const reviewsPath = firstPath + "/tasks/" + completed.id + "/reviews";
const review = await request(reviewsPath, 200, { method: "POST" });
assert.equal(review.artifact_sha256, hash);
assert.equal((await request(reviewsPath, 200, { method: "POST" })).id, review.id);
const decision = (artifactSha256, status) => request(reviewsPath + "/" + review.id + "/decision", status, {
  method: "POST", body: { artifactSha256, decision: "APPROVED" },
});
const mockPublicationPath = firstPath + "/tasks/" + completed.id + "/mock-publication";
await request(mockPublicationPath + "/preview", 403, { method: "POST" });
await create(firstPath + "/policies", { name: "CREATE_MOCK_COMMIT", value: "ALLOW" });
await create(firstPath + "/policies", { name: "PUBLISH_MOCK_RESULT", value: "REQUIRE_APPROVAL" });
const preview = await request(mockPublicationPath + "/preview", 200, { method: "POST" });
assert.equal(preview.status, "PREVIEW");
assert.equal(preview.artifact_sha256, hash);
assert.match(preview.local_commit_sha, /^[a-f0-9]{40}$/);
const patchResponse = await fetch(origin + mockPublicationPath + "/patch", {
  headers: { Authorization: authorization, "X-AgentControl": "1" },
  signal: AbortSignal.timeout(15_000),
});
assert.equal(patchResponse.status, 200);
assert((await patchResponse.text()).startsWith("From " + preview.local_commit_sha + " "));
const simulationPath = mockPublicationPath + "/reviews/" + review.id + "/simulate";
await request(simulationPath, 403, { method: "POST" });
await decision("0".repeat(64), 409);
await decision(hash, 204);
const simulation = await request(simulationPath, 200, { method: "POST" });
assert.equal(simulation.mode, "MOCK");
assert.equal(simulation.status, "SIMULATED");
assert.equal(simulation.simulated_branch, "mock/" + completed.id);
assert.equal(simulation.simulated_jira_update, false);
assert.equal((await request(simulationPath, 200, { method: "POST" })).simulated_pull_request_id,
  simulation.simulated_pull_request_id);
await decision(hash, 409);
assert.equal((await request(reviewsPath, 200))[0].status, "APPROVED");
await request(secondPath + "/tasks/" + completed.id + "/reviews", 404);
assert.equal(history.find((task) => task.id === blocked.id).decision, "DENY");

const fallback = await create(firstPath + "/demo");
assert.equal(fallback.status, "BLOCKED");
const updatedHistory = await request(firstPath + "/tasks", 200);
assert.equal(updatedHistory.find((task) => task.id === fallback.id).agent_id, laterAgent.id);
assert.deepEqual(await request(secondPath + "/tasks", 200), []);
console.log("Smoke test passed. Demo organizations remain in the local database:", first.name, second.name);
