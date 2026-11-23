"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { request } from "../api";

type RecentTask = {
  id: string;
  issue_key: string;
  issue_summary?: string;
  status: string;
  repository_name?: string;
  agent_name?: string;
};
type JiraOverview = {
  completed: number;
  assigned: number;
  queued: number;
  needs_attention: number;
  cancelled: number;
  retries: number;
  recorded_execution_ms: number;
};
export function JiraDashboard({ orgPath, authorization, onFilter }: {
  orgPath: string;
  authorization: string;
  onFilter: (status: string) => void;
}) {
  const [jiraTasks, setJiraTasks] = useState<RecentTask[]>([]);
  const [jiraOverview, setJiraOverview] = useState<JiraOverview>();
  const [error, setError] = useState("");
  useEffect(() => {
    let active = true;
    const refresh = () => Promise.all([
      request<RecentTask[]>(orgPath + "/tasks?mode=JIRA", authorization),
      request<JiraOverview>(orgPath + "/jira-overview", authorization),
    ])
      .then(([history, overview]) => {
        if (active) {
          setError("");
          setJiraTasks(history);
          setJiraOverview(overview);
        }
      })
      .catch((failure) => { if (active) setError(failure instanceof Error ? failure.message : "Could not load Jira overview."); });
    void refresh();
    const interval = window.setInterval(refresh, 5000);
    return () => { active = false; window.clearInterval(interval); };
  }, [orgPath, authorization]);
  return <>
    <div className="dashboard-heading"><h2>Jira overview</h2><span className="muted">All Jira attempts in this workspace</span></div>
    {error && <p role="alert" className="error">{error}</p>}
    <div className="metrics">
      {[
        { label: "Completed", count: jiraOverview?.completed, filter: "COMPLETED" },
        { label: "In progress", count: jiraOverview?.assigned, filter: "ASSIGNED" },
        { label: "Queued", count: jiraOverview?.queued, filter: "QUEUED" },
        { label: "Needs attention", count: jiraOverview?.needs_attention },
      ].map(({ label, count: value, filter }) => {
        const count = value ?? "—";
        if (!filter) return <div className="metric panel" key={label}><span>{label}</span><strong>{count}</strong></div>;
        return <button type="button" className="metric panel" key={label} onClick={() => onFilter(filter)}>
          <span>{label}</span><strong>{count}</strong>
        </button>;
      })}
    </div>
    {jiraOverview && <p className="muted">
      {jiraOverview.retries} retries · {jiraOverview.cancelled} cancelled · {
        (jiraOverview.recorded_execution_ms / 1000).toLocaleString(undefined, { maximumFractionDigits: 2 })
      } s recorded execution time
    </p>}
    <section className="panel recent-tasks">
      <div className="dashboard-heading"><h2>Recent Jira tasks</h2><Link href="/tasks">View task history</Link></div>
      {!jiraOverview ? (!error && <p role="status">Loading Jira tasks...</p>) : jiraTasks.length === 0 ? <p className="muted">Jira tasks appear here after AgentControl receives them.</p> :
        <div className="table-scroll"><table>
          <thead><tr><th>Task</th><th>Status</th><th>Repository</th><th>Agent</th></tr></thead>
          <tbody>{jiraTasks.slice(0, 8).map((task) => <tr key={task.id}>
            <td><strong>{task.issue_key}</strong>{task.issue_summary && <small>{task.issue_summary}</small>}</td>
            <td><span className="status" data-status={task.status}>{task.status}</span></td>
            <td>{task.repository_name ?? "?"}</td><td>{task.agent_name ?? "?"}</td>
          </tr>)}</tbody>
        </table></div>}
    </section>
  </>;
}