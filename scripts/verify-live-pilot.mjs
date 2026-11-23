import assert from "node:assert/strict";

const [organization, task, snapshot, proposal, ...extra] = process.argv.slice(2);
const uuid = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/;
assert(!extra.length && [organization, task, snapshot, proposal].every(id => uuid.test(id)),
  "Usage: node scripts/verify-live-pilot.mjs <organization> <task> <snapshot> <proposal>");
const password = process.env.AGENTCONTROL_PASSWORD;
assert(password, "Set AGENTCONTROL_PASSWORD to the local operator password.");

const taskPath = "/api/organizations/" + organization + "/tasks/" + task;
const proposalPath = taskPath + "/github-code-source/" + snapshot + "/proposal/" + proposal;
const authorization = "Basic " + Buffer.from("operator:" + password).toString("base64");

async function read(path, label) {
  const response = await fetch("http://127.0.0.1:3000" + path, {
    headers: { Authorization: authorization, "X-AgentControl": "1" },
    signal: AbortSignal.timeout(10_000),
    redirect: "error",
  });
  assert.equal(response.status, 200, label + " could not be read");
  return response.json();
}

const [detail, publication, delivery] = await Promise.all([
  read(proposalPath, "Proposal"),
  read(proposalPath + "/publication", "Publication"),
  read(taskPath + "/jira-comment?proposalId=" + proposal, "Jira delivery"),
]);

const sha = /^[0-9a-f]{40}$/;
assert(detail.id === proposal && detail.snapshotId === snapshot && sha.test(detail.commitSha), "Proposal identity mismatch");
assert(detail.changed === true && detail.reviewDecision === "APPROVED" && detail.reviewedBy &&
  detail.reviewedBy !== detail.requestedBy, "Independent proposal approval is missing");
assert(detail.mavenTest?.status === "PASSED" && detail.mavenTest.commitSha === detail.commitSha &&
  detail.mavenTest.proposalId === proposal && detail.mavenTest.replacementSha256 === detail.replacementSha256,
  "Passing Maven evidence for the exact proposal is missing");
assert(publication.mode === "DRAFT_PR" && publication.status === "POSTED" &&
  sha.test(publication.commit_sha) && /^https:\/\/github\.com\/[\w-]+\/[\w.-]+\/pull\/[1-9]\d*$/.test(publication.pull_request),
  "Confirmed draft publication is missing");
assert(publication.remote_state === "DRAFT" && publication.remote_head_sha === publication.commit_sha &&
  publication.remote_checked_at, "Matching GitHub draft observation is missing");
assert(publication.checks_state === "SUCCESS" && publication.checks_checked_at,
  "Successful published-commit CI observation is missing");
assert(delivery.status === "POSTED" && delivery.pull_request === publication.pull_request &&
  /^\d+$/.test(delivery.provider_comment_id) && delivery.published_commit_sha === publication.commit_sha,
  "Confirmed Jira comment for the published commit and PR is missing");
assert(delivery.checks_state === "SUCCESS" && delivery.checks_at, "Successful CI evidence in the Jira delivery is missing");

console.log(JSON.stringify({
  task,
  proposal,
  sourceCommit: detail.commitSha,
  publishedCommit: publication.commit_sha,
  pullRequest: publication.pull_request,
  ciObservedAt: publication.checks_checked_at,
  jiraCommentId: delivery.provider_comment_id,
  jiraCommentCiObservedAt: delivery.checks_at,
}, null, 2));
