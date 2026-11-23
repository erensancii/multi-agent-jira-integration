"use client";

import Link from "next/link";
import { usePathname, useRouter, useSearchParams } from "next/navigation";
import { type FormEvent, useState } from "react";
import { request } from "./api";
import { TaskWorkspace } from "./tasks/task-workspace";
import { ConfigurationPanel } from "./configuration/configuration-panel";
import { configurationSections } from "./configuration/configuration";
import { WorkspaceSidebar } from "./workspace-sidebar";
import { ThemeSwitch } from "./theme-switch";
import { workspaceViews as views, type WorkspaceView as View } from "./workspace-navigation";
import { JiraDashboard } from "./dashboard/jira-dashboard";
import { JiraSettings } from "./jira-settings";
import { OrganizationMembers } from "./organization-members";
import { OrganizationAudit } from "./organization-audit";
import { EngineeringStandards } from "./engineering-standards";

type Organization = { id: string; name: string; role: string; permissions: string[] };

const base = "/api/organizations";
export default function WorkspaceShell() {
  const [authorization, setAuthorization] = useState("");
  const [loginMode, setLoginMode] = useState<"local" | "oidc">("local");
  const [organizations, setOrganizations] = useState<Organization[]>([]);
  const [selected, setSelected] = useState<Organization>();
  const pathname = usePathname();
  const router = useRouter();
  const [, route, detailId] = pathname.split("/");
  const taskId = route === "tasks" && /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(detailId ?? "")
    ? detailId.toLowerCase() : undefined;
  const view = Object.hasOwn(views, route) ? route as View : "dashboard";
  const section = configurationSections.find((kind) => kind === view);
  const searchParams = useSearchParams();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);
  const orgPath = selected ? base + "/" + selected.id : "";
  const canManage = selected?.permissions.includes("ADMINISTER") ?? false;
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
      const available = await request<Organization[]>(base, credentials);
      setOrganizations(available);
      const linkedOrganization = available.find(org => org.id === searchParams.get("organization"));
      const initial = linkedOrganization ?? (available.length === 1 ? available[0] : undefined);
      if (initial) openOrganization(initial);
      setAuthorization(credentials);
    });
  }

  function openOrganization(org: Organization) {
    setError("");
    setSelected(org);
  }

  const navigation = (Object.keys(views) as View[]).filter((entry) =>
    (entry !== "members" || canManage) &&
    (entry !== "audit" || selected?.permissions.includes("AUDIT")));

  return (
    <main className={authorization ? "workspace" : "login"}>
      {!authorization ? (
        <section className="panel">
          <div className="sidebar-header"><span className="brand">AgentControl</span><ThemeSwitch /></div>
          <h1>Sign in</h1>
          {error && <p role="alert" className="error">{error}</p>}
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
          <WorkspaceSidebar organizations={organizations} selectedId={selected?.id} navigation={navigation}
            view={view} busy={busy} onSelect={id => {
              const org = organizations.find(candidate => candidate.id === id);
              if (org && org.id !== selected?.id) {
                openOrganization(org);
                if (taskId) router.push("/tasks");
              }
            }} onSignOut={() => location.reload()} />
          <div className="workspace-content">
            <header className="page-header">
              <div>{selected && <p className="muted">{selected.name}</p>}<h1>{taskId ? "Task detail" : views[view]}</h1></div>
            </header>
            {error && <p role="alert" className="error">{error}</p>}
            {!selected && view !== "organizations" && <section className="panel">
              <h2>Select a workspace</h2>
              <p>Choose an organization from the sidebar or <Link href="/organizations">create one</Link>.</p>
            </section>}
            {view === "organizations" && <section className="panel">
            <h2>Organizations</h2>
            <div className="actions">
              {organizations.map((org) => (
                <button key={org.id} disabled={busy} aria-pressed={selected?.id === org.id}
                  onClick={() => openOrganization(org)}>{org.name}</button>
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
                openOrganization(org);
                router.push("/dashboard");
              });
            }}>
              <label>Organization name<input name="name" required maxLength={120} /></label>
              <button disabled={busy}>Create organization</button>
            </form>
          </section>}
          {selected && view === "dashboard" && <JiraDashboard key={selected.id}
            orgPath={orgPath} authorization={authorization}
            onFilter={status => router.push("/tasks?" + new URLSearchParams({ mode: "JIRA", status }))} />}
          {selected && view === "jira" && <section className="panel"><JiraSettings key={selected.id}
            orgPath={orgPath} authorization={authorization} canManage={canManage} /></section>}
          {selected && view === "standards" && <EngineeringStandards key={selected.id}
            endpoint={orgPath + "/engineering-standards"} repositoriesEndpoint={orgPath + "/repositories"}
            authorization={authorization} canManage={canManage} />}
          {selected && view === "members" && canManage && <section className="panel"><OrganizationMembers
            key={selected.id} path={orgPath + "/members"} authorization={authorization} /></section>}
          {selected && view === "audit" && selected.permissions.includes("AUDIT") && <section className="panel">
            <OrganizationAudit key={selected.id} path={orgPath + "/audit"} authorization={authorization} />
          </section>}
          {selected && section && <ConfigurationPanel key={selected.id + "/" + section} section={section}
            orgPath={orgPath} authorization={authorization} canManage={canManage} busy={busy}
            perform={perform} setError={setError} />}
            {selected && view === "tasks" && <TaskWorkspace key={selected.id + "/" + (taskId ?? "")}
              organizationId={selected.id} permissions={selected.permissions} orgPath={orgPath}
              authorization={authorization} taskId={taskId} busy={busy} setError={setError} perform={perform} />}
          </div>
        </>
      )}
    </main>
  );
}
