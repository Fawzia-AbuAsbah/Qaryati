# Qaryati Software Architecture

## Overview

Qaryati is a Palestinian Villages Knowledge Platform implemented as a Java 21
Spring Boot Modular Monolith with a React/Vite frontend. The system separates
anonymous public Village discovery from protected editorial, workflow and data
quality operations.

The implementation uses PostgreSQL, Spring Data JPA, Flyway, Spring Security
Bearer JWT authentication, Bean Validation and Spring Modulith architecture
verification. The application is not a microservice system: modules run in one
deployable Spring Boot process and communicate through explicit Java contracts
where a cross-module dependency is required.

## Technology stack and architecture rationale

The backend must preserve the relationships between villages, observations and
their sources while supporting versioned REST, authentication, authorization,
and auditable changes. The criteria below follow the official project
specification, page 3. The alternatives are evaluated against the current
requirements and codebase. No comparative implementation or benchmark is
claimed.

### Versions and responsibilities

| Technology | Version and role in Qaryati |
| --- | --- |
| Java and Spring Boot | Java **21** is the compilation target and container runtime. Spring Boot **4.1.1** supplies Spring MVC, validation and application configuration for the versioned API. |
| Spring Modulith | **2.1.1**, pinned in [pom.xml](pom.xml). It models the nine packages listed below as application modules and supports verifying their dependencies without starting the server. |
| PostgreSQL and JDBC | Compose targets PostgreSQL **17** with `postgres:17-bookworm`. The tag does not pin a PostgreSQL patch release. The Boot-managed PostgreSQL JDBC driver is **42.7.13**. |
| Spring Data JPA and Hibernate | Spring Data JPA **4.1.1** supplies repositories for entities mapped with Jakarta Persistence **3.2.0**. Hibernate ORM **7.4.5.Final** implements the persistence mapping. |
| Flyway | **12.4.0**, with the PostgreSQL database module. Versioned SQL defines the schema, seeds application roles and adds verification origin. |
| Spring Security and JWT | Spring Security **7.1.1** protects routes and validates Bearer JWTs through its resource-server support. The resolved JOSE library is Nimbus **10.9.1**. JWT is the token format and **HS256** is the configured signing algorithm. |
| Maven and Docker | The [Maven Wrapper](.mvn/wrapper/maven-wrapper.properties) specifies Wrapper **3.3.4** and Maven **3.9.11**. The [Dockerfile](Dockerfile) builds with a Temurin 21 JDK and runs the jar on a Temurin 21 JRE as a non-root user. [Compose](compose.yaml) defines the application and PostgreSQL infrastructure, including a database health check and persistent volume. Docker Engine and Compose CLI versions are not pinned by the repository. |

