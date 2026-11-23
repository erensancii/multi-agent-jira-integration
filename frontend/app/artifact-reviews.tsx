"use client";

import { useEffect, useState } from "react";
import { request } from "./api";

type Review = { id: string; artifact_sha256: string; status: string; expires_at: string; decided_by: string | null };

type MockPublication = {
  status: "NOT_STARTED" | "PREVIEW" | "SIMULATED";
  preview_id?: string;
  local_commit_sha?: string;
  commit_policy_version?: number | null;
  simulation_policy_version?: number | null;
  acceptance_policy_version?: number | null;
  simulated_branch?: string;
  simulated_pull_request_id?: string;
  simulated_jira_update?: boolean;
};

export function ArtifactReviews({ path, authorization, canRequest, canDecide, canPublish }: {
  path: string;
  authorization: string;
  canRequest: boolean;
  canDecide: boolean;
  canPublish: boolean;
}) {
  const [reviews, setReviews] = useState<Review[]>();
  const [publication, setPublication] = useState<MockPublication>();
  const publicationPath = path.replace(/\/reviews$/, "/mock-publication");
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    Promise.all([request<Review[]>(path, authorization), request<MockPublication>(publicationPath, authorization)])
      .then(([items, result]) => {
        if (active) {
          setReviews(items);
          setPublication(result);
        }
      }).catch((failure: Error) => {
        if (active) setError(failure.message);
      });
    return () => { active = false; };
  }, [path, authorization, publicationPath]);

  async function submit(review?: Review, decision?: "APPROVED" | "REJECTED") {
    setBusy(true);
    setError("");
    try {
      await request(review ? path + "/" + review.id + "/decision" : path, authorization, {
        method: "POST",
        body: review ? JSON.stringify({ artifactSha256: review.artifact_sha256, decision }) : undefined,
      });
      setReviews(await request<Review[]>(path, authorization));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Artifact review failed.");
    } finally {
      setBusy(false);
    }
  }

  async function simulate(suffix: string) {
    setBusy(true);
    setError("");
    try {
      setPublication(await request<MockPublication>(publicationPath + suffix, authorization, { method: "POST" }));
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Mock publication failed.");
    } finally {
      setBusy(false);
    }
  }

  async function downloadPatch() {
    setError("");
    try {
      const response = await fetch(publicationPath + "/patch", {
        cache: "no-store",
        headers: { Authorization: authorization, "X-AgentControl": "1" },
      });
      if (!response.ok) throw new Error("Mock Git patch could not be downloaded.");
      const href = URL.createObjectURL(await response.blob());
      const link = document.createElement("a");
      link.href = href;
      link.download = "agentcontrol-fixture.patch";
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(href), 1000);
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Mock Git patch could not be downloaded.");
    }
  }

  const approval = reviews?.find((review) => review.status === "APPROVED" && Date.parse(review.expires_at) > Date.now());

  return <section className="jira-settings entry" aria-label="Mock artifact review" aria-busy={busy}>
    {error && <p className="error" role="alert">{error}</p>}
    {reviews?.length === 0 && <p className="muted">No artifact reviews yet.</p>}
    {canRequest && reviews && !reviews.some(({ status }) => status === "PENDING") &&
      <button disabled={busy} onClick={() => submit()}>Request review</button>}
    {canRequest && publication && !publication.local_commit_sha &&
      <button disabled={busy} onClick={() => simulate("/preview")}>Create mock commit preview</button>}
    {publication?.local_commit_sha && <>
      <p>Local fixture commit <code>{publication.local_commit_sha}</code></p>
      {publication.commit_policy_version && <p>Commit policy revision {publication.commit_policy_version}</p>}
      <button disabled={busy} onClick={downloadPatch}>Download Git patch</button>
    </>}
    {canPublish && publication?.status === "PREVIEW" && publication.local_commit_sha && approval &&
      <button disabled={busy} onClick={() => simulate("/reviews/" + approval.id + "/simulate")}>
        Simulate branch, PR and Jira result
      </button>}
    {publication?.status === "SIMULATED" && <div role="status">
      <p>Mock publication completed</p>
      <p>Simulated branch <code>{publication.simulated_branch}</code></p>
      {publication.simulation_policy_version && <p>Simulation policy revision {publication.simulation_policy_version}</p>}
      {publication.acceptance_policy_version && <p>Acceptance evidence policy revision {publication.acceptance_policy_version}</p>}
      <p>Simulated pull request <code>{publication.simulated_pull_request_id}</code></p>
      {publication.simulated_jira_update && <p>Jira update simulated</p>}
    </div>}
    {reviews?.map((review) => <article className="entry" key={review.id}>
      <div>
        <strong>{review.status}</strong>
        {review.decided_by && <p>Reviewed by {review.decided_by}</p>}
        {review.status === "PENDING" && <p>Expires {new Date(review.expires_at).toLocaleString()}</p>}
      </div>
      {canDecide && review.status === "PENDING" && <div className="actions">
        <button disabled={busy} onClick={() => submit(review, "APPROVED")}>Approve</button>
        <button disabled={busy} onClick={() => submit(review, "REJECTED")}>Reject</button>
      </div>}
    </article>)}
  </section>;
}
