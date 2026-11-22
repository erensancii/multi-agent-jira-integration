"use client";

import { useEffect, useState, type FormEvent } from "react";
import { request } from "./api";

const roles = {
  ORGANIZATION_ADMIN: "Administrator", ENGINEERING_MANAGER: "Engineering manager",
  DEVELOPER: "Developer", SECURITY_REVIEWER: "Security reviewer", VIEWER: "Viewer",
};
type Role = keyof typeof roles;
type Member = { username: string; role: Role; current_account: boolean };

function roleOptions() {
  return Object.entries(roles).map(([role, label]) => <option key={role} value={role}>{label}</option>);
}

export function OrganizationMembers({ path, authorization }: { path: string; authorization: string }) {
  const [members, setMembers] = useState<Member[]>();
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");

  useEffect(() => {
    let active = true;
    request<Member[]>(path, authorization).then((items) => {
      if (active) setMembers(items);
    }).catch((failure: Error) => {
      if (active) setError(failure.message);
    }).finally(() => {
      if (active) setBusy(false);
    });
    return () => { active = false; };
  }, [path, authorization]);

  async function mutate(url: string, method: string, input?: object) {
    setBusy(true);
    setError("");
    try {
      await request(url, authorization, { method, body: input ? JSON.stringify(input) : undefined });
      setMembers(await request<Member[]>(path, authorization));
      return true;
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Membership request failed.");
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function create(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const form = event.currentTarget;
    const fields = new FormData(form);
    const password = String(fields.get("password"));
    if ([...password].length < 12 || new TextEncoder().encode(password).length > 72) {
      setError("Use at least 12 characters and at most 72 UTF-8 bytes.");
      return;
    }
    const added = await mutate(path, "POST", {
      username: String(fields.get("username")), password, role: String(fields.get("role")),
    });
    if (added) form.reset();
  }

  return <section className="entry jira-settings" aria-label="Organization members" aria-busy={busy}>
    {error && <p role="alert" className="error">{error}</p>}
    {members?.map((member) => {
      const address = path + "/" + encodeURIComponent(member.username);
      const managed = member.username !== "operator" && !member.current_account;
      return <div className="entry" key={member.username}>
        <div><strong>{member.username}</strong><p>{roles[member.role]}{member.current_account && " · You"}</p></div>
        {managed && <div className="actions">
          <label>Role<select disabled={busy} value={member.role} onChange={(event) =>
            mutate(address, "PATCH", { role: event.currentTarget.value })}>{roleOptions()}</select></label>
          <button disabled={busy} onClick={() => mutate(address, "DELETE")}>Revoke access</button>
        </div>}
      </div>;
    })}
    {members && <form onSubmit={create}>
      <label>Username<input name="username" required maxLength={64}
        pattern="[a-z0-9][a-z0-9._\u002D]{2,63}" autoComplete="off" /></label>
      <label>Initial password<input type="password" name="password" required minLength={12}
        maxLength={72} autoComplete="new-password" /></label>
      <label>Role<select name="role" defaultValue="VIEWER">{roleOptions()}</select></label>
      <button disabled={busy}>Create account</button>
    </form>}
  </section>;
}