Versions inherited from Spring Boot match the dependency versions recorded in
the local A02 Surefire report. The sources for the configuration are
[pom.xml](pom.xml), the [application properties](src/main/resources/application.properties)
and the [deployment instructions](README.md#prerequisites).

### Fit against the five assessment criteria

| Criterion | Why the current stack fits |
| --- | --- |
| Maintainability | Java types and DTOs make request contracts explicit. Domain packages keep business rules, mapping and persistence near the feature they serve. Public Java contracts such as `VillageLookupApi` and `AuditWriter` allow consumers to use a capability without importing its internal repositories or entities. See [village lookup](src/main/java/com/qaryati/village/api/VillageLookupApi.java) and [audit contract](src/main/java/com/qaryati/dataquality/api/AuditWriter.java). |
| Security | The stateless Bearer configuration centralizes authentication and the public-route allowlist. Method and service checks enforce domain permissions. Password verification uses BCrypt, and the signing key comes from environment configuration. The default access-token lifetime is 15 minutes. See [SecurityConfig](src/main/java/com/qaryati/security/config/SecurityConfig.java), [PasswordEncoderConfig](src/main/java/com/qaryati/security/config/PasswordEncoderConfig.java), [JwtConfig](src/main/java/com/qaryati/security/config/JwtConfig.java) and [application.properties](src/main/resources/application.properties). |
| Testability | Maven provides separate MVC, JPA, Security and Modulith test support. `ModulithArchitectureTest` verifies the compiled structure without a Spring context, Flyway or PostgreSQL. The recorded A02 run passed one test. Database integration tests can separately exercise real PostgreSQL constraints and migration behavior under their guards. See [architecture test](src/test/java/com/qaryati/ModulithArchitectureTest.java) and [migration test](src/test/java/com/qaryati/DatabaseMigrationIntegrationTest.java). |
| Scalability | Paginated village endpoints bound response sizes, while indexes support common filters and relationships. A stateless access token avoids server-side authentication sessions. The geocoding cache can reduce repeated calls to the external provider. These are design provisions. Database capacity, multi-instance behavior and throughput still require measurement, and the login limiter is local to each process. See [VillageController](src/main/java/com/qaryati/village/controller/VillageController.java), [V1 indexes](src/main/resources/db/migration/V1__initial_schema.sql), [GeocodingService](src/main/java/com/qaryati/integration/service/GeocodingService.java) and [login limiter](src/main/java/com/qaryati/security/ratelimit/LoginRateLimitService.java). |
| Development efficiency | Spring MVC, Bean Validation, JPA and transaction management provide reusable patterns for implementing multiple domain resources. The Maven parent and Modulith BOM coordinate dependencies, and the Docker build packages one backend artifact. This reduces integration work for the current Java codebase. It also adds framework conventions and mapping code that team members must understand. See [pom.xml](pom.xml), [PopulationRecordRequest](src/main/java/com/qaryati/population/dto/PopulationRecordRequest.java), [Dockerfile](Dockerfile) and [setup instructions](README.md#validate-and-start). |

### Backend alternatives

| Permitted option | Fit and trade-off for Qaryati |
| --- | --- |
| Node.js with Express | A small routing and middleware core gives the team flexibility over validation, authorization, ORM and architecture rules. For Qaryati, the team would need to assemble those conventions across the domain modules and keep them consistent. [Express](https://expressjs.com/) |
| Node.js with NestJS | TypeScript modules, controllers and injected providers could support similar domain boundaries and share a language with React. A switch would still require selecting and verifying the ORM and migrations, and reimplementing the established authorization, transaction and architecture checks. [NestJS modules](https://docs.nestjs.com/modules) |
| Python with Django REST Framework | Django's ORM and DRF serializers and permissions suit a relational CRUD API. The team would need to reproduce Qaryati's locking, publication and audit behavior and define equivalent checks for module dependencies. [Django REST Framework](https://www.django-rest-framework.org/) |
| Python with FastAPI | Type-driven request validation and OpenAPI generation fit an API-first project. Persistence, migrations and transactional audit would need separately selected components and consistent conventions across modules. [FastAPI](https://fastapi.tiangolo.com/) |

All four alternatives can satisfy the required outcomes. Spring Boot fits the
implemented project because the existing Java domains already share typed
contracts, relational transactions, authorization and executable checks for
module boundaries.

### Modular monolith and persistence trade-offs

A traditional layered monolith could use the same deployment and transactions.
Organizing the whole application primarily by controllers, services and
repositories would make feature ownership less explicit. Qaryati keeps those
layers inside each domain package. The named module interfaces and
`ApplicationModules.verify()` give the project an executable check for cycles
and access to internal types.

Microservices would offer independent deployment and scaling, with additional
network failure modes and coordination for changes spanning domains. For
example, canonical village verification changes status and records the audit
and decision in a local transaction. A single backend deployment keeps that
transaction local and simplifies operation. It also means modules share the
release process and runtime resources, so resource contention remains a
possibility. Shared database dependencies need explicit treatment even when the
Java interfaces are clean. See [VillageVerificationService](src/main/java/com/qaryati/village/service/VillageVerificationService.java)
and [ModulithArchitectureTest](src/test/java/com/qaryati/ModulithArchitectureTest.java).

PostgreSQL is a fit because village identity, administrative affiliation,
population observations and sources require enforceable relationships. V1
enforces, for example, that a local authority belongs to the village's
governorate, and that one population observation is unique by village, year,
methodology and source. JPA handles routine persistence and enables repository
queries within service transactions. Flyway keeps schema evolution reviewable
and ordered across environments. V1 creates the schema, V2 inserts
`VIEWER`, `EDITOR` and `ADMIN`, and V3 adds the constrained, nullable
verification origin. The default application and Compose use Hibernate
`ddl-auto=none`. The test profile uses `validate`. See [V1](src/main/resources/db/migration/V1__initial_schema.sql),
[V2](src/main/resources/db/migration/V2__seed_roles.sql),
[V3](src/main/resources/db/migration/V3__verification_record_origin.sql) and
[test configuration](src/test/resources/application-test.properties).

Native SQL is reserved here for concrete database semantics. In
`VillageSourceRepository.insertIfAbsent()`, PostgreSQL's
`ON CONFLICT DO NOTHING` preserves the notes on an existing citation even
when a competing insert targets the same key. In
`VillageExistsRepository.lockForUpdate()`, `JdbcTemplate` reads and locks
the village row in the caller's JPA transaction before a related operation.
This makes the locking behavior explicit and introduces a dependency on the
shared schema and PostgreSQL behavior. The module test checks Java
dependencies. Database tests cover SQL behavior. See
[citation repository](src/main/java/com/qaryati/dataquality/repository/VillageSourceRepository.java)
and [village lock repository](src/main/java/com/qaryati/dataquality/repository/VillageExistsRepository.java).

## Component overview

```mermaid
flowchart LR
    Client["REST clients and optional React UI"] --> API["Spring MVC and Spring Security"]
    API --> Domain["Domain modules and Data Quality"]
    Domain --> PK["PostgreSQL schema managed by Flyway"]
    API --> Geocoding["Geocoding provider adapter"]
    Geocoding --> PK
    Geocoding --> Geoapify["Geoapify"]
```

The domain modules share a deployment and call each other through named Java
interfaces as needed. [ADR 0001](docs/adr/0001-modular-monolith.md) records the
deployment and boundary decision. [ADR 0002](docs/adr/0002-postgresql-provenance-and-publication.md)
records persistence and publication choices. [ADR 0003](docs/adr/0003-provider-isolation-and-cache.md)
records external integration and cache choices. See the [ERD](docs/database/QARYATI_ERD.mmd)
and [OpenAPI import guide](docs/api/README.md) for the storage and HTTP contracts.

## Module structure

| Module | Implemented responsibility |
| --- | --- |
| Village | Village lifecycle, public Village projections, Governorates, Local Authorities, names, relations and the public `VillageLookupApi`. |
| Population | Population record CRUD, role-sensitive reading, pagination and Village validation through the public lookup API. |
| Heritage | Historical events, sites, cultural heritage, Village history, source links and related audit flows. |
| Agriculture | Agricultural Products and Village Agriculture CRUD. |
| Community | Economic Activities and Community Facilities CRUD. |
| Data Quality | Sources, source links, verification records, data conflicts, append-only audit logs and public typed audit-writing contracts. |
| Integration | Provider-neutral Geoapify forward/reverse geocoding, cache persistence and provider attribution. |
| Security | Login, JWT resource-server integration, role conversion, authorization and login rate limiting. |
| Common | Shared error and technical concerns only. |

Business modules commonly use `controller`, `service`, `repository`, `entity`,
`dto` and `mapper` packages. Controllers validate/translate HTTP requests;
services own business rules and transaction boundaries; repositories own
persistence access; DTOs prevent entities and provider formats from becoming API
contracts.

## Modular boundaries

Each module owns its entities and repositories. A consuming module must not use
another module's internal JPA entity, repository or service. For example,
Population, Agriculture and Community validate Village references through the
public `VillageLookupApi`, not `VillageRepository`.

Data Quality exposes `AuditWriter`, `AuditAction` and typed immutable snapshot
records. Domain services capture allowlisted before/after snapshots, flush their
mutation, then call the writer inside the same REQUIRED transaction. An audit
failure propagates and rolls back the domain mutation. Typed snapshots avoid raw
entity serialization and deliberately omit sensitive values and selected free
text. Current typed coverage includes Village, Agricultural Product, Village
Agriculture, Economic Activity and Community Facility mutations.

Village archive is a soft archive. The row remains present, `archivedAt` is set,
and the audit writer records a `DELETE` action with an explicit archive reason.
Advisory verification and conflict resolution record workflow decisions.
Canonical verification and reopening explicitly change record status and public
eligibility.

## Persistence and migrations

### DTOs, validation and transactions

Controllers accept request DTOs and return response DTOs. Public projections
expose only the fields approved for anonymous readers. Bean Validation handles
input shape and cross-field checks. Services enforce authorization, lifecycle
rules and reference validity, and PostgreSQL constraints protect persisted data
under concurrent writes.

Village names, geographic relations, governorates and local authorities now
record create, update and delete actions through `AuditWriter`. These entries
identify the record, actor, action and time without copying request payloads.
Each write flushes its domain change before recording the audit within the same
transaction. A failure propagates to the caller so Spring rolls back the
transaction. The governorate regression test verifies this through Spring advice
with a mock transaction manager. Later [isolated verification](docs/integration/FINAL_VERIFICATION.md)
records real PostgreSQL CREATE rollback coverage for these additions.
Update/delete rollback and positive audit persistence at that target remain
[separate verification](docs/integration/ISOLATED_VERIFICATION.md).

The historical event listing fetches source links once per nonempty page and
retains the existing page order and response schema. Query count and latency
under real load still require measurement.

PostgreSQL is the relational store. Spring Data JPA maps domain entities and
Flyway manages the checked-in schema migrations. The default application and
Compose disable Hibernate schema changes, while the test profile validates the
schema. Existing Flyway migrations must not be edited after use.

Database-backed tests require explicit approval and an independently verified
isolated database. They must never target a development database by assumption.
`qaryati_db` is not a test target. See the root README and integration contracts
before starting services or migrations.

## Security and API boundaries

The application is stateless and uses Bearer JWT authentication. Method-level
authorization supplements the global rule that all routes are authenticated
unless explicitly allowlisted.

Anonymous routes are limited to login and public Village GET routes:

- `POST /api/v1/auth/login`
- `GET /api/v1/public/villages` and `GET /api/v1/public/villages/{id}`
- `GET /api/v1/public/governorates`
- `GET /api/v1/public/local-authorities`
- `GET /api/v1/public/villages/{villageId}/population-records`
- `GET /api/v1/public/villages/{villageId}/{section}` for the historical
  overview, historical events, heritage sites and cultural heritage

Public Village projections expose only VERIFIED, non-archived Villages. Protected
domain APIs generally allow VIEWER reads, EDITOR/ADMIN creates and updates, and
ADMIN deletion. Audit-log queries and verification decisions are ADMIN-only;
workflow contracts document their own exceptions.

## External geocoding integration

The Integration module hides Geoapify response formats behind a provider-neutral
`GeocodingProvider` interface. Protected search/reverse endpoints return internal
DTOs with required provider attribution. A PostgreSQL geocoding cache is checked
before provider calls and stores valid results with expiry information. Provider
credentials are environment configuration, never source code or frontend values.

Geoapify integration has mocked HTTP/unit coverage. It has not been represented
as a completed live-provider verification in this documentation.

## Frontend integration boundary

The React/Vite frontend uses API adapters rather than backend entities. Public
Village collection DTOs retain seven fields; public detail DTOs retain eleven
fields. Geographic catalogues use the public Governorate and Local Authority
endpoints. Authenticated Population Records browsing uses the protected
`/population-records` API with `villageId`, zero-based paging and backend-defined
sorting.

`VITE_VILLAGE_EXPLORER_MODE=mock` is the default. API mode is explicitly enabled
for public Village browsing and Geographic Catalogues; it does not fall back to
mock data after API failure. Protected frontend pages use authenticated clients
independently of the public browsing mode. See [frontend/README.md](frontend/README.md).

## Verification boundaries

The repository contains database-independent unit, controller, adapter,
authorization-policy and architecture tests, alongside guarded PostgreSQL
integration tests. Mocked/frontend test results establish contract behavior, not
live browser, authentication, provider or deployment behavior. Docker, Flyway,
database, Geoapify and performance runs require separately approved environments.

## Further references

- [Root setup and safety guidance](README.md)
- [API integration contracts](docs/integration/FRONTEND_BACKEND_CONTRACTS.md)
- [Village lifecycle contract](docs/village/VILLAGE_MANAGEMENT.md)
- [Demo runbook](docs/DEMO_RUNBOOK.md)
