# Final verification runbook

Planning deadline: December 3, 2026 (extension supplied by the team). The official
six-page PDF, *Qaryati - 2026 Fall (1).pdf*, prints December 1 on page 6.
The executed Beita pilot and evidence are recorded in
[PCBS_DEMO_IMPORT.md](PCBS_DEMO_IMPORT.md). New startup, provisioning, data
writes and load tests each require the applicable approval. Never use the A04
verification database or any protected local database for these runs.

## Isolated demonstration

Use [compose.demo.yaml](../../compose.demo.yaml) as a standalone file. The
normal [compose.yaml](../../compose.yaml) publishes PostgreSQL on host port
5433 and the application on 8081 and gates startup with pg_isready. The demo
file omits the PostgreSQL port and uses project-scoped storage. PostgreSQL is
attached only to the internal `demo` network. The application joins `demo` and
the non-internal `http` bridge, publishing only 127.0.0.1:18081. The app's JDBC
host is the Compose service `db`, and its dedicated non-superuser owner is
created on first initialization by [01-init.sql](../../deployment/demo/01-init.sql).
The cluster administrator is separate. Geoapify has an empty key and a
loopback-only provider URL, and provider routes are excluded from this demo.
The [Dockerfile](../../Dockerfile) builds the JAR with Java 21 and runs it as
UID 10001. Flyway targets V3 and Hibernate validates the schema at startup.

Prerequisites: a trusted Docker context for the local engine, free ports 18081
and 15173, an approved image/dependency fetch if caches are cold, and fresh
demo secrets supplied through the current private PowerShell process:
`QARYATI_DEMO_FINAL_ADMIN_PASSWORD`, `QARYATI_DEMO_FINAL_DB_PASSWORD`, and
`QARYATI_DEMO_FINAL_JWT_SECRET` (Base64 for at least 32 random bytes).
Keep tokens, passwords and any approved local env file outside Git. Docker
administrators can inspect container environment variables. Use a private engine.

After approval, from the repository root, set `$emptyEnvFile` to an existing
empty private file outside the repository. This prevents implicit loading of the
repository's .env. Confirm the context points to the intended engine before
continuing. In a fresh shell, run:

```powershell
docker context ls
docker context show
$project = 'qaryati-final-demo-20261203'
$compose = @('--env-file', $emptyEnvFile, '-f', 'compose.demo.yaml', '-p', $project)
$existing = docker ps -aq --filter "label=com.docker.compose.project=$project"
if ($LASTEXITCODE -ne 0 -or $existing) { throw 'Engine check failed or demo containers already exist' }
$existing = docker volume ls -q --filter "name=^${project}_postgres_data$"
if ($LASTEXITCODE -ne 0 -or $existing) { throw 'Volume check failed or demo volume already exists' }
$existing = docker network ls -q --filter "name=^${project}_(demo|http)$"
if ($LASTEXITCODE -ne 0 -or $existing) { throw 'Network check failed or demo network already exists' }
docker compose @compose config --quiet
if ($LASTEXITCODE -ne 0) { throw 'Invalid demo configuration' }
docker compose @compose up -d --build
if ($LASTEXITCODE -ne 0) { throw 'Demo startup failed. Inspect only this project.' }
docker compose @compose ps
docker compose @compose port app 8080
$identitySql = "BEGIN READ ONLY; SELECT current_database(), current_user, current_setting('server_version'), pg_get_userbyid(datdba), (SELECT rolsuper FROM pg_roles WHERE rolname=current_user) FROM pg_database WHERE datname=current_database(); SELECT version, success FROM public.flyway_schema_history ORDER BY installed_rank; ROLLBACK;"
$identitySql | docker compose @compose exec -T db sh -c 'PGPASSWORD="$QARYATI_DEMO_FINAL_DB_PASSWORD" exec psql -X -w -h 127.0.0.1 -U qaryati_demo_final_runner -d qaryati_demo_final_20261203 -v ON_ERROR_STOP=1 -At'
if ($LASTEXITCODE -ne 0) { throw 'Identity or migration history check failed' }
```

