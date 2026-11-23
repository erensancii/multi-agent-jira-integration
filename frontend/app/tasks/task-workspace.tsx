"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useEffect, useState } from "react";
import { request } from "../api";
import { ArtifactReviews } from "../artifact-reviews";
import { AcceptanceEvidence } from "../acceptance-evidence";
import { CodeProposals } from "../code-proposals";
import { agentRoles, type AgentRole, type Configuration } from "../configuration/configuration";
import { TaskStandards } from "../engineering-standards";
import { GitHubWorkflow } from "../github-workflow";
import { readTaskEvents, type TaskEvent } from "../task-stream";
import { TaskFilters } from "./task-filters";
import { useTaskHistory } from "./use-task-history";

type RepositoryCandidate = { id: string; name: string; reason: "TASK_REPOSITORY" | "PROJECT_MAPPING" | "NAMED_IN_TASK" };
const repositoryCandidateLabels = {
  TASK_REPOSITORY: "Task repository",
  PROJECT_MAPPING: "Jira project mapping",
  NAMED_IN_TASK: "Name appears in Jira task",
};
type Execution = {
  id: string;
  provider: string;
  status: string;
  fixture_passed: boolean;
  duration_ms: number;
  isolation_mode: "IN_PROCESS" | "DOCKER";
  runtime_failed: boolean;
  review_stages?: { stage: "QA" | "CODE_REVIEW" | "SECURITY"; agent_name: string; passed: boolean }[];
  fixture_checks: "QA_FAILED" | "REVIEW_FAILED" | "SECURITY_FAILED" | "PASSED" | null;
  recorded_at: string;
};
const readinessLabels = {
  READY: "Title, description and acceptance criteria present",
  NEEDS_CLARIFICATION: "Needs clarification",
  REQUIRES_REVIEW: "Human review suggested",
};
const readinessFindings: Record<string, string> = {
  MISSING_TITLE: "Add a task title.",
  MISSING_DESCRIPTION: "Add a task description.",
  MISSING_ACCEPTANCE_CRITERIA: "Include an Acceptance criteria section with the expected result.",
  SENSITIVE_TERMS: "The task mentions a sensitive area. Review the scope before execution.",
};

type Props = {
  organizationId: string;
  permissions: string[];
  orgPath: string;
  authorization: string;
  taskId?: string;
  busy: boolean;
  setError: (message: string) => void;
  perform: (action: () => Promise<void>) => Promise<void>;
};

