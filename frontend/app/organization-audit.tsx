"use client";

import { useEffect, useState } from "react";
import { request } from "./api";

type AuditEvent = {
  eventKey: string;
  actor: string;
  eventType: string;
  targetId: string;
  outcome: string;
  occurredAt: string;
};

type AuditPage = { events: AuditEvent[]; nextCursor: string | null };

export function OrganizationAudit({ path, authorization }: { path: string; authorization: string }) {
  const [events, setEvents] = useState<AuditEvent[]>();
  const [nextCursor, setNextCursor] = useState<string | null>(null);
  const [query, setQuery] = useState({ eventType: "", eventActor: "", cursor: "" });
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(true);

  useEffect(() => {
    const controller = new AbortController();
    const params = new URLSearchParams();
    if (query.eventType) params.set("eventType", query.eventType);
    if (query.eventActor) params.set("eventActor", query.eventActor);
    if (query.cursor) params.set("cursor", query.cursor);

    request<AuditPage>(path + "/page?" + params, authorization, { signal: controller.signal }).then((page) => {
      if (controller.signal.aborted) return;
      setEvents((previous) => query.cursor ? [...(previous ?? []), ...page.events] : page.events);
      setNextCursor(page.nextCursor);
    }).catch((failure: Error) => {
      if (!controller.signal.aborted) setError(failure.message);
    }).finally(() => {
      if (!controller.signal.aborted) setBusy(false);
    });
    return () => controller.abort();
  }, [path, authorization, query]);

  function load(page: typeof query) {
    setError("");
    setBusy(true);
    if (!page.cursor) {
      setEvents(undefined);
      setNextCursor(null);
    }
    setQuery(page);
  }

  return <section className="entry jira-settings" aria-label="Organization audit log" aria-busy={busy}>
    <form onSubmit={(event) => {
      event.preventDefault();
      const fields = new FormData(event.currentTarget);
      load({
        eventType: String(fields.get("eventType") ?? "").trim().toUpperCase(),
        eventActor: String(fields.get("eventActor") ?? "").trim(),
        cursor: "",
      });
    }}>
      <label>Event type
        <input name="eventType" list="audit-event-types" maxLength={64} placeholder="MEMBER_CREATED" />
        <datalist id="audit-event-types">
          <option value="CODE_PUBLICATION_RESERVED" />
          <option value="CODE_PUBLICATION_PROGRESS" />
          <option value="CODE_PUBLICATION_RECONCILED" />
          <option value="JIRA_COMMENT_REQUESTED" />
          <option value="JIRA_COMMENT_RESULT" />
          <option value="JIRA_COMMENT_VERIFIED" />
        </datalist>
      </label>
      <label>Actor
        <input name="eventActor" maxLength={120} placeholder="operator" />
      </label>
      <div className="actions">
        <button disabled={busy}>Apply filters</button>
        <button type="button" disabled={busy} onClick={() => load({ ...query, cursor: "" })}>Refresh audit log</button>
      </div>
    </form>
    {error && <p className="error" role="alert">{error}</p>}
    {events?.length === 0 && <p className="muted">No audit events match this filter.</p>}
    {events?.map((event) => <article className="entry" key={event.eventKey}>
      <div>
        <strong>{event.eventType.replaceAll("_", " ")}</strong>
        <p>{event.actor} · {event.outcome}</p>
        <code>{event.targetId}</code>
      </div>
      <time dateTime={event.occurredAt}>{new Date(event.occurredAt).toLocaleString()}</time>
    </article>)}
    {nextCursor && <button disabled={busy} onClick={() => load({ ...query, cursor: nextCursor })}>
      Load older events
    </button>}
  </section>;
}
