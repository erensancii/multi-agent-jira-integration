"use client";

import { useEffect, useState } from "react";
import { request } from "./api";

type Snapshot = { id: string; repository_name: string; branch: string; commit_sha: string; captured_at: string };
type Source = Snapshot & { content: string };
type JiraDelivery = { status: string; policy_version?: number | null; provider_comment_id?: string | null };
type Proposal = { id: string; model: string; sha256: string; created_at: string; revises_proposal_id: string | null };
type ProposalContent = Proposal & { content: string };
type Review = {
  id: string;
  base_commit_sha: string;
  proposal_sha256: string;
  policy_version: number;
  status: "PENDING" | "APPROVED" | "REJECTED";
  expired: boolean;
  policy_current: boolean;
  reviewer_eligible: boolean;
  revision_note: string | null;
  automated_checks_at: string | null;
  automated_checks_version: number | null;
  automated_checks_current: boolean;
  expires_at: string;
};
type Publication = {
  status: string; branch?: string; commit_sha?: string; pull_request?: string;
  remote_state?: string; remote_head_sha?: string; remote_checked_at?: string;
  reconcile_eligible?: boolean;
};
type GitHubSettings = { snapshots: Snapshot[]; modelEnabled: boolean; publicationEnabled: boolean };

export function GitHubWorkflow({ path, authorization, permissions }: {
  path: string;
  authorization: string;
  permissions: string[];
}) {
  const canPropose = permissions.includes("PROPOSE");
  const canReview = permissions.includes("REVIEW");
  const canPublish = permissions.includes("PUBLISH");
  const canWriteBack = permissions.includes("WRITEBACK");
  const [settings, setSettings] = useState<GitHubSettings>();
  const [source, setSource] = useState<Source>();
  const [proposals, setProposals] = useState<Proposal[]>([]);
  const [detail, setDetail] = useState<{ proposal: ProposalContent; reviews: Review[]; publication: Publication }>();
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState("");
  const [revisionNote, setRevisionNote] = useState<{ reviewId: string; text: string }>();
  const [jiraDelivery, setJiraDelivery] = useState<JiraDelivery & { path: string }>();

  useEffect(() => {
    let active = true;
    request<GitHubSettings>(path, authorization).then(
      (result) => { if (active) setSettings(result); },
      (failure: Error) => { if (active) setError(failure.message); },
    ).finally(() => { if (active) setBusy(false); });
    return () => { active = false; };
  }, [path, authorization]);

  async function action(run: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await run();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "GitHub workflow request failed.");
    } finally {
      setBusy(false);
    }
  }

  async function openSource(id: string) {
    const sourcePath = path + "/" + id;
    const [pinned, saved] = await Promise.all([
      request<Source>(sourcePath, authorization),
      request<Proposal[]>(sourcePath + "/proposals", authorization),
    ]);
    setSource(pinned);
    setProposals(saved);
    setDetail(undefined);
  }

  function proposalsPath(pinned: Source) {
    return path + "/" + pinned.id + "/proposals";
  }

  async function openProposal(proposalsUrl: string, id: string) {
    const proposalPath = proposalsUrl + "/" + id;
    const [proposal, reviews, publication] = await Promise.all([
      request<ProposalContent>(proposalPath, authorization),
      request<Review[]>(proposalPath + "/reviews", authorization),
      request<Publication>(proposalPath + "/publication", authorization),
    ]);
    setDetail({ proposal, reviews, publication });
  }

  const selectedProposalsPath = source ? proposalsPath(source) : "";
  const selectedProposalPath = detail ? selectedProposalsPath + "/" + detail.proposal.id : "";
  const jiraPath = canWriteBack && detail?.publication.status === "POSTED" && detail
    ? path.replace(/\/github-source$/, "/jira-comment") + "?proposalId=" + detail.proposal.id
    : "";
  useEffect(() => {
    if (!jiraPath) return;
    let active = true;
    request<JiraDelivery>(jiraPath, authorization).then((result) => {
      if (active) setJiraDelivery({ ...result, path: jiraPath });
    }).catch(() => {
      // Jira writeback is optional for published proposals.
    });
    return () => { active = false; };
  }, [jiraPath, authorization]);
  const jiraStatus = jiraDelivery?.path === jiraPath ? jiraDelivery.status : undefined;
  const activeReview = detail?.reviews.find((review) => !review.expired && review.policy_current && review.reviewer_eligible &&
    review.base_commit_sha === source?.commit_sha && review.proposal_sha256 === detail.proposal.sha256 &&
    (review.status === "PENDING" || review.status === "APPROVED"));

  const previousProposalId = detail?.proposal.revises_proposal_id;
  const requiresRevision = detail?.reviews.some((review) => review.revision_note);
  const existingRevision = proposals.find((proposal) => proposal.revises_proposal_id === detail?.proposal.id);
  const reviewStatus = requiresRevision ? "Changes requested"
    : !activeReview ? "Awaiting review request"
    : activeReview.status === "PENDING" ? "Awaiting reviewer decision"
    : !activeReview.automated_checks_current ? "Automated checks required"
    : settings?.publicationEnabled ? "Approved for publication" : "Approved. GitHub publication is disabled.";

  function decide(review: Review, decision: "APPROVED" | "REJECTED", note?: string) {
    if (!source || !detail) return;
    void action(async () => {
      await request(selectedProposalPath + "/reviews/" + review.id + "/decision", authorization, {
        method: "POST",
        body: JSON.stringify({ baseCommitSha: source.commit_sha, proposalSha256: detail.proposal.sha256, decision, revisionNote: note }),
      });
      await openProposal(selectedProposalsPath, detail.proposal.id);
    });
  }

  return <section className="entry jira-settings" aria-label="GitHub documentation workflow" aria-busy={busy}>
    {error && <p className="error" role="alert">{error}</p>}
    {settings && <>
      {canPropose && <button disabled={busy} onClick={() => action(async () => {
        const captured = await request<Snapshot>(path, authorization, { method: "POST" });
        setSettings(await request<GitHubSettings>(path, authorization));
        await openSource(captured.id);
      })}>Capture current README</button>}
      {settings.snapshots.length > 0 && <label>Source snapshot
        <select value={source?.id ?? ""} disabled={busy} onChange={(event) => {
          const id = event.currentTarget.value;
          void action(() => openSource(id));
        }}>
          <option value="" disabled>Select a commit</option>
          {settings.snapshots.map((snapshot) => <option key={snapshot.id} value={snapshot.id}>
            {snapshot.commit_sha.slice(0, 12)} · {new Date(snapshot.captured_at).toLocaleString()}
          </option>)}
        </select>
      </label>}
    </>}
    {source && <>
      <p>{source.repository_name} · {source.branch}</p>
      <p>Source commit <code>{source.commit_sha}</code></p>
      <details><summary>Original README</summary><pre>{source.content}</pre></details>
      {canPropose && settings?.modelEnabled && <button disabled={busy} onClick={() => action(async () => {
        const generated = await request<Proposal>(selectedProposalsPath, authorization, { method: "POST" });
        setProposals(await request<Proposal[]>(selectedProposalsPath, authorization));
        await openProposal(selectedProposalsPath, generated.id);
      })}>Generate documentation proposal</button>}
      {proposals.length > 0 && <label>Proposal
        <select value={detail?.proposal.id ?? ""} disabled={busy} onChange={(event) => {
          const id = event.currentTarget.value;
          void action(() => openProposal(selectedProposalsPath, id));
        }}>
          <option value="" disabled>Select a proposal</option>
          {proposals.map((proposal) => <option key={proposal.id} value={proposal.id}>
            {proposal.model} · {proposal.sha256.slice(0, 12)}
          </option>)}
        </select>
      </label>}
    </>}
    {detail && <>
      {detail.publication.status === "NOT_STARTED" && <p role="status">{reviewStatus}</p>}
      <p>Proposal SHA-256 <code>{detail.proposal.sha256}</code></p>
      {previousProposalId && <button disabled={busy}
        onClick={() => action(() => openProposal(selectedProposalsPath, previousProposalId))}>
        View previous proposal
      </button>}
      <details open><summary>Proposed README</summary><pre>{detail.proposal.content}</pre></details>
      {detail.reviews.map((review) => <p key={review.id}>
        {review.revision_note ? "Changes requested" : review.status}{review.expired && " · Expired"} · Policy v{review.policy_version}
        {review.automated_checks_at && <> | Automated checks v{review.automated_checks_version} at {new Date(review.automated_checks_at).toLocaleString()}</>}
        {!review.automated_checks_current && " | Automated checks required"}
        {review.revision_note && <> | {review.revision_note}</>}
        {!review.policy_current && " · Superseded policy"}
        {!review.reviewer_eligible && " · A different reviewer is required"}
        {" · "}{new Date(review.expires_at).toLocaleString()}
      </p>)}
      <div className="actions">
        <button disabled={busy} onClick={() => action(() => openProposal(selectedProposalsPath, detail.proposal.id))}>
          Refresh review and publication
        </button>
        {canPropose && !requiresRevision && !activeReview?.automated_checks_current && detail.publication.status === "NOT_STARTED" &&
          <button disabled={busy} onClick={() => action(async () => {
            await request(selectedProposalPath + "/reviews", authorization, { method: "POST" });
            await openProposal(selectedProposalsPath, detail.proposal.id);
          })}>{activeReview ? "Run automated checks" : "Request publication review"}</button>}
        {canReview && activeReview?.status === "PENDING" && <>
          <button disabled={busy} onClick={() => decide(activeReview, "APPROVED")}>Approve proposal</button>
          <button disabled={busy} onClick={() => decide(activeReview, "REJECTED")}>Reject proposal</button>
          <label>Revision feedback
            <textarea maxLength={500} disabled={busy}
              value={revisionNote?.reviewId === activeReview.id ? revisionNote.text : ""}
              onChange={(event) => setRevisionNote({ reviewId: activeReview.id, text: event.currentTarget.value })} />
          </label>
          <button disabled={busy || revisionNote?.reviewId !== activeReview.id || !revisionNote.text.trim()}
            onClick={() => decide(activeReview, "REJECTED", revisionNote?.text.trim())}>Request changes</button>
        </>}
        {requiresRevision && existingRevision && <button disabled={busy}
          onClick={() => action(() => openProposal(selectedProposalsPath, existingRevision.id))}>
          View revised proposal
        </button>}
        {canPropose && requiresRevision && settings?.modelEnabled &&
          <button disabled={busy} onClick={() => action(async () => {
            const generated = await request<Proposal>(selectedProposalsPath + "?revise=" + detail.proposal.id,
              authorization, { method: "POST" });
            setProposals(await request<Proposal[]>(selectedProposalsPath, authorization));
            await openProposal(selectedProposalsPath, generated.id);
          })}>Generate revised proposal</button>}
        {canPublish && settings?.publicationEnabled && activeReview?.status === "APPROVED" && activeReview.automated_checks_current &&
          detail.publication.status === "NOT_STARTED" &&
          <button disabled={busy} className="primary" onClick={() => action(async () => {
            const publication = await request<Publication>(
              selectedProposalPath + "/reviews/" + activeReview.id + "/publish", authorization, { method: "POST" });
            setDetail({ ...detail, publication });
          })}>Publish GitHub draft PR</button>}
      </div>
      {detail.publication.status !== "NOT_STARTED" && <p role="status">
        Publication {detail.publication.status}
        {detail.publication.branch && <> · <code>{detail.publication.branch}</code></>}
      </p>}
      {canPublish && detail.publication.reconcile_eligible &&
        <button disabled={busy} onClick={() => action(async () => {
          const publication = await request<Publication>(selectedProposalPath + "/publication/reconcile",
            authorization, { method: "POST" });
          setDetail({ ...detail, publication });
        })}>Reconcile GitHub publication</button>}
      {detail.publication.status === "POSTED" && <>
        <button disabled={busy} onClick={() => action(async () => {
          const publication = await request<Publication>(selectedProposalPath + "/publication/refresh",
            authorization, { method: "POST" });
          setDetail({ ...detail, publication });
        })}>Check GitHub PR status</button>
        {detail.publication.remote_state && <p role="status">
          GitHub status {detail.publication.remote_state}
          {detail.publication.remote_head_sha && <> · <code>{detail.publication.remote_head_sha}</code></>}
          {detail.publication.remote_checked_at && <> · {new Date(detail.publication.remote_checked_at).toLocaleString()}</>}
        </p>}
      </>}
      {detail.publication.pull_request?.startsWith("https://github.com/") &&
        <a href={detail.publication.pull_request} target="_blank" rel="noreferrer">Open draft pull request</a>}
      {jiraStatus === "NOT_STARTED" && <button disabled={busy} onClick={() => action(async () => {
        const delivery = await request<JiraDelivery>(jiraPath, authorization, { method: "POST" });
        setJiraDelivery({ ...delivery, path: jiraPath });
      })}>Post draft PR link to Jira</button>}
      {(jiraStatus === "SENDING" || jiraStatus === "UNCERTAIN") && <button disabled={busy}
        onClick={() => action(async () => {
          const delivery = await request<JiraDelivery>(jiraPath, authorization);
          setJiraDelivery({ ...delivery, path: jiraPath });
        })}>Refresh Jira delivery status</button>}
      {jiraStatus === "UNCERTAIN" && <p>The comment may already be present in Jira. Check the issue before taking further action.</p>}
      {jiraStatus && jiraStatus !== "NOT_STARTED" && <p role="status">
        Jira comment {jiraStatus}
        {jiraDelivery?.policy_version && " · Policy v" + jiraDelivery.policy_version}
        {jiraDelivery?.provider_comment_id && <> · Comment <code>{jiraDelivery.provider_comment_id}</code></>}
      </p>}
    </>}
  </section>;
}
