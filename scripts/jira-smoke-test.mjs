import assert from "node:assert/strict";
import { createHmac, randomUUID } from "node:crypto";

const origin = "http://127.0.0.1:3000";
const workerEnabled = process.argv.includes("--worker");
const handoff = process.argv.includes("--handoff");
assert(!handoff || workerEnabled, "--handoff requires --worker.");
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

const initialDescription = { type: "doc", version: 1, content: [
  { type: "paragraph", content: [{ type: "text", text: "Update the setup instructions." }] },
  { type: "paragraph", content: [{ type: "text", text: "Acceptance: the setup example passes." }] },
] };
const expectedDescription = "Update the setup instructions.\nAcceptance: the setup example passes.";

function delivery(issueId, webEvent = "jira:issue_created", summary = "Update the\tsetup notes",
  description = initialDescription) {
  return JSON.stringify({
    webhookEvent: webEvent,
    issue: { id: issueId, key: project + "-1", fields: { project: { key: project }, labels: ["ai-ready"], priority: { name: "High" }, summary, description } },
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

async function waitForOutcome(issueId, taskId) {
  const deadline = Date.now() + 20_000;
  let lastObserved;
  while (Date.now() < deadline) {
    const current = (await queued(issueId)).find(({ id }) => !taskId || id === taskId);
    if (current && ["COMPLETED", "FAILED", "BLOCKED"].includes(current.status)) return current;
    if (current) lastObserved = current;
    await new Promise((resolve) => setTimeout(resolve, 500));
  }
  const observed = lastObserved
    ? `Task ${lastObserved.id} was last observed in ${lastObserved.status}.`
    : `No task record was observed for Jira issue ${issueId}.`;
  assert.fail("The worker did not reach a terminal state within 20 seconds. " + observed);
}

let handoffPolicy;
if (workerEnabled) {
  const policies = await request(api + "/policies", 200);
  assert(policies.some(({ name, value }) => name === "RUN_MOCK" && value === "ALLOW"),
    "The worker smoke test requires RUN_MOCK=ALLOW in the development organization.");
  if (handoff) {
    handoffPolicy = policies.find(({ name, value }) => name === "RUN_MOCK_HANDOFF" && value === "ALLOW");
    assert(handoffPolicy,
      "The handoff smoke test requires RUN_MOCK_HANDOFF=ALLOW in the development organization.");
  }
}

const overviewBefore = await request(api + "/jira-overview", 200);
await request("/api/organizations/" + randomUUID() + "/jira-overview", 404);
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
assert.equal(task.attempt_number, 1);
assert.equal(task.retry_limit_reached, false);
assert.equal(task.mode, "JIRA");
assert.equal(task.priority_rank, 1);
assert.equal(task.issue_summary, "Update the setup notes");
assert.equal(task.issue_description, expectedDescription);
assert.deepEqual(task.readiness, {status: "READY", risk: "UNCLASSIFIED", findings: []});
assert.deepEqual(task.acceptance_criteria, [
  { id: "AC-1", text: "the setup example passes.", status: "NOT_VERIFIED" },
]);
assert.equal(task.repository_id, repository.id);
const relatedRepository = await request(api + "/repositories", 201, {
  method: "POST", body: JSON.stringify({ name: "setup instructions " + project, value: "https://example.invalid/related" }),
});
const candidatesPath = api + "/tasks/" + task.id + "/repository-candidates";
assert.deepEqual(await request(candidatesPath, 200), [
  { id: repository.id, name: project, reason: "TASK_REPOSITORY" },
]);
await request(api + "/tasks/" + task.id + "/repository?repositoryId=" + relatedRepository.id, 409, { method: "POST" });
await request(api + "/tasks/" + randomUUID() + "/repository-candidates", 404);
const viewer = { username: "jira-viewer-" + randomUUID().slice(0, 8), password: randomUUID(), role: "VIEWER" };
await request(api + "/members", 201, { method: "POST", body: JSON.stringify(viewer) });
await request(candidatesPath, 403, { headers: {
  ...operator, Authorization: "Basic " + Buffer.from(viewer.username + ":" + viewer.password).toString("base64"),
} });
await request(api + "/members/" + viewer.username, 204, { method: "DELETE" });

await Promise.all([send(delivery(first)), send(delivery(first, "jira:issue_updated", "Changed title", "Changed description"))]);
assert.equal((await queued(first)).length, 1);
assert.equal((await queued(first))[0].issue_summary, "Update the setup notes");
assert.equal((await queued(first))[0].issue_description, expectedDescription);

const second = randomUUID();
const plainDescription = "Check the setup example.\nKeep the existing options in " + relatedRepository.name + ".";
const secondDelivery = delivery(second, "jira:issue_created", "Check setup options", plainDescription);
await Promise.all([send(secondDelivery), send(secondDelivery)]);
const secondTasks = await queued(second);
assert.equal(secondTasks.length, 1);
assert.equal(secondTasks[0].issue_description, plainDescription);
assert.deepEqual(secondTasks[0].readiness, {
  status: "NEEDS_CLARIFICATION", risk: "UNCLASSIFIED", findings: ["MISSING_ACCEPTANCE_CRITERIA"],
});
assert.deepEqual(secondTasks[0].acceptance_criteria, []);
const secondPath = api + "/tasks/" + secondTasks[0].id;
const standards = api + "/engineering-standards";
const standard = await request(standards, 201, {
  method: "POST", body: JSON.stringify({ title: "Review setup " + project, guidance: "Document the setup." }),
});
const linkedStandards = secondPath + "/engineering-standards";
const standardLink = linkedStandards + "/" + standard.standard_id + "?version=1";
await request(standardLink, 204, { method: "PUT" });
await request(standardLink, 204, { method: "PUT" });
await request(standards + "/" + standard.standard_id + "?expectedVersion=1", 200, {
  method: "PUT", body: JSON.stringify({ title: standard.title, guidance: "Update the setup examples." }),
});
assert.deepEqual((await request(linkedStandards, 200)).map(({ version, guidance }) => ({ version, guidance })),
  [{ version: 1, guidance: "Document the setup." }]);
assert.deepEqual(await request(secondPath + "/repository-candidates", 200), [
  { id: repository.id, name: project, reason: "TASK_REPOSITORY" },
  { id: relatedRepository.id, name: relatedRepository.name, reason: "NAMED_IN_TASK" },
]);
const chooseRepository = secondPath + "/repository?repositoryId=" + relatedRepository.id;
const scopedStandard = await request(standards, 201, {
  method: "POST", body: JSON.stringify({ title: "Related repository setup " + project,
    guidance: "Keep the option names.", repositoryId: relatedRepository.id }),
});
const scopedLink = linkedStandards + "/" + scopedStandard.standard_id;
await request(scopedLink + "?version=1", 409, { method: "PUT" });
await request(chooseRepository, 204, { method: "POST" });
await request(chooseRepository, 204, { method: "POST" });
assert.equal((await queued(second))[0].repository_id, relatedRepository.id);
assert.deepEqual(await request(secondPath + "/repository-candidates", 200), [
  { id: relatedRepository.id, name: relatedRepository.name, reason: "TASK_REPOSITORY" },
  { id: repository.id, name: project, reason: "PROJECT_MAPPING" },
]);
const restoreRepository = secondPath + "/repository?repositoryId=" + repository.id;
await request(scopedLink + "?version=1", 204, { method: "PUT" });
await request(restoreRepository, 409, { method: "POST" });
await request(scopedLink, 204, { method: "DELETE" });
await request(scopedLink, 204, { method: "DELETE" });
await request(restoreRepository, 204, { method: "POST" });
await request(restoreRepository, 204, { method: "POST" });
assert.equal((await queued(second))[0].repository_id, repository.id);
await request(secondPath + "/cancel", 204, { method: "POST" });
await request(standardLink, 409, { method: "PUT" });
await request(chooseRepository, 409, { method: "POST" });
await request(api + "/repositories/" + relatedRepository.id, 204, { method: "DELETE" });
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
const assign = (status, id) => request(taskPath + "/assign" + (id ? "?agentId=" + id : ""), status, { method: "POST" });
await assign(409);

const agent = await request(api + "/agents", 201, {
  method: "POST", body: JSON.stringify({ name: project, value: "MOCK" }),
});
const repositoryPath = api + "/repositories/" + repository.id;
const reviewers = [];
if (handoff) {
  for (const role of ["QA", "CODE_REVIEW", "SECURITY"]) {
    const reviewer = await request(api + "/agents", 201, {
      method: "POST", body: JSON.stringify({ name: project + " " + role, value: "MOCK", agentRole: role }),
    });
    const grant = repositoryPath + "/agent-grants/" + reviewer.id;
    await request(grant, 204, { method: "PUT" });
    reviewers.push({ stage: role, agent_id: reviewer.id, agent_name: reviewer.name, passed: true });
  }
}
const grant = repositoryPath + "/agent-grants/" + agent.id;
await request(grant, 204, { method: "PUT" });
await request(grant, 204, { method: "PUT" });
if (workerEnabled) {
  const completed = await waitForOutcome(first);
  assert.equal(completed.status, "COMPLETED");
  assert.equal(completed.execution_provider, "MOCK");
  assert.equal(completed.fixture_passed, true);
  assert(completed.evaluated_policy_version >= 1);
  const [execution] = await request(taskPath + "/executions", 200);
  assert.equal(execution.artifact_sha256, completed.artifact_sha256);
  assert.equal(execution.fixture_passed, true);
  assert.equal(execution.fixture_checks, "PASSED");
  if (handoff) {
    assert.equal(completed.handoff_policy_id, handoffPolicy.id);
    assert(Number.isInteger(completed.handoff_policy_version) && completed.handoff_policy_version >= 1);
    assert.equal(completed.handoff_missing_roles, null);
    assert.deepEqual(execution.review_stages.map(({ execution_id, ...stage }) => {
      assert.equal(execution_id, execution.id);
      return stage;
    }), reviewers);
  }

  const publication = taskPath + "/mock-publication";
  const policies = await request(api + "/policies", 200);
  for (const [name, value] of [
    ["CREATE_MOCK_COMMIT", "ALLOW"],
    ["PUBLISH_MOCK_RESULT", "REQUIRE_APPROVAL"],
  ]) {
    const existing = policies.find((policy) => policy.name === name);
    if (existing) {
      assert.equal(existing.value, value, "Unexpected policy for the Jira smoke organization: " + name);
    } else {
      await request(api + "/policies", 201, { method: "POST", body: JSON.stringify({ name, value }) });
    }
  }
  const preview = await request(publication + "/preview", 200, { method: "POST" });
  assert.match(preview.local_commit_sha, /^[a-f0-9]{40}$/);
  assert.equal(preview.artifact_sha256, execution.artifact_sha256);
  const review = await request(taskPath + "/reviews", 200, { method: "POST" });
  const simulate = publication + "/reviews/" + review.id + "/simulate";
  await request(simulate, 403, { method: "POST" });
  await request(taskPath + "/reviews/" + review.id + "/decision", 204, {
    method: "POST",
    body: JSON.stringify({ artifactSha256: preview.artifact_sha256, decision: "APPROVED" }),
  });
  const rule = await request(api + "/policies", 201, {
    method: "POST", body: JSON.stringify({ name: "REQUIRE_JIRA_ACCEPTANCE_EVIDENCE", value: "ALLOW" }),
  });
  const evidence = publication + "/acceptance-evidence";
  const recordEvidence = (result, expected, artifactSha256 = preview.artifact_sha256) =>
    request(evidence + "/1", expected, {
      method: "PUT", body: JSON.stringify({ result, artifactSha256, evidence: "Reviewed the fixture setup example." }),
    });
  let result;
  try {
    await request(simulate, 409, { method: "POST" });
    await recordEvidence("PASS", 409, "0".repeat(64));
    await recordEvidence("FAIL", 204);
    assert.equal((await request(evidence, 200))[0].result, "FAIL");
    await request(simulate, 409, { method: "POST" });
    await recordEvidence("PASS", 204);
    assert.equal((await queued(first))[0].acceptance_criteria[0].status, "PASS");
    result = await request(simulate, 200, { method: "POST" });
    assert.equal(result.acceptance_policy_id, rule.id);
    assert.equal(result.acceptance_policy_version, 1);
    await request(api + "/policies/" + rule.id, 200, {
      method: "PUT", body: JSON.stringify({ name: "REQUIRE_JIRA_ACCEPTANCE_EVIDENCE", value: "DENY" }),
    });
    assert.equal((await request(publication, 200)).acceptance_policy_version, 1);
    await recordEvidence("FAIL", 409);
  } finally {
    await request(api + "/policies/" + rule.id, 204, { method: "DELETE" });
  }
  assert.equal(result.mode, "MOCK");
  assert.equal(result.status, "SIMULATED");
  assert.equal(result.simulated_branch, "mock/" + task.id);
  assert.match(result.simulated_pull_request_id, /^[a-f0-9-]{36}$/);
  assert.equal(result.simulated_jira_update, true);
} else {
  await assign(409, randomUUID());
  const assignments = await Promise.all([assign(200, agent.id), assign(200, agent.id)]);
  assert.deepEqual(assignments, [
    { status: "ASSIGNED", agentId: agent.id, agentName: project },
    { status: "ASSIGNED", agentId: agent.id, agentName: project },
  ]);
}
const events = await request(taskPath + "/events", 200);
assert.deepEqual(events.map(({ status }) => status),
  workerEnabled ? ["QUEUED", "ASSIGNED", "COMPLETED"] : ["QUEUED", "ASSIGNED"]);
assert.equal((await queued(first))[0].agent_id, agent.id);
const search = async (filters) => request(api + "/tasks?" + new URLSearchParams(filters), 200);
const assignedStatus = workerEnabled ? "COMPLETED" : "ASSIGNED";
assert.deepEqual((await search({ search: task.issue_key.toLowerCase(), mode: "JIRA", status: assignedStatus }))
  .map(({ id }) => id), [task.id]);
assert((await search({ search: "SETUP NOTES", mode: "JIRA", status: assignedStatus })).some(({ id }) => id === task.id));
assert.deepEqual(await search({ search: task.issue_key, mode: "MOCK" }), []);
assert.deepEqual(await search({ search: "%" + task.issue_key }), []);
await request(api + "/tasks?status=UNKNOWN", 400);

const auditEvents = (await request(api + "/audit/page", 200)).events;
const matchingAudit = (eventType, targetId) =>
  auditEvents.filter((event) => event.eventType === eventType && event.targetId === targetId);
const [assignedAudit] = matchingAudit("TASK_ASSIGNED", task.id);
assert.equal(matchingAudit("TASK_ASSIGNED", task.id).length, 1);
assert.equal(assignedAudit.actor, workerEnabled ? "system:mock-worker" : "operator");
assert.equal(assignedAudit.outcome, agent.id);
assert.deepEqual(matchingAudit("TASK_CANCELLED", secondTasks[0].id).map(({ actor, outcome }) => [actor, outcome]),
  [["operator", "CANCELLED"]]);
assert.deepEqual(matchingAudit("TASK_REPOSITORY_SELECTED", secondTasks[0].id).map(({ outcome }) => outcome).sort(),
  [relatedRepository.id, repository.id].sort());
assert.deepEqual(matchingAudit("TASK_STANDARD_PINNED", secondTasks[0].id).map(({ outcome }) => outcome).sort(),
  [standard.standard_id + ":1", scopedStandard.standard_id + ":1"].sort());
assert.equal(matchingAudit("TASK_STANDARD_UNLINKED", secondTasks[0].id).length, 1);
assert.deepEqual(matchingAudit("TASK_EXECUTION_FINISHED", task.id).map(({ actor, outcome }) => [actor, outcome]),
  workerEnabled ? [["system:mock-worker", "COMPLETED"]] : []);

for (const reviewer of reviewers) {
  await request(repositoryPath + "/agent-grants/" + reviewer.agent_id, 204, { method: "DELETE" });
}
if (handoff) {
  const issue = randomUUID();
  const pause = await request(api + "/policies", 201, {
    method: "POST", body: JSON.stringify({ name: "PAUSE_JIRA_EXECUTION", value: "ALLOW" }),
  });
  try {
    await send(delivery(issue, "jira:issue_created", "Verify payment refund reviewers"));
    const [pending] = await queued(issue);
    assert.equal(pending.status, "QUEUED");
    await request(api + "/tasks/" + pending.id + "/engineering-standards/" + standard.standard_id + "?version=2",
      204, { method: "PUT" });
  } finally {
    await request(api + "/policies/" + pause.id, 204, { method: "DELETE" });
  }
  const blocked = await waitForOutcome(issue);
  assert.equal(blocked.status, "BLOCKED");
  assert.equal(blocked.handoff_policy_id, handoffPolicy.id);
  assert(Number.isInteger(blocked.handoff_policy_version) && blocked.handoff_policy_version >= 1);
  assert.equal(blocked.handoff_missing_roles, "QA,CODE_REVIEW,SECURITY");
  assert.deepEqual(blocked.readiness, {
    status: "REQUIRES_REVIEW", risk: "SENSITIVE", findings: ["SENSITIVE_TERMS"],
  });
  assert.deepEqual(await request(api + "/tasks/" + blocked.id + "/executions", 200), []);
  for (const reviewer of reviewers) {
    await request(repositoryPath + "/agent-grants/" + reviewer.agent_id, 204, { method: "PUT" });
  }
  const retryPath = api + "/tasks/" + blocked.id + "/retry";
  const retry = await request(retryPath, 200, { method: "POST" });
  assert.equal((await request(retryPath, 200, { method: "POST" })).id, retry.id);
  const recovered = await waitForOutcome(issue, retry.id);
  const retryStandards = await request(api + "/tasks/" + retry.id + "/engineering-standards", 200);
  assert.deepEqual(retryStandards.map(({ standard_id, version }) => ({ standard_id, version })),
    [{ standard_id: standard.standard_id, version: 2 }]);
  assert.equal(recovered.status, "COMPLETED");
  assert.equal(recovered.retry_of, blocked.id);
  assert.equal(recovered.attempt_number, 2);
  assert.equal(recovered.retry_limit_reached, false);
  assert.equal(recovered.issue_description, expectedDescription);
  assert.deepEqual(recovered.acceptance_criteria, blocked.acceptance_criteria);
  assert(recovered.acceptance_criteria.every(({status}) => status === "NOT_VERIFIED"));
  assert.equal(recovered.handoff_policy_id, handoffPolicy.id);
  assert.equal(recovered.handoff_missing_roles, null);
  const [recoveredExecution] = await request(api + "/tasks/" + retry.id + "/executions", 200);
  assert.deepEqual(recoveredExecution.review_stages.map(({ execution_id, ...stage }) => stage), reviewers);
  const original = (await queued(issue)).find(({ id }) => id === blocked.id);
  assert.equal(original.status, "BLOCKED");
  assert.equal(original.handoff_missing_roles, blocked.handoff_missing_roles);
}
for (const reviewer of reviewers) {
  await request(repositoryPath + "/agent-grants/" + reviewer.agent_id, 204, { method: "DELETE" });
  await request(api + "/agents/" + reviewer.agent_id, 204, { method: "DELETE" });
}
await request(grant, 204, { method: "DELETE" });
await request(api + "/agents/" + agent.id, 204, { method: "DELETE" });
assert.equal((await queued(first))[0].agent_name, project);
await request(repositoryPath, 409, { method: "DELETE" });
await request(mapping, 204, { method: "DELETE" });
await request(repositoryPath, 204, { method: "DELETE" });
assert.equal((await queued(first))[0].repository_name, project);
const overviewAfter = await request(api + "/jira-overview", 200);
assert(overviewAfter.cancelled >= overviewBefore.cancelled + 1);
assert(overviewAfter.retries >= overviewBefore.retries + (handoff ? 1 : 0));
assert(overviewAfter.completed >= overviewBefore.completed + (handoff ? 2 : workerEnabled ? 1 : 0));
assert(overviewAfter.recorded_execution_ms >= overviewBefore.recorded_execution_ms);
console.log("Jira intake smoke test passed. Fixture issues and tasks remain in the local database.");

if (process.argv.includes("--print-task-id")) console.log(task.id);