Require the expected database, owner/current user, `rolsuper=f`, three successful
versions, an application listening on the expected loopback port, and startup
logs confirming Hibernate initialization. The database health check establishes
readiness to accept connections. The JDBC login and schema checks establish
application readiness separately. A running container alone is insufficient.
On failure, preserve state and inspect this project. Stop with
`docker compose @compose stop` when finished. Retain its isolated volume.

## HTTP smoke test

Prepare three dedicated accounts with BCrypt hashes and exact single roles
VIEWER, EDITOR and ADMIN. V2 seeds roles but supplies no accounts. Account
provisioning and data import need approval and a reviewed manifest. A public
demo uses only verified real records. Confirm the PCBS locality codes and counts
against the 2017 source before import, preserve provenance and the reference
year, and obtain a supported location description required by `VillageRequest`.
Preserve locality codes in the reviewed provenance/manifest until a supported
storage mapping is confirmed. Leave unsupported coordinates, heritage and other
fields absent. Never substitute mock content or promote synthetic fixtures.
Exercise mutable scenarios on a separate explicitly approved test deployment
with its own data and throwaway identities.

After the backend is ready, run in a fresh PowerShell session:

```powershell
Set-Location frontend
$env:VITE_API_BASE_URL = '/api/v1'
$env:VITE_VILLAGE_EXPLORER_MODE = 'api'
$env:DEV_API_PROXY_TARGET = 'http://127.0.0.1:18081'
npm run dev -- --host 127.0.0.1 --port 15173 --strictPort
```

Open `http://127.0.0.1:15173`. The relative API base keeps browser requests
same-origin and Vite forwards them unchanged to the demo backend. The security
chain does not configure cross-origin browser access. Inspect the Network panel
for the relative request URL, JSON and status. A separate-origin deployment needs
its own CORS review and preflight evidence. API mode is opt-in for browsing.
Auth and protected screens use the API independently of mock browsing mode.
Run mock mode only as a separately labelled local UI check, never for public data
or acceptance evidence.

| Check | Expected evidence |
| --- | --- |
| Readiness | Direct GET `/actuator/health` on 18081 with an approved valid JWT returns 200 and UP. Anonymous access is protected. Verify a public GET through Vite with no token or cookies. |
| Sign-in and sign-out | Browser POST `/api/v1/auth/login`, then GET `/api/v1/auth/me` using Bearer. Check the profile role and client route permissions. Logout and refresh clear the memory-only session and protected state. Expired/401 responses invalidate the session and 403 preserves a valid session. Client logout does not revoke a copied JWT. Record no token values. |
| RBAC | VIEWER can GET protected villages but receives 403 on creation and review. EDITOR can create/read on the write-test target but receives 403 on ADMIN review/verify. ADMIN can read review and perform approved verification. Validate server responses for each role independently from the buttons visible in React. |
| Anonymous villages | GET `/api/v1/public/villages`, then GET `/api/v1/public/villages/{id}` for a verified numeric ID returned by the list. Use search, filter, pagination, matching detail and a DRAFT/archived ID unavailable publicly. Check absent coordinates are handled without markers. |
| Population | GET `/api/v1/public/villages/{id}/population-records`. Compare count and year with the approved census evidence and verify provenance and visibility gating. Confirm the UI presents a historical figure, with a year, and an empty state for unavailable data. |
| Heritage | GET the same village's `historical-overview`, `historical-events`, `heritage-sites` and `cultural-heritage`. Compare eligible verified records with their sources. Where no sourced fixture exists, show the empty state and defer the populated browser case. |
| Validation and security | Check invalid request 400, missing and invalid Bearer 401, and insufficient role 403. Compare JSON `timestamp/status/error/message/path` and Content-Type with `ApiErrorResponse`. Check Bearer challenge on authentication failures and role gating independently. |
| Login throttling | Last, from an isolated instance with a fresh limiter window, submit a bounded sequence of six login attempts using synthetic invalid credentials. Expect 401 before the limit and then 429 with JSON and `Retry-After: 60`. Check the client cooldown. A shared proxy/socket IP can share the bucket. |
| Write/read, audit and publication | On the approved write-test deployment, EDITOR POSTs a DRAFT with a reviewed test payload and captures 201 and ID, then GETs it as authenticated. Verify the audit actor/time, anonymous absence before review, ADMIN canonical verification with the required sourced record and public availability only after eligibility. Keep test results labelled as such. |

