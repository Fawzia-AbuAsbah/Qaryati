# Village k6 experiment · December 1, 2026

## Isolated target

- Baseline application revision: `15d0bc4be5782d5cf027a56bb7c1b532ad8abf22`.
  Both measured runs use the same guarded workload scripts, including the
  k6 compatibility correction explained below.
- Compose project `qaryati-perf-final-20261201`, private PostgreSQL 17.11
  database `qaryati_perf_final_20261201` and dedicated non-superuser owner
  `qaryati_perf_final_runner`. The app connects only to the Compose service
  `db:5432`. PostgreSQL is on the internal network with no published port.
  The HTTP bridge exposes only `127.0.0.1:18082`. Storage is project-scoped.
- Spring Boot 4.1.1 and Java 21; Flyway successfully applied V1–V3 and
  Hibernate validated the baseline schema. Only the authorized performance
  target receives the additive V4 in the comparison.
- Grafana k6 v1.8.2, Windows amd64. The release zip matched the published
  SHA-256 manifest. A diagnostic attempt stopped before HTTP traffic because
  k6 represents an omitted scenario start time as `null`. Both guards now
  accept the omitted value and still reject deliberate timing overrides.
  [Grafana release](https://github.com/grafana/k6/releases/tag/v1.8.2)

## Workload and reproducibility

[Compose](../../compose.performance.yaml) targets V3 by default. Use the
same explicitly approved new project and private runtime credentials in
`QARYATI_PERF_FINAL_ADMIN_PASSWORD`, `QARYATI_PERF_FINAL_DB_PASSWORD`, and
`QARYATI_PERF_FINAL_JWT_SECRET`. Confirm the database/owner, network, storage,
and loopback port independently. Use the existing
[script configuration](../../performance/k6/README.md). Store the run's
secrets in a protected local store, outside Git.

[The guarded fixture SQL](../../deployment/performance/02-fixtures.sql) builds
50,000 DRAFT villages, all unarchived and clearly labelled synthetic, in the
read governorate (`1`). Exactly 250 English names match the literal term
`needle`. The write governorate (`2`) started empty. Bulk loading shortcuts
API audit deliberately for initial synthetic fixtures only. Nothing is
published. Each measured write uses the real API validation, audit and
transaction paths. The only application account has exactly EDITOR, verified
by the write setup through `/api/v1/auth/me`. The read endpoints also accept
that role. Credentials and JWTs were excluded from artifacts.

Before each run, warm up the three read routes three times. Use one
search term, IDs 1/200/50000, page 0 of size 20 ordered by ID, 5 VUs and
60 seconds, with 1000 ms pacing. The mix is 50% list, 30% search and 20%
detail. The write workload uses 1 VU, 30 seconds, one second of pacing per
pair and a maximum of 30 POST/PUT pairs, no retries. Each run uses a new
synthetic run identifier. Retain earlier synthetic writes rather than resetting
the database. They are excluded from the read corpus by the governorate filter.

Capture local raw NDJSON with `--out json=<run-dir>/<mode>.ndjson`; raw
files are retained in the ignored `target/k6/` directory. Calculate per-route
metrics with [summarize.mjs](../../performance/k6/summarize.mjs), filtering
`phase=load`. Requests/s is completed requests divided by the configured
60-second or 30-second workload duration, including any completion inside
the grace period. HTTP and contract failure rates have separate denominators.
The built-in k6 rate includes setup/wall time and is not used for this table.

## Observed bottleneck and change

The baseline search was the slowest read path, with mean 53.25 ms and p95
87.59 ms. The representative search and count queries reproduced the
`VillageService.activeSpecification` predicates and paging in PostgreSQL
`EXPLAIN (ANALYZE, BUFFERS)`. Both used sequential scans and removed 49,779
rows to match 250. The page took 20.776 ms with 1,024 shared buffer hits and
the count took 22.259 ms with 1,021 hits. The post-run connection snapshot
showed 10 client-read waits and one active diagnostic session. It does not
establish the complete wait profile under load.

V4 adds one substring indexing strategy for both sides of the existing OR:
partial `pg_trgm` GIN indexes on `name_ar` and `lower(name_en)` for unarchived
villages. This gives PostgreSQL a candidate plan using both branches while
leaving the literal wildcard escaping, filtering, pagination, audit,
visibility and response contracts unchanged. It adds index storage and write
maintenance. Deployment requires an available `pg_trgm` extension in the
`public` schema, permission to install it and a migration window suitable
for normal index creation. The benchmark uses
`QARYATI_PERF_FINAL_FLYWAY_TARGET=4` for the performance app alone.

Flyway validated all four migrations, applied only V4 to the existing
performance database and initialized Hibernate successfully. V4 took
2.548 s in the startup log. The performance database container ID and
start time were unchanged. Both indexes occupied 4,169,728 bytes together.

## Measured results

All four measured workloads completed with exit code 0. The read corpus
contained 50,000 DRAFT records before and after. Each write run created and
updated 29 isolated records. The whole database held 50,000 villages before
baseline, 50,029 before the post-V4 workload and 50,058 at the end,
all DRAFT. Retained writes in the separate governorate slightly changed the
total table size. No data was reset between phases.

| Workload | Baseline UTC window | Post-V4 UTC window |
| --- | --- | --- |
| Read | 16:44:36.639–16:45:37.609 | 16:49:19.782–16:50:20.659 |
| Write | 16:45:37.648–16:46:08.123 | 16:50:20.667–16:50:51.200 |

In paired cells, baseline precedes post-V4. Both error rates were 0% on
every route and in both phases.

| Operation | Completed | Mean ms | p95 ms | Requests/s | Mean change | p95 change |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| List | 147 / 147 | 22.41 / 32.75 | 34.49 / 48.72 | 2.45 / 2.45 | +46.11% | +41.26% |
| Search | 88 / 88 | 53.25 / 32.13 | 87.59 / 51.98 | 1.47 / 1.47 | −39.66% | −40.65% |
| Detail | 59 / 58 | 11.28 / 15.71 | 18.88 / 33.35 | 0.98 / 0.97 | +39.25% | +76.61% |
| **All reads** | **294 / 293** | **29.41 / 29.19** | **67.09 / 48.10** | **4.90 / 4.88** | **−0.75%** | **−28.31%** |
| Create | 29 / 29 | 26.47 / 26.08 | 31.74 / 24.80 | 0.97 / 0.97 | −1.46% | −21.84% |
| Update | 29 / 29 | 19.19 / 21.34 | 27.47 / 29.62 | 0.97 / 0.97 | +11.22% | +7.84% |
| **All writes** | **58 / 58** | **22.83 / 23.71** | **31.15 / 29.28** | **1.93 / 1.93** | **+3.87%** | **−6.01%** |

Post-V4 PostgreSQL used `BitmapOr` across the two indexes for both the page
and count. It matched the same 250 rows. The page took **0.901 ms**
(273 buffer hits), and the count **0.596 ms** (273 hits). The guarded
[SQL regression](../../deployment/performance/03-search-regression.sql)
passed on both versions for ordered first-page IDs, total matches and
literal treatment of `_` and `%`.

| Single Docker stats snapshot during read load | Baseline | Post-V4 |
| --- | ---: | ---: |
| App CPU / memory | 10.09% / 443.2 MiB | 22.47% / 467.6 MiB |
| PostgreSQL CPU / memory | 3.81% / 80.15 MiB | 13.18% / 84.57 MiB |

The search improvement is consistent with the observed query-plan change.
Aggregate read p95 also decreased, while list/detail latency increased in the
observed sample. Post-V4 list and search each had an outlier around 0.98 s.
The write average increased by 0.88 ms. These data describe one completed
sample per version, with a JVM restart and local Docker/host variation. The
resource samples are snapshots, and per-query frequency was not instrumented.
There is no statistical significance claim or throughput capacity claim.
Independent paired repeats should start from equivalent snapshots on new
approved targets if stronger evidence is needed. The observed difference in
write size and selective synthetic search are limitations.

## Verification and deployment implications

Java 21 with Maven 3.9.11 passed 509 selected tests across Village service,
protected and public controller contracts, and the migration guard, with
zero failures, errors or skips. Both k6 scripts and the metric reducer passed
JavaScript syntax checks. V1–V3 were unchanged. V4 changes physical database
implementation only, so there are no React, OpenAPI or Apidog contract edits.
Protected databases and deployment projects were outside the execution scope.
