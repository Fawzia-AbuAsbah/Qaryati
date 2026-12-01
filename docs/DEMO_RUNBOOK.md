# Qaryati demonstration runbook

## Purpose and safety boundary

This runbook supports a safe course demonstration of the frontend's Mock Mode.
It does **not** start Spring Boot, PostgreSQL, Flyway, Docker or Geoapify, and it
does not establish that a live API, database, JWT account or external provider is
working. Treat mock UI behavior and previously recorded automated-test evidence as
different kinds of evidence.

Do not put passwords, JWTs or provider keys in slides, screenshots, shell history
or source files. Use only synthetic, non-personal examples if a live demonstration
is separately approved.

## Safe Mock Mode demonstration

1. Open a terminal at the repository root.
2. Run the frontend commands defined in `frontend/package.json`:

   ```powershell
   cd frontend
   npm install
   npm run dev
   ```

3. Open the local URL printed by Vite. Do not set
   `VITE_VILLAGE_EXPLORER_MODE=api`; Mock Mode is the default.
4. Show the Home page, then open the Village Explorer. Demonstrate search and
   the existing filters with the visible mock records.
5. Open a Village Detail from the Explorer and explain that Mock Mode demonstrates
   frontend interaction only, not a live public-Village response.
6. Open Map and show how the mock Village data appears in the map/index. Do not
   describe mock coordinates, counts or sections as production data.
7. If Geographic Catalogue controls are visible, explain the boundary precisely:
   their API-mode integration is implemented against the public Governorate and
   Local Authority contracts, while this presentation is using mock data.
8. Stop the Vite process when the demonstration ends.

The repository scripts are `npm run dev`, `npm run build`, `npm run lint`,
`npm test` and `npm run preview`. `npm test` is the package's selected
service/contract-test command, not a backend or database test.

## Suggested presentation sequence

1. **Problem and architecture:** introduce Qaryati as a Palestinian Villages
   Knowledge Platform, with a Spring Boot Modular Monolith and React/Vite client.
2. **Public discovery boundary:** show Home, Explorer, detail and map in Mock
   Mode; then point to the documented public contracts for verified, non-archived
   Village projections and Geographic Catalogues.
3. **Protected editorial boundary:** explain that Population Records, sources,
   conflicts and audit logs require a JWT-authenticated backend. The protected
   Population Records page is read-only, accepts optional positive `villageId`,
   and uses backend paging/sorting; do not present it as anonymous or mock data.
4. **Quality and traceability:** explain typed audit snapshots for Village,
   Agriculture and Community mutations. Village archive is a soft archive that
   records a DELETE audit action with a reason.
5. **Explicit workflow choices:** distinguish the two verification mechanisms.
   A manual/advisory `VerificationRecord` decision is an auditable Data Quality
   decision and does not itself change a target record's status. In contrast,
   canonical ADMIN Village review/verify changes an unarchived Village from
   `DRAFT` to `VERIFIED`; that status makes the Village eligible for the
   explicitly public Village routes. Canonical reopen returns a non-DRAFT,
   non-archived Village to `DRAFT` and removes that eligibility. Canonical
   Population and History/Heritage verification similarly control the child
   record's `VERIFIED` status; public child queries additionally require the
   parent Village to be VERIFIED and non-archived. Conflict resolution records
   a decision but does not mutate a canonical Village field.
6. **Evidence and limits:** distinguish offline/mocked test evidence from live
   integration evidence. State the remaining limits rather than simulating them.

Useful companion documents are the root [README](../README.md),
[architecture](../ARCHITECTURE.md), and
[frontend/backend contracts](integration/FRONTEND_BACKEND_CONTRACTS.md).

## Optional live demonstration prerequisites

A live API demonstration is a separate, approved activity. Before attempting
one, the team must provide all of the following:

- an isolated, explicitly disposable PostgreSQL test database -- never assume a
  development database is safe;
- a separate, freshly provisioned migration-only database when validating V3;
  the V3 migration test makes its target nonempty and that target must not then
  be reused for application/demo testing;
- a reviewed environment with database/JWT/provider configuration supplied outside
  source control;
- synthetic users and data with the required roles, created under the team's
  approved data procedure;
- confirmation that Flyway, backend startup and any provider request are in scope;
- a decision on whether Geoapify credentials and network use are permitted.

The repository contains test-only support for a future exact disposable demo
target. It is intentionally not a permission to run against `qaryati_db` or
`qaryati_test_db`, and it does not provision a database or users. The target,
its dedicated non-superuser role, successful V1--V3 migration history, and
synthetic ADMIN/EDITOR/VIEWER accounts must all be independently approved before
any live execution.

In API Mode, use `VITE_VILLAGE_EXPLORER_MODE=api` and a reviewed API proxy target.
Public browser behavior establishes only the public endpoints. Protected Population
Records and audit views additionally require an authenticated session. Geoapify
requests are not required for the Mock Mode demonstration and must not be claimed
as live-verified without a separately authorized run.

## Final presenter checklist

- Say "mock demonstration" whenever displayed data comes from Mock Mode.
- Keep credentials and local `.env` values off screen.
- Do not describe a verification decision as publication or a conflict resolution
  as a Village-data update. Explain the canonical Village lifecycle precisely:
  its ADMIN verify transition establishes public Village eligibility; advisory
  VerificationRecord decisions do not.
- Use the contract documentation for exact role/API details instead of guessing.
- Record any live-demo findings separately; they are not implied by this runbook.
