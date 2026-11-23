# AgentControl architecture

## 1. System

Next.js calls a Spring Boot modular monolith over REST. PostgreSQL stores authoritative state. The optional mock worker runs as a separate non-web process and claims jobs from the PostgreSQL queue. The optional Kafka publisher reads committed task events as a transactional outbox. Kafka carries event, tenant, task and correlation IDs, transition sequence and status. Consumers must deduplicate by event ID.

## 2. Backend layout

- `backend/core` contains organization and task domain types, policy decisions and deterministic mock execution in plain Java.
- `backend/app` contains Spring HTTP, authentication, tenant authorization, transactional persistence and Flyway migrations. The organization directory, configuration and audit routes, Jira intake and mappings, agent repository grants, and task reads, demo and review workflows have feature packages. Some publication and execution services still live in the root application package.
- Organization membership, local accounts, configuration records and task reads use JPA entities and Spring Data repositories. The organization configuration application service enforces access, validates changes and owns the transaction for each change and its audit event. The repository locks the affected row on update and delete. PostgreSQL still records policy revisions through its existing trigger. Task lifecycle and agent grant persistence use PostgreSQL statements for conditional writes and locking. Grant routes live in `agent.web`, permission operations in `agent.application`, and grant queries in `agent.persistence`.

## 3. Frontend layout

- `frontend/app/(workspace)` contains the dashboard, section routes and individual task pages. The workspace layout provides shared navigation and tenant context. The task and configuration modules own their screens and data loading.

## 4. Entity relationships

| Parent | Children and constraints |
| --- | --- |
| Organization | OrganizationMember links a User identity to a Role. User identity is keyed by issuer and subject when OIDC is added. |
| Organization | Agents, Repositories, Policies, Integrations, EngineeringTasks, AuditLogs and UsageRecords all carry tenant ID. |
| Integration | JiraProject and RepositoryMapping link an integration and project to a tenant repository. AgentProvider credentials are held by reference in a secret manager. |
| Agent | AgentCapability and AgentPermission scope available actions and repositories. Model provider connection is independent of runtime provider. |
| Policy | PolicyVersion owns PolicyRules. Decisions retain the evaluated version. |
| EngineeringTask | TaskExecution, TaskEvent and ApprovalRequest reference the task. Executions own Workspace, ExecutionArtifact, ToolExecution, TestResult, SecurityScanResult and CodeReviewResult. |
| ApprovalRequest | ApprovalDecision binds actor and decision to a particular operation, target, artifact and expiration. |
| EngineeringTask | GitOperation records intended and observed remote results under a unique operation key. |
| Organization | OutboxMessage stores events in the same transaction as state changes. ProcessedEvent deduplicates by consumer and event ID. |

Use tenant ID in cross-entity foreign keys and access predicates. Enforce unique Jira issue identities per connection. Use versioned writes or row locks for concurrent transitions.

## 5. API

| Method and path | Purpose |
| --- | --- |
| GET /actuator/health | Process and database health |
| GET, POST /api/organizations | List memberships and create an organization |
| GET, POST /api/organizations/{orgId}/{agents,repositories,policies} | View or create configuration |
| GET, PUT, DELETE /api/organizations/{orgId}/{agents,repositories,policies}/{id} | View, change or remove configuration |
| GET /api/organizations/{orgId}/tasks | List task history |
| POST /api/organizations/{orgId}/demo | Run the bundled mock task |
| POST /api/webhooks/jira | Optional signed Jira Cloud admin webhook for the configured organization |
| GET /api/organizations/{orgId}/jira-issues | List authorized Jira intake records |
| GET /api/organizations/{orgId}/jira-mappings | List project-to-repository mappings |
| PUT, DELETE /api/organizations/{orgId}/jira-mappings/{projectKey} | Manage a project mapping and queue waiting issues on PUT |
| GET /api/organizations/{orgId}/repository-agent-grants | List repository grants |
| PUT, PATCH, DELETE /api/organizations/{orgId}/repositories/{repositoryId}/agent-grants/{agentId} | Create a grant, change source and fixture permissions, or revoke a grant |
| POST /api/organizations/{orgId}/tasks/{id}/assign | Assign the first eligible mock agent to a Jira task |
| POST /api/organizations/{orgId}/tasks/{id}/cancel | Cancel a queued or assigned Jira task |
| GET /api/organizations/{orgId}/tasks/{id}/events | List persisted state transitions |
| GET /api/organizations/{orgId}/tasks/{id}/executions | List measured fixture execution evidence |
| GET, POST /api/organizations/{orgId}/tasks/{id}/reviews | Review a completed mock artifact |
| POST /api/organizations/{orgId}/tasks/{id}/reviews/{reviewId}/decision | Finalize a review for the submitted artifact hash |
| POST /api/organizations/{orgId}/approvals/{id}/decisions | Planned human decision |

## 6. Execution

Phase 1 selects a tenant's mock agent by name and runs a deterministic Java mock against a fixed fixture. Task history stores the selected agent ID and name at the time of the run. Later runs bind a repository revision, an allowed runtime and the current policy to an execution record. Collect artifacts and independent test results under the execution ID. Agent input stays data. External side effects require independently authorized adapters.

## 7. Policy and Git Gateway

A matching DENY overrides REQUIRE_APPROVAL, which overrides ALLOW. Unmatched actions default to DENY. Future evaluations include tenant, project, repository, agent, task, action, branch and evidence constraints. The Gateway validates current policy, protected branches and artifact integrity before any write. In Strict Mode a reviewer approves the exact artifact before push. Standard Mode may open a draft PR where policy permits. Approval expires if the artifact or authorization changes. Record remote operation identity to reconcile safely after retries.

## 8. Task lifecycle

Received → Queued → Assigned → Analyzing → Planning → Executing → Testing → Reviewing → PolicyChecking → Committed → AwaitingApproval → PushInProgress → Pushed → PullRequestCreated → AwaitingMerge → Completed. Explicit guards govern skipped stages, failure, cancellation and retries. The manual fixture persists terminal outcomes synchronously. For Jira fixtures, the worker records `QUEUED`, `ASSIGNED`, and a terminal state as separate events. Each event is committed with its state transition. Workers use PostgreSQL row locks to avoid duplicate claims.

## 9. Implementation plan

1. Create the Maven modules, migrations, local authentication, tenant management, configuration CRUD and dashboard. Run the mock task and verify results against PostgreSQL.
2. Accept authenticated Jira Cloud events into a tenant-scoped inbox. Map projects to repositories and persist queued tasks. Add integration management, lifecycle transitions, routing and Kafka outbox delivery.
3. Add a scoped coding provider, isolated execution, independent tests, artifacts and SSE.
4. Implement artifact-bound approvals, GitHub App writes and Jira status updates.
5. Add QA and code review handoffs and defensive security checks.
6. Introduce quotas, advanced audit, OIDC, monitoring and self-hosted deployment packaging.

## 10. Scope

The Phase 1 baseline targets local Compose, an authenticated dashboard, tenant-scoped CRUD and a fixed workflow fixture. Use one configured local operator initially. The wider MVP requires a verified Jira delivery, sandboxed example repository changes, independent test evidence, exact-artifact push authorization, GitHub PR and Jira writeback. Demonstrate configured real integrations separately from mock results.

