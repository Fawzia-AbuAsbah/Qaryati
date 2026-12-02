# Qaryati

Qaryati is a Palestinian Villages Knowledge Platform developed for the Advanced
Software Engineering course. It preserves and presents structured Village,
Population, Heritage, Agriculture and Community information while keeping
editorial workflows, provenance and audit data protected.

The backend is a Java 21 / Spring Boot Modular Monolith backed by PostgreSQL.
The frontend is a React/Vite single-page application. Compose runs the backend
and a separate PostgreSQL 17 database for local development.

## Implemented delivery scope

- **Village:** protected Village management, names and relations; anonymous
  verified/non-archived Village list/detail endpoints; public Governorate and
  Local Authority catalogues.
- **Population and Heritage:** protected CRUD/workflow APIs. The frontend adds a
  read-only authenticated Population Records page with an optional `villageId`
  filter and zero-based pagination.
- **Agriculture and Community:** Agricultural Products, Village Agriculture,
  Economic Activities and Community Facilities CRUD APIs.
- **Data Quality:** sources, Village-source links, verification records, data
  conflicts and ADMIN-only Audit Log queries.
- **Audit coverage:** transactional CREATE/UPDATE/DELETE events for Agricultural
  Products, Village Agriculture, Economic Activities, Community Facilities, and
  Village create/update/soft-archive operations. A soft archive is recorded as a
  `DELETE` audit event with an explicit archive reason; it does not physically
  remove the Village row. Village names, geographic relations, governorates and
  local authorities also record transactional mutation metadata.
- **External integration:** protected Geoapify forward/reverse geocoding behind a
  provider-neutral adapter, with PostgreSQL cache storage and provider attribution.

## Access boundaries

Anonymous callers may use only `POST /api/v1/auth/login` and the public Village
GET endpoints listed in the OpenAPI public allowlist. These include village
discovery, geographic catalogues and published population and heritage sections.
Public village data is restricted to verified, non-archived villages. Public
child records also require verified status.

All other APIs require a Bearer JWT. The common CRUD policy is VIEWER read access,
EDITOR/ADMIN create and update access, and ADMIN delete access. Some workflows are
stricter: Audit Logs and verification decisions are ADMIN-only; conflict review and
resolution are ADMIN-only; Population Records remain read-only in the frontend and
VIEWER receives VERIFIED records only. Consult the endpoint contract for exceptions.

## Frontend modes

`VITE_VILLAGE_EXPLORER_MODE=mock` is the default and is suitable for a safe UI
demonstration without backend/database access. API mode supports public Village
browsing, public Village detail, Map/Explorer data and Geographic Catalogues; API
errors never fall back to mock data. Protected Population, Sources, Conflict and
Audit pages require an authenticated live API and are not simulated as real data.

## Documentation and evidence

