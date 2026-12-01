# ADR 0002 · PostgreSQL, provenance and publication

**Status** · Accepted and implemented.

## Context

An observation or historical claim must retain its source. Staff need to review
drafts without making them visible to anonymous readers. Concurrent edits must
respect the same integrity rules as single requests.

## Decision

Use PostgreSQL foreign keys, unique constraints and explicit association tables.
Map routine persistence through JPA and manage versioned DDL with Flyway. Use
native SQL for operations needing atomic conflict handling, explicit row locks
or a batch lookup over a typed link table. Default the application schema
to Flyway management and validate mappings in the test profile.

Keep advisory verification separate from canonical lifecycle transitions.
Canonical review checks role, state, current review token and appropriate source
or parent prerequisites. Anonymous child data requires an eligible parent and
verified child. Keep provenance and audit metadata in protected contracts.

## Alternatives and trade-offs

- Flexible documents would allow sparse heterogeneous data, at the cost of
  enforcing relational references and uniqueness across documents elsewhere.
- A generic polymorphic source link simplifies adding target types but loses
  direct target foreign keys. Typed link tables have more mapping code and
  preserve database-enforced ownership.
- JPA alone covers standard CRUD. Native SQL gives precise PostgreSQL semantics
  for selected hot or concurrency-sensitive paths and ties those paths to the
  shared schema. Publication gates intentionally limit what an anonymous
  client can display, including granular source attribution.

## Evidence and verification

- [Schema and constraints](../../src/main/resources/db/migration/V1__initial_schema.sql)
- [Verification origin constraint](../../src/main/resources/db/migration/V3__verification_record_origin.sql)
- [Atomic citation insert](../../src/main/java/com/qaryati/dataquality/repository/VillageSourceRepository.java)
- [Canonical village review](../../src/main/java/com/qaryati/village/service/VillageVerificationService.java)
- [Public population contract](../../src/main/java/com/qaryati/population/dto/PublicPopulationRecordResponse.java)

Check DTO and transition behavior without a database. On separately approved
PostgreSQL targets, verify schema history, concurrent lock behavior, rollback
and anonymous visibility. A previous isolated migration test passed V1–V3.
That evidence does not establish the state of the real-data database.
