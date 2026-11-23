"use client";

import { useState } from "react";
import { request } from "./api";

type Criterion = { id: string; text: string; status: "NOT_VERIFIED" | "PASS" | "FAIL" };
type Evidence = { criterion_number: number; result: "PASS" | "FAIL"; evidence: string; reviewed_by: string };

export function AcceptanceEvidence({ criteria, endpoint, authorization, artifactSha256, canReview }: {
  criteria: Criterion[];
  endpoint: string;
  authorization: string;
  artifactSha256: string | null;
  canReview: boolean;
}) {
  const [records, setRecords] = useState<Evidence[]>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  async function update(action?: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      if (action) await action();
      setRecords(await request<Evidence[]>(endpoint, authorization));
    } catch (failure) {
      setError(String(failure));
    } finally {
      setBusy(false);
    }
  }
  return <details onToggle={(event) => {
    if (event.currentTarget.open && artifactSha256) void update();
  }}>
    <summary>Acceptance criteria</summary>
    {error && <p role="alert">{error}</p>}
    <ul>{criteria.map((criterion, index) => {
      const evidence = records?.find(({ criterion_number }) => criterion_number === index + 1);
      return <li key={criterion.id}>
        <strong>{criterion.id}</strong> {criterion.text} · {evidence?.result ??
          (criterion.status === "NOT_VERIFIED" ? "Not verified" : criterion.status)}
        {evidence && <p>{evidence.evidence} · {evidence.reviewed_by}</p>}
        {canReview && artifactSha256 && <form onSubmit={(event) => {
          event.preventDefault();
          const values = new FormData(event.currentTarget);
          void update(() => request<void>(endpoint + "/" + (index + 1), authorization, {
            method: "PUT", body: JSON.stringify({
              artifactSha256, result: values.get("result"), evidence: values.get("evidence"),
            }),
          }));
        }}>
          <label>Result <select name="result"><option>PASS</option><option>FAIL</option></select></label>
          <label>Evidence <input name="evidence" required maxLength={1000} /></label>
          <button disabled={busy}>Save evidence</button>
        </form>}
      </li>;
    })}</ul>
  </details>;
}
