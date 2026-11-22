"use client";

import { useCallback, useEffect, useState, type FormEvent } from "react";
import { request } from "./api";

type NamedEntry = { id: string; name: string };
type Mapping = { project_key: string; repository_id: string; repository_name: string };
type Grant = { repository_id: string; agent_id: string; read_source: boolean; run_fixture: boolean };
type Settings = { agents: NamedEntry[]; repositories: NamedEntry[]; mappings: Mapping[]; grants: Grant[] };

export function JiraSettings({ orgPath, authorization, canManage }: {
  orgPath: string;
  authorization: string;
  canManage: boolean;
}) {
  const [settings, setSettings] = useState<Settings>();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(true);

  const load = useCallback(async (): Promise<Settings> => {
    const [agents, repositories, mappings, grants] = await Promise.all([
      request<NamedEntry[]>(orgPath + "/agents", authorization),
      request<NamedEntry[]>(orgPath + "/repositories", authorization),
      request<Mapping[]>(orgPath + "/jira-mappings", authorization),
      request<Grant[]>(orgPath + "/repository-agent-grants", authorization),
    ]);
    return { agents, repositories, mappings, grants };
  }, [orgPath, authorization]);

  useEffect(() => {
    let active = true;
    load().then((result) => {
      if (active) setSettings(result);
    }).catch((failure: Error) => {
      if (active) setError(failure.message);
    }).finally(() => {
      if (active) setBusy(false);
    });
    return () => { active = false; };
  }, [load]);

  async function update(path?: string, init?: RequestInit) {
    setBusy(true);
    setError("");
    try {
      if (path) await request(orgPath + path, authorization, init);
      setSettings(await load());
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Jira settings request failed.");
    } finally {
      setBusy(false);
    }
  }

  function saveMapping(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    void update("/jira-mappings/" + encodeURIComponent(String(values.get("project"))), {
      method: "PUT",
      body: JSON.stringify({ repositoryId: values.get("repository") }),
    });
  }

  function grantPath(repositoryId: string, agentId: string) {
    return "/repositories/" + repositoryId + "/agent-grants/" + agentId;
  }

  function updateGrant(grant: Grant, readSource: boolean, runFixture: boolean) {
    return update(grantPath(grant.repository_id, grant.agent_id), {
      method: "PATCH",
      body: JSON.stringify({ readSource, runFixture }),
    });
  }

  function addGrant(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const values = new FormData(event.currentTarget);
    void update(grantPath(String(values.get("repository")), String(values.get("agent"))), { method: "PUT" });
  }

  return <div className="entry jira-settings" aria-busy={busy}>
    {error && <p role="alert" className="error">{error}</p>}
    <button disabled={busy} onClick={() => update()}>Refresh Jira settings</button>
    {settings && <>
      <h3>Project mappings</h3>
      {settings.mappings.length === 0 && <p className="muted">No Jira projects mapped.</p>}
      {settings.mappings.map((mapping) => <div className="entry" key={mapping.project_key}>
        <span>{mapping.project_key} → {mapping.repository_name}</span>
        {canManage && <button disabled={busy} onClick={() => update(
          "/jira-mappings/" + encodeURIComponent(mapping.project_key), { method: "DELETE" }
        )}>Remove</button>}
      </div>)}
      {canManage && <form onSubmit={saveMapping}>
        <label>Jira project key<input name="project" required maxLength={64} pattern="[A-Za-z0-9_\u002D]{1,64}" /></label>
        <label>Repository<select name="repository" required>
          {settings.repositories.map((repository) => <option key={repository.id} value={repository.id}>{repository.name}</option>)}
        </select></label>
        <button disabled={busy || !settings.repositories.length}>Save mapping</button>
      </form>}
      <h3>Repository grants</h3>
      {settings.grants.length === 0 && <p className="muted">No agents granted repository access.</p>}
      {settings.grants.map((grant) => <div className="entry" key={grant.repository_id + grant.agent_id}>
        <span>{settings.agents.find(({ id }) => id === grant.agent_id)?.name ?? grant.agent_id}
          {" → "}{settings.repositories.find(({ id }) => id === grant.repository_id)?.name ?? grant.repository_id}</span>
        <div className="actions">
          <label><input type="checkbox" checked={grant.read_source} disabled={!canManage || busy}
            onChange={(event) => updateGrant(grant, event.currentTarget.checked, grant.run_fixture)} />Read source</label>
          <label><input type="checkbox" checked={grant.run_fixture} disabled={!canManage || busy}
            onChange={(event) => updateGrant(grant, grant.read_source, event.currentTarget.checked)} />Run fixture</label>
          {canManage && <button disabled={busy} onClick={() =>
            update(grantPath(grant.repository_id, grant.agent_id), { method: "DELETE" })}>Revoke</button>}
        </div>
      </div>)}
      {canManage && <form onSubmit={addGrant}>
        <label>Agent<select name="agent" required>
          {settings.agents.map((agent) => <option key={agent.id} value={agent.id}>{agent.name}</option>)}
        </select></label>
        <label>Repository<select name="repository" required>
          {settings.repositories.map((repository) => <option key={repository.id} value={repository.id}>{repository.name}</option>)}
        </select></label>
        <button disabled={busy || !settings.agents.length || !settings.repositories.length}>Grant access</button>
      </form>}
    </>}
  </div>;
}
