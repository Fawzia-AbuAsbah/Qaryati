# PCBS 2017 data for the isolated demo

## Executed pilot · December 1, 2026

On the existing `qaryati-final-demo` deployment, the application datasource was
`jdbc:postgresql://db:5432/qaryati_demo_final_20261203`. The database reported
PostgreSQL 17.11, owner and current user `qaryati_demo_final_runner`, and successful
Flyway V1–V3. The governorate, source, village, population and user tables were
empty before the pilot. Two dedicated application accounts were bootstrapped
using the configured BCrypt encoder and assigned exactly EDITOR and ADMIN,
respectively. Secrets were kept in protected local storage outside Git.

After confirming roles through `/auth/me`, the EDITOR created Nablus governorate,
the PCBS source, Beita and its source link, and the 2017 census record. Each of the
four main resources received ID 1 in this disposable database. The source claim
records locality code 151215. ADMIN performed village and population verification
through their respective review-token workflows. The anonymous API returned 404
for the draft village and an empty population page before population verification.
After publication, direct HTTP on 18081 and the Vite proxy on 15173 both returned
200 for Arabic search, Beita detail and the population page with year 2017, date
2017-12-01 and count 11682. Anonymous Village POST returned 401 and EDITOR review
returned 403, both structured JSON. The pilot did not provision a VIEWER.

The served Vite module confirmed API mode. Headless Chrome rendered the Arabic
search route `/villages?q=بيتا` with the numeric link `/villages/1`, and the
detail route rendered the population year and count. Both DOMs had the Arabic
RTL root. This verifies rendering of the published data. Interactive
accessibility and responsive layout still need a manual review.

ADMIN audit reads confirmed CREATE for governorate, source, village, village
source link and population, and VERIFY for village and population. The village
verification record had origin CANONICAL. Population verification evidence is
the VERIFIED review response and VERIFY audit entry. The public projection has
no provenance or methodology fields. The other seven manifest rows were not
imported.

