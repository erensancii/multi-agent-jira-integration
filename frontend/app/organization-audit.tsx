"use client";

import { useEffect, useState } from "react";
import { request } from "./api";

type AuditEvent = {
  actor: string;
  event_type: string;
  target_id: string;
  outcome: string;
  occurred_at: string;
};

export function OrganizationAudit({ path, authorization }: { path: string; authorization: string }) {
  const [events, setEvents] = useState<AuditEvent[]>();
  const [filter, setFilter] = useState("");
  const [error, setError] = useState("");
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(true);

  useEffect(() => {
    let active = true;
    request<AuditEvent[]>(path, authorization).then((results) => {
      if (active) setEvents(results);
    }).catch((failure: Error) => {
      if (active) setError(failure.message);
    }).finally(() => {
      if (active) setBusy(false);
    });
    return () => { active = false; };
  }, [path, authorization, revision]);

  const types = [...new Set(events?.map(({ event_type }) => event_type))].sort();
  const visible = events?.filter(({ event_type }) => !filter || event_type === filter);

  return <section className="entry jira-settings" aria-label="Organization audit log" aria-busy={busy}>
    {error && <p className="error" role="alert">{error}</p>}
    <div className="actions">
      <button disabled={busy} onClick={() => {
        setError("");
        setBusy(true);
        setRevision((previous) => previous + 1);
      }}>Refresh audit log</button>
      <label>Event type<select value={filter} onChange={(event) => setFilter(event.currentTarget.value)}>
        <option value="">All events</option>
        {types.map((type) => <option key={type} value={type}>{type.replaceAll("_", " ")}</option>)}
      </select></label>
    </div>
    {visible?.length === 0 && <p className="muted">No audit events match this filter.</p>}
    {visible?.map((event, index) => <article className="entry"
      key={[event.occurred_at, event.target_id, event.event_type, index].join(":")}>
      <div>
        <strong>{event.event_type.replaceAll("_", " ")}</strong>
        <p>{event.actor} · {event.outcome}</p>
        <code>{event.target_id}</code>
      </div>
      <time dateTime={event.occurred_at}>{new Date(event.occurred_at).toLocaleString()}</time>
    </article>)}
  </section>;
}
