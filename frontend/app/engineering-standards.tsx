"use client";

import { useEffect, useState } from "react";
import { request } from "./api";

type Standard = {
  standard_id: string;
  title: string;
  guidance: string;
  version: number;
  approved_by: string;
  approved_at: string;
  repository_id: string | null;
  repository_name: string | null;
};

export function EngineeringStandards({ endpoint, repositoriesEndpoint, authorization, canManage }: {
  endpoint: string;
  repositoriesEndpoint: string;
  authorization: string;
  canManage: boolean;
}) {
  const [standards, setStandards] = useState<Standard[]>();
  const [repositories, setRepositories] = useState<{ id: string; name: string }[]>([]);
  const [editing, setEditing] = useState<Standard>();
  const [history, setHistory] = useState<{ id: string; revisions: Standard[] }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    Promise.all([
      request<Standard[]>(endpoint, authorization),
      canManage ? request<{ id: string; name: string }[]>(repositoriesEndpoint, authorization) : Promise.resolve([]),
    ])
      .then(([result, available]) => {
        if (active) {
          setStandards(result);
          setRepositories(available);
        }
      })
      .catch((failure) => { if (active) setError(String(failure)); });
    return () => { active = false; };
  }, [endpoint, repositoriesEndpoint, authorization, canManage]);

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

  return <section className="panel">
    {error && <p className="error" role="alert">{error}</p>}
    {standards?.length === 0 && <p className="muted">No approved engineering standards.</p>}
    {standards?.map((standard) => <article className="task" key={standard.standard_id}>
      <h2>{standard.title}</h2>
      <p>Version {standard.version} · Approved by {standard.approved_by}</p>
      <p>{standard.repository_name ?? "Organization-wide"}</p>
      <pre>{standard.guidance}</pre>
      {canManage && <button disabled={busy} onClick={() => setEditing(standard)}>Edit standard</button>}
      <button disabled={busy} aria-expanded={history?.id === standard.standard_id}
        onClick={() => perform(async () => {
          if (history?.id === standard.standard_id) {
            setHistory(undefined);
            return;
          }
          const revisions = await request<Standard[]>(endpoint + "/" + standard.standard_id + "/revisions", authorization);
          setHistory({ id: standard.standard_id, revisions });
        })}>Revision history</button>
      {history?.id === standard.standard_id && <ul className="timeline">{history.revisions.map((revision) =>
        <li key={revision.version}>
          <strong>Version {revision.version} · {revision.title}</strong>
          <p>{revision.approved_by} · {new Date(revision.approved_at).toLocaleString()}</p>
          <pre>{revision.guidance}</pre>
        </li>)}</ul>}
    </article>)}
    {canManage && standards && <form key={editing?.standard_id ?? "new"} onSubmit={(event) => {
      event.preventDefault();
      const form = event.currentTarget;
      const fields = new FormData(form);
      void perform(async () => {
        const path = editing ? endpoint + "/" + editing.standard_id + "?expectedVersion=" + editing.version : endpoint;
        const saved = await request<Standard>(path, authorization, {
          method: editing ? "PUT" : "POST",
          body: JSON.stringify({
            title: fields.get("title"), guidance: fields.get("guidance"), repositoryId: fields.get("repository") || null,
          }),
        });
        setStandards((previous) => [saved, ...(previous ?? []).filter((standard) => standard.standard_id !== saved.standard_id)]);
        setHistory(undefined);
        setEditing(undefined);
        form.reset();
      });
    }}>
      <label>Title <input name="title" maxLength={120} required defaultValue={editing?.title} /></label>
      <label>Guidance <textarea name="guidance" rows={4} maxLength={8000} required defaultValue={editing?.guidance} /></label>
      {!editing && <label>Scope <select name="repository" defaultValue="">
        <option value="">Organization-wide</option>
        {repositories.map(({ id, name }) => <option key={id} value={id}>{name}</option>)}
      </select></label>}
      <button disabled={busy} className="primary">{editing ? "Approve new revision" : "Approve standard"}</button>
      {editing && <button disabled={busy} type="button" onClick={() => setEditing(undefined)}>Cancel</button>}
    </form>}
  </section>;
}

export function TaskStandards({ endpoint, catalog, repositoryId, authorization, canPin }: {
  endpoint: string;
  catalog: string;
  repositoryId: string | null;
  authorization: string;
  canPin: boolean;
}) {
  const [linked, setLinked] = useState<Standard[]>();
  const [options, setOptions] = useState<Standard[]>([]);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function load(action?: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      if (action) await action();
      const [pinned, available] = await Promise.all([
        request<Standard[]>(endpoint, authorization),
        canPin ? request<Standard[]>(catalog, authorization) : Promise.resolve([]),
      ]);
      setLinked(pinned);
      setOptions(available);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Request failed.");
    } finally {
      setBusy(false);
    }
  }
  const applicable = options.filter((standard) => !standard.repository_id || standard.repository_id === repositoryId);
  return <details onToggle={(event) => {
    if (event.currentTarget.open) void load();
  }}>
    <summary>Linked engineering standards</summary>
    {error && <p className="error" role="alert">{error}</p>}
    {linked?.length === 0 && <p className="muted">No linked standards.</p>}
    {linked?.map((standard) => <div className="task" key={standard.standard_id}>
      <strong>{standard.title} · Version {standard.version}</strong>
      <p>Approved by {standard.approved_by}</p>
      <pre>{standard.guidance}</pre>
      {canPin && <button disabled={busy} onClick={() => load(() => request<void>(
        endpoint + "/" + standard.standard_id, authorization, { method: "DELETE" }))}>Unlink standard</button>}
    </div>)}
    {canPin && applicable.length > 0 && <form onSubmit={(event) => {
      event.preventDefault();
      const [id, version] = String(new FormData(event.currentTarget).get("standard") ?? "").split(":");
      if (id && version) void load(() => request<void>(endpoint + "/" + id + "?version=" + version,
        authorization, { method: "PUT" }));
    }}>
      <label>Approved standard <select name="standard" required defaultValue="">
        <option value="" disabled>Select a standard</option>
        {applicable.map((standard) => <option key={standard.standard_id} value={standard.standard_id + ":" + standard.version}>
          {standard.title} · Version {standard.version}
        </option>)}
      </select></label>
      <button disabled={busy}>Link standard</button>
    </form>}
  </details>;
}