Use an HTTP client for Village creation and canonical review when the
corresponding React workflow is unavailable. For a browser write/read case,
use the implemented source-management screen on the approved write-test target:
EDITOR creates a clearly marked test source and reads it back, while VIEWER is
denied the mutation. Verify an expected audit record and exercise a controlled
conflict without overwriting the prior claim.

Do not log bodies of login responses, credentials or Authorization headers.
To check the public list directly on the running isolated backend, send
`curl.exe --noproxy 127.0.0.1 -i 'http://127.0.0.1:18081/api/v1/public/villages?page=0&size=20'`
without a Bearer token. Expect 200 and a paginated JSON response, possibly with
empty content. Anonymous GET `/api/v1/villages` is expected to return 401
because it is the protected editorial list. Anonymous `/actuator/health` also
requires authentication independently of the public village routes.

Capture redacted status, Content-Type, relevant headers and a nonsecret
response summary for each case. Evidence sources include `apiClient.js`,
`authService.js`, `authSession.js`, `villageMode.js`, `vite.config.js`,
`SecurityConfig`, `SecurityErrorBodyFilter`, `LoginRateLimitFilter` and the
public village/population/heritage controllers. The offline test uses a fake
Fetch transport and verifies JSON and security header consumption.

## Final authorization and provider verification

The conflict workflow starts when an EDITOR or ADMIN reports at least two
competing claims on a village. It does not automatically reconcile values.
An ADMIN moves the conflict from OPEN to IN_REVIEW and resolves it with a
reason. The service records the reviewer and audit snapshots. Canonical
village verification requires a valid linked source and rejects unresolved
OPEN/IN_REVIEW conflicts. Canonical edits and verification stay separate from
the conflict decision. The Beita pilot exercised provenance, publication and
audit without raising a conflict on the published record.

On the separately approved target, link a source to a test draft with EDITOR.
Read it back with VIEWER before trying a mutation. To exercise the write
sequence, EDITOR sends `POST /api/v1/data-conflicts` with
`entityType: "VILLAGE"`, the draft's `entityId`, a `fieldName` and two
explicitly synthetic entries in `conflictingValues`. Expect 201 and OPEN,
and retain the returned conflict ID. Use valid requests and confirm VIEWER
gets 403 before attempting the positive sequence. ADMIN first retrieves
`/api/v1/villages/{id}/review`; an attempt to verify the blocked draft must
give 409. Then ADMIN sends `PATCH /api/v1/data-conflicts/{id}/review` and
`PATCH /api/v1/data-conflicts/{id}/resolve` with `resolutionNotes`. Expect
IN_REVIEW and RESOLVED in order. Verify the claims, reviewer, actor and
CREATE/UPDATE audit snapshots, and confirm canonical content is unchanged.
Fetch a fresh village review before any approved verification. Compare
public visibility and source linkage before and after verification. Stop on
an unexpected authorization result. No part of this sequence targets Beita.

For a live VIEWER verification, first independently confirm the disposable
instance's JDBC target, project, database ownership and designated fixture
identity. Use an existing enabled VIEWER account for that instance and
keep its JWT in memory. The current Beita and performance environments are
reserved for their confirmed scopes. No separately verified live target with
a VIEWER account was available for this batch.

