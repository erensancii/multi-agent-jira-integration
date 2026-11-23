import { constants } from "node:fs";
import { access, stat } from "node:fs/promises";

const env = process.env;
const gaps = [];
const uuid = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i;
const numericId = /^[1-9][0-9]*$/;
const missing = (name, instruction) => gaps.push(name + ": " + instruction);

for (const name of [
  "JIRA_WEBHOOK_ENABLED", "JIRA_COMMENT_ENABLED", "GITHUB_APP_ENABLED",
  "GITHUB_APP_PUBLICATION_ENABLED", "GITHUB_APP_AUTO_PROPOSALS_ENABLED", "GITHUB_APP_PROPOSAL_TESTS_ENABLED",
]) {
  if (env[name] !== "true") missing(name, "set to true for the pilot");
}

for (const name of [
  "JIRA_WEBHOOK_ORGANIZATION_ID", "JIRA_CLOUD_ID", "GITHUB_APP_ORGANIZATION_ID", "GITHUB_APP_LOCAL_REPOSITORY_ID",
]) {
  if (!uuid.test(env[name] ?? "")) missing(name, "set a UUID");
}
if (uuid.test(env.JIRA_WEBHOOK_ORGANIZATION_ID ?? "") && uuid.test(env.GITHUB_APP_ORGANIZATION_ID ?? "") &&
    env.JIRA_WEBHOOK_ORGANIZATION_ID.toLowerCase() !== env.GITHUB_APP_ORGANIZATION_ID.toLowerCase()) {
  missing("JIRA_WEBHOOK_ORGANIZATION_ID", "must match GITHUB_APP_ORGANIZATION_ID");
}
for (const name of ["GITHUB_APP_INSTALLATION_ID", "GITHUB_APP_REPOSITORY_ID"]) {
  if (!numericId.test(env[name] ?? "")) missing(name, "set the positive numeric GitHub ID");
}
for (const name of ["GITHUB_APP_CLIENT_ID", "GITHUB_APP_CODE_SOURCE_PATH", "JIRA_WEBHOOK_SECRET",
  "JIRA_COMMENT_ACCESS_TOKEN", "AGENTCONTROL_PASSWORD"]) {
  if (!env[name]?.trim()) missing(name, "configure the value");
}

async function checkPath(name, directory = false) {
  const path = env[name];
  if (!path?.trim()) return missing(name, directory ? "configure the Git mirror directory" : "configure the secret file");
  try {
    await access(path, constants.R_OK);
    const info = await stat(path);
    if (directory ? info.isDirectory() : info.isFile() && info.size > 0) return;
  } catch {
    // Report the setting name only. File system errors can include sensitive paths.
  }
  missing(name, directory ? "must point to a readable directory" : "must point to a readable, non-empty file");
}

await checkPath("GITHUB_APP_PRIVATE_KEY_FILE");
await checkPath("GITHUB_APP_CODE_MIRROR_PATH", true);

const provider = env.GITHUB_APP_AUTO_PROPOSAL_PROVIDER ?? "CLAUDE";
if (!["CLAUDE", "OPENAI", "GEMINI", "DEEPSEEK"].includes(provider)) {
  missing("GITHUB_APP_AUTO_PROPOSAL_PROVIDER", "select CLAUDE, OPENAI, GEMINI or DEEPSEEK");
} else {
  const prefix = "AGENTCONTROL_" + provider + "_CODE_";
  if (env[prefix + "ENABLED"] !== "true") missing(prefix + "ENABLED", "set to true");
  if (!env[prefix + "MODEL"]?.trim()) missing(prefix + "MODEL", "configure the model ID");
  await checkPath(prefix + "API_KEY_FILE");
}

if (gaps.length) {
  console.error("Pilot configuration gaps:\n" + gaps.map(gap => "- " + gap).join("\n"));
  process.exitCode = 1;
} else {
  console.log("Pilot configuration is present. Live service access and permissions remain unverified.");
}
