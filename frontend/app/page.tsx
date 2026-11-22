"use client";

import { type FormEvent, useEffect, useState } from "react";
import { request } from "./api";
import { JiraSettings } from "./jira-settings";
import { ArtifactReviews } from "./artifact-reviews";
import { GitHubWorkflow } from "./github-workflow";
import { OrganizationMembers } from "./organization-members";
import { OrganizationAudit } from "./organization-audit";
import { readTaskEvents, type TaskEvent } from "./task-stream";

type Organization = { id: string; name: string; role: string; permissions: string[] };
type Configuration = { id: string; name: string; value: string };
type Task = {
  id: string;
  issue_key: string;
  status: string;
  mode: string;
  decision: string | null;
  repository_name: string | null;
  retry_of: string | null;
  has_retry: boolean;
  execution_provider: string | null;
  evaluated_policy_version: number | null;
  agent_name: string | null;
  diff: string | null;
  artifact_sha256: string | null;
  fixture_passed: boolean | null;
};
type Execution = {
  id: string;
  provider: string;
  status: string;
  fixture_passed: boolean;
  duration_ms: number;
  isolation_mode: "IN_PROCESS" | "DOCKER";
  recorded_at: string;
};
const sections = ["agents", "repositories", "policies"] as const;
type Section = (typeof sections)[number];
const base = "/api/organizations";