| Live probe on the verified target | Expected result |
| --- | --- |
| POST `/api/v1/auth/login`, then GET `/api/v1/auth/me` | 200 and effective roles exactly `["VIEWER"]`. |
| GET `/api/v1/villages` and `/api/v1/villages/{fixtureId}/sources` | 200 with the protected read contract. |
| GET `/api/v1/data-conflicts?entityType=VILLAGE&entityId={fixtureId}` | 200. Entity-scoped conflict reads require authentication. |
| GET `/api/v1/data-conflicts/status/OPEN` and GET `/api/v1/villages/{fixtureId}/review` | 403 with structured errors. Use these read-only denials first. |
| POST conflict and PATCH conflict review/resolve | 403 for VIEWER. Use an approved mutable fixture and verify no record or audit mutation. |
| Approved separate conflict lifecycle | EDITOR creates a conflict on a test draft. Confirm ADMIN cannot verify the village while blocked. ADMIN reviews and resolves with notes. Verify actor and status in audit, and compare canonical content before and after resolution. Review the village independently prior to publication. |

Geoapify verification uses mocked transport and cache collaborators. The
default connect and request timeouts are 2 s and 5 s. The adapter permits at
most one retry for upstream 5xx or non-timeout I/O errors. A timeout,
interruption, 429, other client error or malformed payload is not retried.
Service errors are sanitized into 429, 502, 503 or 504. A valid cached result
within the default 24 h TTL bypasses the provider. Cache miss, expiry and
invalid cache content obtain a fresh result; valid empty results may be
cached. The provider and response tests check attribution. No live provider
credentials, host or quotas were tested.

The final focused run passed 334 Maven tests without failures, errors or skips:
38 provider/controller/cache tests, 32 conflict/provenance tests and 264
architecture, publication, public API and supporting-domain tests. The new
`DataConflictAuthorizationTest` exercises real controller and service security
with MockMvc against mocked persistence. It checks anonymous 401, VIEWER
entity reads, and denied queue/creation/review/resolution operations without
repository or audit side effects.

The follow-up submission audit ran 207 selected tests successfully, including
the ADMIN conflict lifecycle regression, the new correlation/audit cases and
the Modulith test. The lifecycle test rejects premature resolution, observes
IN_REVIEW and RESOLVED with a real security chain and mocked persistence,
and checks that claims and the resolution audit snapshot are preserved.

## Request correlation and operational logging

`RequestCorrelationFilter` assigns a server-generated UUID to each synchronous
servlet request before the security chain. It records elapsed milliseconds
and response status at INFO when the chain returns. If an exception escapes,
the WARN event contains only the identifier and duration, and the original
exception propagates. The filter does not read incoming IDs or log URLs,
queries, headers, bodies, identities or exception messages. It restores the
previous MDC value when the request ends. The security and API response
contracts are unchanged, including response headers.

`AuditLogService` copies that same UUID into the existing nullable
`audit_logs.correlation_id` column for HTTP-originated events. Non-HTTP
operations retain null. This does not require a migration. Tests cover unique
identifiers, safe metadata, cleanup on success and exception, preservation of
the error, and the value saved by the audit service. The running demo and
performance apps were not rebuilt. To observe correlation after a separately
approved deployment, join operational log entries and authorized audit records
by the same identifier. The logger can be configured using
`logging.level.com.qaryati.common.RequestCorrelationFilter`.

## Performance experiment

The authorized isolated before/after execution is recorded in the
[Village k6 report](../performance/VILLAGE_K6_REPORT.md). The procedure below
describes repeat runs. Use a new approved target for an independent reproduction.
The final check recalculated both metrics files locally and queried only the
performance database using `BEGIN READ ONLY`. History contained four successful
versions, and both V4 indexes were valid and ready. The existing demo may still
be at V3; it was not migrated in this batch.

Use the guarded scripts and complete variable list in
[performance/k6/README.md](../../performance/k6/README.md). After separate
approval, provision exclusively reserved synthetic databases named
`qaryati_perf_<suffix>` on a dedicated instance/storage and use a separate
loopback API port such as 18082. Keep read and write datasets independent, and
prepare fresh equivalent write datasets for repeats and the comparison. Verify
actual datasource identity and V1–V3 history before each run. Use a frozen
fixture manifest with distribution, row counts, search selectivity, known
IDs and synthetic governorate. Reserve an unused run ID for each write run.

