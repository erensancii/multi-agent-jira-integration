"use client";

import { useEffect, useState } from "react";
import { request } from "../api";
import { agentRoles, type Configuration, type ConfigurationSection } from "./configuration";

type Props = {
  section: ConfigurationSection;
  orgPath: string;
  authorization: string;
  canManage: boolean;
  busy: boolean;
  perform: (action: () => Promise<void>) => Promise<void>;
  setError: (message: string) => void;
};

export function ConfigurationPanel({ section, orgPath, authorization, canManage, busy, perform, setError }: Props) {
  const [rows, setRows] = useState<Configuration[]>([]);
  const [editing, setEditing] = useState<Configuration>();

  useEffect(() => {
    if (!orgPath || !authorization) return;
    let active = true;
    setRows([]);
    request<Configuration[]>(orgPath + "/" + section, authorization)
      .then((result) => { if (active) setRows(result); })
      .catch((failure) => { if (active) setError(String(failure)); });
    return () => { active = false; };
  }, [orgPath, section, authorization, setError]);

  return (
    <section className="panel">
      {rows.length === 0 && <p className="muted">No {section} configured.</p>}
      {rows.map((row) => (
        <div className="entry" key={row.id}>
          <div><strong>{row.name}</strong><code>{row.value}</code>
            {section === "agents" && <small>{row.agent_active === false ? "Paused · " : "Active · "}{agentRoles[row.agent_role ?? "DEVELOPER"]} · {row.max_active_tasks ? "Capacity " + row.max_active_tasks : "Unlimited capacity"}</small>}
          </div>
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
        const fields = new FormData(form);
        const body = { name: fields.get("name"), value: fields.get("value"),
          ...(section === "agents" ? { maxActiveTasks: Number(fields.get("maxActiveTasks")), active: fields.has("active"), agentRole: fields.get("agentRole") } : {}) };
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
        {section === "agents" && <label>
          <input type="checkbox" name="active" defaultChecked={editing?.agent_active ?? true} />
          Accept new tasks
        </label>}
        {section === "agents" && <label>Role
          <select name="agentRole" defaultValue={editing?.agent_role ?? "DEVELOPER"}>
            {Object.entries(agentRoles).map(([role, label]) => <option key={role} value={role}>{label}</option>)}
          </select>
        </label>}
        {section === "agents" && <label>Maximum active Jira tasks (0 for unlimited)
          <input type="number" name="maxActiveTasks" min={0} max={1000} required
            defaultValue={editing?.max_active_tasks ?? 0} />
        </label>}
        <button className="primary" disabled={busy}>{editing ? "Save changes" : "Add configuration"}</button>
        {editing && <button type="button" disabled={busy} onClick={() => setEditing(undefined)}>Cancel</button>}
      </form>}
    </section>
  );
}
