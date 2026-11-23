"use client";

import Link from "next/link";
import { useState } from "react";
import { ThemeSwitch } from "./theme-switch";
import { workspaceViews, type WorkspaceView } from "./workspace-navigation";

export function WorkspaceSidebar({ organizations, selectedId, navigation, view, busy, onSelect, onSignOut }: {
  organizations: { id: string; name: string }[];
  selectedId?: string;
  navigation: WorkspaceView[];
  view: WorkspaceView;
  busy: boolean;
  onSelect: (id: string) => void;
  onSignOut: () => void;
}) {
  const [expanded, setExpanded] = useState(false);

  return <aside className="sidebar">
    <div className="sidebar-header">
      <Link href="/dashboard" className="brand" onClick={() => setExpanded(false)}>AgentControl</Link>
      <button type="button" className="sidebar-toggle" aria-controls="workspace-navigation"
        aria-expanded={expanded} onClick={() => setExpanded(current => !current)}>Menu</button>
    </div>
    <div className="sidebar-body" id="workspace-navigation" data-expanded={expanded}>
      <label>Workspace
        <select value={selectedId ?? ""} disabled={busy} onChange={event => onSelect(event.target.value)}>
          <option value="" disabled>Select organization</option>
          {organizations.map(org => <option key={org.id} value={org.id}>{org.name}</option>)}
        </select>
      </label>
      <nav aria-label="Workspace navigation">
        {navigation.map(entry => <Link key={entry} href={"/" + entry}
          onClick={() => setExpanded(false)} aria-current={view === entry ? "page" : undefined}>
          {workspaceViews[entry]}
        </Link>)}
      </nav>
      <div className="sidebar-footer">
        <ThemeSwitch />
        <button type="button" className="sign-out" onClick={onSignOut}>Sign out</button>
      </div>
    </div>
  </aside>;
}
