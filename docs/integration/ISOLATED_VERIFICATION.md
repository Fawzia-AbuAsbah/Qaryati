# Isolated deployment, database and provider verification

The steps below require separate approval for provisioning, migration, or
service startup. The B01–C02 batch prepares them offline. Never run them
against `qaryati_db`, `qaryati_test_db`, `qaryati_real_data` or
`qaryati_v3_migration_20261130`.

## B01 · Docker rehearsal

- The [Dockerfile](../../Dockerfile) uses a Java 21 build and a Java 21
  runtime as UID/GID 10001. Packaging skips test compilation and execution.
  The [.dockerignore](../../.dockerignore) allowlists the packaging inputs
  and excludes local credential files. Keep secrets outside the source tree.
- [Compose](../../compose.yaml) gives PostgreSQL its own persistent named
  volume. The host bindings are loopback 5433 for PostgreSQL and loopback
  8081 for the API. The container datasource uses `db:5432`.
  Use a new Compose project name, verify both host ports are unused, and
  confirm the project has no existing containers or volume before startup.
- Give the approved environment a private env file with a fresh disposable
  DB name, dedicated username and password, and a separate Base64 JWT key of
  at least 32 random bytes before encoding. The default PostgreSQL image
  initializes `POSTGRES_USER` as a superuser for that cluster. This local
  Compose setup is for an isolated rehearsal. Before production-like use,
  provision a separate least-privilege application role and migration role.
- Leave `APP_GEOCODING_GEOAPIFY_APIKEY` empty for the rehearsal. If a separate
  live provider check is approved, inject it from private configuration and
  keep dumps of container environment and transport debug logs disabled.
- Once approved, use `docker compose --env-file <private-file> -p qaryati_b01_isolated config --quiet`
  first. Then use the same file and project name with `up --build -d`.
  The database health check gates application startup and tests server
  readiness. It does not verify schema history, permissions or HTTP.
  Inspect startup and migrations, verify the public API, record commit and
  image versions, and verify persistence across an approved restart.
  Stop with the same project name and preserve its volume for evidence.

## B02 · Fresh migration qualification

V1 builds 27 application tables in `public` and their PostgreSQL constraints
and indexes. V2 adds the three application roles. V3 adds the nullable
verification origin and its check constraint. V2 is the only data seed. The
application and Compose normally use `ddl-auto=none`, while the dedicated
integration profile uses `validate` with Flyway disabled against a prepared
schema.

1. Obtain separate approval to provision a fresh PostgreSQL 17 instance or
   isolated database on an approved server. Reserve a new name such as
   `qaryati_b02_v3_check_20261201` and a dedicated non-superuser owner such
   as `qaryati_b02_migrator`. Verify server and database name, owner, UTF-8,
   address and port, current user, effective `CONNECT`, `USAGE` and
   `CREATE` on `public`, and exclusive use under a read-only connection.
   Verify that `public` already exists and contains no user objects or
   `flyway_schema_history`. Reject any unexpected objects, prior migration
   rows, or mismatched connection identity. Do not baseline, clean or reuse
   a populated database.
2. Use an independently reviewed Flyway CLI matching the Boot-managed
   Flyway 12.4.0 version. The repository does not bundle that CLI. Start it
   with an explicit private configuration, verified JDBC URL and owner for
   the new target. Inject `FLYWAY_PASSWORD` privately into the process.
   Verify the effective URL, role, configuration sources and working
   directory before any migration. The nonsecret settings are:

   ```properties
   flyway.locations=filesystem:src/main/resources/db/migration
   flyway.schemas=public
   flyway.defaultSchema=public
   flyway.table=flyway_schema_history
   flyway.createSchemas=false
   flyway.target=3
   flyway.validateOnMigrate=true
   flyway.cleanDisabled=true
   flyway.baselineOnMigrate=false
   flyway.outOfOrder=false
   ```

3. Only after the separate migration approval, run `flyway -configFiles=<private-file> info`,
   then `flyway -configFiles=<private-file> migrate` and
   `flyway -configFiles=<private-file> validate` with the same reviewed
   environment. Verify successful history `1, 2, 3`, exactly the expected
   role seeds, no users or village content, and V3's nullable origin
   constraint. Before testing a transition containing existing V2 rows,
   reserve a second target and explicitly approve that test.
