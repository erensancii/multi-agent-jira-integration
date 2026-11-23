"use client";

import { useState } from "react";
import { request } from "./api";
import { AcceptanceEvidence, type Criterion } from "./acceptance-evidence";

type Source = { id: string; file_path: string; commit_sha: string };
type Settings = {
  automaticJob: { provider?: string; status: string; snapshot_id?: string; proposal_id?: string;
    attempt_count?: number; max_attempts?: number; failure_reason?: string; model_request_reserved?: boolean | null;
    started_at?: string | null; finished_at?: string | null; retry_available_at?: string | null; retry_eligible?: boolean };
  snapshots: Source[]; configuredSourcePath?: string; captureEnabled: boolean; claudeEnabled: boolean; checkoutEnabled: boolean;
  proposalTestsEnabled: boolean;
  proposalTestsAllowed: boolean;
  openAiEnabled: boolean;
  deepSeekEnabled: boolean;
  geminiEnabled: boolean;
  openAiQuota: { limit: number; remaining: number };
  deepSeekQuota: { limit: number; remaining: number };
  geminiQuota: { limit: number; remaining: number };
  codePublicationAllowed: boolean;
  codeCommitAllowed: boolean;
  codePublicationObservationAllowed: boolean;
  codeWritebackAllowed: boolean;
  claudeQuota: { limit: number; remaining: number };
  claudeUsage: { measured_requests: number; input_tokens: number; output_tokens: number };
};
type Proposal = { id: string; provider: string; model: string; replacement_sha256: string };
type ProposalDetail = {
  id: string; path: string; commitSha: string; replacement: string; replacementSha256: string;
  changed: boolean; syntax?: SyntaxResult | null; reviewDecision?: "APPROVED" | "REJECTED" | null;
  checkoutCheck?: CheckoutCheck | null;
  mavenTest?: MavenTest | null;
  reviewedBy?: string | null;
  patch: string;
};
type CheckoutCheck = { proposalId: string; commitSha: string; replacementSha256: string; checkedAt: string; checkedBy: string };
type PublicationReadiness = {
  proposalId: string; replacementSha256: string; currentCommitSha: string;
  changed: boolean; approved: boolean; mavenPassed: boolean; baseCurrent: boolean;
  acceptance?: { required: boolean; expected: number; passed: number };
};
type JiraDelivery = {
  status: string;
  provider_comment_id?: string | null;
  published_commit_sha?: string | null;
  checks_state?: string | null;
  checks_at?: string | null;
};
type Publication = {
  mode: "DRAFT_PR" | "COMMIT_ONLY";
  status: "PREPARING" | "COMMIT_CREATED" | "BRANCH_CREATED" | "POSTED" | "STALE_BASE" | "UNCERTAIN" | null;
  commit_sha: string | null;
  pull_request: string | null;
  checks_state: string | null;
  checks_checked_at: string | null;
  remote_state: string | null;
  remote_head_sha: string | null;
  remote_checked_at: string | null;
};
const publicationStatus: Record<NonNullable<Publication["status"]>, string> = {
  PREPARING: "Preparing",
  COMMIT_CREATED: "Commit created",
  BRANCH_CREATED: "Branch created",
  POSTED: "Draft PR created",
  STALE_BASE: "Base commit has changed",
  UNCERTAIN: "GitHub result needs verification",
};
type MavenTest = {
  proposalId: string; commitSha: string | null; replacementSha256: string; testedAt: string; testedBy: string;
  status: "PASSED" | "FAILED" | "TIMED_OUT" | "UNAVAILABLE";
};
const mavenStatus: Record<MavenTest["status"], string> = {
  PASSED: "Passed", FAILED: "Failed", TIMED_OUT: "Timed out", UNAVAILABLE: "Runner unavailable",
};
type SyntaxResult = {
  proposalId: string;
  replacementSha256: string;
  checkedAt: string;
  result: { status: "PASS" | "FAIL"; errors: { line: number; column: number; code: string }[] };
};

