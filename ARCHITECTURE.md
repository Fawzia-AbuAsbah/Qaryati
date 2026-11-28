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

Village archive is a soft archive: the row remains present, `archivedAt` is set,
and the audit writer records a `DELETE` action with an explicit archive reason.
Verification decisions and conflict resolution intentionally record workflow data
only; neither automatically changes a Village status or canonical Village field.

## Persistence and migrations

PostgreSQL is the relational store. Spring Data JPA maps domain entities and
Flyway manages the checked-in schema migrations. Hibernate is configured for
schema validation rather than production DDL generation. Existing Flyway
migrations must not be edited after use.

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
