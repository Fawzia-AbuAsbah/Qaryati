# Final submission checklist

Deadline: December 3, 2026, per the extension communicated by the team. Page 6
of the original six-page specification still prints December 1.

Current submission requires only the [GitHub repository link](https://github.com/Fawzia-AbuAsbah/Qaryati),
not a separate report. The branch handoff and PR draft below are retained as
historical context, not current submission prerequisites.

## F01 evidence by specification page

| Page | Classification | Repository evidence and boundary |
| --- | --- | --- |
| 1 | **VERIFIED** | [VillageRequest](../src/main/java/com/qaryati/village/dto/VillageRequest.java), [VillageNameController](../src/main/java/com/qaryati/village/controller/VillageNameController.java) and [VillageService](../src/main/java/com/qaryati/village/service/VillageService.java) cover identity, English names, aliases, naming origin, affiliations, and query controls. The [Beita pilot](integration/PCBS_DEMO_IMPORT.md) verified Arabic search and detail. |
| 2, geography/population | **VERIFIED** | [VillageRelationController](../src/main/java/com/qaryati/village/controller/VillageRelationController.java), [V1](../src/main/resources/db/migration/V1__initial_schema.sql) and [PopulationRecordRequest](../src/main/java/com/qaryati/population/dto/PopulationRecordRequest.java) cover geo relationships, location fields, historical population uniqueness and validation. Beita has sourced description and a dated census count; unsupported coordinates and optional elevation/area are absent. |
| 2, heritage/community | **PARTIALLY VERIFIED** | [PublicHeritageController](../src/main/java/com/qaryati/heritage/controller/PublicHeritageController.java), [heritage publication tests](../src/test/java/com/qaryati/heritage/PublicHeritagePublicationTest.java), [agriculture](../src/main/java/com/qaryati/agriculture/controller/VillageAgricultureController.java), [economy](../src/main/java/com/qaryati/community/controller/EconomicActivityController.java) and [facilities](../src/main/java/com/qaryati/community/controller/CommunityFacilityController.java). Populated live examples for these domains were outside the authorized Beita pilot. |
| 2, external API | **VERIFIED with mocks** | [Geoapify adapter](../src/main/java/com/qaryati/integration/adapter/GeoapifyGeocodingProvider.java), [adapter tests](../src/test/java/com/qaryati/integration/adapter/GeoapifyGeocodingProviderTest.java) and [cache tests](../src/test/java/com/qaryati/integration/service/GeocodingServiceTest.java) cover timeout/failure, bounded retry, rate limit, caching and isolation. No live provider call was needed. |
| 3, data quality | **PARTIALLY VERIFIED** | [Conflict service](../src/main/java/com/qaryati/dataquality/service/DataConflictService.java), [canonical village verification](../src/main/java/com/qaryati/village/service/VillageVerificationService.java), [authorization/lifecycle tests](../src/test/java/com/qaryati/dataquality/controller/DataConflictAuthorizationTest.java) and [live provenance/audit evidence](integration/PCBS_DEMO_IMPORT.md). Live VIEWER and conflict lifecycle are pending. |
| 3, stack rationale | **DOCUMENTED ONLY** | [Architecture](../ARCHITECTURE.md) supplies the written justification on maintainability, security, testability, scalability and development efficiency, including technology and topology alternatives. |
| 3, DB/API/auth/deployment | **VERIFIED within tested scope** | [JPA criteria](../src/main/java/com/qaryati/village/service/VillageService.java), [native batch query evidence](integration/ISOLATED_VERIFICATION.md), [SecurityConfig](../src/main/java/com/qaryati/security/config/SecurityConfig.java) and [isolated Docker](../compose.demo.yaml). Versioned API, relational migration/Hibernate, EDITOR/ADMIN and demo startup were verified. The course treats React as optional; the real API-mode demo was nevertheless tested. |
| 3–4, engineering | **VERIFIED offline, plus recorded integration evidence** | [Modulith](../src/test/java/com/qaryati/ModulithArchitectureTest.java), [structured errors](../src/main/java/com/qaryati/common/response/ApiErrorResponse.java), [transaction rollback](integration/ISOLATED_VERIFICATION.md), [security settings](../src/main/java/com/qaryati/security/config/JwtConfig.java), [logging and environment runbook](integration/FINAL_VERIFICATION.md) and [V4/caching](performance/VILLAGE_K6_REPORT.md). The new request ID implementation was verified offline. |
| 4, version control | **PARTIALLY VERIFIED** | Commits, PRs and merges below. Formal review approval is **MISSING** in the sampled GitHub PR records. The final team roster and author mapping should be confirmed by the team. |
| 5, REST and documentation | **VERIFIED locally / PARTIALLY VERIFIED hosted** | [Generated OpenAPI](api/openapi.json) and [MVC tests](../src/test/java/com/qaryati/village/controller/PublicVillageControllerTest.java) cover validation, named versioned resources, paging/query behavior and structured errors. All 120 published method/path pairs match. Full schema, security, role, status/header and example parity requires a publisher export. |
| 5, performance | **VERIFIED** | [Measured report](performance/VILLAGE_K6_REPORT.md) includes both workloads, latency/throughput/errors, SQL plan evidence, index trade-offs and the four before/after runs. Results are observational. |
| 5–6, report and ADRs | **VERIFIED as artifacts** | [README](../README.md), [component diagram](../ARCHITECTURE.md), [ERD](database/QARYATI_ERD.mmd), [API](api/README.md), [runbook](integration/FINAL_VERIFICATION.md), [performance](performance/VILLAGE_K6_REPORT.md), and ADRs [0001](adr/0001-modular-monolith.md), [0002](adr/0002-postgresql-provenance-and-publication.md), [0003](adr/0003-provider-isolation-and-cache.md). |

## F05 team evidence

`git shortlog -sn --no-merges b16a495` reports four Git author labels:
`roaabzoor` (38), `Fawzia AbuAsbah` (24), `Balsam-M` (22), and
`maryam1-m` (18). These are author metadata as stored in Git, not inferred
from branch names. Examples are `cdb9b98` (population verification),
`3cb7214` (public village details), `f429679` (measured search optimization)
and `8748679` (frontend domain workflows), respectively.

GitHub's PR metadata confirms merge and authored descriptions for
[#39](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/39)
(`Fawzia/final-integration`, `Fawzia-AbuAsbah`),
[#41](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/41) and
[#42](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/42) (`maryam1-m`),
[#44](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/44) (`roaabzoor`),
and [#46](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/46) and
[#47](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/47) (`Balsam-M`).
[#45](https://github.com/Fawzia-AbuAsbah/Qaryati/pull/45) was merged and
had no PR body in the API response. The review endpoints for these seven PRs
showed no APPROVED or CHANGES_REQUESTED records. This does not determine whether
review occurred elsewhere. PR #47 merged as `b16a495`; it was the base of the
historical `Balsam/final-submission-check` branch.

## Historical final handoff in order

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
   links. Include the request correlation test evidence and its deployment boundary.
4. Open a reviewed PR from `Balsam/final-submission-check` to `main` only
   through the team's normal approval. Use the draft below.
5. For the demonstration, show Docker service identity and the permitted
   public Beita API/React view, its dated census number, protected provenance
   and audit, controlled provider tests, architecture/ERD, and measured
   search plans and trade-offs. The demo can stay pinned to V3. V4 has been
   validated on the isolated performance database and requires separate
   approval and extension availability before any other rollout.

## Historical pull request draft

**Title** — Final Qaryati verification and delivery evidence

**Summary** — Package the isolated Docker/React demonstration of verified
Beita census data, PostgreSQL publication and audit evidence, guarded k6
read/write experiment, additive V4 search indexes, authorization and
provider regressions, and the final submission checklist.

**Verification** — Cite the isolated V1–V3/Hibernate and Beita pilot, the
four measured k6 runs and V4 regression, 207 focused tests in this audit
and 334 in the preceding regression batch,
and the 120-operation OpenAPI source check. The k6 search p95 dropped from
87.59 ms to 51.98 ms in a single before/after pair. See the measured report
for the list/detail and write trade-offs.

**Review notes** — V4 requires `pg_trgm` and a suitable index creation
window. It does not change HTTP contracts. Hosted API schema/example parity,
and live VIEWER/conflict evidence remain identified separately. Request
correlation is tested offline. Review and merge through the regular team process.
