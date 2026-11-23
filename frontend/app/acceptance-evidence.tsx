"use client";

import { useState } from "react";
import { request } from "./api";

export type Criterion = { id: string; text: string; status: "NOT_VERIFIED" | "PASS" | "FAIL" };
type Evidence = { criterion_number: number; result: Criterion["status"]; evidence: string; reviewed_by: string };

export function AcceptanceEvidence({ criteria, endpoint, authorization, artifactSha256, canReview, codeProposal = false }: {
  criteria: Criterion[];
  endpoint: string;
  authorization: string;
  artifactSha256: string | null;
  canReview: boolean;
  codeProposal?: boolean;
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
    <summary>{codeProposal ? "Code proposal acceptance criteria" : "Acceptance criteria"}</summary>
    {error && <p role="alert">{error}</p>}
    <ul>{criteria.map((criterion, index) => {
      const evidence = records?.find(({ criterion_number }) => criterion_number === index + 1);
      return <li key={criterion.id}>
        <strong>{criterion.id}</strong> {criterion.text} · {evidence?.result ??
          (codeProposal || criterion.status === "NOT_VERIFIED" ? "Not verified" : criterion.status)}
        {evidence && <p>{evidence.evidence} · {evidence.reviewed_by}</p>}
        {canReview && artifactSha256 && <form onSubmit={(event) => {
          event.preventDefault();
          const values = new FormData(event.currentTarget);
          void update(() => request<void>(endpoint + "/" + (index + 1), authorization, {
            method: "PUT", body: JSON.stringify({
              [codeProposal ? "replacementSha256" : "artifactSha256"]: artifactSha256,
              result: values.get("result"), evidence: values.get("evidence"),
            }),
          }));
        }}>
          <label>Result <select name="result" defaultValue={codeProposal ? "NOT_VERIFIED" : "PASS"}><option>PASS</option><option>FAIL</option>{codeProposal && <option value="NOT_VERIFIED">Not verified</option>}</select></label>
          <label>Evidence <input name="evidence" required maxLength={1000} /></label>
          <button disabled={busy}>Save evidence</button>
        </form>}
      </li>;
    })}</ul>
  </details>;
}