The [reviewed manifest](pcbs-nablus-2017.json) transcribes the Arabic and English
locality names, PCBS locality codes and Both Sexes totals from the Nablus group
of Table 29, printed page 120. The publisher is the Palestinian Central Bureau
of Statistics, publication 2383, July 2018 updated edition. The census reference
is midnight at the boundary of November 30 and December 1, 2017, represented
as December 1 in the date-only API. Table 29's note on page 130 includes
post-enumeration estimates of uncounted residents alongside enumerated persons.
These are census results for 2017, distinct from current population and from
mid-year population projections. [Table and rows](https://www.pcbs.gov.ps/Downloads/book2383.pdf#page=120)
[Table note](https://www.pcbs.gov.ps/Downloads/book2383.pdf#page=130)
[Reference night](https://www.pcbs.gov.ps/Downloads/book2383.pdf#page=169)

## Approved execution prerequisites

1. Obtain separate approval for account provisioning, API changes to data,
   canonical publication and any corrective withdrawal. Confirm the active
   branch and independently verify the running Compose project
   `qaryati-final-demo`, loopback API `http://127.0.0.1:18081`, and its
   actual datasource identity and V1–V3 using the
   [isolated runbook](FINAL_VERIFICATION.md). Verify that the database name is
   `qaryati_demo_final_20261203` and the owner is `qaryati_demo_final_runner`.
   Stop on mismatch. Send requests to the literal origin, with no redirects.
2. V2 inserts role definitions. It creates no users. Login is exposed through
   `POST /api/v1/auth/login`, and `GET /api/v1/auth/me` confirms the account
   and effective roles. The Docker cluster administrator and application
   datasource role are PostgreSQL identities. Neither is an application
   user. No application user creation endpoint or runtime user bootstrap was
   found. Use existing approved demo accounts if available. Otherwise first
   approve a separate controlled bootstrap restricted to the verified demo
   database, with BCrypt password hashes and existing role IDs for an EDITOR
   and a separate ADMIN reviewer. An optional VIEWER account can demonstrate
   read-only permissions. Keep credentials and JWTs outside the manifest,
   logs and Git. Database bootstrap must not serve as a domain-data import.
3. Use one operator and an exclusive import window. Keep a private run ledger
   with the target, Git revision, manifest hash, UTC timestamps, actor names,
   PCBS codes, API IDs, statuses, and whether each object was created or reused.
   Keep a baseline of matching entities and public results before any write.
   A partial import can leave committed data. Resume by reconciling through GET
   after a timeout or 409, and stop on ambiguity or a conflicting value.

## API mapping and write order

All paths below are relative to `/api/v1`. Use the checked-in
[OpenAPI contract](../api/openapi.json) for request/response schemas. Never submit
the entire manifest as a request. Project only the supported fields.

| Step | Actor and operation | Mapping and repeat behavior |
| --- | --- | --- |
| 1. Governorate | EDITOR or ADMIN, GET and if absent POST `/governorates` | Reuse exact Arabic name `نابلس` after confirming identity. On create use `nameAr` and `nameEn`. Leave `code` unset unless separately supported. Never assign a locality code as the governorate code. Record returned ID. |
| 2. Source | EDITOR or ADMIN, GET and if absent POST `/sources` | One shared source with `title`, `publisher`, `sourceType: CENSUS`, official `url` and `citation` covering 2018 edition, report 2383, Table 29 and page 120. Leave date-only `publicationDate` empty because the edition establishes month and year. Match the normalized URL and citation identity locally before posting. Source title/URL are not unique in V1. Stop on multiple matches. |
| 3. Localities | EDITOR or ADMIN, protected GET and if absent POST `/villages` | Query by governorate/name, inspect exact matches and the ledger. Fields are returned `governorateId`, Arabic/English names and `locationDescription: محافظة نابلس، فلسطين`, a minimal description supported by the table. Omit `localAuthorityId`, coordinates, elevation, area and name origin. POST creates DRAFT. A PCBS locality code is not an API ID or a Village DTO field. Preserve it in the ledger and source claim. |
| 4. Provenance | EDITOR or ADMIN, GET and if absent POST `/villages/{villageId}/sources` | Link `sourceId` with `claimNote` identifying this locality's PCBS code and Table 29, p. 120. The link key is the village/source pair. Reuse only if the existing claim agrees. Resolve any open or in-review village conflicts before verification. |
| 5. Publish village | ADMIN GET `/villages/{id}/review` then POST `/villages/{id}/verify` | Check snapshot, source link, readiness and unarchived DRAFT state. Send the fresh `reviewToken` from the review response. Check VERIFIED status, canonical verification record and audit. Skip re-verification of an already correctly verified village. |
| 6. Population | EDITOR or ADMIN, GET `/population-records?villageId={id}`, then POST `/population-records` if absent | The parent must already be unarchived and VERIFIED even to create a population record. Send `villageId`, `referenceYear: 2017`, `referenceDate: 2017-12-01`, `populationCount`, `methodology: CENSUS` and `sourceId`. Optionally use `notes` for the row citation. The uniqueness key is village/year/methodology/source. Compare count and date before reusing. Verify that the new record is DRAFT. |
| 7. Publish population | ADMIN GET `/population-records/{id}/review` then POST `/population-records/{id}/verify` | Review the number against the source and submit the fresh `reviewToken`. Confirm VERIFIED status and the VERIFY audit entry. Handle stale review tokens by reviewing the latest content again. |

The first public visibility window occurs at village verification, before the
population observation can be created. Start with one locality and confirm the
full sequence before proceeding with the remaining seven. The API requests are
individually transactional and the batch is not atomic. The database backs
duplicate prevention with unique governorate names, village names per
governorate, composite village/source links and unique population observations.
V1 also enforces parent/source FKs and the village/authority governorate match.

For withdrawal, confirm ledger ownership and use only separately approved
canonical APIs. Review then POST to `/population-records/{id}/reopen` with
`reviewToken` and reason, followed if necessary by the village
`/villages/{id}/reopen` workflow. Verify disappearance from public APIs and
retain audit history. Leave shared or reused entities intact. Preserve drafts
and partial state for reconciliation. Avoid direct SQL, cascade cleanup,
blind retries and changes to protected databases.

## Public and editorial browser verification

1. Use Vite real API mode and confirm `GET /api/v1/public/villages` through
   `127.0.0.1:15173` with no Bearer token. Search by the Arabic name, test a
   no-match query, and navigate using the numeric API ID. Confirm only
   eligible villages appear and delays/errors produce loading or error states
   without fallback to mock data.
2. Check the detail and `GET /api/v1/public/villages/{id}/population-records`
   against the manifest. Confirm the historical year/date, count, and
   missing-content states. Compare an unpublished village's 404 and an empty
   public population page before population verification. Inspect RTL layout
   and numeric/date alignment at desktop and mobile widths. Existing UI
   displays year/date/count. Explain the census methodology in the demo.
3. Public population responses expose only year, date and count. Public Village
   responses omit editorial status and source metadata. Verify publication
   status in ADMIN review and use the authenticated village Sources panel
   to show the linked source and claim. Cross-check the population source
   ID in authenticated population details/review. Show the PCBS citation
   separately during the anonymous segment. A row-level source link or
   census methodology label in the anonymous UI needs a separately reviewed
   API/UI change and OpenAPI/Apidog synchronization. Never infer a row's
   methodology from its reference year.

Evidence: `VillageService.getPublicActive/getPublicById`,
`VillageVerificationService.verify`, `PopulationRecordService.create`,
`PopulationVerificationService.verify/reopen`, `PublicPopulationRecordService`,
`PublicPopulationRecordResponse`, `VillageSourceService` and Flyway V1–V3.
Frontend evidence is in `villageExplorerService.js`, `villageDetailsService.js`,
`ApiVillageDetails.jsx`, `PublicPopulationSection.jsx`, the authenticated
`VillageSourcesPanel.jsx`, and the Arabic RTL document root in `index.html`.