- [Architecture, component diagram and technology rationale](ARCHITECTURE.md)
- [ERD](docs/database/QARYATI_ERD.mmd) and [database contract](docs/database/DATABASE_CONTRACT.md)
- [ADR 0001 · Modular monolith](docs/adr/0001-modular-monolith.md)
- [ADR 0002 · PostgreSQL and publication](docs/adr/0002-postgresql-provenance-and-publication.md)
- [ADR 0003 · Geocoding provider and cache](docs/adr/0003-provider-isolation-and-cache.md)
- [OpenAPI file](docs/api/openapi.json) and [Apidog import and coverage checks](docs/api/README.md)
- [Published Apidog documentation](https://rjjjfvcsel.apidog.io/)
- [Measured k6 comparison](docs/performance/VILLAGE_K6_REPORT.md) and [guarded workload scripts](performance/k6/README.md)
- [Final submission checklist and PR draft](docs/FINAL_SUBMISSION.md)
- [Executed Beita publication pilot](docs/integration/PCBS_DEMO_IMPORT.md)
- [Frontend/backend contracts](docs/integration/FRONTEND_BACKEND_CONTRACTS.md)
- [Village management contract](docs/village/VILLAGE_MANAGEMENT.md)
- [Population contract](docs/population/POPULATION_RECORDS.md)
- [Safe demonstration runbook](docs/DEMO_RUNBOOK.md)
- [Isolated Docker, Flyway, PostgreSQL and Geoapify verification](docs/integration/ISOLATED_VERIFICATION.md)

Recorded evidence includes separate isolated PostgreSQL runs, database-independent
tests and a live Docker demo. The Beita pilot verified EDITOR and ADMIN via JWT,
canonical publication and audit, and API-mode React rendering through Vite.
The public record returned 11,682 as a 2017 PCBS census figure. Provider tests
use mocked transport, and live VIEWER and conflict resolution remain separate
checks on a disposable target.

The final submission branch adds server-generated request correlation to safe
operational summaries and the existing audit correlation column. See the
[request logging runbook](docs/integration/FINAL_VERIFICATION.md#request-correlation-and-operational-logging)
for scope and test evidence.

| Recorded scope | Result | Boundary |
| --- | --- | --- |
| Approved selected PostgreSQL integration classes | 35 passed | Used the dedicated, approved test database; not a production or development database run. |
| Database-independent regression run | 216 passed | Mock/unit/controller/service/architecture coverage; no PostgreSQL or live provider claim. |
| Those two recorded runs together | 251 passed | Historical evidence from separate runs, not a current unified CI result. |
| A04 selected Java regression run | 301 passed | Included Modulith, MockMvc, service and rollback-advice tests. |
| A04 selected frontend compatibility run | 87 passed | Client, session and source contracts without a live API. |
| Final focused backend regression | 334 passed | Includes real conflict authorization in MockMvc and mocked Geoapify behavior. |
| Live isolated k6 comparison | Search mean 53.25 → 32.13 ms and p95 87.59 → 51.98 ms | 50,000 synthetic villages; zero HTTP and contract failures. One sample per version. |

From the repository root, run `node docs/api/generate-openapi.mjs --check`
to verify that the checked-in API specification matches the controller and DTO
inventory. The published Apidog landing page returned HTTP 200 and exposed
120 method/path pairs that matched the checked-in specification. Hosted schema,
authorization, response metadata and example parity remains a release check. See the
[Apidog checklist](docs/api/README.md).

## Known limitations

- Advisory verification records a decision. Canonical review/verify and reopen
  change eligibility for public access.
- Conflict resolution records a decision but does not apply a canonical value to a
  Village field.
- Isolated CREATE rollback for the A04 administrative audit additions is recorded
  in [final verification](docs/integration/FINAL_VERIFICATION.md).
  Update/delete rollback and positive audit persistence at that target remain
  [separate verification](docs/integration/ISOLATED_VERIFICATION.md).
- The project seeds roles, not demo users; live authenticated demonstrations need
  approved synthetic fixtures and an isolated database.

## Prerequisites

- Git and Docker Desktop with Linux containers and Docker Compose v2 enabled.
- On Windows, complete Docker Desktop's WSL 2 setup and start Docker Desktop.
- Internet access for base images, Maven 3.9.11, and Maven dependencies.
- Available loopback ports 8081 and 5433.

Clone the repository and open a terminal in its root. Host Java and Maven are
not needed for Docker builds. IntelliJ development still requires Java 21.

## Local environment

Copy the template (PowerShell):

```powershell
Copy-Item .env.example .env
```

Fill all four values in `.env` locally:

| Variable | Requirement |
| --- | --- |
| `DB_NAME` | A database name using letters, digits, and underscores. |
| `DB_USER` | A dedicated local database role using letters, digits, and underscores. |
| `DB_PASSWORD` | A unique randomly generated password. |
| `JWT_SECRET` | Standard Base64 encoding of at least 32 random bytes. |

Use a password manager or cryptographically secure generator. JWT configuration
decodes Base64 before checking key length; an arbitrary text password will not
work. To generate a JWT key directly into the copied `.env` without printing it,
run this once before filling in the other values (PowerShell):

```powershell
$jwtBytes = New-Object byte[] 32
$jwtRng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try { $jwtRng.GetBytes($jwtBytes) } finally { $jwtRng.Dispose() }
$envPath = Join-Path (Get-Location) '.env'
$envText = [System.IO.File]::ReadAllText($envPath)
if ($envText -notmatch '(?m)^JWT_SECRET=\r?$') { throw 'Expected one blank JWT_SECRET entry in .env' }
$envText = [regex]::Replace($envText, '(?m)^JWT_SECRET=\r?$', ('JWT_SECRET=' + [Convert]::ToBase64String($jwtBytes)))
[System.IO.File]::WriteAllText($envPath, $envText)
Remove-Variable jwtBytes, envText
```

Single-quote values containing `$` or `#` in `.env` to prevent interpolation or
comment parsing. Never commit `.env`, share it in GitHub issues, or include it
in screenshots. `.env.example` intentionally contains no credentials.
Compose reads `.env` automatically; Spring Boot launched from IntelliJ does not.
Existing shell variables override `.env`, so remove stale overrides from the
current shell before starting. Do not print environment dumps or expanded
Compose configuration; they can disclose credentials.

## Validate and start

The following are teammate startup instructions. Starting the application applies
pending Flyway migrations only to the Compose database. V4 requires `pg_trgm`
in the `public` schema, permission to install it, and a migration window suitable
for normal index creation; see the [documented V4 prerequisites](docs/performance/VILLAGE_K6_REPORT.md).
Run these commands only when you intend to create/start this isolated stack:

```powershell
docker compose config --quiet
docker compose up --build -d
```

The Docker build uses the checked-in Maven wrapper and skips all test compilation
and execution. The runtime uses Java 21 as UID/GID 10001. No database access is
needed during image creation.

Compose requires all environment values to be nonempty. The application connects
to `jdbc:postgresql://db:5432/<DB_NAME>` on the Compose network. PostgreSQL's
health check gates application startup. Flyway is enabled, clean is disabled,
and Hibernate does not generate DDL. No test profile is activated.

## Verify

```powershell
docker compose ps
docker compose logs --tail=100 app
'SELECT version, success FROM public.flyway_schema_history ORDER BY installed_rank;' | docker compose exec -T db sh -c 'exec psql -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```

Expect the database to be healthy, the application to remain running, Spring Boot
startup completion in logs, and successful migrations V1–V4. Review logs locally
and redact sensitive data before sharing them.

Open `http://127.0.0.1:8081`. Protected routes can return HTTP 401; this confirms
an HTTP response, not full application readiness. Security rules are unchanged.
Actuator health remains authenticated and no anonymous app health check is
configured. Use startup logs and the container database checks above to verify
startup. There is no default admin or seeded user; migration V2 seeds roles only.
Authenticated API verification requires an independently provisioned user.

## Persistence and shutdown

```powershell
docker compose stop
docker compose start
```

To remove this stack's containers/network while retaining database data:

```powershell
docker compose down
```

Never add `--volumes` or `-v`, prune volumes, or run Flyway clean. The
project-scoped `postgres_data` volume is mounted at `/var/lib/postgresql/data`.
No Windows PostgreSQL data directory is mounted or accessed. Keep the same
checkout directory/project name to reuse the same volume; changing the Compose
project name creates a separate stack and volume.

## IntelliJ and tests

The existing property files and local workflow are unchanged: IntelliJ can still
use Windows PostgreSQL on `localhost:5432/qaryati_db`, with `DB_PASSWORD` and
`JWT_SECRET` supplied in its run configuration. Compose uses host ports 5433 and
8081, leaving Windows PostgreSQL on 5432 and the usual local app port 8080 free.
Host database tools can connect to the Compose database at `127.0.0.1:5433` using
the credentials from `.env`.

The test profile remains `localhost:5432/qaryati_test_db`. Do not point tests at
the Compose application database or run a broad Maven test command as a Docker
verification step. Some tests start the full Spring context, apply migrations,
or require explicit database-verification guards. Follow the module-specific
documents under `docs/` for separately authorized integration testing.

## Troubleshooting and limits

- **Missing variable:** populate every entry in `.env`; use
  `docker compose config --quiet` to validate without printing expanded values.
- **Docker unavailable:** install/start Docker Desktop, enable Linux containers,
  and reopen the terminal if Docker is absent from PATH.
- **Port already allocated:** identify the listener on 8081 or 5433. Do not stop
  Windows PostgreSQL or change its port; deliberately select another Docker
  host binding if needed. Container database connections remain on `db:5432`.
- **Database healthy but app fails:** `pg_isready` checks server readiness, not
  credentials or migration success. Inspect local application logs for the cause.
- **Credentials changed after first startup:** PostgreSQL initialization variables
  do not update users/passwords in an existing volume. Restore the matching local
  configuration or plan an authorized credential rotation; do not delete data.
- **JWT startup failure:** check Base64 validity and decoded length of at least
  32 bytes without printing the key. Changing the key invalidates existing tokens.
- **Migration error:** preserve logs and data; do not edit applied migrations,
  enable baseline-on-migrate, or use clean as a workaround.
- **Database restart:** startup dependencies do not guarantee runtime recovery.
  Check app logs and deliberately restart only the Compose app if necessary.

This is a local team development setup. PostgreSQL's initialization role has
administrative privileges inside its isolated container. Environment values can
be read by users with Docker access; use a managed secret system and separate
migration/runtime roles for production.

Base images are constrained to Java 21 and PostgreSQL 17, but their tags receive
updates. Exact byte-for-byte image reproducibility requires reviewed digest pins;
the Maven wrapper distribution also currently has no configured SHA-256 checksum.
PostgreSQL 17 migration execution and a full container startup must be verified
separately before declaring runtime compatibility proven.
