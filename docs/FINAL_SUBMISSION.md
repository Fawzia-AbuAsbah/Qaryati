# Final submission checklist

Deadline: December 3, 2026, per the extension communicated by the team. Page 6
of the original six-page specification still prints December 1.

## Traceability and pending evidence

| PDF | Required outcome | Evidence and remaining work |
| --- | --- | --- |
| 1 | Structured identity and names, administrative relationships, filtering, sorting, search and pagination | Village, governorate, local authority and names modules; V1 constraints; public and protected controller tests. The isolated Beita run verified Arabic search and a detail read. Alternative names and provenance remain optional for a particular village where evidence is absent. |
| 2 | Geography, nearby relationships and optional reliable elevation/area | Village location DTO and relational constraints, geography catalogues and relation APIs. Beita's minimal sourced description is live. Its coordinates and optional facts were left empty. |
| 2 | Dated, validated population records with reference | Population controller and verification service; V1 uniqueness; Beita's published PCBS figure, source and date verified end to end. |
| 2 | History, heritage, landmarks, culture, agriculture, economy and facilities | Domain controllers, OpenAPI, Flyway tables and tests. The Beita pilot supplied identity and population only. A populated HTTP example for each other domain has not been demonstrated. Use supported real data or an isolated, clearly labelled test fixture. |
| 2 | An external provider with isolation, timeouts, controlled retries, rate limits and caching | Geoapify adapter, provider-neutral interface, transaction and cache tests, ADR 0003. Mock-transport evidence covers both success and failure. Live provider availability and quotas were outside the verification scope. |
| 3 | Sources, conflict strategy, authorization, verification and audit | PCBS provenance, canonical village and population verification and audit entries were verified live. The service requires an explicit conflict report with at least two values, then ADMIN review and resolution. Village verification rejects OPEN or IN_REVIEW conflicts. Resolution records the decision, and canonical content changes follow their own edit/review workflow. MockMvc verifies the conflict authorization boundary. The live conflict scenario and live VIEWER remain pending. |
| 3 | Justified stack, relational database, ORM/native SQL, REST, auth and Docker | Architecture rationale covers the five criteria and alternatives. PostgreSQL migrations/constraints, JPA criteria and native event-source batching have focused evidence. Versioned REST and JWT are implemented. Isolated Docker and EDITOR/ADMIN were demonstrated. The browser is extra under the specification and was exercised in API mode. |
| 3–4 | Architecture decisions, DTO mapping/validation/errors, transactions, indexes, cache, logging/tracing, config, testing and security | Architecture/ADRs, DTOs, structured errors, rollback tests, V4 measurements, mocked provider/cache evidence and scoped test profiles. Audit records identify actor/time. `AuditLogService` currently sets correlation ID to null; request correlation is an implementation gap against the logging/tracing criterion. Keep SQL/debug logging off for the demo and keep authentication settings private. |
| 4 | Feature branches, PR workflow, focused commits, evidence of all members' contributions and clean repository; cohesive modules and intentional dependencies | Existing Git history includes feature-branch PR merges; verification branch commits are scoped. Modulith verifies dependency boundaries. Submission still needs the team contribution/PR links and review of this branch. |
| 5 | REST conventions, pagination/filter/sort where applicable, validation and consistent errors | Source-generated OpenAPI and selected MVC cases, including public read, status/role denial and structured error responses. The operation inventory is verified statically. A live response matrix for all operations has not been executed. |
| 5 | Published API documentation | 120 generated operations and 95 schemas. Published site reachable with 120 endpoint IDs and 74 matching distinct paths. Authorized hosted export comparison remains open for method, schema, authorization, headers and examples. |
| 5 | Read-heavy plus authenticated-write performance, real measurements, root cause and before/after | Measured four workloads in an isolated Docker stack. V4 was validated on that database. The search plan, metrics, write trade-offs and statistical limits are documented in the performance report. |
| 5–6 | Overview, architecture diagram, ERD, API/security/provider/deployment documentation, performance analysis and three ADRs | README, ARCHITECTURE, ERD, API docs, deployment guide and measured report, and ADRs 0001–0003. Attach those links, test evidence and the extension confirmation to the submission. |

## Final handoff in order

1. Compare the authorized Apidog export against `docs/api/openapi.json` using
   the [synchronization instructions](api/README.md). Confirm access as the
   reviewer and preserve an export with the reviewed revision. Publish only
   if a difference requires an update.
2. Verify any required live VIEWER/conflict scenario on a separately approved
   disposable target through the [verification runbook](integration/FINAL_VERIFICATION.md).
   Preserve the populated Beita demo, the performance environment and existing
   databases and volumes.
3. Prepare the evidence package: the six-page requirements, architecture
   diagram, ERD, three ADRs, API documentation, published Beita pilot, k6
   measurements and regression outputs. Attach team member and reviewed PR
   links. Address request correlation or explicitly disclose that gap to the reviewer.
4. Open a reviewed PR from `Balsam/qaryati-final-completion` to `main` only
   through the team's normal approval. Use the draft below.
5. For the demonstration, show Docker service identity and the permitted
   public Beita API/React view, its dated census number, protected provenance
   and audit, controlled provider tests, architecture/ERD, and measured
   search plans and trade-offs. The demo can stay pinned to V3. V4 has been
   validated on the isolated performance database and requires separate
   approval and extension availability before any other rollout.

## Pull request draft

**Title** — Final Qaryati verification and delivery evidence

**Summary** — Package the isolated Docker/React demonstration of verified
Beita census data, PostgreSQL publication and audit evidence, guarded k6
read/write experiment, additive V4 search indexes, authorization and
provider regressions, and the final submission checklist.

**Verification** — Cite the isolated V1–V3/Hibernate and Beita pilot, the
four measured k6 runs and V4 regression, 334 database-independent tests,
and the 120-operation OpenAPI source check. The k6 search p95 dropped from
87.59 ms to 51.98 ms in a single before/after pair. See the measured report
for the list/detail and write trade-offs.

**Review notes** — V4 requires `pg_trgm` and a suitable index creation
window. It does not change HTTP contracts. Hosted API schema/example parity,
live VIEWER/conflict evidence and request correlation remain identified
separately. Review and merge through the regular team process.