Use a separate warm-up and three measured repeats per version under comparable
machine, pool and cache conditions. Record commit, dataset, PostgreSQL/JDK/k6
versions, workload settings, warm-up and measured times in UTC. First run the
read script with a proposed fixed 5 VUs, 60 seconds and 1000 ms pacing, and
the write script with its fixed 1 VU, 30 seconds, 1000 ms pacing and max 30
pairs. Supply VIEWER and EDITOR-only tokens respectively with the required
expiry margin. These settings are experiment inputs, not performance targets.

```powershell
# Only after provisioning, identity verification and execution approval.
$env:QARYATI_PERF_BASE_URL = 'http://127.0.0.1:18082'
# Set EXPECTED_BASE_URL independently from the verified deployment record.
$env:QARYATI_PERF_ALLOW_HTTP_LOOPBACK = 'true'
$env:QARYATI_PERF_APPROVAL = 'verified-exclusive-synthetic-target'
$env:QARYATI_PERF_VUS = '5'
$env:QARYATI_PERF_DURATION_SECONDS = '60'
$env:QARYATI_PERF_PACE_MS = '1000'
# Supply DATABASE_NAME, DATASET_ID, VILLAGE_IDS, SEARCH_TERMS and TOKEN
# with the QARYATI_PERF_ prefix from the read manifest and private session.
k6 run performance/k6/villages-read.js
# After starting and verifying the independently provisioned write target,
# set the common origin, database and dataset variables from its own record.
$env:QARYATI_PERF_WRITE_APPROVAL = 'verified-disposable-write-target'
# Supply WRITE_TOKEN, WRITE_RUN_ID and WRITE_GOVERNORATE_ID with the same prefix.
k6 run performance/k6/villages-write.js
```

Capture local results with measured-load tags or custom metrics, excluding setup.
Report AVG and p95 in ms, completed requests per measured second, HTTP error
rate and contract failure rate. Include actual route counts and incomplete
requests. An aborted run is diagnostic evidence. Compare read list, search,
detail and write create/update separately. Hold the fixture distribution,
runtime, token role and workload constant for baseline and comparison.

Correlate the slow route with SQL timings, query counts, pool or lock waits and
host CPU/I/O. On the approved performance dataset, examine actual SELECT plans
with `EXPLAIN (ANALYZE, BUFFERS)`. If measured plans show case-insensitive
substring scanning dominates search latency, evaluate one change: a trigram
index on the actual searched expression using a new migration on the comparison
target, preserving existing query semantics. Require extension approval and
confirm whether Arabic, English or both expressions drive the cost before
choosing the index. If evidence points elsewhere, select a single change that
addresses that measured cause. Record the plan and cost on both workloads,
including write overhead. A schema optimization requires its own reviewed
migration, a revised comparison target/history and separate approval.

| Route | Version / repeat | Samples | Avg ms | p95 ms | Requests/s | HTTP error % | Contract failure % |
| --- | --- | --- | --- | --- | --- | --- | --- |
| List / search / detail / create / update, one row per route and repeat | Baseline | Pending | | | | | |
| Same routes and repeats | After optimization | Pending | | | | | |

Summarize median run metrics and range across repetitions, baseline-to-after
differences, plan evidence, observed regressions and limits. Keep the raw
redacted results and report both scenarios even if one does not improve.

## Requirements evidence and exit gates