export function CodeProposals({ path, authorization, canPropose, canReview, canPublish, canWriteBack, taskCancelled, criteria }: {
  path: string; authorization: string; canPropose: boolean; canReview: boolean; canPublish: boolean; canWriteBack: boolean;
  taskCancelled: boolean;
  criteria: Criterion[];
}) {
  const [settings, setSettings] = useState<Settings>();
  const [selection, setSelection] = useState<{ id: string; proposals: Proposal[] }>();
  const [detail, setDetail] = useState<ProposalDetail>();
  const [syntax, setSyntax] = useState<SyntaxResult>();
  const [readiness, setReadiness] = useState<PublicationReadiness>();
  const [publication, setPublication] = useState<{ proposalId: string; result: Publication }>();
  const [jiraCommentId, setJiraCommentId] = useState("");
  const [jiraDelivery, setJiraDelivery] = useState<JiraDelivery & { proposalId: string }>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function perform(action: () => Promise<void>) {
    setBusy(true);
    setError("");
    try {
      await action();
    } catch (failure) {
      setError(failure instanceof Error ? failure.message : "Code workflow request failed.");
    } finally {
      setBusy(false);
    }
  }

  async function select(id: string) {
    const proposals = await request<Proposal[]>(path + "/" + id + "/proposal", authorization);
    setSelection({ id, proposals });
    setDetail(undefined);
    setSyntax(undefined);
    setReadiness(undefined);
    setPublication(undefined);
  }

  async function loadPublication(snapshotId: string, proposalId: string, init?: RequestInit, suffix = "") {
    const result = await request<Publication>(
      path + "/" + snapshotId + "/proposal/" + proposalId + "/publication" + suffix, authorization, init);
    setPublication({ proposalId, result });
  }

  const currentPublication = publication?.proposalId === detail?.id ? publication?.result : undefined;
  const currentDelivery = jiraDelivery?.proposalId === detail?.id ? jiraDelivery : undefined;
  const automaticJob = settings?.automaticJob;
  const selectedPathCurrent = settings?.configuredSourcePath === undefined ||
    settings.snapshots.find(source => source.id === selection?.id)?.file_path === settings.configuredSourcePath;
  const proposalPathCurrent = settings?.configuredSourcePath === undefined ||
    detail?.path === settings.configuredSourcePath;

  async function loadJiraDelivery(proposalId: string, init?: RequestInit, commentId?: string) {
    const params = new URLSearchParams({ proposalId });
    if (commentId) params.set("commentId", commentId);
    const jiraPath = path.replace(/\/github-code-source$/, "/jira-comment") +
      (commentId ? "/verify?" : "?") + params.toString();
    const result = await request<JiraDelivery>(jiraPath, authorization, init);
    setJiraDelivery({ ...result, proposalId });
  }

  return <details className="jira-settings entry" onToggle={(event) => {
    if (event.currentTarget.open) void perform(async () =>
      setSettings(await request<Settings>(path + "/snapshots", authorization)));
  }}>
    <summary>GitHub code proposals</summary>
    {error && <p role="alert" className="error">{error}</p>}
    {busy && <p role="status">Working…</p>}
    {automaticJob && automaticJob.status !== "NOT_QUEUED" && <p role="status">
      Automatic proposal · {automaticJob.provider} · {automaticJob.status}
      {automaticJob.attempt_count ? " · " + automaticJob.attempt_count + " of " + (automaticJob.max_attempts ?? 3) + " attempts used" : ""}
    </p>}
    {automaticJob?.retry_available_at && <p>
      Retry eligible from {new Date(automaticJob.retry_available_at).toLocaleString()}
    </p>}
    {automaticJob?.started_at && <p>
      Started {new Date(automaticJob.started_at).toLocaleString()}
      {automaticJob.finished_at && (" | Finished " + new Date(automaticJob.finished_at).toLocaleString())}
    </p>}
    {automaticJob?.failure_reason === "WORKER_INTERRUPTED" &&
      <p>{automaticJob.model_request_reserved === false
        ? "The worker stopped before reserving a model request."
        : "The worker stopped before saving a result. The model request may have reached the provider."}
        {!automaticJob.retry_eligible && " Generate a proposal manually from a source snapshot."}</p>}
    {canPropose && automaticJob?.retry_eligible && <button disabled={busy} onClick={() => perform(async () => {
      const job = await request<Settings["automaticJob"]>(path + "/automatic-retry", authorization, { method: "POST" });
      setSettings(current => current && { ...current, automaticJob: job });
    })}>Retry automatic proposal</button>}
    {automaticJob && ["QUEUED", "RUNNING", "INTERRUPTED"].includes(automaticJob.status) &&
      <button disabled={busy} onClick={() => perform(async () => {
        setSettings(await request<Settings>(path + "/snapshots", authorization));
      })}>Refresh automatic proposal status</button>}
    {automaticJob?.snapshot_id && automaticJob.proposal_id &&
      <button disabled={busy} onClick={() => perform(async () => {
        const { snapshot_id: snapshotId, proposal_id: proposalId } = automaticJob;
        if (!snapshotId || !proposalId) return;
        await select(snapshotId);
        const saved = await request<ProposalDetail>(path + "/" + snapshotId + "/proposal/" + proposalId, authorization);
        setDetail(saved);
        setSyntax(saved.syntax ?? undefined);
        await loadPublication(snapshotId, proposalId);
      })}>Open automatic proposal</button>}
    {settings?.captureEnabled && canPropose && <button disabled={busy} onClick={() => perform(async () => {
      const snapshot = await request<{ id: string }>(path, authorization, { method: "POST" });
      setSettings(await request<Settings>(path + "/snapshots", authorization));
      await select(snapshot.id);
    })}>Capture configured source file</button>}
    {settings?.snapshots.length === 0 && <p>No code source snapshots.</p>}
    {settings?.snapshots.map((snapshot) => <div className="task" key={snapshot.id}>
      <button disabled={busy} aria-pressed={selection?.id === snapshot.id}
        onClick={() => perform(() => select(snapshot.id))}>{snapshot.file_path} · {snapshot.commit_sha.slice(0, 12)}</button>
    </div>)}
    {selection && <div className="task">
      {!selectedPathCurrent && <p>This source path is no longer configured. Capture the current source to generate a new proposal.</p>}
      {selectedPathCurrent && settings?.claudeEnabled && canPropose && <>
        <p>Claude requests remaining · {settings.claudeQuota.remaining} of {settings.claudeQuota.limit}</p>
        {settings.claudeUsage.measured_requests > 0 && <p>
          Recorded Claude usage · {settings.claudeUsage.input_tokens} input and {settings.claudeUsage.output_tokens} output tokens
          across {settings.claudeUsage.measured_requests} measured requests
        </p>}
        <button disabled={busy || settings.claudeQuota.remaining === 0} onClick={() => perform(async () => {
          try {
            const proposal = await request<ProposalDetail>(path + "/" + selection.id + "/proposal", authorization,
              { method: "POST" });
            await select(selection.id);
            setDetail(proposal);
            setSyntax(proposal.syntax ?? undefined);
            await loadPublication(selection.id, proposal.id);
          } finally {
            const refreshed = await request<Settings>(path + "/snapshots", authorization).catch(() => undefined);
            if (refreshed) setSettings(refreshed);
          }
        })}>Request Claude proposal</button>
      </>}
      {selectedPathCurrent && settings?.openAiEnabled && canPropose && <>
        <p>OpenAI requests remaining · {settings.openAiQuota.remaining} of {settings.openAiQuota.limit}</p>
        <button disabled={busy || settings.openAiQuota.remaining === 0} onClick={() => perform(async () => {
          try {
            const proposal = await request<ProposalDetail>(path + "/" + selection.id + "/proposal/openai",
              authorization, { method: "POST" });
            await select(selection.id);
            setDetail(proposal);
            setSyntax(proposal.syntax ?? undefined);
            await loadPublication(selection.id, proposal.id);
          } finally {
            const refreshed = await request<Settings>(path + "/snapshots", authorization).catch(() => undefined);
            if (refreshed) setSettings(refreshed);
          }
        })}>Request OpenAI proposal</button>
      </>}
      {selection.proposals.length === 0 && <p>No saved proposals.</p>}
      {selectedPathCurrent && canPropose && settings && ([
        ["deepseek", "DeepSeek", settings.deepSeekEnabled, settings.deepSeekQuota],
        ["gemini", "Gemini", settings.geminiEnabled, settings.geminiQuota],
      ] as const).map(([provider, label, enabled, quota]) => enabled && <div key={provider}>
        <p>{label} requests remaining · {quota.remaining} of {quota.limit}</p>
        <button disabled={busy || quota.remaining === 0} onClick={() => perform(async () => {
          try {
            const proposal = await request<ProposalDetail>(path + "/" + selection.id + "/proposal/" + provider,
              authorization, { method: "POST" });
            await select(selection.id);
            setDetail(proposal);
            setSyntax(proposal.syntax ?? undefined);
            await loadPublication(selection.id, proposal.id);
          } finally {
            const refreshed = await request<Settings>(path + "/snapshots", authorization).catch(() => undefined);
            if (refreshed) setSettings(refreshed);
          }
        })}>Request {label} proposal</button>
      </div>)}
      {selection.proposals.map((proposal) => <div key={proposal.id}>
        <button disabled={busy} aria-pressed={detail?.id === proposal.id} onClick={() => perform(async () => {
          const saved = await request<ProposalDetail>(path + "/" + selection.id + "/proposal/" + proposal.id, authorization);
          setDetail(saved);
          setSyntax(saved.syntax ?? undefined);
          setReadiness(undefined);
          await loadPublication(selection.id, saved.id);
        })}>{proposal.provider} · {proposal.model} · {proposal.replacement_sha256.slice(0, 12)}</button>
      </div>)}
    </div>}
    {detail && <div className="task">
      <p><strong>{detail.path}</strong> · {detail.commitSha.slice(0, 12)}</p>
      <p>{detail.changed ? "Proposed replacement" : "Source unchanged"} · <code>{detail.replacementSha256}</code></p>
      {detail.patch && <>
        <button onClick={() => {
          const url = URL.createObjectURL(new Blob([detail.patch], { type: "text/x-diff;charset=utf-8" }));
          const link = document.createElement("a");
          link.href = url;
          link.download = "agentcontrol-" + detail.id + ".patch";
          link.click();
          window.setTimeout(() => URL.revokeObjectURL(url), 1000);
        }}>Download proposal patch</button>
        <pre aria-label="Git patch">{detail.patch}</pre>
      </>}
      <details><summary>Proposed file content</summary><pre>{detail.replacement}</pre></details>
      {selection && criteria.length > 0 && <AcceptanceEvidence
        key={detail.id} codeProposal criteria={criteria} authorization={authorization}
        endpoint={path + "/" + selection.id + "/proposal/" + detail.id + "/acceptance-evidence"}
        artifactSha256={detail.replacementSha256}
        canReview={canReview && !taskCancelled && currentPublication?.status === null} />}
      {detail.reviewDecision && <p>{detail.reviewDecision} · {detail.reviewedBy}</p>}
      {canReview && selection && !detail.reviewDecision && <div className="actions">
        {(["APPROVED", "REJECTED"] as const).map((decision) =>
          <button key={decision} disabled={busy} onClick={() => perform(async () => {
            const reviewed = await request<ProposalDetail>(
              path + "/" + selection.id + "/proposal/" + detail.id + "/review", authorization, {
                method: "POST", body: JSON.stringify({ replacementSha256: detail.replacementSha256, decision }),
              });
            setDetail(reviewed);
            setReadiness(undefined);
            setSyntax(reviewed.syntax ?? undefined);
          })}>{decision === "APPROVED" ? "Approve code proposal" : "Reject code proposal"}</button>)}
      </div>}
      {proposalPathCurrent && settings?.checkoutEnabled && canPropose && selection && detail.changed &&
        <button disabled={busy} onClick={() => perform(async () => {
          const result = await request<CheckoutCheck>(
            path + "/" + selection.id + "/proposal/" + detail.id + "/checkout-check",
            authorization, { method: "POST" });
          setDetail(current => current?.id === result.proposalId ? { ...current, checkoutCheck: result } : current);
        })}>Verify proposal applies</button>}
      {detail.checkoutCheck && <p role="status">
        Proposal applied to a temporary checkout of <code>{detail.checkoutCheck.commitSha}</code> · {detail.checkoutCheck.checkedBy}
        {" · "}{new Date(detail.checkoutCheck.checkedAt).toLocaleString()}
      </p>}
      {proposalPathCurrent && settings?.proposalTestsEnabled && canPropose && selection && detail.changed && detail.reviewDecision === "APPROVED" &&
        (settings.proposalTestsAllowed ? <button disabled={busy} onClick={() => perform(async () => {
          const result = await request<MavenTest>(
            path + "/" + selection.id + "/proposal/" + detail.id + "/maven-tests",
            authorization, { method: "POST" });
          setDetail(current => current?.id === result.proposalId ? { ...current, mavenTest: result } : current);
          setReadiness(undefined);
        })}>Run Maven tests</button> : <p>Organization policy does not allow Maven tests.</p>)}
      {detail.mavenTest && <p role="status">
        Maven tests · {mavenStatus[detail.mavenTest.status]} · <code>{detail.mavenTest.commitSha ?? "Source commit not recorded"}</code>
        {" · "}{detail.mavenTest.testedBy}{" · "}{new Date(detail.mavenTest.testedAt).toLocaleString()}
      </p>}
      {taskCancelled && <p>Publishing is unavailable because the Jira task was cancelled.</p>}
      {!taskCancelled && proposalPathCurrent && selection && <button disabled={busy} onClick={() => perform(async () => {
        setReadiness(undefined);
        setReadiness(await request<PublicationReadiness>(
          path + "/" + selection.id + "/proposal/" + detail.id + "/publication-readiness", authorization));
      })}>Check publication readiness</button>}
      {!taskCancelled && proposalPathCurrent && readiness?.proposalId === detail.id && readiness.replacementSha256 === detail.replacementSha256 &&
        <ul aria-label="Publication readiness">
          <li>{readiness.changed ? "Change present" : "No changes"}</li>
          <li>{readiness.approved ? "Review approved" : "Review approval required"}</li>
          <li>{readiness.mavenPassed ? "Maven tests passed" : "Passing Maven tests required"}</li>
          {readiness.acceptance?.required && <li>{readiness.acceptance.expected === 0
            ? "Jira acceptance criteria are required"
            : readiness.acceptance.passed + " of " + readiness.acceptance.expected + " acceptance criteria passed"}</li>}
          <li>{readiness.baseCurrent ? "Base commit is current" : "Base commit has changed"} · <code>{readiness.currentCommitSha}</code></li>
        </ul>}
      {!taskCancelled && proposalPathCurrent && canPublish && settings && selection &&
        (currentPublication?.status === null || (currentPublication?.status === "UNCERTAIN" && !currentPublication.commit_sha)) &&
        detail.changed && detail.reviewDecision === "APPROVED" && detail.mavenTest?.status === "PASSED" &&
        detail.mavenTest.commitSha === detail.commitSha &&
        <>
        {settings.codePublicationAllowed && <button disabled={busy} onClick={() => perform(async () => {
          await loadPublication(selection.id, detail.id, { method: "POST" });
        })}>{currentPublication.status === "UNCERTAIN" ? "Retry draft pull request" : "Create draft pull request"}</button>}
        {settings.codeCommitAllowed && <button disabled={busy} onClick={() => perform(async () => {
          await loadPublication(selection.id, detail.id, { method: "POST" }, "?commitOnly=true");
        })}>{currentPublication.status === "UNCERTAIN" ? "Retry commit on a new branch" : "Create commit on a new branch"}</button>}
        </>}
      {selection && <button disabled={busy} onClick={() => perform(async () => {
        await loadPublication(selection.id, detail.id);
      })}>Refresh publication status</button>}
      {settings?.codePublicationObservationAllowed && canPublish && selection &&
        currentPublication?.mode === "DRAFT_PR" && currentPublication.status === "UNCERTAIN" && currentPublication.commit_sha &&
        <button disabled={busy} onClick={() => perform(async () => {
          await loadPublication(selection.id, detail.id, { method: "POST" }, "/reconcile");
        })}>Check GitHub for the pull request</button>}
      {settings?.codePublicationObservationAllowed && selection && currentPublication?.status === "POSTED" &&
        <button disabled={busy} onClick={() => perform(async () => {
          await loadPublication(selection.id, detail.id, { method: "POST" }, "/refresh");
        })}>Refresh GitHub PR state</button>}
      {settings?.codePublicationObservationAllowed && selection && currentPublication?.status === "POSTED" &&
        <button disabled={busy} onClick={() => perform(async () => {
          await loadPublication(selection.id, detail.id, { method: "POST" }, "/checks");
        })}>Refresh CI for the published commit</button>}
      {currentPublication?.checks_state && currentPublication.checks_checked_at && <p role="status">
        CI for published commit <code>{currentPublication.commit_sha}</code>: {currentPublication.checks_state.replaceAll("_", " ")}
        {" (" + new Date(currentPublication.checks_checked_at).toLocaleString() + ")"}
      </p>}
      {currentPublication?.status && <p role="status">
        {currentPublication.mode === "COMMIT_ONLY" && currentPublication.status === "BRANCH_CREATED"
          ? "Commit published on a new branch" : publicationStatus[currentPublication.status]}
        {currentPublication.commit_sha && <> · <code>{currentPublication.commit_sha}</code></>}
        {currentPublication.pull_request && <> · <a href={currentPublication.pull_request} target="_blank" rel="noreferrer">Open GitHub PR</a></>}
      </p>}
      {currentPublication?.remote_state && currentPublication.remote_checked_at && <p role="status">
        GitHub PR · {currentPublication.remote_state} · {new Date(currentPublication.remote_checked_at).toLocaleString()}
        {currentPublication.remote_head_sha &&
          <>{" · Observed head "}<code>{currentPublication.remote_head_sha}</code></>}
      </p>}
      {currentPublication?.remote_state === "DIVERGED" &&
        <p role="status">The PR differs from the published revision. The CI result shown applies to the published commit.</p>}
      {settings?.codeWritebackAllowed && canWriteBack && currentPublication?.status === "POSTED" && <>
        <button disabled={busy} onClick={() => perform(() => loadJiraDelivery(detail.id))}>Check Jira comment status</button>
        {currentDelivery?.status === "NOT_STARTED" && currentPublication.remote_state !== "DIVERGED" &&
          <button disabled={busy} onClick={() => perform(() => loadJiraDelivery(detail.id, { method: "POST" }))}>
            Post pull request link to Jira
          </button>}
        {currentDelivery && currentDelivery.status !== "NOT_STARTED" && <p role="status">
          Jira comment status: {currentDelivery.status}
          {currentDelivery.provider_comment_id && <> | Comment ID <code>{currentDelivery.provider_comment_id}</code></>}
        </p>}
        {currentDelivery && ["POSTED", "UNCERTAIN"].includes(currentDelivery.status) && !currentDelivery.provider_comment_id &&
          <>
            <label>Jira comment ID <input inputMode="numeric" maxLength={64} value={jiraCommentId}
              onChange={event => setJiraCommentId(event.target.value)} /></label>
            <button disabled={busy || !/^[0-9]{1,64}$/.test(jiraCommentId)} onClick={() => perform(async () => {
              await loadJiraDelivery(detail.id, { method: "POST" }, jiraCommentId);
              setJiraCommentId("");
            })}>Verify Jira comment ID</button>
          </>}
        {currentDelivery?.status === "UNCERTAIN" &&
          <p>Check the Jira issue for this comment before any manual follow-up.</p>}
        {currentDelivery?.status === "POSTED" && currentDelivery.checks_state && currentDelivery.checks_at && <p>
          CI included in the Jira comment: {currentDelivery.checks_state.replaceAll("_", " ")}
          {" (" + new Date(currentDelivery.checks_at).toLocaleString() + ")"}
          {currentDelivery.published_commit_sha && <> | Commit <code>{currentDelivery.published_commit_sha}</code></>}
        </p>}
      </>}
      {canPropose && selection && detail.path.endsWith(".java") &&
        <button disabled={busy} onClick={() => perform(async () => {
          setSyntax(await request<SyntaxResult>(path + "/" + selection.id + "/proposal/" + detail.id + "/java-syntax",
            authorization, { method: "POST" }));
        })}>Check Java 21 syntax</button>}
      {syntax?.proposalId === detail.id && syntax.replacementSha256 === detail.replacementSha256 && <>
        <p role="status">Java 21 syntax · {syntax.result.status} · {new Date(syntax.checkedAt).toLocaleString()}</p>
        {syntax.result.errors.length > 0 && <ul>{syntax.result.errors.map((issue, index) =>
          <li key={index}>Line {issue.line}, column {issue.column} · {issue.code}</li>)}</ul>}
      </>}
    </div>}
  </details>;
}
