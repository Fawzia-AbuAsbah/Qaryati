# ADR 0001 · Modular monolith with domain boundaries

**Status** · Accepted and implemented.

## Context

The backend needs independently understandable village, population, heritage,
agriculture, community, data quality, integration and security capabilities.
Verification and audit writes require coordination across those boundaries.
The team also needs a single reproducible deployment for the course.

## Decision

Deploy one Java 21 Spring Boot application and organize it by domain. Keep
controllers, services, DTOs and persistence inside each module. Cross-module
Java calls use named interfaces such as `village::lookup`,
`dataquality::integration` and `security::users`. Expose HTTP DTOs under
`/api/v1`. Keep the token-based authorization checks in the backend.

## Alternatives and trade-offs

- A global layered monolith has the same simple deployment and transactions.
  Ownership is harder to enforce when controllers and repositories share
  global layers.
- Microservices enable independent deployment and scaling. They add network
  failures and require coordination for verification and audit writes that
  currently share one database transaction.
- The selected structure makes boundaries testable and keeps cross-module
  workflows local. Modules still share one release, one process and database
  resources. SQL dependencies on shared tables must be reviewed separately
  because Java boundary checks cannot see them.

## Evidence and verification

- [Application entry point](../../src/main/java/com/qaryati/QaryatiApplication.java)
- [Village lookup contract](../../src/main/java/com/qaryati/village/api/package-info.java)
- [Audit contract](../../src/main/java/com/qaryati/dataquality/api/AuditWriter.java)
- [Security configuration](../../src/main/java/com/qaryati/security/config/SecurityConfig.java)
- [Module boundary test](../../src/test/java/com/qaryati/ModulithArchitectureTest.java)

Run the standalone Modulith test to detect cyclic dependencies and access to
internal types. The A04 verification included a passing run. Use isolated
integration tests to establish transactional behavior across module calls.
