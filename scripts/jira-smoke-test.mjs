import assert from "node:assert/strict";
import { createHmac, randomUUID } from "node:crypto";

const origin = "http://127.0.0.1:3000";
const workerEnabled = process.argv.includes("--worker");
const { AGENTCONTROL_PASSWORD: password, JIRA_WEBHOOK_ORGANIZATION_ID: organizationId,
  JIRA_WEBHOOK_SECRET: secret } = process.env;
assert(password && organizationId && secret, "Set the operator password and enabled Jira webhook configuration.");
const api = "/api/organizations/" + organizationId;
const operator = {
  Authorization: "Basic " + Buffer.from("operator:" + password).toString("base64"),
  "X-AgentControl": "1",
};
const project = "SMOKE" + randomUUID().slice(0, 8).toUpperCase();
const mapping = api + "/jira-mappings/" + project;

async function request(path, expectedStatus, { method = "GET", headers = operator, body } = {}) {
  const response = await fetch(origin + path, {
    method,
    headers: body ? { ...headers, "Content-Type": "application/json" } : headers,
    body,
    signal: AbortSignal.timeout(15_000),
    redirect: "error",
  });
  assert.equal(response.status, expectedStatus, method + " " + path);
  if (expectedStatus === 200 || expectedStatus === 201) return response.json();
}

function delivery(issueId, webEvent = "jira:issue_created") {
  return JSON.stringify({
    webhookEvent: webEvent,
    issue: { id: issueId, key: project + "-1", fields: { project: { key: project }, labels: ["ai-ready"] } },
  });
}

function send(body, status = 204, sign = true) {
  const signature = createHmac("sha256", secret).update(body).digest("hex");
  return request("/api/webhooks/jira", status, {
    method: "POST", body, headers: { "X-Hub-Signature": "sha256=" + (sign ? signature : "0".repeat(64)) },
  });
}

async function queued(issueId) {
  const tasks = await request(api + "/tasks", 200);
  return tasks.filter((task) => task.jira_issue_id === issueId);
}

if (workerEnabled) {
  const policies = await request(api + "/policies", 200);
  assert(policies.some(({ name, value }) => name === "RUN_MOCK" && value === "ALLOW"),
    "The worker smoke test requires RUN_MOCK=ALLOW in the development organization.");
}

const first = randomUUID();
await send(delivery(first), 401, false);
assert(!(await request(api + "/jira-issues", 200)).some((issue) => issue.issue_id === first));
await send(delivery(first));
assert.equal((await queued(first)).length, 0);

const repository = await request(api + "/repositories", 201, {
  method: "POST", body: JSON.stringify({ name: project, value: "https://example.invalid/jira-smoke" }),
});
const setMapping = (repositoryId) => request(mapping, 200, {
  method: "PUT", body: JSON.stringify({ repositoryId }),
});
assert.equal((await setMapping(repository.id)).queuedTasks, 1);
assert.equal((await setMapping(repository.id)).queuedTasks, 0);

const [task] = await queued(first);
assert.equal(task.status, "QUEUED");
assert.equal(task.mode, "JIRA");
assert.equal(task.repository_id, repository.id);

await Promise.all([send(delivery(first)), send(delivery(first, "jira:issue_updated"))]);
assert.equal((await queued(first)).length, 1);

const second = randomUUID();
await Promise.all([send(delivery(second)), send(delivery(second))]);
const secondTasks = await queued(second);
assert.equal(secondTasks.length, 1);
const secondPath = api + "/tasks/" + secondTasks[0].id;
await request(secondPath + "/cancel", 204, { method: "POST" });
await request(secondPath + "/cancel", 204, { method: "POST" });
await request(secondPath + "/assign", 409, { method: "POST" });
assert.deepEqual((await request(secondPath + "/events", 200)).map(({ status }) => status),
  ["QUEUED", "CANCELLED"]);
const stream = await fetch(origin + secondPath + "/stream", {
  headers: { ...operator, "Last-Event-ID": "1", Accept: "text/event-stream" },
  signal: AbortSignal.timeout(10_000),
});
assert.equal(stream.status, 200);
assert.match(stream.headers.get("content-type"), /^text\/event-stream/);
const streamReader = stream.body.getReader();
const streamDecoder = new TextDecoder();
let frames = "";
try {
  while (!/data: [^\n]+\n\n/.test(frames)) {
    const { value, done } = await streamReader.read();
    assert(!done, "Task event stream closed without replaying cancellation");
    frames += streamDecoder.decode(value, { stream: true });
  }
  assert.match(frames, /id: 2\ndata: .*"status":"CANCELLED"/);
  assert.doesNotMatch(frames, /id: 1\n/);
} finally {
  await streamReader.cancel();
}

const taskPath = api + "/tasks/" + task.id;
const assign = (status) => request(taskPath + "/assign", status, { method: "POST" });
await assign(409);

const agent = await request(api + "/agents", 201, {
  method: "POST", body: JSON.stringify({ name: project, value: "MOCK" }),
});
const repositoryPath = api + "/repositories/" + repository.id;
const grant = repositoryPath + "/agent-grants/" + agent.id;
await request(grant, 204, { method: "PUT" });
await request(grant, 204, { method: "PUT" });
if (workerEnabled) {
  const deadline = Date.now() + 20_000;
  let completed;
  while (Date.now() < deadline) {
    const [current] = await queued(first);
    if (current.status === "COMPLETED") {
      completed = current;
      break;
    }
    assert(!["FAILED", "BLOCKED"].includes(current.status), "Unexpected worker outcome: " + current.status);
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  assert(completed, "The worker did not complete the mock fixture within 20 seconds.");
  assert.equal(completed.execution_provider, "MOCK");
  assert.equal(completed.fixture_passed, true);
  assert(completed.evaluated_policy_version >= 1);
  const [execution] = await request(taskPath + "/executions", 200);
  assert.equal(execution.artifact_sha256, completed.artifact_sha256);
  assert.equal(execution.fixture_passed, true);
} else {
  const assignments = await Promise.all([assign(200), assign(200)]);
  assert.deepEqual(assignments, [
    { status: "ASSIGNED", agentId: agent.id, agentName: project },
    { status: "ASSIGNED", agentId: agent.id, agentName: project },
  ]);
}
const events = await request(taskPath + "/events", 200);
assert.deepEqual(events.map(({ status }) => status),
  workerEnabled ? ["QUEUED", "ASSIGNED", "COMPLETED"] : ["QUEUED", "ASSIGNED"]);
assert.equal((await queued(first))[0].agent_id, agent.id);
await request(grant, 204, { method: "DELETE" });
await request(api + "/agents/" + agent.id, 204, { method: "DELETE" });
assert.equal((await queued(first))[0].agent_name, project);
await request(repositoryPath, 409, { method: "DELETE" });
await request(mapping, 204, { method: "DELETE" });
await request(repositoryPath, 204, { method: "DELETE" });
assert.equal((await queued(first))[0].repository_name, project);
console.log("Jira intake smoke test passed. Fixture issues and tasks remain in the local database.");