| PDF | Requirements | Evidence and remaining work |
| --- | --- | --- |
| 1 | Structured identity, Arabic/current and available English names, aliases/origin, administrative links, filtering/search/sort/pagination | Village DTOs/controllers, `VillageService`, names/relations controllers and V1 constraints. Validate verified records and live smoke. |
| 2 | Coordinates/location/relations and optional elevation/area | `VillageRequest`, village relations and public geographic catalogues. Verify sourced location fields, paired coordinates and map empty/marker cases. |
| 2 | Sourced, dated population history and validation | Population DTOs, public and protected endpoints, V1 uniqueness and verification workflow. The [recorded Beita pilot](PCBS_DEMO_IMPORT.md) verified the sourced 2017 census count (11,682), publication and live API/React reads for one of eight manifest localities. The pilot did not cover the other seven; its remaining limitations are recorded in that evidence. |
| 2 | History/events, sites/landmarks, culture and sources | Heritage controllers, link repositories and public publication tests. Live visibility and populated case need verified records. |
| 2 | Agriculture/economy/facilities as supporting data | Agriculture and facilities modules, V1 tables and OpenAPI. Confirm representative backend behavior and coverage; leave unsupported facts empty. |
| 2 | External API abstraction, timeout/failure, retry choice, rate limits and cache | Geoapify adapter, `GeocodingService`, PostgreSQL cache and ADR 0003. Confirm controlled failure/cache demo and document provider throttling versus application retry policy. |
| 3 | Provenance, roles, audit, conflicts/incomplete data and publication | Beita verified source linkage, canonical review, public projection and audit. A04 rollback is verified. Conflict authorization and rules have isolated tests; a live conflict lifecycle remains open. |
| 3 | Justified stack, relational DB, ORM/native SQL, versioned REST, auth and Docker | `ARCHITECTURE.md`, `pom.xml`, Flyway/JPA, native event-source batching, SecurityConfig, OpenAPI and Compose. A01/A02, isolated V1–V3/Hibernate/A04 and live Docker EDITOR/ADMIN evidence exist. Live VIEWER remains open. |
| 3–4 | Boundaries, alternatives, DTO mapping/validation/errors, transactions/indexes, cache, logging/tracing, environment, testing/mocks and security configuration | ADRs, architecture document, test guards, API error record, V1 indexes. Verify multi-module error consistency, log redaction/correlation or document its actual limits, and measure indexing decisions. |
| 4 | Feature branches, reviewed PRs, focused commits, member traceability and clean secrets, cohesive code and controlled dependency direction | A02 verified module dependency rules; architecture docs and Git history provide evidence. Review actual PR descriptions, merge history and member participation before submission. |
| 5 | REST conventions, structured errors, validation and Apidog | OpenAPI artifact, current response contract and published link supplied by the team. Compare endpoint inventory, schemas, JWT, role/error examples and statuses against the published revision. |
| 5 | Mandatory k6 read/write workloads, metrics, bottleneck and measured improvement | The isolated run measured both scripts before and after V4. See the performance report for results and limitations. |
| 5–6 | Overview, architecture diagram, ERD, API/security/provider discussion, deployment instructions, performance report, three ADRs | README, ARCHITECTURE, ERD, API docs, three ADRs and the measured performance report. |

**Open evidence:** complete the hosted Apidog method/schema/example comparison,
live VIEWER and conflict lifecycle, representative live domain examples, and
the team Git contribution/PR review. Provider and cache behavior are verified
with mocked transport. See the [submission checklist](../FINAL_SUBMISSION.md).

**Completed and tested:** separately recorded Java compilation, Modulith boundary
test, isolated PostgreSQL V1–V3/Hibernate/A04 tests and selected regressions.
The Beita pilot verified the running Docker datasource and Flyway history,
live EDITOR/ADMIN roles, public/protected HTTP behavior, publication and audit,
then read the same data through the API-mode Vite proxy. Headless Chrome
rendered the Arabic search and detail routes, including the 2017 value 11682.
The pilot's focused checks passed 231 Maven tests and 169 Node tests, with
no failures or skips. Earlier static checks
confirmed 120 operations in the local OpenAPI artifact and JavaScript syntax
for both k6 scripts.

**Documentation-only:** attach Git/PR participation evidence, consolidate
redacted test/demo results and effective environment/security decisions in the
submission, and attach the measured report.

**Optional under the PDF:** React UI itself and sourced elevation/land area when
available. React is still a project delivery gate for this batch. Verify it
against the real backend before presenting it as integrated.