export function TaskWorkspace({ organizationId, permissions, orgPath, authorization, taskId, busy, setError, perform }: Props) {
  const router = useRouter();
  const searchParams = useSearchParams();
  const filters = new URLSearchParams();
  for (const key of ["search", "status", "mode"]) {
    const value = searchParams.get(key);
    if (value) filters.set(key, value);
  }
  const taskQuery = filters.size ? "?" + filters.toString() : "";
  const [reviewTaskId, setReviewTaskId] = useState<string>();
  const [gitHubTaskId, setGitHubTaskId] = useState<string>();
  const [repositoryCandidates, setRepositoryCandidates] = useState<{ taskId: string; rows: RepositoryCandidate[] }>();
  const [executionDetails, setExecutionDetails] = useState<{ taskId: string; runs: Execution[] }>();
  const [timeline, setTimeline] = useState<{ taskId: string; events: TaskEvent[] }>();
  const [assignmentOptions, setAssignmentOptions] = useState<{ taskId: string; agents: Configuration[] }>();
  const taskListPath = orgPath + "/tasks" + (taskId ? "/" + taskId : taskQuery);
  const { tasks, loading: tasksLoading, error: tasksError, refresh: refreshTasks } =
    useTaskHistory(taskListPath, authorization, taskId);
  const canDispatch = permissions.includes("DISPATCH");
  const canPropose = permissions.includes("PROPOSE");
  const canReview = permissions.includes("REVIEW");
  const canReadSource = permissions.includes("SOURCE_READ");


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

  return (
    <section className="panel">
      {taskId ? <Link href="/tasks">Back to task history</Link> : <TaskFilters
        key={organizationId + taskQuery} query={taskQuery} busy={busy} onApply={(query) => {
          setError("");
          router.push("/tasks" + query);
        }} />}
      <button disabled={busy} onClick={() => perform(async () => {
        await refreshTasks();
      })}>Refresh tasks</button>
      {!taskId && canPropose && <button className="primary" disabled={busy} onClick={() => perform(async () => {
        await request(orgPath + "/demo", authorization, { method: "POST" });
        await refreshTasks();
      })}>Run mock task</button>}
      {tasksLoading && <p role="status">{taskId ? "Loading task..." : "Loading tasks..."}</p>}
      {tasksError && <p role="alert" className="error">{tasksError}</p>}
      {!taskId && !tasksLoading && !tasksError && tasks.length === 0 && <p className="muted">No tasks match the current filters.</p>}
      {tasks.filter(task => !taskId || task.id === taskId).map((task) => <article className="task" key={task.id}>
        <strong>{taskId ? task.issue_key : <Link href={"/tasks/" + task.id + "?organization=" + organizationId}>{task.issue_key}</Link>}</strong> <span className="mode">{task.mode}</span>
        {task.issue_summary && <p>{task.issue_summary}</p>}
        {task.issue_description && <details>
          <summary>Jira description</summary>
          <pre>{task.issue_description}</pre>
        </details>}
        {task.readiness && <details>
          <summary>Jira readiness · {readinessLabels[task.readiness.status]}</summary>
          {task.readiness.findings.length > 0 ? <ul>
            {task.readiness.findings.map((finding) => <li key={finding}>{readinessFindings[finding] ?? finding}</li>)}
          </ul> : <p>The basic fields are present. This check does not verify the requirements.</p>}
        </details>}
        {task.acceptance_criteria && task.acceptance_criteria.length > 0 && <AcceptanceEvidence
          key={task.id + (task.artifact_sha256 ?? "")} criteria={task.acceptance_criteria}
          endpoint={orgPath + "/tasks/" + task.id + "/mock-publication/acceptance-evidence"}
          authorization={authorization} artifactSha256={task.artifact_sha256} canReview={canReview} />}
        <p><span className="status" data-status={task.status}>{task.status}</span>{task.decision && " · Policy " + task.decision}
          {task.evaluated_policy_version !== null && " (v" + task.evaluated_policy_version + ")"}</p>
        {task.handoff_policy_version && <p>Review handoff policy v{task.handoff_policy_version}</p>}
        {task.readiness_block_reason && <p>
          Readiness gate blocked execution · {readinessLabels[task.readiness_block_reason]} · Policy v{task.readiness_policy_version}
        </p>}
        {task.handoff_missing_roles && <p>
          Missing eligible reviewers for {task.handoff_missing_roles.split(",").map((role) =>
            agentRoles[role as AgentRole] ?? role).join(", ")}
        </p>}
        {task.mode === "JIRA" && <p>Priority {["Highest", "High", "Medium", "Low", "Lowest"][task.priority_rank]}</p>}
        {task.mode === "JIRA" && <TaskStandards endpoint={orgPath + "/tasks/" + task.id + "/engineering-standards"}
          catalog={orgPath + "/engineering-standards"} repositoryId={task.repository_id} authorization={authorization}
          canPin={canDispatch && task.status === "QUEUED"} />}
        {task.repository_name && <p>Repository {task.repository_name}</p>}
        {canReadSource && task.mode === "JIRA" && <>
          <button disabled={busy} aria-expanded={repositoryCandidates?.taskId === task.id}
            onClick={() => perform(async () => {
              if (repositoryCandidates?.taskId === task.id) {
                setRepositoryCandidates(undefined);
                return;
              }
              const rows = await request<RepositoryCandidate[]>(
                orgPath + "/tasks/" + task.id + "/repository-candidates", authorization);
              setRepositoryCandidates({ taskId: task.id, rows });
            })}>Repository candidates</button>
          {repositoryCandidates?.taskId === task.id &&
            (repositoryCandidates.rows.length ? <ul className="timeline">{repositoryCandidates.rows.map((candidate) =>
              <li key={candidate.id}><strong>{candidate.name}</strong> · {
                repositoryCandidateLabels[candidate.reason]
              } {canDispatch && task.status === "QUEUED" && candidate.reason !== "TASK_REPOSITORY" &&
                <button disabled={busy} onClick={() => perform(async () => {
                  await request(orgPath + "/tasks/" + task.id + "/repository?repositoryId=" + candidate.id,
                    authorization, { method: "POST" });
                  setRepositoryCandidates(undefined);
                  await refreshTasks();
                })}>Use this repository</button>}
              </li>)}</ul> : <p className="muted">No matching repositories.</p>)}
        </>}
        {task.execution_provider && task.fixture_passed !== null && <p>Runtime {task.execution_provider}</p>}
        {task.agent_name && <p>Agent {task.agent_name}</p>}
        {task.retry_of && <p>Retry of <code>{task.retry_of.slice(0, 8)}</code></p>}
        {task.mode === "JIRA" && task.attempt_number !== undefined && <p>Attempt {task.attempt_number}</p>}
        {task.has_retry && <p className="muted">Retry created</p>}
        {task.retry_limit_reached && !task.has_retry && ["FAILED", "BLOCKED"].includes(task.status) &&
          <p>Retry limit reached</p>}
        {canDispatch && task.mode === "JIRA" && ["FAILED", "BLOCKED"].includes(task.status)
          && !task.has_retry && !task.retry_limit_reached &&
          <button disabled={busy} onClick={() => perform(async () => {
            await request(orgPath + "/tasks/" + task.id + "/retry", authorization, { method: "POST" });
            await refreshTasks();
          })}>Retry task</button>}
        {canDispatch && task.mode === "JIRA" && task.status === "QUEUED" && <>
          <button disabled={busy} onClick={() => perform(async () => {
            const [agents, grants] = await Promise.all([
              request<Configuration[]>(orgPath + "/agents", authorization),
              request<{ agent_id: string; repository_id: string; read_source: boolean; run_fixture: boolean }[]>(
                orgPath + "/repository-agent-grants", authorization),
            ]);
            const allowed = new Set(grants.filter((grant) => grant.repository_id === task.repository_id &&
              grant.read_source && grant.run_fixture).map((grant) => grant.agent_id));
            setAssignmentOptions({ taskId: task.id, agents: agents.filter((agent) =>
              agent.agent_active !== false && (agent.agent_role ?? "DEVELOPER") === "DEVELOPER" && agent.value === "MOCK" && allowed.has(agent.id)) });
          })}>Choose agent</button>
          {assignmentOptions?.taskId === task.id && <form onSubmit={(event) => {
            event.preventDefault();
            const agentId = String(new FormData(event.currentTarget).get("agentId") ?? "");
            const query = agentId ? "?" + new URLSearchParams({ agentId }) : "";
            void perform(async () => {
              await request(orgPath + "/tasks/" + task.id + "/assign" + query, authorization, { method: "POST" });
              setAssignmentOptions(undefined);
              await refreshTasks();
            });
          }}>
            <label>Agent
              <select name="agentId" disabled={busy}>
                <option value="">Select automatically</option>
                {assignmentOptions.agents.map((agent) => <option value={agent.id} key={agent.id}>{agent.name}</option>)}
              </select>
            </label>
            <button disabled={busy}>Assign agent</button>
          </form>}
        </>}
        {canDispatch && task.mode === "JIRA" && ["QUEUED", "ASSIGNED"].includes(task.status) &&
          <button disabled={busy} onClick={() => perform(async () => {
            await request(orgPath + "/tasks/" + task.id + "/cancel", authorization, { method: "POST" });
            await refreshTasks();
            setTimeline(undefined);
          })}>Cancel task</button>}
        {canReadSource && task.mode === "JIRA" && <>
          <button disabled={busy} aria-expanded={gitHubTaskId === task.id}
            onClick={() => setGitHubTaskId(gitHubTaskId === task.id ? undefined : task.id)}>GitHub workflow</button>
          {gitHubTaskId === task.id && <>
            <CodeProposals key={task.id} path={orgPath + "/tasks/" + task.id + "/github-code-source"}
              authorization={authorization} canPropose={canPropose} canReview={canReview}
              canPublish={permissions.includes("PUBLISH")} taskCancelled={task.status === "CANCELLED"}
              canWriteBack={permissions.includes("WRITEBACK")} criteria={task.acceptance_criteria ?? []} />
            <GitHubWorkflow key={task.id + "-readme"}
            path={orgPath + "/tasks/" + task.id + "/github-source"} authorization={authorization}
            permissions={permissions} />
          </>}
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
        {(task.artifact_sha256 || task.status === "FAILED") && <button disabled={busy} aria-expanded={executionDetails?.taskId === task.id}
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
              {run.provider} · {run.isolation_mode === "DOCKER" ? "Docker" : "In process"} · {run.status} · {run.duration_ms} ms · {run.runtime_failed ? "Runtime failed before checks" : run.fixture_passed ? "Fixture passed" : "Fixture failed"}
              {run.review_stages && run.review_stages.length > 0 ? <ul>
                {run.review_stages.map((stage) => <li key={stage.stage}>
                  {agentRoles[stage.stage]} · {stage.agent_name} · {stage.passed ? "passed" : "failed"}
                </li>)}
              </ul> : run.fixture_checks && <ul>
                <li>Mock QA {run.fixture_checks === "QA_FAILED" ? "failed" : "passed"}</li>
                <li>Code review {run.fixture_checks === "QA_FAILED" ? "skipped" :
                  run.fixture_checks === "REVIEW_FAILED" ? "failed" : "passed"}</li>
                <li>Security check {run.fixture_checks === "PASSED" ? "passed" :
                  run.fixture_checks === "SECURITY_FAILED" ? "failed" : "skipped"}</li>
              </ul>}
            </li>)}</ul>
        )}
        {task.status === "COMPLETED" && task.artifact_sha256 && <>
          <button aria-expanded={reviewTaskId === task.id}
            onClick={() => setReviewTaskId(reviewTaskId === task.id ? undefined : task.id)}>Artifact reviews</button>
          {reviewTaskId === task.id && <ArtifactReviews key={task.id}
            path={orgPath + "/tasks/" + task.id + "/reviews"} authorization={authorization}
            canRequest={canPropose} canDecide={canReview}
            canPublish={permissions.includes("PUBLISH")} />}
        </>}
      </article>)}
    </section>
  );
}
