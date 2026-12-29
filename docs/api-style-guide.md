# VCell REST API style guide (`/api/v2`)

Status: **in progress**, started 2026-11-27. These rules are decided by the lead architect, one
design question at a time; the questions and their options are in
[`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §3 (D-1 to D-24). Each rule
below names the question it settles. Questions not listed here are still open.

Implemented so far: client identification (§6.3) and the request log line (§7.1), from 8.3.5.02. The
first `/api/v2` endpoints are the Phase 2 pilot, `GET`/`PUT /api/v2/users/me/preferences` (merged in #2275),
with RFC 9457 problems (§9) and the vcell-rest ArchUnit rules (§4.1).

Every `/api/v2` endpoint is reviewed against this guide (§6). **Operations marked `x-vcell-transitional` are
temporary RPC ports, not examples of this guide: never copy or extend them (§0).**

## Scope

**The guide defines `/api/v2`** (§6). Endpoints are designed to it from the start; existing
`/api/v1` endpoints that are inconsistent with it (D-1) are not restyled in place but get guide-conformant
`/api/v2` equivalents, and `/api/v1` is retired by telemetry (§6.2). During the dev-only transition, v1
may change where that makes the move simpler (§6.2). The `/api/v0` RPC functionality moves
straight to `/api/v2`, so nothing is ported twice.

## 0. Transitional RPC-shaped operations

_Decided 2026-12-12 (lead architect), with the classification of every operation and the retirement rule. Recorded
here, not in the manifest's pending table._

> **Some `/api/v2` operations are temporary RPC ports, not examples of this guide.** Do not copy their shape, and do
> not add parameters, fields or capabilities to them. Design every new endpoint to the rules below.

**What they are.** For the RPC-free desktop of 2027-01-05 (plan §5.1.1), the remaining RPC groups moved to
`/api/v2` as **thin v2** ports (plan §3.0, decided 2026-12-06). A port is one endpoint per RPC method (or
`DataOperation`), with the same semantics and the same server code, and **no redesign of the resource model**. Some of
these break rules of this guide: an operation shaped by the RPC call it replaces (§1.3), raw file transport, a
`POST …/query` per RPC method. They were accepted so the desktop could leave RPC by the cutover. They are
**transitional**: temporary, and not the final shape of this API.

**They are not precedent.** New work must not:

- **imitate them**: a transitional operation is never cited as a reason for a new endpoint's shape, in a design or a
  review;
- **extend them**: no new parameters, request or response fields, variants, media types or capabilities;
- **add to them**: no new transitional operation.

**Any change to a transitional operation needs the lead architect**, and so does adding one or removing its marker.

**Which ones** (28 operations; the lead architect's classification, 2026-12-12):

| Family | Operations | RPC |
|---|---|---|
| VTU meshes | `getVtuVariables`, `getVtuMeshes`, `getVtuFieldValues` | D23, D21, D22 |
| FEniCSx bundles | `getFenicsBundleFile`, `queryFenicsBundleFiles`, `queryFenicsBundleSamples`, `queryFenicsBundleLocatedSamples` | D9, D12, D11, D10 |
| Chombo mesh file | `getChomboMeshFile` | D5 (Chombo) |
| Non-spatial results | `getNonSpatialTable`, `getLangevinTrajectory`, `getLangevinSiteIds`, `getNfsimSpecies` | D6, D7, D8, D25 |
| Time series | `queryTimeSeries`, `queryRegionStatistics`, `queryLineScan`, `queryFieldDataTimeSeries`, `queryFieldDataRegionStatistics`, `queryFieldDataLineScan` | D16, D4 |
| Post-processing | `getPostProcessingInfo`, `getPostProcessingImage`, `queryPostProcessingTimeSeries` | D18 |
| Dictionary | `listDictionaryCompounds`, `listDictionaryEnzymes`, `listDictionaryProteins`, `listSpeciesNameMatches`, `listModelReactions`, `listReactionSources`, `getModelReactionModelVcml` | B9, B18, B13, B12 |

Every other `/api/v2` operation is **final**, including these thin v2 ports: the twelve per-format
`create…Export` operations (EX-1 stands; §1.3), `getExport` (CD-105), `getExportFile` and `getMyAccount`. The
authoritative list is the allowlist of `vcell-transitional-allowlist` in `tools/spectral/vcell-api.spectral.yaml`;
the manifest's "Transitional" column ([`api-v2-migration-manifest.md`](api-v2-migration-manifest.md), "v2 operations
that replace v0 or RPC calls") follows it.

**They will be replaced, then retired.** Each will be replaced by properly decomposed resources designed to this
guide. That is post-cutover work (plan §5.1.1); for time series the replacement is the time-series plan's P-1 to P-5
design ([`api-v1-plan-timeseries.md`](api-v1-plan-timeseries.md)), not an extension of the transitional operations.
Transitional operations are **exempt from §6.1's additive-only rule** for their retirement:

1. when an operation's replacement ships, the operation is marked `deprecated: true`, with an `x-sunset` date and the
   `Deprecation` and `Sunset` headers naming the replacement (§6.1). Not before: until then nothing replaces it, and
   the generated Java client would put deprecation warnings into the desktop's own build;
2. it is removed once telemetry (§6.3) shows no callers. Its removal needs no `api-breaking-change` label.

Only removal is exempt. Any other breaking change to a transitional operation is still a breaking change under §6.1,
and any change at all needs the lead architect. The contract gate enforces this (§4.1): `tools/oasdiff/check-breaking.sh`
lets a change remove an operation only if the base spec marks it both `x-vcell-transitional` and `deprecated: true`, so
step 1 must have landed in an earlier change. It fails on the removal of a transitional operation that is not yet
deprecated, and on the removal of any other operation. `tools/oasdiff/test-check-breaking.sh` checks these cases on
fixtures in the same CI job.

**Feature groups.** The names of transitional feature groups (§6.3) go when the group is retired: `data.vtu`,
`data.fenics-bundle`, `data.nonspatial`, `data.time-series`, `data.post-processing`, `dictionary.species` and
`dictionary.reactions`, each when the last of its operations is removed. CD-101/102 fixed these names, not their
lifetime: a client reads a group's absence from `/api/v2/capabilities` as "not offered". `getChomboMeshFile` has no
group of its own, so it takes no name with it.

**How they are marked**, so that people, generated clients and AI agents all see it:

| Where | Mark |
|---|---|
| The operation's `description` | starts with the fixed banner `**Transitional (RPC-shaped).** Temporary port of RPC <id> <method> for the 2027-01-05 RPC-free desktop cutover; not the final shape of this API. …` (Swagger UI, and the doc comments of the Java, Python and TypeScript clients) |
| The operation | the vendor extension `x-vcell-transitional: true` (machine-readable; VCell's extensions are named `x-vcell-…`) |
| Its tag's description | says which operations are transitional (*Simulation data*, *Dictionary*) |
| The spec's `info.description` | one paragraph on transitional operations |
| The code | `org.vcell.restq.v2.Transitional` (the banner and extension constants, and these rules in its Javadoc) |

**Spectral enforces it** (§4.3): `vcell-transitional-banner` (a marked operation starts with the banner),
`vcell-transitional-allowlist` (only listed operations may be marked, so adding one is a visible edit to the
ruleset) and `vcell-transitional-marked` (a listed operation stays marked).

**The contract gate** (oasdiff, §4.1) allows removing a transitional operation that the base already marks deprecated,
and nothing else that would break a client, as described above.

## 1. Resources and URLs

### 1.1 Resources are nouns; HTTP methods carry the verb (D-1)

Paths name resources, never actions: `GET /biomodels/{bioModelId}`, `DELETE /field-data/{fieldDataId}`, not
`GET /fieldData/delete/{id}`. The method says what happens:

| Method | Meaning | Properties relied on |
|---|---|---|
| `GET` | read | safe (no side effects) and repeatable: cacheable, retried automatically |
| `POST` | create a resource, or start work | neither safe nor repeatable |
| `PUT` | replace a resource | repeatable |
| `PATCH` | change part of a resource | |
| `DELETE` | remove a resource | repeatable |

An operation that is not plain create/read/update/delete is modelled as the resource it creates or
changes before anything else: starting a simulation creates a **run**
(`POST /simulations/{id}/runs`); an export is an **export job** (`POST /exports`, then
`GET /exports/{id}`); sharing changes an **access setting** (`PUT /biomodels/{id}/access`).

**Named actions are allowed only as listed exceptions.** When an operation has no natural resource, it
may be a named action, written `POST /{resource}/{resourceId}/{action}` (a slash, never Google's
`:action` form). Each one is listed below with its reason, and Spectral's verb rule accepts only the
listed paths (§4.3). Prefer a resource first; an action added because it was quicker is not a reason.

| Path | Reason |
|---|---|
| `POST /api/v2/simulations/{simulationId}/runs/{runId}/stop` | Stopping keeps the run, its partial results and its history, so `DELETE …/runs/{runId}` would promise a removal that does not happen; a `PATCH` of a desired state would hide that the server also kills the batch jobs. Answers `202` with the run while the stop is pending, `200` if the run had already ended (repeatable). ([`api-v2-run-control-design.md`](api-v2-run-control-design.md) P5-3; added 2026-11-30.) |

### 1.2 Queries use `GET` (D-3, D-11)

Queries use `GET` with query parameters. **Arrays are repeated parameters** (`?id=1&id=2`: OpenAPI
`style: form`, `explode: true`, the default), never comma-joined lists, which break on values that
contain commas and need client-side configuration. **A single coordinate is one value**, written `x`, `x,y` or `x,y,z`, with
exactly as many components as the dataset has dimensions (1D: `?point=1.5&point=4.0`; 2D:
`?point=1.0,2.5&point=3.0,4.0`); its commas separate the
parts of one value, not items of a list, and repeated parameters still carry lists.

A query may use `POST` to a dedicated query resource (`POST /{collection}/search` or similar)
**only** when at least one of these holds:

1. its inputs exceed URL limits (practical limit about 8 KB, set by the ingress and proxies), for
   example thousands of sample points;
2. its inputs are structurally nested beyond flat filters, for example boolean combinations of
   criteria;
3. its inputs are sensitive and must not appear in URLs, logs or browser history.

Such an endpoint must still be safe (no side effects), and its OpenAPI description must say which
condition applies. **Searches driven by an ordinary form are always `GET`**, so their results can be
linked, bookmarked, cached and retried.

A request body on `GET` is never used: HTTP leaves its meaning undefined and proxies and clients
drop or reject it.

Why: a `POST` that only reads gives up HTTP caching (finished simulations and published models never
change), automatic retries, shareable links, and the read/write distinction that ingress logging and
rate limiting rely on. Generated clients and users also assume a `POST` may change something.

**Collections are paged with `limit` and an opaque `cursor` (D-11; added 2026-11-30 with Phase 5).**

- A collection endpoint takes `limit` (each endpoint documents its default and maximum) and `cursor`, and
  answers `{items, nextCursor}`. `nextCursor` is `null` on the last page; the client passes it back as
  `cursor` to read the next page.
- **Keyset paging, never offsets.** The cursor encodes the last row's position in a stable order (for
  example `(submitDate, id)`, newest first). Rows that change while a client pages neither skip nor repeat,
  where `startRow`-style offsets (v0) do.
- All `/api/v2` cursors are opaque and integrity-protected (sealed with the per-site key
  `vcell.api.cursor.key`), bound to their listing; a forged or other-listing cursor is
  `400 validation-failed` with code `invalid-cursor`. Clients never build or parse one, and pass it back
  exactly as received, with the same parameters apart from `limit`. A cursor's sealed length does not
  depend on its position. (Rule stated in round 7, 2026-12-01.) The event log differs in one respect: a cursor
  of the right form that the server can no longer open (sealed under an earlier key, from before cursors were
  sealed) is `410 cursor-expired` with a head cursor, so the client resynchronizes instead of silently
  skipping events; only malformed input is `400`. Restarting a job or reference listing loses nothing, so
  those stay `400`.
- **The event log is the one exception in form** (D-13): it is polled with `after=<cursor>`, answers
  `{items, nextCursor, hasMore}`, and returns a fresh cursor on every response, even an empty one. A cursor
  older than the log's retention is `410 cursor-expired` (§9.2).

Source: [`api-v2-run-control-design.md`](api-v2-run-control-design.md) §2.6 and P5-11 (job queries), §3.3
(events).

### 1.3 One endpoint, one purpose, one response type (D-3, D-12)

A request never selects the operation: no operation-type field, and no mode flags that change what
is computed or the shape of the response.

- Operations that differ in response, authorization, cost or caller are **separate endpoints**.
- One concept with variants that share a lifecycle and a response (for example the kinds of point in a
  time-series query: element indices, coordinates, a line) is **one resource**, whose variant-specific options are a
  discriminated union (OpenAPI `oneOf` with a `discriminator`). _Exception, decided 2026-12-09 (exports design EX-1,
  lead architect; confirmed final 2026-12-12):_ exports are **one endpoint per format**
  (`POST /api/v2/data/exports/{format}`, request bodies in five families), not one `oneOf` resource. Each format's
  request carries only what its exporter reads, and all twelve share one job resource (`getExport`, CD-105).
- Running work in the background is a **job resource** (D-12), never a flag on a read.
- An **aggregate view** (one response combining several resources, such as the desktop's
  `vcInfoContainer`) is allowed only as a named, documented view built for a measured need, and only
  alongside the per-resource endpoints it combines.
- **A replacing `PUT` takes the same record its `GET` returns**, and answers `200` with what is now
  stored, so a client can read, edit and write back one type. (Pilot, 2026-11-28.)
- **A response body is always a JSON object, never a top-level array** (`{"preferences": [...]}`, not
  `[...]`), so fields can be added later without breaking clients (§6.1).

Why: the legacy RPC interface packs unrelated operations into operation objects
(`doDataOperation`, `getTimeSeriesValues`, `doTestSuiteOP`). Their responses change shape with the
request, which generated clients cannot type, reviewers cannot reason about, and caches and rate
limits cannot tell apart.

### 1.4 Naming

| Element | Convention | Example |
|---|---|---|
| Collections | plural nouns | `/api/v2/biomodels`, `/simulations` |
| Path segments | lowercase; **kebab-case** for several words | `/field-data`, `/simulations/{simulationId}/runs` |
| Path parameters | descriptive **camelCase**, never a bare `{id}` | `{bioModelId}`, `{simulationId}` |
| Query parameters and JSON fields | **camelCase** | `?includeShared=true`, `"simulationId": "123"` |
| `operationId`s | camelCase, verb + noun, unique and stable | `listBioModels`, `getBioModelVcml` |
| **Acronyms, everywhere** (paths, fields, operationIds, DTO class names) | **written as words** | `Vcml`, `Sbml`, `Omex`, `FvSolverInput`, `simulationIds` (not `VCML`, `IDs`) |

Acronyms are written as words because generators split names on capitals: `getVCML` becomes
`get_v_c_m_l` in some Python clients, `getVcml` becomes `get_vcml` predictably. This follows
Google's API and Java style guides and Microsoft's REST guidelines.

## 2. Representations

### 2.1 Wire types live in one shared DTO module (D-5)

The contract is **code-first**: Java records in a shared DTO module are the source of truth, and the
OpenAPI spec (`tools/openapi.yaml`) is generated from them. Design-first (hand-written spec,
generated code) was considered and not chosen, because the server and its main client are both Java
and generated Java models are verbose, mutable and churn with generator upgrades.

| Module | Java package | Contents | May depend on |
|---|---|---|---|
| **`vcell-api-dto`** | `org.vcell.api.dto` (sub-packages per resource family) | Java records only: the request and response bodies of every `/api/v2` endpoint | Jackson and MicroProfile OpenAPI **annotations** only. No VCell module. |
| **`vcell-api-mapping`** | `org.vcell.api.mapping` | Mappers between DTOs and VCell domain objects, in both directions; and the **wire encoders** every server of the API shares (the JSON settings `WireJson`, the Arrow stream encoder `ArrowStream`), so vcell-rest and the desktop's local viewer server write identical bytes ([`api-v2-hosted-viewer-design.md`](api-v2-hosted-viewer-design.md) §6.1). No JAX-RS: each server adapts an encoder to its own HTTP layer | `vcell-api-dto`, the domain modules (vcell-core, …), Jackson and Apache Arrow |

Rules:

1. **Every `/api/v2` request and response body is a type from `vcell-api-dto`.** Resources never
   return domain objects, and never declare records of their own.
2. **No domain type in a DTO**, not even as a field: no `KeyValue`, `User`, `Expression`,
   `BigString`, `VersionFlag`. Identifiers are strings, expressions are strings, enums are DTO enums
   with stable wire values. The build enforces the dependency rule (Maven enforcer or an ArchUnit
   test), so a domain import fails the build.
3. **Both ends use the same mappers.** The server (vcell-rest) maps domain → DTO and the desktop maps
   DTO → domain with the same `vcell-api-mapping` classes, so the two directions cannot drift.
4. **Each mapper has a DB-free round-trip test** (domain → DTO → domain, and DTO → domain → DTO where
   both directions exist), in `vcell-api-mapping`.
5. **The generated spec is the reviewed contract.** Every PR that changes the API includes the
   regenerated `tools/openapi.yaml`, and the reviewer reviews its diff as the contract change.
6. **Clients.** TypeScript (webapp-ng), Python (`python-restclient`) and pyvcell are generated from the
   spec. The Java client uses the `vcell-api-dto` records directly rather than generating a second
   Java model (openapi-generator schema/import mappings; verified by the spike in §2.2).

**Package names are chosen for clarity, not to mirror vcell-core.** vcell-core's packages
(`cbit.vcell.*`, `org.vcell.*`, mixed) are historical, and renaming them wholesale would be
disruptive. The DTO and mapping modules get clean, consistent names of their own; the mapping
module is the one place that bridges the two naming worlds.

They are built for `/api/v2`, and replace v1's records scattered across `vcell-rest` (`models/`, `handlers/`,
`handlers/dto/`, `Simulations/`) and the generated Java models in `vcell-restclient`. The v0
equivalents (`vcell-api-types`, `DTOModelTransformerV0`) retire with v0.

**DTO names** are bare nouns, with a suffix only for a distinct role:

| Role | Name |
|---|---|
| full representation | `BioModel` |
| list item | `BioModelSummary` |
| request bodies | `BioModelCreate`, `BioModelUpdate` |
| query body (a `POST` query, §1.2) | `TimeSeriesQuery` |

No `Dto`, `Rep`, `Record` or `Representation` suffixes; the package says they are DTOs. **Simple names
are unique across all of `vcell-api-dto`** (an ArchUnit test checks this), because SmallRye names
schemas by simple class name and two `Status` records in different sub-packages would collide in the
spec. In `vcell-api-mapping`, where a DTO and a domain class share a name, one of them is written
fully qualified.

**Nor may a DTO's simple name equal a v1 schema name while v1 is in the spec** (`BioModel`,
`Simulation`, `User`, …; pilot finding, 2026-11-28). v1 and v2 share one generated spec, so SmallRye
would merge the two schemas under one name, and `tools/openapi-clients.sh` maps every schema whose name
is a `vcell-api-dto` type onto that record, which would silently replace the v1 model in the generated
Java client. Until v1 leaves the spec, pick a distinct name (or a role suffix from the table above) and
check `tools/openapi.yaml` for an existing schema of that name before adding a DTO.

### 2.2 The Java client uses the shared records (spike, 2026-11-27)

The generated Java client works directly on `vcell-api-dto` records, with no generated Java model and no
hand patches. Spike: `tools/api-spikes/java-client/` (`run.sh` regenerates, compiles and runs 14 checks
against a stub server).

**How it is generated:** openapi-generator (the version `vcell-restclient` uses, 7.1.0), Java `native`
library (Java `HttpClient` + Jackson), with every schema mapped onto its record:

```bash
--schema-mappings BioModel=org.vcell.api.dto.BioModel,... --import-mappings <same list>
```

The generator then skips every model ("skipped prior to model processing due to schema mapping") and
the API methods take and return the records (`org.vcell.api.dto.BioModel getBioModel(String)`). The
mapping list is produced from the DTO module, not maintained by hand.

**Verified:**
- records with nested records, lists, enums and `OffsetDateTime` timestamps deserialize;
- unknown response fields are ignored (the generated client sets `FAIL_ON_UNKNOWN_PROPERTIES=false`),
  so additive changes do not break it (§6.1);
- array query parameters go out as repeated parameters (§1.2);
- a discriminated union (a sealed interface whose records carry the discriminator, with
  `@JsonTypeInfo`/`@JsonSubTypes`) serializes and deserializes to the right record (§1.3);
- `application/problem+json` errors arrive as `ApiException` with the status, and the body parses into
  the `Problem` record (§9).

**Rules that came out of it:**
1. **DTO enums tolerate values they do not know.** Each DTO enum has an `UNKNOWN` constant and a
   `@JsonCreator` factory that returns it for an unrecognized value, so an older client survives a new
   enum value (§6.1). The tolerance lives in the DTO, not in client configuration: the generated
   `ApiClient.getObjectMapper()` returns a *copy*, so enabling a Jackson feature on it has no effect.
   The server never sends `UNKNOWN`.
   _Exception (CD-85, lead architect 2026-12-10):_ the run enums `SimulationState`, `JobState`,
   `RunRequestState` and `RunRequestKind` list `unknown` as a value the **server** sends, for a kind or
   state stored in the database that this server does not know (a newer component wrote it). Reason: a
   new stored value fails soft. The caller sees one row it cannot classify instead of a `500` for the
   whole list. Clients treat it as they treat any value they do not know. No other enum may send
   `unknown`.
2. **Absent means null.** Clients omit null fields from request bodies; servers treat an absent field
   as null.
3. Cosmetic: the generator names request-body parameters after the mapped class
   (`orgVcellApiDtoBioModelCreate`). Java callers pass arguments by position, so this is left alone.

Not covered by the spike: the server side (SmallRye generating the same spec from these records,
including the `oneOf` discriminator) and the Python and TypeScript clients; both are checked in the
pilot (plan Phase 2).

### 2.3 Missing values and non-finite numbers

Storage does not change: simulation data stays as it is stored (text or binary floats, which may
contain NaN and ±Infinity). These rules govern how responses represent it.

1. **Missing is `null`.** A value is missing when there is legitimately nothing there: outside the
   variable's domain, not yet computed in a running simulation, a region that is empty at that time.
   Never a sentinel number, never zero-filled, never interpolated.
2. **Non-finite is never "missing".** NaN and ±Infinity mean the math produced a non-finite value,
   which the caller should see.
   - **In JSON** they are the strings **`"NaN"`, `"Infinity"`, `"-Infinity"`**, in place: the
     Protocol Buffers JSON mapping and Zarr convention, and Jackson's default (`WRITE_NAN_AS_STRINGS`).
     **Never** the bare tokens `NaN`/`Infinity` (not valid JSON; browsers' `JSON.parse` rejects them),
     and never sentinel numbers.
   - The spec defines this once, as a reusable schema `Float64` (a number, or one of those three
     strings), and every numeric-data field uses it. _Built in field-values step 6: a DTO component is
     marked `@org.vcell.api.dto.Float64` and vcell-rest's `Float64SchemaFilter` adds the reference and
     the schema (only a schema something refers to). A field that may be missing refers to a second schema, **`Float64OrNull`**
     (`nullable: true` beside its `type: number`), because OpenAPI 3.0.3 lets `nullable` add `null` only
     to a `type` in the same schema object: the pilot's `{allOf: [$ref Float64], nullable: true}` admits
     no `null` under that rule, and the tests' strict response validator rejected it._
   - **In binary responses** (§2.4) they are the native IEEE-754 values; missing values use the
     format's null mechanism (Arrow's validity bitmap).
3. **The server tells the two apart where storage does not.** Where stored data uses NaN for "no data"
   (for example outside a variable's domain), the server, which knows the domain from the mesh,
   returns `null`; genuine non-finite results pass through as above.
4. **Statistics** skip missing values and report how many they used (`count`, `missingCount`). A
   non-finite input makes the statistic non-finite (`"NaN"`) rather than being silently skipped.
5. **Non-finite values appear in responses only.** Request bodies and parameters carry finite numbers;
   a non-finite number in a request is a `400`. (The generated Python client cannot write them
   correctly; §2.5.)
6. **An empty string is not a value where it would be stored in Oracle.** Oracle stores `''` as
   `NULL`, so an empty string written through the API would come back as missing, and on prod but not
   on the PostgreSQL test database. Request fields stored in a `VARCHAR` column refuse `""`
   (`400 validation-failed`, code `required`) unless the field is documented as optional, in which case
   `null` is the only way to send "none". Lengths are checked as stored (after any escaping the
   database layer applies). (Pilot finding, 2026-11-28.)

### 2.4 Bulk numeric data is binary (D-6)

Measured on one field of 10⁶ doubles (2026-11-27): JSON text is 20.9 MB (9.0 MB gzipped) and takes
170 ms to parse in Python; binary float64 is 8.0 MB and parses in 9 ms (`struct`), or zero-copy with
NumPy. Large numeric APIs (Zarr/N5 over HTTP, HSDS, Arrow Flight) use JSON for metadata and binary
for arrays; so does this API. **The guide sets requirements, not a particular library.**

1. **Metadata and small results are JSON** (mesh information, statistics, a probe of a few points),
   with §2.3's `null` and non-finite strings.
2. **Bulk numeric arrays are binary**, and the binary format must:
   - carry values as **IEEE-754** with their native NaN and ±Infinity;
   - represent **missing values separately from the numbers** (a validity mask), never as NaN or a
     sentinel (§2.3);
   - be **self-describing**: element type, shape and order, **byte order**, and the request it answers
     (variables, points, times), so a reader needs no out-of-band convention;
   - be a **widely used open standard with maintained readers in Java, Python and JavaScript**, and
     readable straight into NumPy (and pandas or Polars) from pyvcell;
   - stream or chunk large results, and compress well (byte-shuffled zstd or LZ4, or HTTP
     `Content-Encoding`).
3. **One resource, two representations, chosen by `Accept`** (content negotiation, not a second
   endpoint; §1.3). Both carry the same data and meaning.
4. **A size threshold:** above a published number of values, the JSON form answers `413` with a problem
   pointing to the binary form.
5. **The format is chosen in the pilot** (plan Phase 2), against these requirements, from these
   candidates:

| Candidate | Fit | Notes |
|---|---|---|
| **Zarr / N5 chunks** | already used by VCell's exports and by pyvcell | chunked and compressed by design; missing values need a convention (a separate mask array; Zarr's `fill_value` alone is a sentinel) |
| **Apache Arrow IPC** | meets every requirement out of the box (validity bitmap, native non-finite, byte order recorded, schema metadata) | a new dependency for VCell; spike in §2.5 passed in Java and Python |
| Raw little-endian float64 + JSON header (and a separate validity bitmask) | simplest to produce | every convention (shape, order, mask, metadata) is VCell's own, so clients write custom readers |

### 2.5 Client behaviour with non-finite values and Arrow (spike, 2026-11-27)

Spikes: `tools/api-spikes/java-client/` (now 20 checks), `tools/api-spikes/python-ts-client/`,
`tools/api-spikes/arrow/`; each has a `run.sh`.

| Client | Reading `null`, `"NaN"`, `"Infinity"` in a `Float64` field | Writing them |
|---|---|---|
| **Java** (generated, shared records, `Float64` mapped onto `Double`) | ✓ `null` → `null`; strings → `Double.NaN`, ±`Infinity` | ✓ writes the strings and `null` (Jackson default) |
| **Python**, `Float64` as generated (an `anyOf` wrapper) | parses, but non-finite values stay Python **strings** (`'NaN'`), mixed with floats | ✗ broken: numbers become `"0.0"`, `null` becomes `"null"` |
| **Python**, `Float64` mapped onto `float` (`--schema-mappings Float64=float`) | ✓ strings → real `nan`, ±`inf`; ✗ `null` rejected (the generator drops `nullable` here) | ✗ `to_json()` writes bare `NaN` (invalid JSON); Pydantic's `model_dump_json()` turns non-finite into `null` |
| **TypeScript** (typescript-angular) | `Float64` is generated as an empty interface `{}`: no type safety | — |
| **Arrow IPC** (one binary candidate), Python (pyarrow 26) ↔ Java (arrow-vector 15) | ✓ both directions: `null` via the validity bitmap stays distinct from NaN; ±Infinity and finite values bit-exact; schema metadata carried | ✓ |

**Rules from it:**
1. **Numeric arrays of any size use the binary form** (§2.4); the JSON `Float64` form is for small
   results and statistics. The binary candidate tested (Arrow) had no problems in either language.
2. **Non-finite values appear in responses only** (§2.3 rule 5), so no client has to write them.
3. **Python client:** `Float64` is mapped onto `float`, and nullable numeric fields get their own
   schema (or a post-generation fix, as `tools/python-fix.sh` already applies) so `null` is accepted.
   _Verified in the pilot. Built in field-values step 6: `Float64` and `Float64OrNull` are mapped onto
   `float`, and `tools/float64-nullable-fix.py` (run by `tools/openapi-clients.sh`) makes each
   `Float64OrNull` declaration `Optional[float]`, failing if one it expects is not there._
4. **TypeScript client:** `Float64` is mapped (import mapping) onto a hand-written type
   `number | "NaN" | "Infinity" | "-Infinity"` with a `toNumber()` helper. _Verified in the pilot.
   Built in field-values step 6 as hand-written model files the generator skips
   (`.openapi-generator-ignore`): `model/float64.ts` (the type and `toNumber`) and
   `model/float64-or-null.ts` (`Float64 | null`). Java maps both onto `Double`._
5. **If Arrow is chosen:** Arrow Java needs `--add-opens=java.base/java.nio=ALL-UNNAMED` on the JVM
   (server and desktop launcher). _Arrow was chosen (field values design FM-1); the option is in the rest image's
   `JAVA_DEFAULT_OPTS`, the install4j launchers, `vcell.sh`, the debug-bridge launcher, and the surefire configuration of
   vcell-api-mapping and vcell-rest (field values design step 2)._ **Every Arrow stream declares its row count**
   (`vcell.rowCount` in the schema metadata), **and every reader checks it** (Java: `ArrowStream.read` in
   vcell-api-mapping; pyvcell and TypeScript: sum the batches' rows and compare), because Arrow readers take a clean end
   of input at a batch boundary for the end of the stream, so a response cut short by a proxy would otherwise read as
   complete (field values design §2.3).
6. **Byte order:** IEEE-754 fixes the bit layout of a value, not byte order, so the binary format must
   record it (§2.4): Arrow records it in the stream's schema (`endianness`), Zarr in the array's
   `dtype` (`<f8`). Servers write little-endian. Every platform VCell supports is little-endian; big-endian clients are still handled
   correctly by Arrow.

## 3. Testing (D-23)

vcell-rest's tests already run against real dependencies (`@QuarkusTest` with Dev Services:
Keycloak and PostgreSQL in Testcontainers), test through both raw HTTP (RestAssured) and the
generated Java client, check the database behind a response, and fail CI when the committed spec
drifts from the code (`tools/validate-openapi-spec.sh`). These rules build on that.

### 3.1 Required for every endpoint

1. **A generated-client test** of its normal behaviour, through the published contract.
2. **An access-matrix test.** One parameterized test per endpoint, fed by a table of callers
   (anonymous, owner, another user, a group member where groups apply, admin) and the status each
   must get. The table is the endpoint's authorization rule (D-19), written down.
3. **Error-case tests** for invalid input (`400`) and missing resources (`404`), and for size caps
   where the endpoint has them (D-10). They assert the status and the stable error code (D-14),
   **not** message text or Java exception class names. Every `errors[].code` is a constant of the
   catalogue in `FieldError` (§9.3).
4. **Responses validated against `tools/openapi.yaml`.** The raw-HTTP tests attach an OpenAPI
   validation filter (for example `swagger-request-validator`'s RestAssured filter), so every response
   is checked for field names, required fields, status codes and content types.
5. **A DB-free round-trip test for each mapper** the endpoint uses, in `vcell-api-mapping`
   (§2.1 rule 4). These run in milliseconds without Docker.

For a `/users/me/...` endpoint, which names no object, the access matrix's callers are: anonymous
(`401 not-authenticated`), a login with no linked VCell account (`403 account-not-linked`), a linked
user, and an admin (who also acts only on their own data). Each new test is checked once against a
deliberately broken implementation, so a test that cannot fail is caught (the pilot did this for every
row).

### 3.2 Additional for data endpoints

6. **An equivalence test** against the RPC method it replaces: the same dataset read both ways
   returns the same values (exactly for raw data; within a stated tolerance where formats differ).
7. **Payload-size and latency budgets**, measured against the RPC baseline.

### 3.3 How tests are written

- **One behaviour per test**, named after it (`saveRejectsUnchangedModelWithSameName`), with shared
  setup in fixtures. A test that checks several behaviours in sequence hides which one broke.
- **`assertThrows`** for expected failures, never try/catch followed by a forced failure.
- **No shared static state.** Configuration goes through Quarkus test profiles (`@TestProfile`),
  not `PropertyLoader` statics or system properties, so results do not depend on test order.
- **Each test cleans up the data it creates** (as today's `@AfterEach` cleanup does).
- **Tests against a real deployment** (live data shapes that fixtures miss) are gated on an
  environment variable, following `LiveVCInfoContainerRoundTripTest`, and never run by default.
- Manual harnesses do not live in `src/test` (move or delete `ManualTestExport`).
- **`@QuarkusTest` runs whatever is in `target/classes`.** After switching branches or changing a
  dependency module, build with `-am` (or `clean`) before trusting a surprising pass or failure; the
  pilot lost time to classes left from another branch.

_State on 2026-11-27: 51 of the spec's 60 operations are called through the generated client in
some test; cross-user and anonymous cases exist in some classes but not as a per-endpoint matrix; no
response validation against the spec yet. Since the pilot (#2275), `/api/v2` tests have a per-endpoint access
matrix and validate responses against the spec._

## 4. Tooling: rules as code

Every rule in this guide that a tool can check is checked by one, so it does not depend on a
reviewer (human or AI) remembering it. Tools are established, widely used projects; versions are
pinned.

### 4.1 Which tool enforces which rule

_Running as of 2026-11-30:_ Spectral, oasdiff, ArchUnit, the Maven Enforcer rule on `vcell-api-dto`, and
swagger-request-validator in the v2 HTTP tests, all in the Fast lane's `api-contract` job or the module
tests. **Every other tool in this table is planned, not running.** japicmp on `vcell-api-dto` comes next,
because the desktop now compiles against those records.

| Rule | Tool | Where it runs |
|---|---|---|
| §0 transitional operations: the banner, a closed allowlist, the marker kept; §1.1 nouns not verbs; §1.2 no `GET` body; §1.3 discriminated `oneOf`, mode-flag review; §2.1 named DTO schemas; §2.4 an Arrow response also offers JSON and is declared `type: string, format: binary`; §3.1 documented 401/404; operationId casing | **Spectral** with `tools/spectral/vcell-api.spectral.yaml` | Fast lane, on `tools/openapi.yaml` |
| D-15 compatibility (no silent breaking change, including when restyling existing endpoints); §0 the removal of a transitional operation is allowed, of any other is not | **oasdiff**: PR spec vs master spec; a breaking change needs an explicit label. `tools/oasdiff/check-breaking.sh` first drops from the base spec each operation the base marks `x-vcell-transitional` and the PR removes (`drop-removed-transitional.mjs`), so only those removals pass | Fast lane |
| §3.1.4 responses match the spec | **swagger-request-validator** (RestAssured filter) in the HTTP tests; **Schemathesis** (spec-driven generated requests) against a test deployment | Quarkus tests; nightly |
| §2.1 `vcell-api-dto` has no domain dependency; resources return only DTOs; no records in vcell-rest; mappers and wire encoders only in `vcell-api-mapping`, which has no JAX-RS (`ArrowStreamTest` checks JAX-RS is not on its classpath; `ApiV2ArchitectureTest` that vcell-rest does not write Arrow streams itself) | **ArchUnit** tests, and **Maven Enforcer** `bannedDependencies` | Fast lane |
| Java compatibility of `vcell-api-dto` for the desktop | **japicmp** (or Revapi) against the previous release | Fast lane |
| SQL built by concatenation, reflective dispatch on caller input, other VCell-specific bans | **Semgrep** (VCell rules in the repo) and **SpotBugs + FindSecBugs**; **CodeQL** already runs | Fast lane (Semgrep), CI-full (SpotBugs) |
| Compile-time bug patterns, nullness | **Error Prone** (+ **NullAway** in new modules) | build |
| Workflows and scripts | **actionlint** (runs ShellCheck on `run:` blocks), **ShellCheck** on `tools/` and `docker/` scripts | Fast lane |
| Dockerfiles | **hadolint** | Fast lane |
| Vulnerable software in images (e.g. an old JRE) | **Trivy** on the built images | CI-full |
| Secrets committed by mistake | **gitleaks** | Fast lane |
| Python (pyvcell, python-restclient, utilities) | **ruff** (lint + format), **mypy** strict | per package |
| TypeScript (webapp-ng, webapp-viewer) | **ESLint** with `typescript-eslint` strict-type-checked and `angular-eslint`; `tsc --strict` | per package |
| Kubernetes manifests (vcell-fluxcd) | **kubeconform**, **kube-linter** | vcell-fluxcd CI |

### 4.2 Rollout on legacy code

- **Baseline, then hold the line.** Each tool records today's findings as a baseline and fails only
  on new ones, so new code meets the rules immediately and the backlog shrinks over time without
  blocking work.
- **New code has no baseline.** `vcell-api-dto`, `vcell-api-mapping` and every `/api/v2` endpoint
  must pass every check from its first commit. `/api/v1` keeps a baseline.
- **Fast checks run in the Fast lane** (seconds each: Spectral, oasdiff, ArchUnit, Semgrep,
  actionlint, ShellCheck); slower ones (SpotBugs, Schemathesis, Trivy) run in CI-full or nightly.
- **The same checks run locally**: a pre-commit configuration for the fast ones, and Claude Code
  hooks that run the relevant linter after each edit.

### 4.3 Spectral ruleset

`tools/spectral/vcell-api.spectral.yaml` extends Spectral's recommended OpenAPI rules with the
guide's rules. Rules for questions still open in this guide are kept in the file, commented out, until decided;
listed named actions (§1.1) are exempted from the verb rule by `overrides` entries. The transitional operations (§0) are
listed in the `vcell-transitional-allowlist` rule; adding one there needs the lead architect. An `overrides` entry for a
path with parameters writes its braces URL-encoded (`%7B`, `%7D`).

```bash
npx @stoplight/spectral-cli@6.13.1 lint tools/openapi.yaml \
    --ruleset tools/spectral/vcell-api.spectral.yaml
```

First run against master's `/api/v1` spec (2026-11-27, 52 paths, 60 operations). Under §6 these
endpoints are not fixed in place; the list shows what their `/api/v2` equivalents must do differently.

| Finding | Count | Notes |
|---|---|---|
| `vcell-path-no-verbs` (error) | 17 | `Simulation/{simID}/startSimulation`, `stopSimulation`; `fieldData/analyzeFile`, `copyModelsFieldData`, `createFromFile`, `createFromSimulation`, `delete/{fieldDataID}`, `save`; `optimization/{optId}/stop`; `publications/{id}/publish`; `solver/getFVSolverInput`, `getFVSolverInputFromVCML`; `users/forgotLegacyPassword`, `mapUser`, `processMagicLink`, `requestRecoveryEmail`, `unmapUser/{userName}` |
| `vcell-documents-404-for-path-ids` (warn) | 6 | e.g. `GET /bioModel/{bioModelID}/summary`, `GET /publications/{id}` |
| `vcell-operation-id-camel` (warn) | 11 | acronyms written in capitals (`getVCML`, `getFVSolverInput`, `IDs`); §1.4 writes them as words |
| `vcell-boolean-query-param-review` (info) | 4 | `includePublicAndShared` on the four summary lists: a filter, acceptable |
| `vcell-operation-summary` (warn) | 17 | operations without a `summary` (§5.2) |
| `vcell-tag-not-class-name` (warn) | 59 | every tag is a class name ("Bio Model Resource"); §5.1 |
| `vcell-error-is-problem-json` (error) | 179 | every v1 error response is `application/json` (`VCellHTTPError`), not Problem Details; §9 |
| `vcell-documents-error-responses` (warn) | 3 | operations that document no error response; §9.3 |
| `vcell-path-casing` (error) | 34 | capitalised or camelCase segments (`Simulation`, `bioModel`, `fieldData`) and parameters (`{simID}`); §1.4 |
| `vcell-path-param-descriptive` (warn) | 8 | bare `{id}` parameters; §1.4 |
| Spectral built-ins | 144 | operations without a tag (60) or description (44); security scope declarations (33, a SmallRye output detail); unused components (6); one malformed `termsOfService` |

Already compliant: no `GET` has a body, no `oneOf` lacks a discriminator, no request or response
uses an inline schema, and every secured operation documents 401.

## 5. Documentation

The published spec is read by people (Swagger UI) as much as by generators. It must be navigable.

### 5.1 Groups are resource families, named for users

- **Each resource class carries an `@Tag`** with a user-facing name and a one-sentence
  description. Never the default derived from the Java class name ("Bio Model Resource").
- **Tags are declared once at the top level of the spec, in a deliberate order:** core documents
  first, admin last. The order: *BioModels, MathModels, Geometries, Images, Simulations,
  Simulation data, Exports, Field data, Publications, Optimization, Users & accounts, Support, Server, Admin.*
  _Decided 2026-12-10 (lead architect, CD-108):_ the ten tags served keep their names, and are declared
  in this order (`ApiV2.TAG_ORDER`, applied by the build filter `TagOrderFilter`). Exports, Publications
  and Optimization take their places when they gain v2 operations. _2026-12-10:_ *Dictionary* (the species and
  reaction dictionary, database-families design §2.9) follows Field data; the tag order proposed with it (P4-20) is
  for the lead architect to confirm, as CD-108 fixed the order of the ten existing tags. *Support* (CD-118, the same day) holds what is sent
  to the VCell team, such as the desktop's error reports, and follows Users & accounts.
  *Server* (added by #2297) holds server-wide information that belongs to no resource family, such as
  `GET /api/v2/capabilities` (D-16).
- **Exactly one tag per operation.**
- **A tag name becomes a class name in every generated client** (*Users & accounts* →
  `UsersAccountsApi` in Java and Python, `UsersAccountsService` in TypeScript). Choose it with that in
  mind, and treat renaming a tag as a breaking change for clients (§6.1).

### 5.2 Every operation is self-describing

- A **`summary`** of 3–6 words (shown in the collapsed list) and a **`description`** (shown when
  expanded): what it does, who may call it (the access matrix, §3.1), size limits, and anything
  non-obvious (for a `POST` query, which §1.2 condition applies).
- `operationId`s are stable and readable: they are method names in four generated clients (D-17).
- Deprecated operations say what replaces them (§6.1).

### 5.3 Swagger UI configuration

```properties
quarkus.swagger-ui.doc-expansion=none                # start collapsed
quarkus.swagger-ui.filter=true                       # search box
quarkus.swagger-ui.operations-sorter=method
quarkus.swagger-ui.default-models-expand-depth=-1    # hide the full schema list
quarkus.swagger-ui.deep-linking=true                 # links to one operation
quarkus.swagger-ui.display-operation-id=true         # the generated-client method name
# tags-sorter is NOT set, so the declared tag order (5.1) is kept
```

Signing in (one OAuth2 authorization-code flow with PKCE, the webapp's Auth0 client, a per-site
audience) is described in [swagger-ui-sign-in.md](swagger-ui-sign-in.md).

A second level of grouping (`x-tagGroups`, e.g. "Models" → BioModels, MathModels, Geometries,
Images) is shown by Redoc or Scalar, which read the same spec; one of them may be published next to
Swagger UI as the browsable reference.

### 5.4 Audiences

Admin and internal operations are in the `Admin` tag, last, or filtered out of the public document
with a SmallRye `OASFilter`; the generated clients may use the full document.

The spec's `info` block is real: actual terms of service (or none), and a working contact address.
_Done 2026-12-10 (CD-107):_ the placeholder `termsOfService` was removed; there are none.

Spectral enforces: an `@Tag` on every operation that is declared at the top level, a `summary` and a
`description` on every operation (§4).

## 6. Versioning

### 6.1 Within a major version: additive only

- **Allowed without a new version:** new endpoints; new optional request fields and parameters; new
  response fields; new enum values, provided clients tolerate unknown ones.
- **Not allowed:** removing or renaming paths, fields or enum values; making something required;
  changing a type or a meaning. **oasdiff** fails the build on these (§4.1).
- **Exception: transitional operations (§0)** may be removed without a new version: marked `deprecated: true`
  (with `x-sunset`, `Deprecation` and `Sunset`) when their replacement ships, removed when telemetry shows no
  callers. The oasdiff gate allows only that removal; every other break to them still follows the rules here.
- **A necessary break is done per endpoint by expand, migrate, contract:** add the new form beside
  the old; mark the old `deprecated: true` in the spec and send `Deprecation` (RFC 9745) and
  `Sunset` (RFC 8594) response headers naming the replacement; move the clients; remove the old form
  when telemetry shows it unused by supported clients.
- **Generated clients tolerate additions** (D-15). The Python generators (in-repo and pyvcell) are
  configured to ignore unknown response fields, and the TypeScript and Java clients likewise, so an
  additive change never breaks a client. Without this, every addition is a breaking change.
- `info.version` versions the API contract (semantic: minor for additions, major only with a new path
  version), separately from the VCell build version. API changes are listed under "Notes for API
  consumers" in CHANGELOG.md.
  _Decided 2026-12-10 (lead architect, CD-107):_ the contract is **`2.0.0`** at the `/api/v2` cutover
  (`quarkus.smallrye-openapi.info-version`). It is independent of the VCell release version. A change
  that adds to the contract (an endpoint, an optional field, an enum value) bumps the **minor** version in
  the same PR; a breaking change bumps the **major** version, and is made only by the rules above. A
  change of description text alone bumps nothing. The spec is shared with `/api/v1`, so the number
  covers both while v1 exists. It feeds no package version: the generated clients' versions are set in
  their own configuration (`tools/java-config.yaml`, `tools/python-config.yaml`, pyvcell's
  `pyproject.toml`); `info.version` reaches only their README, file headers and Python's debug report.
  _Coordinator default 2026-12-10, overturnable by the lead architect:_ `info.version` stays `2.0.0` until the
  2027-01-05 cutover; the minor-bump rule applies from the first addition after it.

### 6.2 Major versions: `/api/v2` is the clean break

- A major version is a new path prefix. It is rare and deliberate; after `/api/v2` the expectation is
  additive evolution (§6.1), not `/api/v3`.
- **`/api/v2` is the API this guide defines.** `/api/v1` gets no new endpoints. _Revised 2026-11-30
  (lead architect):_ v1 may change during the transition where that makes the move simpler. The
  transition is fast and dev-only, so compatibility matters less. A breaking v1 change still goes through
  oasdiff with the `api-breaking-change` label, and must keep v1's real callers (pyvcell) working, or be
  paired with their change. The compatibility line that cannot move is the shared database
  ([`database-design-patterns.md`](database-design-patterns.md), "Shared database"). Each v1 endpoint gets a v2 equivalent when its area is worked on; v1 is
  retired by telemetry (§6.3), as v0 is. v1 and v2 run side by side in vcell-rest during the
  transition.
  _Also (2026-12-01):_ the lead architect may change v1 behaviour on its own merits; the v1 publish precondition
  (Phase 4 Q-2) is the first case.
- The `/api/v0` RPC functionality (the migration plan) is built directly in `/api/v2`.

### 6.3 Long-lived clients

- **Every client identifies itself** on each request with two headers: `VCell-Client` (a name such as
  `vcell-desktop`) and `VCell-Client-Version` (its version string). The server logs both with the
  endpoint, as `user_agent.name` and `user_agent.version` (§7.1), and omits them when absent. The
  desktop has sent them since 8.3.5.02 (#2254); webapp-ng (`vcell-webapp`, #2274), pyvcell (pyvcell #70)
  and python-restclient (`python-restclient`, with its package version; the hook is re-applied by
  `tools/python-fix.sh` after each regeneration) send them too. Desktop installers live in the field for years; this is
  the evidence for removing anything.
- **A published supported-version policy:** the oldest desktop and pyvcell versions the server
  serves, and a clear error (not a failure deep in a call) for older ones.
- **Capability discovery** (D-16): a version endpoint (replacing `/api/v0/swversion`) reports the
  API versions and optional capabilities the server offers, so a new client can fall back against an
  older server (prod lags master). _Built:_ `GET /api/v2/capabilities` (plan D-16) answers the server
  version, the API areas served and the feature groups offered; a group of v2 endpoints adds its identifier
  there when it is complete. _Decided 2026-12-02 (plan D-25):_ **the desktop does not use it and has no RPC
  fallback.** Its installers ship in lockstep with the server version, so it never meets an older server; it never
  retries a failed v2 call over RPC (transport errors, `5xx`, `401`; every session), and it uses v2 for every feature
  that has a v2 endpoint. RPC stays only for features with no v2 endpoint yet, as their only path. Clients that
  release independently of the server, such as pyvcell, and the hosted viewer use this endpoint. _Decided 2026-12-03
  (plan D-16, decision C):_ the desktop reads `GET /api/v2/version` instead of `/api/v0/swversion` (built): the server's
  version and the site's minimum, minimum recommended and current desktop versions; below the minimum the desktop must update, and its
  `/api/v2` requests get `426 client-too-old` (§9.2).
- **Feature-group identifiers** are `<domain>.<feature>`, lower case, words joined by hyphens. `<domain>` names the
  part of the API the group belongs to: the resource family (the first path segment after `/api/v2/`) when all the
  group's endpoints are under one family (`users.preferences`: `/api/v2/users/me/preferences`; `simulations.runs`:
  `/api/v2/simulations/{simulationId}/runs`), or `documents` when they span the document families (`biomodels`,
  `mathmodels`, `geometries`, `images`, `field-data`). Groups of the `data` area are `data.<feature>`, where the feature
  names what the group serves (`data.dataset-info`: `/api/v2/data/simulations/…/info`). The names stay as served
  (lead architect, 2026-12-01). _Listed by `/api/v2/capabilities` on master (2026-12-10; the list is
  `CapabilitiesService.FEATURE_GROUPS`, a group listed only where its area is served):_ in the `core` area
  `users.preferences`, `users.me`, `documents.access`, `documents.curation`, `documents.references`,
  `documents.geometries`, `simulations.runs` and `support.error-reports` (`POST /api/v2/support/error-reports`, CD-118); in
  the `data` area `data.dataset-info`, `data.mesh`,
  `data.field-values`, `data.particles`, `data.field-data`, `data.nonspatial`, `data.vtu`, `data.fenics-bundle` and
  `data.time-series`; _2026-12-10:_ in the `core` area also `dictionary.species` and `dictionary.reactions` (the
  dictionary, database-families design §2.9; domain = the `dictionary` family); _2026-12-23:_ also
  `documents.version-names` (database-families design §2.10). Dataset-metadata step 8 planned `data.field-data-info`; it was built as `data.field-data`, one
  group for field data's `info`, mesh and values (field values and mesh design §9 row 10).
  _Decided 2026-12-10 (lead architect, CD-101, CD-102):_ the capabilities endpoint as built (one public
  `GET /api/v2/capabilities` answering `{serverVersion, areas, featureGroups}`, `Cache-Control: no-cache`) and all
  16 group names above are the contract; they are no longer defaults. The anonymous-access design's AA-8
  (an `anonymousReads` flag) is **dropped**, not built.

## 7. Observability

Every `/api/v2` endpoint gets the same observability from one shared implementation, not per-endpoint
code. It builds on what the cluster already runs: structured ECS JSON logs collected into Loki, and
Prometheus.

### 7.1 One structured log line per request

A single JAX-RS filter writes, for every request:

| Field | Notes |
|---|---|
| method, **route template** | `/simulations/{simulationId}/runs`, never the raw path |
| status, duration, response bytes | |
| caller class | anonymous / user / admin / automation (§8.1) |
| user id | the VCell user, when authenticated |
| client name and version | from the client-version header (§6.3) |
| request id, trace id | §7.2 |

Questions such as "who is crawling the data endpoints" or "which client versions still call v1"
are then one LogQL query.

**Field names follow Elastic Common Schema (ECS)**, and OpenTelemetry's semantic conventions where ECS
has none (`http.route`, `rpc.*`). Absent values are omitted, never written as placeholders. Every value
a caller supplies is made printable and capped in length before it is logged. Implemented in vcell-rest
(message `http request`), the legacy RPC endpoint (message `rpc call`) and the other legacy `/api/v0` routes
(message `http request`, with `user.name` and the `user`/`guest` roles as on the RPC line, and no
`http.request.id`); `/api/v2` uses the same. The desktop polls `/api/v0/events` every 3 s, so that route
writes at most one line per (user, client name, client version, status) per window, with `event.count`
(the polls it stands for), `event.start` and `event.end`, the longest poll as `event.duration` and the
total bytes; the window is `vcell.api.v0.events.logWindowSeconds` (default 300, 0 turns it off).

**Anonymous callers** (no token, or a login with no linked VCell account): their `http request` lines also carry
`client.ip` (the `X-Real-IP` the ingress sets) and `url.path` (the **raw path**, capped at 200 characters). The raw
path is a **deviation** from "route template, never the raw path", limited to anonymous lines, so that crawls can be
seen per address (§8.5; [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) D20-11). A request
the anonymous limiter refuses writes **no** request line: the limiter logs its refusals itself, at most one line per
(address, reason) per 5 minutes (`event.action: anonymous-limit`, `event.reason`, `event.count`).

| Field | HTTP request | Legacy RPC call |
|---|---|---|
| `event.action` | `http-request` | `rpc-call` |
| `event.outcome` | `success` (status < 400), `failure`, `unknown` (connection closed early) | `success`, `failure` |
| `event.duration` | nanoseconds | nanoseconds |
| `error.type` | | exception type of a failed or refused call |
| `http.request.method`, `http.route`, `http.response.status_code` | yes | |
| `http.request.body.bytes`, `http.response.body.bytes` | response only | both |
| `http.request.id` | §7.2 | |
| `rpc.system`, `rpc.service`, `rpc.method` | | `vcell-rpc`, the queue, the method |
| `user.id` | the authenticated principal | |
| `user.name` | | the VCell user |
| `user.roles` | `user` or `admin`; absent for anonymous | `user` or `guest`; absent for anonymous |
| `user_agent.name`, `user_agent.version` | from `VCell-Client`, `VCell-Client-Version` | same |
| `user_agent.original` | the `User-Agent` header | same |

_Known gap:_ on `/api/v1`, `user.id` is the Auth0 subject and `admin` comes from the Auth0 role, while v0
logs the VCell user name. Under §10.7 both become the VCell user and the database role. vcell-rest also
logs only requests that reach a resource method; unknown paths and requests refused before routing are
not logged yet.

### 7.2 Request ids and tracing

- The request id travels in `X-Request-Id`: accepted from the caller when it is 8–128 characters of
  `[A-Za-z0-9._-]`, otherwise generated, and always returned (#2255); logged as `http.request.id`.
  Return it in **every error body** too, so a user's support message can quote it.
- Accept a W3C `traceparent` (or create one). Not implemented yet.
- **OpenTelemetry** (`quarkus-opentelemetry`) instruments HTTP, REST clients, JDBC and AMQP
  messaging, and adds trace and span ids to the logs. Traces go to Tempo (Grafana stack).
- Sampling: a small fraction of requests, plus **every error and every slow request** (tail
  sampling in the OpenTelemetry collector).
- The legacy JMS services (data, db, sched) receive the trace context as a message property, so one
  trace spans the API call and the backend work it waited on.

### 7.3 Metrics

- **Micrometer → Prometheus** (`quarkus-micrometer-registry-prometheus`): request rate, errors and
  duration per route template and status; JVM and connection-pool metrics; domain metrics where they
  matter (bytes served per data endpoint, queue depth, job duration).
- **Labels are route templates, methods and status codes, never ids or user names**, so the number
  of series stays bounded.
- Alerts at least on: 5xx rate, p95 latency per route, out-of-memory pod restarts.

### 7.4 Health

SmallRye Health **liveness** and **readiness** checks that test real dependencies (database reachable,
message consumers alive), so Kubernetes restarts a pod that is up but not working (#2032).

### 7.5 Hygiene

- Never log tokens, passwords, or request bodies containing personal data.
- Log levels mean the same everywhere: `ERROR` needs attention, `WARN` is unexpected but handled,
  `INFO` is the per-request line and lifecycle events, `DEBUG` is off in production.
- **Writes are audited:** who changed what, when, and through which client, kept separately from
  debug logs.

## 8. Automated and agentic clients

Scripts, pipelines and AI agents use the API in patterns people don't: parallel fan-out, retry loops,
breadth-first crawling, and casual use of expensive computations, often with a person's own
credentials. They are welcome as clients; the API makes them **identifiable, bounded and
observable**.

### 8.1 Identification

- Automation uses **its own credentials**: Auth0 machine-to-machine clients or personal access
  tokens, separate from interactive login, with a claim that marks them as automation. The caller
  class in §7.1 comes from this.
- Every client sends the client-version header (§6.3); anonymous clients without one get the
  strictest limits (§8.3).

### 8.2 Scopes and least privilege

- Automation tokens are **read-only unless a write scope is granted explicitly**.
- Destructive or publicly visible actions (delete, publish, share, start large runs) need a scope
  that is never a default, or an interactive token. _To agree with D-18 and D-19._

### 8.3 Rate, quota and cost limits

- **Token-bucket limits per identity and per caller class**, with expensive endpoints weighted by
  cost (a kymograph costs more than a status read), and **concurrency limits** on heavy work.
- Over the limit: `429 Too Many Requests` with `Retry-After`. Limits are published in
  `RateLimit-Policy` / `RateLimit` response headers so a well-behaved client can pace itself.
  _For now (D20-8):_ the headers are not sent; the anonymous limits are published in the API description (the
  `429` response text of each operation that admits anonymous callers). They can be added later as an additive change.
- Coarse per-IP limits at the ingress; per-identity and cost limits in the application.
- Anonymous access has the strictest tier.
- Every collection is paginated with a bounded page size, and every data read has size caps
  (D-10, D-11); no single request or crawl can walk an unbounded collection.

### 8.4 Safe retries

- `POST`s that create work (runs, exports, jobs) accept an **`Idempotency-Key`** header; a retry with
  the same key returns the original result instead of starting the work twice.
- Finished, immutable results carry `ETag` and `Cache-Control`, so repeated reads are cheap.

### 8.5 Watching for patterns

Dashboards and alerts per identity and caller class, on the §7.1 log line: distinct resources touched
per hour, fan-out, error ratio, compute cost. For example, more than N distinct simulations read per
hour by one identity is an alert, which would have flagged the November 2026 crawl of public
simulation data on its first day.

### 8.6 A sanctioned path

- A documented bulk-data route (exports, Zenodo archives) and a published usage policy, with
  `robots.txt` (and `ai.txt`) for the public pages, so large-scale readers have a legitimate option.
- Good operation descriptions (§5) so agents call the API correctly.
- _Proposed:_ a small, scoped MCP server over `/api/v2` (through pyvcell) as the supported way for LLM
  agents to work with VCell: a known, observable entry point instead of agents improvising against
  raw endpoints.

## 9. Errors (D-14)

Errors use **RFC 9457 Problem Details** (`Content-Type: application/problem+json`). They replace v1's
`VCellHTTPError { exceptionType, message }`, which put Java class names and raw exception messages on
the wire.

### 9.1 The error body

```json
{
  "type": "/api/problems/name-conflict",
  "title": "A model with this name already exists",
  "status": 409,
  "detail": "You already have a BioModel named 'TestBioModel'.",
  "instance": "/api/v2/biomodels",
  "requestId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "errors": [ { "field": "name", "code": "duplicate", "message": "Choose a different name." } ]
}
```

| Member | Rule |
|---|---|
| `type` | **The machine-readable error kind.** A relative URI `/api/problems/<slug>` from the problem catalogue (§9.3); stable forever once published; clients branch on it. (It may later resolve to a help page.) |
| `title` | The fixed human-readable label of that type. |
| `status` | The HTTP status, repeated. |
| `detail` | Written for the caller and safe to show to a user: **never** SQL, file paths, stack traces, Java class names, or internal host names. |
| `instance` | The request path. |
| `requestId` | Extension: the request id (§7.2), so a user's report can be matched to the server log. |
| `errors[]` | Extension, for validation failures: one entry per offending field (`field`, `code`, `message`). |

The full internal detail (exception, stack trace, cause) goes to the server log only, under the same
`requestId`.

### 9.2 Status codes

| Status | Use |
|---|---|
| `400` | Malformed request **or failed validation**, with `errors[]`. (`422` is not used.) |
| `401` | Not authenticated, or the token is invalid or expired. |
| `403` | Authenticated, and the caller **can see** the resource but may not do this to it. |
| `404` | Not found, **or the caller cannot see it** (a private resource of another user), so its existence is not revealed. |
| `409` | Conflict: duplicate name, or the resource's state does not allow the operation. |
| `410` | Gone: an event-log cursor older than the log's retention (`cursor-expired`). The client re-reads the resources it follows and continues from the head cursor the problem carries (extension member `cursor`). A malformed cursor is `400`. (Added 2026-11-30, run-control design P5-9.) |
| `412` | Precondition failed (`If-Match` with a stale ETag). _Rule (CD-54, lead architect 2026-12-10):_ an `ETag` a client may send back in `If-Match` (a resource it may change, such as a document's access) is **strong**, compared strictly; an `ETag` that only validates a read-only cache (`If-None-Match`, `304`) may be weak. |
| `413` | Request or result over the size limits (D-10). **Every size or work cap answers `413`** (CD-106, 2026-12-10): `request-too-large` for the request (its body, or the counts of series, regions and points TS-6 treats as its size), `too-large` for the result or the work it needs. A count inside a request of valid size (more functions, paths or arrays than one request may carry) stays `400 validation-failed` with code `too-many`. The time series' saved-time cap is a `too-large` that carries the cap as the extension member `maxTimes` (time-series design §5.2; added 2026-12-18 with the lead architect's approval), so a client can size its windows. |
| `426` | A VCell desktop below the site's minimum client version (`client-too-old`; plan D-16, decision C). Answered by a filter in front of every `/api/v2` endpoint but `GET /api/v2/version`, only to `VCell-Client: vcell-desktop` requests; the detail says where to download the current version. |
| `429` | Rate or cost limit exceeded (§8.3), with `Retry-After`. |
| `500` | Unexpected server fault: a bug. |
| `503` | A dependency is unavailable (database, message broker, simulation storage), with `Retry-After`. Clients retry later instead of reporting a bug. |

A domain exception never maps to one status wholesale (v1 sends every `DataAccessException` as `500`);
each cause maps to its own problem type and status.

### 9.3 The problem catalogue is part of the contract

- Problem types are defined once, in `vcell-api-dto` (a `ProblemType` catalogue with stable slugs,
  titles and statuses; the `Problem` record is the RFC 9457 body).
- The spec lists the catalogue, and **every operation documents which problem types it can return**.
- Adding a problem type is an additive change; renaming or removing one is a breaking change (§6.1).
- The catalogue (`org.vcell.api.dto.problem.ProblemType`): `bad-request` (400),
  `validation-failed` (400), `not-authenticated` (401), `account-not-linked` (403), `forbidden` (403),
  `not-found` (404), `no-results` (404), `simulation-running` (409), `too-many-jobs` (409), `wrong-site` (409),
  `document-published` (409), `curation-transition` (409), `version-name-locked` (409), `cursor-expired` (410), `precondition-failed` (412),
  `request-too-large` (413), `too-large` (413), `client-too-old` (426), `too-many-requests` (429),
  `internal-error` (500), `service-unavailable` (503).
  The four Phase 5 types are defined in
  [`api-v2-run-control-design.md`](api-v2-run-control-design.md) §2.3 and
  [`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.2 (`wrong-site`); `no-results` (a
  readable simulation job with no results yet, distinct from `not-found`) in
  [`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) §2.4 (DM-8); `document-published`,
  `curation-transition` (also an owner asking for `published`, which only a curator sets) and `precondition-failed`
  (a stale `If-Match`) in [`api-v2-database-families-design.md`](api-v2-database-families-design.md) §2.4, and
  `version-name-locked` (an archived, published or pre-2005 version's name) in its §2.10; `too-large`
  in [`api-v2-field-values-mesh-design.md`](api-v2-field-values-mesh-design.md) §2.6; `client-too-old` in the migration
  plan's D-16 (decision C; added with `GET /api/v2/version`, documented on every other `/api/v2` operation by an
  OpenAPI build filter, `ClientTooOldResponsesFilter`); `too-many-requests` in
  [`api-v2-anonymous-limits-design.md`](api-v2-anonymous-limits-design.md) §3.5 (the hosted viewer's HV-17; an
  anonymous caller over its per-address share, with `Retry-After` and the extension member `reason`: `rate`,
  `hourly` or `concurrency`; documented, with the `503` of the server's anonymous capacity, on every operation that
  admits anonymous callers by an OpenAPI build filter, `AnonymousLimitResponsesFilter`). Clients map a slug they do not know to `unknown` and fall back on the status.
- **The `errors[].code` catalogue is part of the contract too** (CD-106, lead architect 2026-12-10). Every
  code is a constant of `org.vcell.api.dto.problem.FieldError`; the mappers' own names for them are aliases.
  The spec lists them in the `code` property's description (`FieldError.CODE_CATALOGUE`, checked against the
  constants by `FieldErrorTest`). Adding a code is additive; renaming or removing one is breaking. The codes:
  `required`, `too-long`, `duplicate`, `invalid-id`, `invalid-value`, `out-of-range`, `invalid-cursor`,
  `too-many`; for a document's access `unknown-user`, `owner-in-list`, `duplicate-user`, `user-id-mismatch`,
  `members-not-allowed`, `members-required`; for simulation data `unknown-name`, `wrong-domain`,
  `unsupported-variable`, `not-spatial`, `not-nonspatial`, `expression-rejected`, `no-output`, `no-particles`,
  `unsupported-format`, `unsupported-mesh`. Designed but not built (they join the catalogue with their endpoints):
  documents' `invalid-vcml`, `base-mismatch`, `name-required`, `scope-requires-sign-in`; exports'
  `invalid-options`, `unsupported-selection`.
- **Two `413` types, one rule:** `request-too-large` means the **request body** is too large (the framework's
  `quarkus.http.limits.max-body-size`, or an endpoint's own body limit); `too-large` means the **response or the
  computation** would be too large (the JSON form of a bulk array over its cap, whose detail names the Arrow media type;
  any form over the hard limit, whose detail points to an export; §2.4 rule 4), or a computation over its work
  limit (a client function's `function-max-work`, the time series' read limit). A framework `413` is always
  `request-too-large`. _Kept apart 2026-12-10 (CD-106):_ the ruling asked to unify the two if they meant the same;
  they do not (what the caller sent, against what it asked the server to produce), so both stay.
- **A `4xx` the framework produces with no catalogue type** (`405`, `406`, `415`, …) is answered as
  problems with `type: "about:blank"` (RFC 9457 §4.2.1) and the standard reason phrase as title, not
  given catalogue entries. So is a `404` for a path no endpoint matches (run-control P5-10): `not-found` means
  "no such object" and is answered only by an endpoint that exists.

### 9.4 Mapping, on both ends (§2.1)

- **Server:** one exception mapper in vcell-rest turns domain exceptions into problem types, through
  `vcell-api-mapping`. It replaces v1's per-type handlers and catch-all. While v1 exists, v1's
  catch-all (`CatchAllExceptionHandler`) hands `/api/v2` requests to the v2 mapping and keeps its own
  behaviour for v1.
- **Failures before JAX-RS need a Vert.x handler.** An invalid or expired token is refused by Quarkus's
  proactive authentication before any resource or JAX-RS mapper runs, with a bare `401`. A Vert.x
  failure handler on `/api/v2/*` (`AuthenticationFailureProblems`) turns it into a `not-authenticated`
  problem. Such requests also miss the per-request log line (§7.1); the handler logs them itself.
- **Desktop:** the same mapping module turns a problem type back into the domain exception the
  desktop already handles (e.g. `name-conflict` → `ServerRejectedSaveException`), so existing desktop
  code keeps working while Java class names leave the wire.
- Python, TypeScript and pyvcell clients branch on `type`.

### 9.5 Logging and batches

- `4xx` are client outcomes, logged at `INFO` (the per-request line, §7.1) or `DEBUG`; `5xx` are logged
  at `ERROR` with the stack trace and `requestId`.
- Batch endpoints report results **per item** where items can fail independently, rather than failing
  the whole batch for one bad item.

Spectral enforces: every `4xx`/`5xx` response uses `application/problem+json`, and every operation
documents at least one error response (§4).

## 10. Authorization (D-19)

Authorization follows the OWASP API Security Top 10, whose first and fifth risks are **broken
object-level authorization** (a caller passes an id that is not theirs and gets the object) and
**broken function-level authorization** (a caller reaches an operation meant for others). Both have
occurred in VCell's legacy API.

### 10.1 Two layers, both deny-by-default

1. **Function level: who may call this operation at all.** Declared on every endpoint: public
   (anonymous allowed), authenticated, a role, or a token scope (§8.2). An endpoint without an
   explicit declaration refuses every call, and a build check (ArchUnit, §4.1) fails if any resource
   method lacks one.
2. **Object level: may this caller act on this object.** Checked **every time an id arrives**, by
   one central policy; never re-implemented in an endpoint.

### 10.2 One `AccessPolicy`

- A single Java policy component (`canRead`, `canWrite`, `canShare`, `canPublish`, …) used by every
  `/api/v2` endpoint, over VCell's existing model: **owner**, **`GroupAccess`** (*All* = public,
  *None* = private, *Some* = shared with named users) and roles.
- List queries apply the same rules as filters, so a list and a direct fetch cannot disagree.
- Curation status (`versionFlag`: Current, Archived, Published) is **not** access control; it
  restricts changes (e.g. a published model cannot be deleted), separately.
- External engines (Zanzibar/OpenFGA, OPA) were considered and are not needed for VCell's
  ownership-plus-sharing model.

### 10.3 Rules

| Object | Read | Change |
|---|---|---|
| Model documents (BioModel, MathModel) | owner; group members if shared; anyone if public | owner only |
| Geometries, images | their own access (as documents) **or** reachability through a linking document (§10.4) | owner only |
| **Simulation results** | **reachability** (§10.4): anyone who can read at least one document version that links the simulation (or, for a parent's results, one of its same-owner children), so public and published models' results are readable by anyone, including anonymous callers | — |
| Runs and run status | reachability, as results (§10.4; run-control P5-7) | owner (start); owner or admin (stop) |
| Exports, jobs | their creator | their creator |
| Field data | owner and admin (corrected 2026-12-01, DM-17: field data has no sharing in storage) | owner |
| Publications | anyone | curator / publication editor role |
| Admin operations | admin role | admin role |

- **A simulation's results are reached through its documents** (§10.4), not through the simulation's
  own access fields.
- **Field data is read by its owner and admins only.** `vc_externaldata` has an owner and no privacy
  column, so there is nothing to share it through; field data that a public model uses is read by that
  model's solvers, not by the model's readers (dataset metadata design §2.5, DM-17). This row first said
  "owner, and those it is shared with".
- **Group sharing is read-only.** Group members can read a shared document; only the owner changes
  it.
- **Anonymous callers** see public and published objects only, under the strictest rate tier
  (§8.3). The shared `vcellguest` account is retired in `/api/v2` (D-18, #2220).
- **Not visible → `404`; visible but not allowed → `403`** (§9.2), so ids reveal nothing.
- **Token scopes and object rules both apply** (§8.2): a scope limits what a token may do, the
  policy limits which objects.

### 10.4 Objects inside documents: access by reachability

VCell's storage makes "the simulation's owner and sharing" the wrong question:

- **Simulations are shared between document versions.** Saves are incremental, so an unchanged
  simulation is linked (`vc_biomodelsim`, `vc_mathmodelsim`) from several versions of its BioModel or
  MathModel, and those versions can differ in privacy (v1 published, v2 private).
- **A simulation's own `privacy` column is not maintained.** Sharing or publishing a document
  (`groupSetPublic`, `groupAddUser`) updates only the document's row.
- **Results may belong to another simulation.** A simulation whose `parentSimRef` names a parent with the
  same owner, and which has never been started itself, reuses its parent's results (an edit that did not
  change the math kept them). Once it is started it holds its own (run-control design §2.9).

**Rule.** A simulation's results are readable by a caller **if the caller can read at least one
document version (BioModel or MathModel) that links that simulation**, judged by that document's owner,
`GroupAccess` or public status. The simulation's own `privacy` column is not used. A simulation that no
document links any more is readable only by its owner and admins. The simulation's owner can always read its
results (decided 2026-11-30), whichever documents link it. Support staff have one read path: a caller with
the `vcellSupport` claim may read, never change, a document version whose group includes the support account
(documents design Q-12, decided 2026-12-06, partly reversing the 2026-11-30 decision). Since 2026-12-09 it extends
to reach: such a version counts as a readable document for this rule, so support staff read the results and run status
of the simulations it links, and its geometries, read-only (documents design §12.4).

- **Implementation:** one indexed query in the `AccessPolicy` (a link row joined to a document version
  the caller can read, for BioModels and MathModels), cached briefly per caller and simulation.
- **Access is decided on the requested simulation; the data may come from its parent.** A simulation
  linked from a published model serves its (inherited) results even if the parent is reachable only
  from private versions: that is what users see today.
- **A data URL may name the parent itself** (decided 2026-11-29). Clients often hold only the key of the
  simulation that stores the results (the desktop builds it at 53 call sites). A simulation's results are
  readable when the caller can read a document version that links **it, or any simulation whose
  `parentSimRef` is it and whose owner is its owner** (its children; decided 2026-11-30: results are stored
  under the owner, so a child of another owner has no usable data under the parent). This serves exactly the bytes the child path already allows; it
  grants nothing about the parent beyond its results (its document, settings and changes stay governed
  by its own links and owner). A same-owner child counts whether or not it has been started itself
  (decided 2026-12-01, dataset metadata design Q-3): it reveals nothing new, since the reader could reach
  the parent's results through the child before it ran; which results a child serves is decided by the data
  rule (run-control design §2.9), not by access.
- **Earlier public versions keep their results public.** If v1 of a document is public and v2 private,
  simulations shared by both stay readable through v1, which really is public.

**The same rule covers every object that lives inside documents.** Geometries and images are linked
from BioModels (through their applications) and MathModels, shared across incrementally saved versions,
and not updated when the parent is shared or published, exactly like simulations. Unlike simulations,
they are **also standalone documents**: they appear in a user's library and can be shared directly, in
which case their own `GroupAccess` is maintained. So:

| Object | Readable when |
|---|---|
| Simulation (and its results) | the caller can read a document version that links it |
| **Geometry, image** | the caller can read **the object itself** (owner, its own `GroupAccess`, public) **or** a document version that links it |
| **Image**, also | the caller can read a geometry that uses it (`vc_geometry.imageRef`) by that geometry's own access (owner, its `GroupAccess`, public): the legacy server's rule, confirmed by the lead architect 2026-12-01 (#2350) |
| Any other inner object exposed later (math description, application) | the caller can read a document version that links it |

Changing an object (save, delete, share) is decided on the object itself and its owner only; reaching
it through someone else's public model never grants a change. The v1 geometry and image endpoints
(summaries, VCML, delete; image save) are in use by the desktop (`LocalUserMetaDbServerMessaging`), so
their v2 equivalents follow this table.

### 10.5 Identifiers

Models, simulations and other existing objects keep their **numeric ids** for now (they are cited in
papers and links). Because they are sequential, authorization never relies on an id being hard to
guess, and the pattern monitoring of §8.5 watches for enumeration.

### 10.6 Audit and tests

Writes are audited (§7.5). Every endpoint's access-matrix test (§3.1) is its rule in executable form.

### 10.7 Where roles come from (decided: VCell's database)

Four kinds of authorization fact, each with one home:

| Kind | Examples | Home |
|---|---|---|
| Identity | the person (Auth0 `sub`, email), linked to a VCell user | Auth0, plus VCell's user mapping |
| **VCell domain roles** | admin, publication editor (curator), support, power user | **VCell's database** |
| Application roles | vcell-ai's admin and LLM budgets | each application (vcell-ai: its Supabase) |
| Object access | owner, group sharing, public | VCell's database (`GroupAccess`); never in a token |

VCell's Auth0 tenant provides single sign-on for several applications. It **proves identity only**;
it does not carry VCell roles.

1. **VCell's database is the single source of VCell domain roles.** Today's Auth0 roles are mapped
   onto the database claims once and then no longer used:
   - Auth0 `admin` → `admins`; Auth0 `curator` → `publicationEditors`;
   - Auth0 `owner` is dropped: it is not a VCell role (ownership is per object, §10.3);
   - `user` is not assigned: it is **derived**, meaning authenticated and linked to a VCell account.
2. **A Quarkus `SecurityIdentityAugmentor`** loads the caller's roles from the database for each
   request (cached for about a minute) and adds them to the security identity, so `@RolesAllowed` and
   the `AccessPolicy` work unchanged. Revoking a role takes effect within the cache lifetime, not at
   token expiry; that is the main reason for this choice.
3. **Other applications ask VCell.** `GET /api/v2/users/me` returns the caller's linked VCell user and
   VCell roles (it replaces v1's `/users/mappedUser`); an application caches the answer for its
   session.
4. **Application roles stay in each application.** VCell's database does not hold roles for other
   applications.
5. **Optional later:** if an application genuinely needs VCell roles inside its tokens (for example,
   one that cannot call VCell), an Auth0 Action may copy them from VCell at login. VCell's database
   stays the source; the copy is only as fresh as the token.

**Admin = the caller's VCell user is in the database's `admins` special users.** No separate elevation
for now (decided 2026-11-30); administrators use a separate login identity for admin work. All `/api/v2`
admin checks go through `AccessPolicy.isAdmin` (`org.vcell.access.AccessPolicy`, vcell-server), so an
elevation requirement can be added in one place later. Admin status is cached for 60 s, so granting or
revoking admin takes effect within a minute (accepted by the lead architect 2026-11-30). Sched's per-scan
exemption (`RunRequestProcessor.isAdmin`) and v1's usage summary (`AdminRestService`) keep their own checks
until changed under the sched review gate or retired with v1.

**No superuser role.** Auth0's `owner` role was apparently meant as a superuser above admin; a single
all-powerful role is avoided. Roles stay narrow (least privilege), and an operation that needs more
than admin gets a **specific permission** (for example `canEditPublishedModel`), granted to the few
who need it. Emergency access belongs outside the application (database or cluster access, with an
audit trail).

Tests set roles in the test database (as `TestEndpointUtils` already creates users), not in the
Keycloak dev-service configuration.

**Until the augmentor of item 2 exists, never use `@RolesAllowed("user")` on `/api/v2`** (pilot
finding, 2026-11-28). Today's `CustomSecurityIdentityAugmentor` gives the `user` role to every valid
token, linked to a VCell account or not, so that annotation admits logins with no VCell user. Endpoints
declare `@Authenticated` and resolve the caller through `Callers.requireLinkedUser`, which looks the user
up in VCell's database: anonymous → `401 not-authenticated`, a login with no linked account →
`403 account-not-linked`.

Endpoints that admit anonymous callers are `@PermitAll` and resolve the caller with
`Callers.optionalLinkedUser`; an unlinked login is anonymous. A login linked to more than one VCell user is
`403 forbidden` on both paths, with a detail saying so (#2321): the server cannot tell which user to act as, and
the caller can unlink one. Their spec declares sign-in optional
(`security: [{openId: []}, {}]`) so generated clients send a token when they have one. A class that mixes
anonymous and signed-in methods declares access per method, because SmallRye OpenAPI documents a `@PermitAll`
method of an `@Authenticated` class as secured.

Facts behind the decision (2026-11-27): vcell-ai keeps its own application roles in Supabase, reads no
VCell roles or role claims, and forwards the user's Auth0 token to VCell's API, which decides object
access from the mapped VCell user.

## 11. One path to the server: direct-connect mode is retired

The desktop reaches the server only through the API. **Direct-connect mode is retired** (decided
2026-11-27).

**What it was.** `VCellClientDevMain` (vcell-admin) ran the desktop with the server classes
(`DatabaseServerImpl`, `DataSetControllerImpl`) in the same process, talking to Oracle, `/simdata` and
MongoDB directly with database credentials on the developer's machine. It was served by
`LocalVCellConnection*` (vcell-server) and by special cases in the API client
(`ClientServerManager.isVCellClientDevMain()`, now `isLocalConnection()`, and `AsynchMessageManager`).

**Why it goes.**
- It is a **second implementation of every desktop-to-server interface.** Keeping it would mean an
  in-process twin for every `/api/v2` endpoint, or a development path that behaves differently from
  production.
- It **bypasses the API and all authorization**, and needs database credentials on laptops; pointed at
  the wrong database it is a direct line to production data.
- **Problems in the API layer** (serialization, authorization, error mapping) never appear in
  development, because that layer is skipped.

**Schedule.** _Brought forward 2026-11-28: `VCellClientDevMain` and its Guice module are deleted (nobody
uses them). The in-process check in the API client is renamed `isLocalConnection()`, because admin tools
such as `MathGenerationDebugger` still use a local connection. `LocalVCellConnection*` stays until the
desktop no longer uses RPC (step 3), since vcell-server binds it too._
1. **Now:** the documented developer launch path is `VCellClientMain` against the dev site or a local
   stack (vcell-rest in Quarkus dev mode, or the local stack in `docker/swarm/README_stack_on_mac.md`),
   with its API base URL configurable. Look-and-feel and font setup lives in `VCellClientMain`.
   `README.md` is updated to say so.
2. **From the first `/api/v2` endpoint:** no in-process implementations. New endpoints have exactly one
   implementation, in vcell-rest, and the desktop facades call only the API.
3. **When the desktop no longer uses RPC:** delete `LocalVCellConnection*` and the `isLocalConnection()`
   branches that only it needs (`VCellClientDevMain` was already deleted on 2026-11-28, #2260).

**What replaces it.**
- Debugging client and server together: vcell-rest in Quarkus dev mode locally (live reload, debugger
  attach, database containers), with the desktop pointed at `localhost`.
- Quick UI work: `VCellClientMain` against the dev site.
- AI-assisted UI debugging already uses `VCellClientMain` (the swing-debug bridge,
  `tools/debug-bridge/launch-client.sh`).

**Admin tools are separate.** Server-side tools run by administrators that genuinely need the database
(for example `MathGenerationDebugger`) may keep direct database access as admin tooling; they are not the
desktop client and are not covered by this section.
