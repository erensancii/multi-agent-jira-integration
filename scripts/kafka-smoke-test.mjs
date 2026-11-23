import assert from "node:assert/strict";
import { createInterface } from "node:readline";

const [organizationId, taskId] = process.argv.slice(2);
const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/;
assert.match(organizationId ?? "", uuid);
assert.match(taskId ?? "", uuid);

const key = organizationId + ":" + taskId;
const seen = new Set();
const transitions = [];
for await (const line of createInterface({ input: process.stdin, crlfDelay: Infinity })) {
  if (!line.startsWith(key + "\t")) continue;
  const event = JSON.parse(line.slice(key.length + 1));
  assert.equal(event.organizationId, organizationId);
  assert.equal(event.taskId, taskId);
  assert.equal(event.correlationId, taskId);
  assert.match(event.eventId, uuid);
  assert(Number.isFinite(Date.parse(event.occurredAt)));
  if (seen.has(event.eventId)) continue;
  seen.add(event.eventId);
  transitions.push([event.sequence, event.status]);
}
assert.deepEqual(transitions, [[1, "QUEUED"], [2, "ASSIGNED"], [3, "COMPLETED"]]);
console.log("Kafka smoke test passed for Jira task " + taskId);
