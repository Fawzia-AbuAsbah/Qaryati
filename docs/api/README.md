# Qaryati OpenAPI and Apidog

[OpenAPI 3.1 JSON](openapi.json) is generated from the current Java controller
mappings and DTO records without running Spring or adding dependencies. The
generator expands the shared heritage workflow into four concrete resources.
The document leaves the API origin unset so it can be selected per Apidog
environment.

## Coverage

| Module | Operations |
| --- | ---: |
| Village and geographic catalogue | 32 |
| Population | 9 |
| Heritage | 36 |
| Agriculture | 11 |
| Community | 10 |
| Data quality | 17 |
| Security | 2 |
| Geocoding | 2 |
| Development-only CSRF | 1 |
| **Total** | **120** |

The source inventory has 29 controllers and 111 mappings. Expanding the three
shared mappings over the four heritage resources adds nine operations. Ten
operations permit anonymous access, including login. The development-only
`GET /api/v1/csrf` mapping is profile-gated and protected under the current
security configuration. Framework-generated and infrastructure endpoints are
outside this controller inventory.

From the repository root, run `node docs/api/generate-openapi.mjs --check`.
This checks reproducible JSON, unique operation IDs, path parameters, resolved
schema references and public access against the source allowlist. To regenerate,
omit `--check`. Each operation includes its Java source and method. The
`x-qaryati-roles` extension records role policy for review in addition to
standard Bearer security. When present, a role restriction applies as an OR
condition. An empty role list on a Bearer operation means an authenticated
principal is required.

Cross-field constraints are documented in prose and remain enforced by the
server. Some error statuses are modeled as applicable families inferred from
signatures and controller policies. Before publication, review those statuses,
the conditional route, nullable fields, and service-level lifecycle rules with
the relevant tests and [API contracts](../integration/FRONTEND_BACKEND_CONTRACTS.md).
The static check does not establish actual servlet or deployment responses.

## Import and handoff

1. Open the Qaryati project in Apidog. Use **Import Data** and select
   `openapi.json` as an OpenAPI file. Review the preview before confirming.
2. Compare the imported operation set by method and path with the JSON. Check
   all 120, including the 12 expanded heritage workflow operations and the one
   development-only operation. Keep profile metadata and role notes visible.
3. Confirm that public operations and login have no inherited authorization.
   Confirm that protected operations use Bearer JWT. Configure an approved
   isolated API origin and a local token variable. Keep credentials and tokens
   out of examples, synchronized variables and exports.
4. Compare DTOs, path and query names, status codes and applicable
   `Location`, `WWW-Authenticate` and `Retry-After`. Check the five-field
   `ApiErrorResponse` schema and the examples. Validate compatibility with the
   intended Apidog import mode before enabling project-wide synchronization.
5. Once live validation is separately approved, verify representative public,
   authenticated, role-denied, malformed and throttled responses on the isolated
   API. Check that the reviewer can open the published documentation and retain
   a secret-free export linked to the reviewed commit.

No Apidog project import or sharing has been performed in this batch.
See [Apidog's OpenAPI import instructions](https://docs.apidog.com/import-openapi-spec-635046m0).