export default function Dashboard() {
  const [authorization, setAuthorization] = useState("");
  const [loginMode, setLoginMode] = useState<"local" | "oidc">("local");
  const [organizations, setOrganizations] = useState<Organization[]>([]);
  const [selected, setSelected] = useState<Organization>();
  const [section, setSection] = useState<Section>("agents");
  const [rows, setRows] = useState<Configuration[]>([]);
  const [tasks, setTasks] = useState<Task[]>([]);
  const [reviewTaskId, setReviewTaskId] = useState<string>();
  const [gitHubTaskId, setGitHubTaskId] = useState<string>();
  const [executionDetails, setExecutionDetails] = useState<{ taskId: string; runs: Execution[] }>();
  const [timeline, setTimeline] = useState<{ taskId: string; events: TaskEvent[] }>();
  const [editing, setEditing] = useState<Configuration>();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const [showJiraSettings, setShowJiraSettings] = useState(false);
  const [showMembers, setShowMembers] = useState(false);
  const [showAudit, setShowAudit] = useState(false);
  const orgPath = selected ? base + "/" + selected.id : "";
  const canManage = selected?.permissions.includes("ADMINISTER") ?? false;
  const canDispatch = selected?.permissions.includes("DISPATCH") ?? false;
  const canPropose = selected?.permissions.includes("PROPOSE") ?? false;
  const canReview = selected?.permissions.includes("REVIEW") ?? false;
  const canReadSource = selected?.permissions.includes("SOURCE_READ") ?? false;

  useEffect(() => {
    if (!orgPath || !authorization) return;
    let active = true;
    async function refresh() {
      try {
        const history = await request<Task[]>(orgPath + "/tasks", authorization);
        if (active) setTasks(history);
      } catch {
        // The explicit refresh action surfaces request errors.
      }
    }
    const interval = window.setInterval(refresh, 5000);
    return () => {
      active = false;
      window.clearInterval(interval);
    };
  }, [orgPath, authorization]);

  const timelineTaskId = timeline?.taskId;
  const latestTimelineStatus = timeline?.events.at(-1)?.status;
  const timelineIsActive = latestTimelineStatus === "QUEUED" || latestTimelineStatus === "ASSIGNED";
  useEffect(() => {
    if (!timelineTaskId || !timelineIsActive) return;
    const controller = new AbortController();
    let cursor = 0;
    let retry: number | undefined;
    async function connect() {
      try {
        await readTaskEvents(orgPath + "/tasks/" + timelineTaskId + "/stream", authorization,
          cursor, controller.signal, (event) => {
            cursor = event.sequence;
            setTimeline((current) => {
              if (!current || current.taskId !== timelineTaskId ||
                  current.events.some(({ sequence }) => sequence === event.sequence)) return current;
              return { ...current, events: [...current.events, event] };
            });
          });
      } catch {
        // Retry from the last received event while the task is active.
      } finally {
        if (!controller.signal.aborted) retry = window.setTimeout(connect, 2000);
      }
    }
    void connect();
    return () => {
      controller.abort();
      if (retry !== undefined) window.clearTimeout(retry);
    };
  }, [orgPath, authorization, timelineTaskId, timelineIsActive]);

  async function perform(action: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await action();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Request failed.");
    } finally {
      setBusy(false);
    }
  }

  async function signIn(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const input = new FormData(event.currentTarget);
    let credentials: string;
    if (loginMode === "oidc") {
      credentials = "Bearer " + String(input.get("accessToken")).trim();
    } else {
      const username = String(input.get("username"));
      const bytes = new TextEncoder().encode(username + ":" + String(input.get("password")));
      credentials = "Basic " + btoa(Array.from(bytes, (byte) => String.fromCharCode(byte)).join(""));
    }
    await perform(async () => {
      setOrganizations(await request<Organization[]>(base, credentials));
      setAuthorization(credentials);
    });
  }

  async function openOrganization(org: Organization) {
    const path = base + "/" + org.id;
    const [configuration, history] = await Promise.all([
      request<Configuration[]>(path + "/" + section, authorization),
      request<Task[]>(path + "/tasks", authorization),
    ]);
    setSelected(org);
    setRows(configuration);
    setTasks(history);
    setTimeline(undefined);
    setReviewTaskId(undefined);
    setGitHubTaskId(undefined);
    setExecutionDetails(undefined);
    setEditing(undefined);
    setShowJiraSettings(false);
    setShowMembers(false);
    setShowAudit(false);
  }

  return (
    <main>
      <header>
        <div><span className="brand">AgentControl</span><span className="mode">Mock mode</span></div>
        {authorization && <button disabled={busy} onClick={() => location.reload()}>Sign out</button>}
      </header>
      <h1>Operations dashboard</h1>
      {error && <p role="alert" className="error">{error}</p>}
      {!authorization ? (
        <section className="panel">
          <h2>Sign in</h2>
          <div className="actions">
            <button type="button" disabled={busy} aria-pressed={loginMode === "local"} onClick={() => setLoginMode("local")}>
              Local account
            </button>
            <button type="button" disabled={busy} aria-pressed={loginMode === "oidc"} onClick={() => setLoginMode("oidc")}>
              OIDC access token
            </button>
          </div>
          <form onSubmit={signIn} key={loginMode}>
            {loginMode === "local" ? <>
              <label>Username<input autoComplete="username" name="username" defaultValue="operator" required
                pattern="[a-z0-9][a-z0-9._\u002D]{2,63}" /></label>
              <label>Password<input autoComplete="current-password" name="password" type="password" required /></label>
            </> : <label>OIDC access token<input name="accessToken" type="password" autoComplete="off" required /></label>}
            <button className="primary" disabled={busy}>Sign in</button>
          </form>
        </section>
      ) : (
        <>
          <section className="panel">
            <h2>Organizations</h2>
            <div className="actions">
              {organizations.map((org) => (
                <button key={org.id} disabled={busy} aria-pressed={selected?.id === org.id}
                  onClick={() => perform(() => openOrganization(org))}>{org.name}</button>
              ))}
            </div>
            <form onSubmit={(event) => {
              event.preventDefault();
              const form = event.currentTarget;
              const name = new FormData(form).get("name");
              void perform(async () => {
                const org = await request<Organization>(base, authorization, { method: "POST", body: JSON.stringify({ name }) });
                setOrganizations((previous) => [...previous, org]);
                form.reset();
                await openOrganization(org);
              });
            }}>
              <label>Organization name<input name="name" required maxLength={120} /></label>
              <button disabled={busy}>Create organization</button>
            </form>
          </section>
          {selected && <div className="grid">
            <section className="panel">
              <h2>Configuration</h2>
              {selected.permissions.includes("AUDIT") && <>
                <button aria-expanded={showAudit} disabled={busy} onClick={() => setShowAudit((open) => !open)}>
                  Audit log
                </button>
                {showAudit && <OrganizationAudit key={selected.id} path={orgPath + "/audit"}
                  authorization={authorization} />}
              </>}
              {canManage && <>
                <button aria-expanded={showMembers} disabled={busy} onClick={() => setShowMembers((open) => !open)}>
                  Organization members
                </button>
                {showMembers && <OrganizationMembers key={selected.id} path={orgPath + "/members"}
                  authorization={authorization} />}
              </>}
              <button aria-expanded={showJiraSettings} disabled={busy}
                onClick={() => setShowJiraSettings((visible) => !visible)}>
                {showJiraSettings ? "Hide Jira settings" : "Jira settings"}
              </button>
              {showJiraSettings && <JiraSettings key={selected.id} orgPath={orgPath}
                authorization={authorization} canManage={canManage} />}
              <div className="actions" aria-label="Configuration type">
                {sections.map((kind) => (
                  <button key={kind} disabled={busy} aria-pressed={section === kind}
                    onClick={() => perform(async () => {
                      setRows(await request<Configuration[]>(orgPath + "/" + kind, authorization));
                      setSection(kind);
                      setEditing(undefined);
                    })}>{kind}</button>
                ))}
              </div>
              {rows.length === 0 && <p className="muted">No {section} configured.</p>}
              {rows.map((row) => (
                <div className="entry" key={row.id}>
                  <div><strong>{row.name}</strong><code>{row.value}</code></div>
                  {canManage && <div className="actions">
                    <button disabled={busy} onClick={() => setEditing(row)}>Edit</button>
                    <button disabled={busy} onClick={() => perform(async () => {
                      await request(orgPath + "/" + section + "/" + row.id, authorization, { method: "DELETE" });
                      setRows((previous) => previous.filter((item) => item.id !== row.id));
                      if (editing?.id === row.id) setEditing(undefined);
                    })}>Delete</button>
                  </div>}
                </div>
              ))}
              {canManage && <form key={section + (editing?.id ?? "")} onSubmit={(event) => {
                event.preventDefault();
                const form = event.currentTarget;
                const body = Object.fromEntries(new FormData(form));
                void perform(async () => {
                  const path = orgPath + "/" + section;
                  await request(path + (editing ? "/" + editing.id : ""), authorization, {
                    method: editing ? "PUT" : "POST",
                    body: JSON.stringify(body),
                  });
                  setRows(await request<Configuration[]>(path, authorization));
                  setEditing(undefined);
                  form.reset();
                });
              }}>
                <label>{section === "policies" ? "Action" : "Name"}
                  <input name="name" required maxLength={120} defaultValue={editing?.name ?? (section === "policies" ? "RUN_MOCK" : "")} />
                </label>
                <label>{section === "repositories" ? "Repository HTTPS URL" : section === "agents" ? "Provider" : "Decision"}
                  {section === "repositories"
                    ? <input name="value" type="url" required maxLength={500} defaultValue={editing?.value} />
                    : <select name="value" defaultValue={editing?.value}>
                      {(section === "agents" ? ["MOCK"] : ["DENY", "REQUIRE_APPROVAL", "ALLOW"]).map((value) =>
                        <option key={value}>{value}</option>)}
                    </select>}
                </label>
                <button className="primary" disabled={busy}>{editing ? "Save changes" : "Add configuration"}</button>
                {editing && <button type="button" disabled={busy} onClick={() => setEditing(undefined)}>Cancel</button>}
              </form>}
            </section>
            <section className="panel">
              <h2>Task history</h2>
              <button disabled={busy} onClick={() => perform(async () => {
                setTasks(await request<Task[]>(orgPath + "/tasks", authorization));
              })}>Refresh tasks</button>
              {canPropose && <button className="primary" disabled={busy} onClick={() => perform(async () => {
                await request(orgPath + "/demo", authorization, { method: "POST" });
                setTasks(await request<Task[]>(orgPath + "/tasks", authorization));
              })}>Run mock task</button>}
              {tasks.length === 0 && <p className="muted">No task runs yet.</p>}
              {tasks.map((task) => <article className="task" key={task.id}>
                <strong>{task.issue_key}</strong> <span className="mode">{task.mode}</span>
                <p>{task.status}{task.decision && " · Policy " + task.decision}
                  {task.evaluated_policy_version !== null && " (v" + task.evaluated_policy_version + ")"}</p>
                {task.repository_name && <p>Repository {task.repository_name}</p>}
                {task.execution_provider && task.fixture_passed !== null && <p>Runtime {task.execution_provider}</p>}
                {task.agent_name && <p>Agent {task.agent_name}</p>}
                {task.retry_of && <p>Retry of <code>{task.retry_of.slice(0, 8)}</code></p>}
                {task.has_retry && <p className="muted">Retry created</p>}
                {canDispatch && task.mode === "JIRA" && ["FAILED", "BLOCKED"].includes(task.status) && !task.has_retry &&
                  <button disabled={busy} onClick={() => perform(async () => {
                    await request(orgPath + "/tasks/" + task.id + "/retry", authorization, { method: "POST" });
                    setTasks(await request<Task[]>(orgPath + "/tasks", authorization));
                  })}>Retry task</button>}
                {canDispatch && task.mode === "JIRA" && task.status === "QUEUED" &&
                  <button disabled={busy} onClick={() => perform(async () => {
                    await request(orgPath + "/tasks/" + task.id + "/assign", authorization, { method: "POST" });
                    setTasks(await request<Task[]>(orgPath + "/tasks", authorization));
                  })}>Assign agent</button>}
                {canDispatch && task.mode === "JIRA" && ["QUEUED", "ASSIGNED"].includes(task.status) &&
                  <button disabled={busy} onClick={() => perform(async () => {
                    await request(orgPath + "/tasks/" + task.id + "/cancel", authorization, { method: "POST" });
                    setTasks(await request<Task[]>(orgPath + "/tasks", authorization));
                    setTimeline(undefined);
                  })}>Cancel task</button>}
                {canReadSource && task.mode === "JIRA" && <>
                  <button disabled={busy} aria-expanded={gitHubTaskId === task.id}
                    onClick={() => setGitHubTaskId(gitHubTaskId === task.id ? undefined : task.id)}>GitHub workflow</button>
                  {gitHubTaskId === task.id && <GitHubWorkflow key={task.id}
                    path={orgPath + "/tasks/" + task.id + "/github-source"} authorization={authorization}
                    permissions={selected.permissions} />}
                </>}
                {task.mode === "JIRA" && <button disabled={busy} aria-expanded={timeline?.taskId === task.id}
                  onClick={() => perform(async () => {
                    if (timeline?.taskId === task.id) {
                      setTimeline(undefined);
                      return;
                    }
                    const events = await request<TaskEvent[]>(orgPath + "/tasks/" + task.id + "/events", authorization);
                    setTimeline({ taskId: task.id, events });
                  })}>Task timeline</button>}
                {timeline?.taskId === task.id && <ol className="timeline">
                  {timeline.events.map((event) => <li key={event.sequence}>
                    {event.status} · {new Date(event.occurred_at).toLocaleString()}
                  </li>)}
                </ol>}
                {task.fixture_passed !== null && <p>Fixture check {task.fixture_passed ? "passed" : "failed"}</p>}
                {task.diff && <pre>{task.diff}</pre>}
                {task.artifact_sha256 && <p>Artifact SHA-256 <code>{task.artifact_sha256}</code></p>}
                {task.artifact_sha256 && <button disabled={busy} aria-expanded={executionDetails?.taskId === task.id}
                  onClick={() => perform(async () => {
                    if (executionDetails?.taskId === task.id) {
                      setExecutionDetails(undefined);
                      return;
                    }
                    const runs = await request<Execution[]>(orgPath + "/tasks/" + task.id + "/executions", authorization);
                    setExecutionDetails({ taskId: task.id, runs });
                  })}>Execution evidence</button>}
                {executionDetails?.taskId === task.id && (
                  executionDetails.runs.length === 0
                    ? <p className="muted">No execution record for this task.</p>
                    : <ul className="timeline">{executionDetails.runs.map((run) => <li key={run.id}>
                      {run.provider} · {run.isolation_mode === "DOCKER" ? "Docker" : "In process"} · {run.status} · {run.duration_ms} ms · Fixture {run.fixture_passed ? "passed" : "failed"}
                    </li>)}</ul>
                )}
                {task.status === "COMPLETED" && task.artifact_sha256 && <>
                  <button aria-expanded={reviewTaskId === task.id}
                    onClick={() => setReviewTaskId(reviewTaskId === task.id ? undefined : task.id)}>Artifact reviews</button>
                  {reviewTaskId === task.id && <ArtifactReviews key={task.id}
                    path={orgPath + "/tasks/" + task.id + "/reviews"} authorization={authorization}
                    canRequest={canPropose} canDecide={canReview}
                    canPublish={selected.permissions.includes("PUBLISH")} />}
                </>}
              </article>)}
            </section>
          </div>}
        </>
      )}
    </main>
  );
}
