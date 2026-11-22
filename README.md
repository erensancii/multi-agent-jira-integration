# AgentControl

Phase 1 local baseline for agent orchestration and governance.

## Start locally

1. Copy `.env.example` to `.env`. Set distinct local passwords. The operator password needs at least 12 characters and at most 72 UTF-8 bytes.
2. Run `docker compose up --build` with Docker Engine running.
3. Open [the dashboard](http://localhost:3000). [Health](http://localhost:3000/health) checks the backend and its PostgreSQL connection.
4. Sign in with the configured operator password and create an organization.
5. Add a `MOCK` agent and a policy named `RUN_MOCK` with decision `ALLOW`. Select **Run mock task**. The task history shows `DEMO-1`, the fixture diff and the assertion result. Change the decision to `DENY` and run again to see a blocked result.

The fixture is an in-memory text change. Repository entries are metadata. The stack binds the dashboard to loopback and keeps PostgreSQL and the backend on the Compose network. Local authentication starts with the `operator` bootstrap account. Organization administrators can create managed accounts in **Organization members**, assign managed accounts administrator, engineering manager, developer, security reviewer or viewer roles, and revoke an account's membership for their organization. Passwords are stored as BCrypt hashes. An account with no memberships can still sign in and create an organization. Administrators manage configuration. Engineering managers dispatch, review and publish tasks. Developers prepare proposals and request reviews. Security reviewers can inspect and decide reviews. Viewers can inspect task history.

## API

See [architecture and endpoint catalog](docs/architecture.md). Send HTTP Basic credentials with username `operator` and header `X-AgentControl: 1`. Send JSON bodies with `Content-Type: application/json`. Organization creation accepts `name`. Configurations accept `name` and `value`. Repository values are HTTPS URLs, agent values are `MOCK`, and policy values are `ALLOW`, `DENY` or `REQUIRE_APPROVAL`. The demo endpoint requires an organization administrator and a configured mock agent.

## Jira Cloud intake

Phase 2 starts with one optional [Jira Cloud admin webhook](https://developer.atlassian.com/cloud/jira/platform/webhooks/#secure-admin-webhooks). Create the destination organization first and use its ID for `JIRA_WEBHOOK_ORGANIZATION_ID`. Set a random secret of at least 32 UTF-8 bytes in both Jira and `JIRA_WEBHOOK_SECRET`. Set `JIRA_WEBHOOK_ENABLED=true` and recreate the backend service. Jira Cloud needs an HTTPS route to `POST /api/webhooks/jira`. The local Compose port is bound to loopback.

The receiver checks the signature against the raw request body. It records minimal metadata for `jira:issue_created` and `jira:issue_updated` with the `ai-ready` label. The inbox stores one record per issue ID for the configured organization. Inspect the latest entries at `GET /api/organizations/{orgId}/jira-issues` using the operator credentials and header described above.

Use `PUT /api/organizations/{orgId}/jira-mappings/{projectKey}` with a JSON body containing `repositoryId` to create or change a project mapping. Use the exact Jira project key. The endpoint queues waiting issues and returns the count as `queuedTasks`. New eligible deliveries queue immediately when a mapping exists. The dashboard shows the queued tasks after **Refresh tasks**. Existing tasks retain their repository assignment when a mapping changes. List mappings with `GET /api/organizations/{orgId}/jira-mappings` and remove one with `DELETE /api/organizations/{orgId}/jira-mappings/{projectKey}`. Grant a mock agent repository access with `PUT /api/organizations/{orgId}/repositories/{repositoryId}/agent-grants/{agentId}`. Revoke it with `DELETE` on the same path. Use `PATCH` with `readSource` and `runFixture` booleans to change operation permissions. A new grant enables both by default. Jira fixture assignment and execution require both permissions. The dashboard lets administrators change either permission under **Repository grants**. Select **Assign agent** in the dashboard or call `POST /api/organizations/{orgId}/tasks/{taskId}/assign`. The service selects an eligible mock agent by name and moves the task to `ASSIGNED`. If none has access, the task stays queued. Use **Cancel task** or `POST /api/organizations/{orgId}/tasks/{taskId}/cancel` while a Jira task is queued or assigned. Read the transition history at `GET /api/organizations/{orgId}/tasks/{taskId}/events`. Project mappings and repository grants are also available under **Jira settings** in the dashboard.

To run the mock worker in a separate process, start Compose with `docker compose --profile mock-worker up --build`. For a Jira task, configure a repository mapping and a mock agent grant. Set `RUN_MOCK` to `ALLOW` in the development organization for the fixture to run. The worker assigns eligible queued tasks, rechecks the grant and policy, and records the result and task timeline. A denied or approval-required run is marked `BLOCKED`. The worker runs a bundled text fixture and consumes no repository code, API tokens, or commands. Mock task results retain the evaluated policy revision when one exists. Previous revisions are available at `GET /api/organizations/{orgId}/policies/{policyId}/revisions`.

Run `docker compose --profile mock-worker --profile events up --build` to also run the local Apache Kafka broker and event publisher. Each committed Jira task transition is eligible for delivery to `agent.task.state`. Delivery is at least once. Consumers can deduplicate by `eventId` and order events within a task by `sequence`. PostgreSQL remains the source of truth. [Apache Kafka Docker guide](https://kafka.apache.org/41/getting-started/docker/).

The dashboard uses Server-Sent Events while an active Jira task timeline is open. Clients can reconnect to `GET /api/organizations/{orgId}/tasks/{taskId}/stream` using `Last-Event-ID` to replay later transitions. This route uses the same operator authentication and organization membership checks as the task API.

## GitHub repository head

The GitHub integration is disabled by default. For a host JVM, set `GITHUB_APP_ENABLED=true`, `GITHUB_APP_CLIENT_ID`, `GITHUB_APP_INSTALLATION_ID`, and `GITHUB_APP_REPOSITORY_ID` (the numeric GitHub repository ID). Set `GITHUB_APP_ORGANIZATION_ID` and `GITHUB_APP_LOCAL_REPOSITORY_ID` to the AgentControl organization and repository UUIDs. Configure that repository's URL as `https://github.com/OWNER/REPOSITORY`. Set `GITHUB_APP_PRIVATE_KEY_FILE` to the absolute path of the secret PKCS#8 PEM outside the repository. Convert a PKCS#1 GitHub key using `openssl pkcs8 -topk8 -nocrypt -in app.pem -out app-pkcs8.pem`, and restrict access to both files.

An organization administrator with `READ_GITHUB_HEAD=ALLOW` can call `GET /api/organizations/{orgId}/repositories/{repositoryId}/github-head` to verify the default-branch commit. AgentControl requests an installation token scoped to this repository with read-only contents access, verifies the returned repository identity, and returns its name, branch and commit SHA. [GitHub App installation tokens](https://docs.github.com/en/apps/creating-github-apps/authenticating-with-a-github-app/generating-an-installation-access-token-for-a-github-app).

For an eligible Jira task, set `READ_GITHUB_SOURCE` to `ALLOW` and call `POST /api/organizations/{orgId}/tasks/{taskId}/github-source`. This captures the root `README.md` from a specific default-branch commit after checking its Git tree entry and blob hash. The API returns a snapshot ID. To inspect the pinned text, call `GET /api/organizations/{orgId}/tasks/{taskId}/github-source/{snapshotId}` with the same organization authorization. [GitHub repository content API](https://docs.github.com/en/rest/repos/contents).

### Local documentation proposals

Run an offline Ollama instance on the host JVM's loopback interface with an installed local model. Set `OLLAMA_DOCUMENTATION_ENABLED=true` and `OLLAMA_DOCUMENTATION_MODEL`. With `READ_GITHUB_SOURCE` and `GENERATE_README_PROPOSAL` policies set to `ALLOW`, an administrator can call `POST /api/organizations/{orgId}/tasks/{taskId}/github-source/{snapshotId}/proposals`. The request submits the pinned README to the local model and stores an English summary appended to the unchanged source. The response includes the proposal ID, full text and SHA-256. Use `GET` on the same path with the proposal ID appended to inspect it later. Proposal generation does not write to GitHub. [Ollama generation API](https://docs.ollama.com/api/generate).

### Documentation publication review

The **GitHub workflow** panel on each eligible Jira task provides source capture, proposal generation, review, and publication controls. It also shows the last recorded publication result and links to a confirmed draft PR.

Reviewers can choose **Request changes** and leave a revision note of up to 500 characters. A revision request closes the review and prevents the same proposal from being resubmitted. Developers can choose **Generate revised proposal** to pass the note and pinned README to the configured local model. The revised output must differ from the rejected proposal and pass the normal content checks. It then goes through its own review and approval. The revised proposal links to its predecessor in the dashboard. The review API accepts `revisionNote` alongside a `REJECTED` decision. To generate a revision via the API, append `?revise={proposalId}` to the existing proposal-generation endpoint.

With `PUBLISH_GITHUB_README` set to `REQUIRE_APPROVAL` or `ALLOW`, an organization administrator can request publication review by sending `POST` to the proposal path with `/reviews` appended. The response includes the review ID, base commit SHA, proposal hash, policy version and expiry. List reviews on the same path with `GET`. To decide, send `POST` to `/reviews/{reviewId}/decision` with `baseCommitSha`, `proposalSha256` and `decision` set to `APPROVED` or `REJECTED`. Review requests expire after 24 hours. The review history shows when the server verified the source blob, proposal hash and permitted README addition, along with the version of those checks. An administrator can rerun the checks for an active review created before this evidence was recorded. Publishing requires evidence from the current checks and a current human approval. A policy revision or content mismatch requires a new review. Enable `GITHUB_APP_PUBLICATION_ENABLED` for an App installation with Contents and Pull requests write permissions on the configured test repository. To publish an approved proposal, send `POST` to the proposal path with `/reviews/{reviewId}/publish` appended. The service verifies the current approval, Git blob hash, exact proposed artifact and base. It rechecks that the proposal preserves the source and appends only the validated summary, then creates a commit that updates only `README.md`, then creates a new proposal-specific branch and a draft PR. Use `GET` on the proposal path with `/publication` appended to inspect the delivery state. Each proposal has one recorded attempt. Set `READ_GITHUB_PUBLICATION` to `ALLOW` to refresh a published PR from the dashboard or by sending `POST` to `/publication/refresh`. The refresh reads the PR and records its state, observed head and check time. A changed head commit or branch is reported as `DIVERGED`. [GitHub pull request API](https://docs.github.com/en/rest/pulls/pulls#get-a-pull-request). For an uncertain attempt with a recorded commit, or a commit or branch checkpoint that has stalled for at least two minutes, a publisher can choose **Reconcile GitHub publication** or send `POST` to `/publication/reconcile`. AgentControl searches GitHub using the App's Pull requests read permission and records success if it finds exactly one matching PR with the same branch and commit. The operation sends no branch or PR creation requests. [Git database API](https://docs.github.com/en/rest/guides/using-the-rest-api-to-interact-with-your-git-database).

### Compose integration overrides

Run the GitHub and local model integrations inside the Compose stack with:

```text
docker compose -f compose.yaml -f compose.github.yaml -f compose.documentation.yaml --profile mock-worker up --build
```

Either override can be used independently. Set the GitHub values listed above before adding `compose.github.yaml`. The key path points to a PKCS#8 PEM on the host and is mounted only into the API container. On Linux, grant the API container's UID 10001 read access to the file while retaining restrictive file permissions. Keep publication disabled until the GitHub App is installed on the intended test repository.

Set `OLLAMA_IMAGE` to a trusted Ollama image tag or digest. Set `OLLAMA_MODELS_DIR` to the host's preloaded Ollama models directory and `OLLAMA_DOCUMENTATION_MODEL` to an installed local model in that directory. The models mount is read-only and the service has no published ports. It uses an internal network shared only with the API. Model downloads must happen before starting this stack. [Ollama Docker documentation](https://docs.ollama.com/docker).

## Jira result comments

Writeback is disabled by default. For a development integration, configure `JIRA_CLOUD_ID` for the same Jira Cloud site as the signed webhook, enable `JIRA_COMMENT_ENABLED`, and supply an OAuth access token as `JIRA_COMMENT_ACCESS_TOKEN` with permission to browse the issue and add comments. Configure the cloud ID before receiving test issues so each eligible issue is bound to its source site. Set the organization policy `POST_JIRA_RESULT` to `ALLOW`.

For a completed Jira fixture, an organization administrator can post the mock result using `POST /api/organizations/{orgId}/tasks/{taskId}/jira-comment`. The comment identifies the run as mock and includes the task ID. A delivery attempt is recorded before sending. `GET` on the same path exposes its outcome. An uncertain or interrupted attempt requires checking Jira before any manual follow-up. For a confirmed GitHub publication, pass `?proposalId={proposalId}` to the same endpoint to send the draft PR link. The database keeps separate, single-attempt records for the fixture comment and each proposal publication comment. [Jira Cloud comment API](https://developer.atlassian.com/cloud/jira/platform/rest/v3/api-group-issue-comments/#api-rest-api-3-issue-issueidorkey-comment-post).

Failed or blocked Jira tasks can be retried by an authorized operator with **Retry task** or `POST /api/organizations/{orgId}/tasks/{taskId}/retry`. Each retry creates a separate queued attempt with its own timeline and leaves the previous result available. Repeated requests for the same attempt return the existing retry. Assignment and execution evaluate current repository grants and policies.

## Mock execution evidence

The agent proposes a text change through an internal runtime interface. The fixture evaluator independently checks the proposed content against the expected result. Accepted runs and failed fixture checks persist the runtime name, measured duration, check result and artifact hash. Read the evidence at `GET /api/organizations/{orgId}/tasks/{taskId}/executions`. Historical tasks can have artifacts without execution records.

### Docker-isolated fixture

On a development host with access to Docker Engine, build the fixed runtime image with `docker build -t agentcontrol-fixture:local sandbox`. Set `MOCK_FIXTURE_ISOLATION=DOCKER` when running the backend or worker JVM directly on that host. The JVM needs its normal PostgreSQL connection. Keep the default `IN_PROCESS` with the supplied Compose services. They have no Docker socket.

In Docker mode, the image includes a committed example Git repository. Each invocation copies it to a fresh 8 MiB temporary filesystem, edits the tracked `README.md`, and checks the resulting text and changed path. The backend independently validates the returned content. The container is unprivileged with networking disabled, a read-only root, bounded CPU, memory, runtime and output, and no host mounts or application secrets. The runtime receives only the bundled fixture text. The task fails if Docker is unavailable or the invocation fails. Execution evidence identifies the isolation mode. With the image built and Docker available, set `AGENTCONTROL_TEST_DOCKER=true` before running the backend test suite to exercise the container end to end.

## Mock artifact reviews

Completed mock tasks show the SHA-256 of the persisted diff. Organization administrators can request, approve or reject an artifact review from the task history. A decision applies only to the submitted artifact hash and an open review. Requests expire after 24 hours. Reviews are scoped to the organization and recorded with the operator identity. These reviews cover mock output only. GitHub operations require a separate Git Gateway and its own authorization.

## OIDC access tokens

To enable bearer authentication, set `AGENTCONTROL_OIDC_ENABLED=true`, `AGENTCONTROL_OIDC_ISSUER`, `AGENTCONTROL_OIDC_JWK_SET_URI`, and `AGENTCONTROL_OIDC_AUDIENCE`. Both URLs must use HTTPS. Configure a dedicated API audience and issue access tokens with the `agentcontrol.api` scope, or override `AGENTCONTROL_OIDC_SCOPE`. The application verifies issuer, signature, expiry, audience and scope. Accounts are identified by issuer and subject. Organization roles come from PostgreSQL membership records.

An administrator can grant membership to an existing identity with `POST /api/organizations/{orgId}/members/oidc` using `subject` and `role`. Use the IdP's exact subject, which is case-sensitive. Send an access token as `Authorization: Bearer …` or use **OIDC access token** on the dashboard. [Spring Security resource server](https://docs.spring.io/spring-security/reference/6.5/servlet/oauth2/resource-server/jwt.html).

### Mock publication walkthrough

Configure `CREATE_MOCK_COMMIT=ALLOW` and `PUBLISH_MOCK_RESULT=REQUIRE_APPROVAL` on a development organization. In a completed mock task, open **Artifact reviews**, create the mock commit preview, request and approve the exact artifact, then select **Simulate branch, PR and Jira result**. Jira tasks show a simulated Jira update. The preview creates a real Git commit in a disposable local repository and records its SHA and patch. The patch can be downloaded from the task panel. The simulated branch and PR identifiers are local workflow records, so this walkthrough runs without GitHub or Jira credentials. Running the JVM directly requires Git on the trusted executable path, or set `AGENTCONTROL_GIT_EXECUTABLE` to its absolute path.

## Organization audit log

Administrators and security reviewers can open **Audit log** or call `GET /api/organizations/{orgId}/audit`. The view shows the latest 100 organization events from configuration and membership changes, publication reviews, GitHub requests and recorded results, and Jira comment attempts. Configuration and membership audit rows are written in the same transaction as the change. The feed includes actor, event type, target, outcome and time.

## Verify

The [GitHub Actions verification workflow](.github/workflows/verify.yml) enables the PostgreSQL and Docker tests, builds the Compose stack, and runs HTTP smoke tests for account permissions, task outcomes and signed Jira intake. It uses synthetic credentials and local fixtures. Live GitHub, Jira and OIDC integrations remain separately configured. [GitHub Actions PostgreSQL service documentation](https://docs.github.com/en/actions/tutorials/use-containerized-services/create-postgresql-service-containers).

For the PostgreSQL workflow test, point `AGENTCONTROL_TEST_POSTGRES_URL` at a dedicated PostgreSQL test database using a JDBC URL. Set `AGENTCONTROL_TEST_POSTGRES_USER` and `AGENTCONTROL_TEST_POSTGRES_PASSWORD` for a role allowed to create schemas. Then run `mvn -B -f backend/pom.xml test`. The test applies the real Flyway migrations to a randomly named schema, verifies Jira intake, deduplication, worker state, tenant scope and approval invalidation, then removes only that schema.

Run `mvn -B -f backend/pom.xml verify` with Java 21 and Maven 3.9. In `frontend`, run `npm install` and `npm run build` with Node 24. The Compose builds run Maven verification and the Next.js build.

With Compose running, set `AGENTCONTROL_PASSWORD` in the shell to the local operator password and run `node scripts/smoke-test.mjs`. The smoke test checks API authentication, tenant-scoped records, policy enforcement and persisted mock results. It creates two organizations with unique names in the local database.

With the Jira webhook enabled for a development organization, run `node --env-file=.env scripts/jira-smoke-test.mjs` to check signature rejection, mapping backfill and duplicate suppression. Run without the worker to verify concurrent manual assignment. With the worker running and `RUN_MOCK` set to `ALLOW`, pass `--worker` to verify the automatic assignment and execution path. The test leaves its issue and task fixtures in the local database.

Planned work includes OIDC, Jira REST integration and writeback, GitHub App, Kafka, an isolated worker, and approval enforcement for remote writes. See the [implementation plan](docs/architecture.md#9-implementation-plan).