4. For Hibernate compatibility, separately start or initialize an approved
   app test context with the verified migrated schema, Flyway and SQL init
   disabled and Hibernate `validate`. The offline compile does not verify
   Hibernate's actual database metadata comparison.

The existing `DatabaseMigrationIntegrationTest` guard is fixed to the
historical migration-only target. It uses the publicly readable
`pg_user_mappings` view and checks freshness with the dedicated role.
Changing the URL or opt-in flag cannot make that test a qualification of
the new database. The separate CLI procedure avoids reusing the protected
target or weakening that guard.

## B03 · Administrative rollback and event source linkage

The new `AdministrativeAuditAndEventLinksIntegrationTest` is excluded by
default and requires `a04-verification` and its early guard. The test uses
the real service, persistence and audit layers with a Mock web environment
and a mocked Geoapify transport. Its four rollback cases flush a create,
trigger the real audit missing-actor rejection, and check database state
after rollback. The batch test inserts fixture links in reverse order and
checks ascending source IDs, an event with no sources, and an empty request.
Fixture writes are limited to rollback transactions with synthetic markers.

The guard accepts only `127.0.0.1:5432/qaryati_a04_verify_20261201` as its
dedicated non-superuser owner `qaryati_a04_verify_runner`. An authorized
PostgreSQL maintenance connection is needed to confirm both names are unused
and provision them. Stop if the database or role already exists. Confirm
exclusive use independently. After applying V1–V3 under the approved
configuration, supply `A04_VERIFY_DB_PASSWORD` and `JWT_SECRET` through
private process configuration. The guard verifies the database identity on
every JDBC connection and checks migration history before loading the test
context. The profile disables Flyway and uses Hibernate validation.

With the approved target checked and overrides cleared, set
`QARYATI_A04_VERIFICATION_TESTS=verified-disposable-a04-target` for this execution
only. Run the following from the repository root, replacing the executable
with the verified local Maven 3.9.11 path:

```powershell
& $mavenCmd -o "-Dmaven.repo.local=$env:USERPROFILE/.m2/repository" `
  "-Dtest=com.qaryati.integration.demo.AdministrativeAuditAndEventLinksIntegrationTest" test
```

Do not run blanket `test` selections. Several legacy integration classes
have different guarded targets. Their presence does not authorize them.
The new test covers create rollback, plus actual batch SQL. Update/delete
rollback for all four resources and positive audit persistence at the same
target remain separate verification. The current HTTP error contract can
be checked without PostgreSQL by selecting the existing MockMvc classes.

## C01–C02 · Geoapify failure behavior

| Condition | Behavior |
| --- | --- |
| Forward / reverse | UTF-8 encoded GET to `/search?text=…` or `/reverse?lat=…&lon=…`, with JSON format and the Geoapify query key. |
| Missing key or unsafe base configuration | 503 before transport. The base must use HTTPS and omit embedded credentials, a query and a fragment. Keep it on an approved origin. |
| Timeout | 2 seconds to connect, 5 seconds per request by default. The timeout path returns 504 without retry. |
| Provider 429 | 429 without retry. The provider response body and headers are not forwarded. There is no geocoding-specific distributed limiter. |
| Other provider 4xx | 502 without retry. |
| Provider 5xx / ordinary I/O | One retry by default, capped at one. Exhaustion returns 502. Interruptions restore the interrupt flag and return 502 without retry. |
| Missing or malformed data | 502 when the shape or coordinates are invalid. An empty results array is a valid success. |
| Cache hit / miss | A valid unexpired hit skips transport. Miss, invalid cached data and expiry fetch again. TTL defaults to 24 hours. Provider plus SHA-256 of the normalized query identifies the cache row. |
| Provider failure after expiry | Failure propagates with the mapped status. An expired result is not served as fallback. Concurrent misses can still call the provider independently. |
| Attribution and sensitive data | Mapped response preserves provider attribution and available upstream attribution. Workflow sends location input to the approved provider. No raw provider payload or request URI is returned. Failures retain only their category, without URI-bearing transport/parser causes. Disable HTTP-client URL logging because the upstream request includes the key. |

Unit and standalone MVC tests use mock transport, cache or service. They
establish failure handling without provider traffic. A live provider
credential, outbound network approval and an approved cache environment
are still required to verify the deployed integration.
