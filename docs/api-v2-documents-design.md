# API v2 Phase 6b area 1: documents (design)

Status: **proposed 2026-12-05, decided 2026-12-06.** The lead architect ruled on Q-1 to Q-13 on 2026-12-06 (§10). Build step 1 is in progress and step 2 is built (§11). It designs area 1 of plan Phase 6b
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5, "Phase 6b — v1 parity", accepted 2026-12-05):
the v2 equivalents of the `/api/v1` document operations. These are BioModel and MathModel save, load, delete,
summaries and VCML; geometry and image CRUD; and `vcInfoContainer`. It follows the style guide
([`api-style-guide.md`](api-style-guide.md)), the `AccessPolicy` and the shared-database rule
([`database-design-patterns.md`](database-design-patterns.md), "Shared database"). Its structure follows the Phase 4
design ([`api-v2-database-families-design.md`](api-v2-database-families-design.md)). §9 lists the defaults this design
takes. §10 records the lead architect's rulings on Q-1 to Q-13.

Line numbers are from `master` at `72cc044415`, pyvcell `origin/main` at `9783ca9` and vcell-ai local `main` at
`28a07df` (not fetched). Where a behaviour was read from code and not run, the text says so. Build step 1's
characterization tests and measurements are in §12; its database measurements wait on the read-only script there.

**In short.**

- **29 core-area operations:** 7 for each of the four document types, plus 1 image preview.
  - Per type: a paged list, a summary, the VCML, a document's version history, create (a new document or
    "Save As"), a new version of an existing document, and delete.
  - They replace 22 v1 operations. `vcInfoContainer` is replaced by the four lists (Q-8).
- **The id stays the version key**, as Phase 4's `…/access` already uses it.
- **Saving changes two things on purpose.**
  - Saving a new version is refused (`409 version-conflict`) when the version it was edited from is no longer
    the latest of its document. Today the second of two saves silently forks the document (Q-3).
  - The save's last step becomes one guarded transaction (Q-5).
- **Delete gains one refusal.**
  - A version that a publication links is refused. Today its publication link is silently cascaded away (Q-7).
  - Deleting a version whose simulation is running keeps today's behaviour (Q-7 (b), rejected).
- **No DDL now.** Step 1 runs a read-only index check on prod, and its result may change that (§5.6). One DDL
  follows the Jan 5, 2027 prod cutover: non-cascading publication-link FKs (Q-7, build step 14).
- **The save path is a plan §5.2 risky area,** so its build step gets a pre-merge correctness review.

---

## 1. Scope and non-goals

**In scope:** these v1 operations, from the manifest's coverage table, all `not yet`.

| Type | v1 operations | Count |
|---|---|---|
| BioModel | `saveBioModel`, `getBioModelSummaries`, `getBioModel`, `deleteBioModel`, `getBioModelSummary`, `getBioModelVCML` | 6 |
| MathModel | `saveMathModel`, `getSummaries`, `getSummary`, `getVCML`, `deleteMathModel` | 5 |
| Geometry | `saveGeometry`, `getGeometrySummaries`, `getGeometrySummary`, `getGeometryVCML`, `deleteGeometry` | 5 |
| Image | `saveImageVCML`, `getImageSummaries`, `getImageSummary`, `getImageVCML`, `deleteImageVCML` | 5 |
| Document lists | `getVCInfoContainer` | 1 |

The callers are the desktop, webapp-ng (publication editing), pyvcell and the generated python-restclient. §6
covers the migration of each.

**Non-goals.**

- **SBML, OMEX, BNGL and diagram downloads.** v1 has them only as hidden `501` stubs
  (`BioModelResource.java:129-160`). vcell-ai and the public pages use v0
  (`vcell-ai frontend/app/search/[bmid]/page.tsx:367, 590-591`). They belong to the plan's public-pages track.
- **A JSON form of a whole model.** VCML stays the document format. v1's JSON `getBioModel` serves one webapp-ng
  form that needs only summary fields (§6.3). This design drops it (Q-13).
- **Sharing, curation, references and document geometries.** These are already v2 (§2).
- **Publishing.** This is Phase 6b area 6. v2 has no owner-publish (Phase 4 Q-2).
- **Field data** (area 3), **simulations as standalone documents** (`saveSimulation`; RPC only, no v1
  equivalent), and the testing framework (D-21).
- **Rewriting `ServerDocumentManager`'s incremental save.** v2 calls it. The changes to it are limited to the
  final transaction (§4.4) and the ownership requirements (§4.7).
- **vcell-ai's v0 search** (`/api/v0/biomodel?bmName=…&owner=…`, `vcelldb_service.py:153`). The v2 list's filters
  (§3.3) are chosen so that vcell-ai can move to them. The move itself is in vcell-ai's repository.

---

## 2. What is already v2, and what the clients use today

**Already on v2 (Phase 4 and Phase 5; `tools/openapi.yaml`).** For each document type:

- `GET`/`PUT …/access`. The `PUT` deletes the cached VCML row.
- `GET`/`PUT …/curation-status`. BioModel and MathModel only, archive only.
- `listGeometryReferencingDocuments` and `listFieldDataReferencingDocuments`.
- `list{BioModel,MathModel}Geometries`.
- `list{BioModel,MathModel}SimulationRunStatuses`.

All of them are keyed by the **version key** (`{bioModelId}` and so on). DTOs live in `org.vcell.api.dto.documents`
(`DocumentAccess`, `AccessVisibility`, `CurationState`, `DocumentKind`, `ReferencingDocument`, …).
**No v2 operation reads a document's content, summary or list, or saves or deletes a document.**

**The desktop has no RPC path for anything in scope.** `LocalUserMetaDbServerMessaging` ("LUMDSM",
`vcell-apiclient/.../messaging/LocalUserMetaDbServerMessaging.java`) calls v1 for:

| Operation | LUMDSM lines |
|---|---|
| save and save as, for all four types | 771-911 |
| delete | 113-208 |
| summaries and lists | 247-275, 349-380, 395-425, 618-646 |
| VCML | 280-292, 382-393, 426-444, 648-660 |
| `vcInfoContainer` | 665-690 |

The RPC handlers (`RpcMethodAllowlist.java:62-119`: `save*`, `delete*`, `get*XML`, `get*Infos`,
`getVCInfoContainer`) remain for 8.1 desktops until Phase 8. Phase 4's facade re-reads the **v1** summary after a v2
access or curation write (P4-23). Step 9 moves that re-read to v2.

**The other callers** (manifest coverage table, re-checked):

| Caller | Operation | Where |
|---|---|---|
| pyvcell | `save_bio_model` | `session.py:317`, `vcml_remote.py:246`; both always pass `new_name` |
| pyvcell | `GET /api/v1/bioModel/summaries`, as a plain `requests` call | `utils.py:343` |
| pyvcell | `get_bio_model_vcml` | `utils.py:414, 448` |
| webapp-ng | `getBioModel` and `getSummary` (MathModel) | `publication-edit.component.ts:141, 183` |
| vcell-ai | v0 only for documents | `vcelldb_service.py:153, 248` |

---

## 3. Resources

### 3.1 Identity: versions, documents and branches

**How VCell versions documents today** (read from code):

- **Every save creates a new row** with a new key. The old version is never changed
  (`database-design-patterns.md`, "Cached VCML": "saved versions are immutable").
- **A plain save keeps the base's name and `versionBranchID`.** It inherits the base's access from the database row
  for BioModels, MathModels and geometries, and from the submitted document for images (`DbDriver.java:5449-5531`,
  privacy at 5470-5497). Its flag is `Current`. v2 takes it from the database row for all four types (Q-11).
- **"Save As" (`newName`)** inserts a row with the new name, a new branch id, private access and `Current`
  (`insertVersionableInit`, `DbDriver.java:2527-2569`). A name the caller already uses for that type is refused
  (`isNameUsed`, :2535-2537).
- **A document** in the user's sense is a branch: the versions that share a `versionBranchID` (and so an owner and
  a name). The desktop groups versions this way.

**Decision Q-1 (§10), decided (A):** the path id stays the **version key**. `/api/v2/biomodels/{bioModelId}`
names one immutable version, as Phase 4 already does. The document's version history is a sub-collection of any of
its versions, `…/{bioModelId}/versions`. A summary carries `branchId` (opaque), so clients can group versions.

### 3.2 Endpoints

All operations are in the **core** area (D-22). Shown for BioModels. MathModels (`/mathmodels/{mathModelId}`),
geometries (`/geometries/{geometryId}`) and images (`/images/{imageId}`) are the same, with their own records and
operationIds. Tags: BioModels, MathModels, Geometries, Images.

| # | Method and path | operationId | Success | Replaces (v1) |
|---|---|---|---|---|
| 1 | `GET /api/v2/biomodels` | `listBioModels` | `200` `BioModelVersionPage` | `getBioModelSummaries`; with #1 of the other three types, `getVCInfoContainer` |
| 2 | `GET /api/v2/biomodels/{bioModelId}` | `getBioModelVersion` | `200` `BioModelVersionSummary`, `ETag` | `getBioModelSummary`, `getBioModel` (JSON) |
| 3 | `GET /api/v2/biomodels/{bioModelId}/vcml` | `getBioModelVersionVcml` | `200` `application/xml`, `ETag` | `getBioModelVCML` |
| 4 | `GET /api/v2/biomodels/{bioModelId}/versions` | `listBioModelVersionHistory` | `200` `BioModelVersionPage` | (desktop builds this from the full list today) |
| 5 | `POST /api/v2/biomodels?name=…` | `createBioModel` | `201`, `Location`, saved VCML | `saveBioModel` with `newName` (new document, Save As) |
| 6 | `POST /api/v2/biomodels/{bioModelId}/versions` | `createBioModelVersion` | `201`, `Location`, saved VCML; `200` if unchanged (Q-4) | `saveBioModel` without `newName` |
| 7 | `DELETE /api/v2/biomodels/{bioModelId}` | `deleteBioModelVersion` | `204` | `deleteBioModel` |
| 29 | `GET /api/v2/images/{imageId}/preview` | `getImageVersionPreview` | `200` `image/gif`, `ETag` | the `PreviewRep` inside v1's `VCImageSummary` |

That makes 7 × 4 + 1 = **29 operations**. `operationId`s follow style §1.4 and must be unique in the one spec that
v1 and v2 share. v1 already uses `getBioModel`, `deleteBioModel`, `deleteGeometry`, `getBioModelVCML`,
`getImageVCML` and others. The v2 names therefore say what they act on, a version, and none equals a v1 name
ignoring case: the Python generators snake-case `getBioModelVcml` and `getBioModelVCML` alike
(`get_bio_model_vcml`), so style §1.4's example name could collide in a Python client (unverified; the names below
avoid the question). Other types follow the same pattern: `listMathModels`, `getGeometryVersion`,
`createImageVersion`, `deleteImageVersion`, and so on.

- **No named actions** (style §1.1). Saving creates a resource: a new document (#5) or a new version of one (#6).
- **#6's path names the version the client edited from** (the base). The base `<Version>` key inside the VCML must
  equal it, or the request is `400 validation-failed`, code `base-mismatch`. The server refuses with `409
  version-conflict` when the base is no longer the latest version of its branch (Q-3, §4.3).
- **#5 needs `name`.** The VCML may carry a `<Version>` (Save As of an existing document) or none (a new document).
  Today's server semantics are kept: unchanged children are shared with the original, foreign children are cloned
  (`ServerDocumentManager.java:755`).
- **Geometry saves carry their image** (`ServerDocumentManager.saveGeometry`, :1625-1700). An image is saved on its
  own only from the image editor.

### 3.3 Query parameters

| Endpoint | Parameters |
|---|---|
| #1 | `scope` (repeated; `mine`, `shared-with-me`, `public`; default all three; an anonymous caller gets `public` only, and asking for the others is `400` code `scope-requires-sign-in`), `latest` (boolean, default `false`: every version, which the desktop's tree needs; `true`: the newest version of each branch; _decided 2026-12-10 (lead architect, CD-51):_ **a signed-out caller's default is `true`**, and `latest=false` sent explicitly still lists every version; a signed-in caller's default stays `false`), `ownerName` (exact), `nameContains` (case-insensitive substring, at least 3 characters), `limit` (default 500, max 2000), `cursor` |
| #4 | `limit` (default 100, max 1000), `cursor` |

- **Keyset paging, newest first,** by `(savedAt, id)` (style §1.2). The cursor is sealed with `VCELL_API_CURSOR_KEY`.
- **List filters equal the read rule, minus reach.** A list returns versions the caller can read by the object's
  **own** access (owner, group, public). It does not return geometries and images reachable only through someone
  else's document: style §10.4's reach rule decides a single read (#2, #3), not membership in a library.
  v1's lists behave the same way (`enforceOwnershipSelect`).
- `scope=public` with no other filter is every public version of every user, the largest anonymous query. It is
  weighted under D-20 like v1's `vcInfoContainer` (`api-v2-anonymous-limits-design.md` §3, 10 tokens). Step 1
  measures it.

---

## 4. Representations and the write path

### 4.1 Records (new names, checked against `tools/openapi.yaml`; none is a v1 schema name)

```java
// org.vcell.api.dto.documents (beside Phase 4's records)
record DocumentVersion(                 // common header of every summary
        String id, String name, String ownerName, String ownerId,
        String branchId,                // opaque; equal for versions of one document
        OffsetDateTime savedAt, String description,
        AccessVisibility visibility,    // Phase 4 enum; members never listed here (P4-4)
        CurationState curation,         // Phase 4 enum
        String softwareVersion)         // VCell version that saved it; null if unknown
record BioModelVersionSummary(DocumentVersion version, List<ApplicationSummary> applications,
        List<PublicationLink> publications)
record ApplicationSummary(String name, String description, MathType mathType, String geometryName,
        int dimension, List<SimulationSummary> simulations)
// MathType (CD-52, lead architect 2026-12-10): an enum, not a free string, with UNKNOWN for a value a client does
// not know (style §2.2); its wire values are fixed with the endpoint, from the math types VCell has
record SimulationSummary(String name, String description)
record MathModelVersionSummary(DocumentVersion version, MathType mathType, String geometryName, int dimension,
        List<SimulationSummary> simulations, List<PublicationLink> publications)
record GeometryVersionSummary(DocumentVersion version, int dimension, Extent3 extent, Origin3 origin,
        String imageId /* null if analytic */)
record ImageVersionSummary(DocumentVersion version, Size3 size, Extent3 extent)
record PublicationLink(String publicationId, String title, String citation, String doi)
record BioModelVersionPage(List<BioModelVersionSummary> items, String nextCursor)   // and one per type
```

- **These are summaries,** built from `BioModelInfo`/`BioModelChildSummary` and the other `*Info` types. They are
  JSON only. They replace v1's domain-shaped `BioModelChildSummary` and the member-listing `GroupAccessRep`.
  v1's `BioModel.privacy` is an `int` (`vcell-rest/.../models/BioModel.java:12`), which can wrap a group id
  (`database-design-patterns.md`: "never an int"). v2's `visibility` removes the problem.
- **`ETag` on #2 and #3** (DOC-6, §9). Model content of a version never changes. Only its access and curation state
  change. A **weak** tag over (key, `privacy`, `versionFlag`) uses Phase 4's split: the full tag for the owner and
  admins, a visibility-only tag for other readers. `Cache-Control: private, no-cache`, and `304` on a match.
- **The image preview** (#29) is a separate resource, so lists carry no bytes. v1 puts a GIF in every image summary.

### 4.2 VCML on the wire (plan D-8)

- **Media type `application/xml`** for #3 and for the request and response of #5 and #6 (Q-9). Generated clients
  treat it as a string. pyvcell already asks for XML (`Accept: text/xml`, `utils.py:414`). The server also accepts
  `text/xml` on requests.
  - `application/xml` is in `quarkus.http.compress-media-types` (`application.properties:56`), so VCML responses are
    compressed. _It was not when this was written (only `text/xml` was listed) and step 4 was to add it; it was added
    for the VTU meshes of FEniCSx bundles (3D viewer design §6)._
- **Inline, no `Content-Disposition`.** A download name is a browser concern of the public-pages track.
- **Request compression.** `Content-Encoding: gzip` is accepted on #5 and #6. This needs
  `quarkus.http.enable-decompression`, which is not set today. Step 7 verifies that `max-body-size`
  (20 MB, `application.properties:65`) applies to the inflated size, so a small gzip cannot inflate past the
  limit. If it does not, step 7 adds an explicit cap on the inflated size.
- **The `<Version>` element in cached VCML is not authoritative** (`database-design-patterns.md`, "Cached VCML").
  RPC sharing leaves it stale, and v2's `PUT …/access` clears it. v2 serves the stored bytes unchanged and
  documents the element as informational; clients take access and curation from #2 (Q-10).

### 4.3 Concurrency: the stale base

Today nothing stops two saves from the same base. I found no check that the base is still its branch's latest.
Both succeed, and the branch holds two `Current` versions. The later one wins in the desktop's tree, and the
earlier one's edits are hidden from the user who made them.

**Decided (Q-3 (A)):** #6 refuses with **`409 version-conflict`** when a version newer than the base
exists in the base's branch. The problem carries the extension member `latestId`. The desktop offers "Save As…" or
reopening the latest. pyvcell surfaces the error. There is no force flag: a deliberate fork is a Save As.

**How it is checked** (the guarded final transaction of §4.4):

1. The base's row is locked first, as Phase 4 locks a row it updates: `SELECT … FOR UPDATE WAIT n` on Oracle,
   `FOR NO KEY UPDATE` under a transaction `lock_timeout` on PostgreSQL. A lock timeout is `503` with
   `Retry-After`, as in Phase 4.
2. The transaction checks for a newer version: `SELECT 1 FROM vc_biomodel WHERE versionBranchID = ? AND id > ?`.
3. In the same transaction, it inserts the new version's row.

Two v2 saves from one base are therefore serialized, and the second sees the first.

- **Assumptions.**
  - Keys come from one sequence on a single-instance database, so a newer version of a branch has a larger key.
  - The comparison is on keys, not dates, because two saves can share a `versionDate` to the second. Prod is
    Oracle 19c SE2, which has no RAC, so a sequence's values are ordered.
  - Step 1 confirms this on prod data, read-only: no branch has a newer `versionDate` on a smaller key.
- **Best effort against legacy writers.** An 8.1 desktop saving over v1 or RPC on the shared database does not take
  the lock, so it can still fork a branch. That is today's behaviour, and it ends when 8.1 desktops are refused at
  the master-line cutover (D-16, decision C).
- **Indexes.** `versionBranchID` has no declared index (`vcell-rest/.../scripts/init.sql:42` declares none on
  `vc_biomodel`). Step 1 reads prod's indexes on the four version tables (read-only, `ALL_INDEXES`, non-service
  account). If neither `versionBranchID` nor `(ownerRef, name)` is indexed, the check and #4 scan the table. Then
  a `CREATE INDEX` goes to the lead architect with a rehearsed script (shared-database rule 4). Until then this
  design proposes no DDL.

### 4.4 Atomicity

**Today a save is many transactions.** Each child is committed by its own `DBTopLevel.insertVersionable` or
`updateVersionable`, each with its own connection and `commit` (`DBTopLevel.java:1325-1350`):

1. image, geometry, math description, model, application, simulation;
2. then the document row, its link rows and its metadata, in one transaction (`BioModelDbDriver.java:440-470`);
3. then the child summary and the cached VCML, in two more (`ServerDocumentManager.java:1584-1586`;
   `DBTopLevel.java:1637, 1674`).

A failure part way leaves committed children that nothing links. The cleanup sweep removes them once they are an
hour old (`DBBackupAndClean.java:777, 796-830`; the age guard of #1993, on the prod line). It can also leave a
version without its summary or cached VCML. The cached VCML is rebuilt on first read
(`ServerDocumentManager.java:403-436`); the summary is not.

**Decided (Q-5 (A)):** keep the incremental child saves as they are. Make the **last step one
transaction**: the lock and stale-base check (§4.3), the document row, the link rows, the metadata, the child
summary and the cached VCML. A refused or failed save then never leaves a version, only unlinked children. The
sweep collects those, as it does for today's failures.

This is one new `DBTopLevel` method and a change to the end of `ServerDocumentManager.save{BioModel,MathModel}`. It
is shared by RPC, v1 and v2, so v1 gains the atomic tail, though not the stale-base refusal (only #6 asks for it).
A single transaction for the whole save (B) means passing one connection through every `DbDriver` insert.
That is a refactor with its own risks (long-held locks, undo size for big images). It is left out of Phase 6b and may follow as a separate refactor.

### 4.5 Idempotency and retries

`POST` is not repeatable (style §1.1, §8.4). The client does not retry automatically on a transport failure after
the request was sent. The duplicate a retry could create is caught by checks the server already makes, with no
idempotency store (Q-6 (A), decided):

- a repeated **#6** finds its own earlier save as the newer version, which is `409 version-conflict` with
  `latestId`. The client reads #2 of `latestId` and recognizes its save by `savedAt` and owner;
- a repeated **#5** hits its own name, which is `409 name-conflict`.

An `Idempotency-Key` header would need a new table, which is DDL. It was the rejected alternative.

### 4.6 Unchanged saves, names and sizes

- **Unchanged:** today `ServerRejectedSaveException` ("not saved because contents match", `ServerDocumentManager.java:
  1594-1600`). v1 sends it as a `500` whose `exceptionType` the desktop matches by class name
  (`GenericAPIExceptionHandler.java:49-68`, `ExceptionHandler.java:37-41`). The desktop then carries on with the
  open document or fails, as the caller chose (`SaveDocument.java:82-96`). Q-4 (A), decided: #6 answers
  **`200`** with the base's VCML and `Location` of the base, and creates nothing. `201` means a new version was
  created. Both are success, which suits pyvcell's save-then-run.
- **`newName` equal to the current name** is today a plain save (`saveBioModel` takes the update path when the name
  is unchanged, :1542-1555). pyvcell relies on this: it always sends `new_name`. In v2 the client chooses #5 or #6
  explicitly, and #5 with a name the caller already uses is `409 name-conflict` (a new problem type). Today that
  case is a `500` "already has a BioModel with name".
  - Two concurrent #5 requests with the same name can both pass `isNameUsed`, because there is no unique
    constraint. This is accepted: it is today's behaviour, and the second document is renamed by its owner.
- **Size.** Request bodies over 20 MB, inflated, are `413 request-too-large`.
  - Step 1 measures the largest stored VCML (`dbms_lob.getlength` over `vc_biomodelxml`/`vc_mathmodelxml`,
    read-only) and the largest image.
  - Raising the limit for #5 and #6 alone is a later, measured change.
- **Memory.** A save holds up to three copies of the model: the request, the original read for comparison, and the
  response. This is the pattern behind the geometry OOMs (`docs/geometry-memory.md`).
  - DOC-10: a per-pod limit of concurrent saves (default 4). A save over it is `503 service-unavailable` with
    `Retry-After`.

### 4.7 Ownership is decided from the database

v2 relies on these properties of the save. Step 1 pins each with a test, and step 7 keeps them:

- every child the save **reuses unchanged** belongs to the caller, or is readable by the caller and was cloned.
  Ownership is read from the database row, never from the `<Version>` owner in the submitted VCML. Today
  `updateVersionableInit` compares the owner named in the submitted document (`DbDriver.java:5459-5462`), and
  `forceDeepDirtyIfForeign` decides "foreign" from it (`ServerDocumentManager.java:755`);
- a new version's access comes from its base's **database row, for all four types.** Today images take it from the
  submitted document (`DbDriver.java:5470-5497` covers BioModel, MathModel and geometry only);
- a base the caller cannot read is `404`, and one the caller does not own is `403`. Both are decided before any
  child is written.

### 4.8 `vc_image` rows (#2212)

v2 changes nothing here. Within one save, equal never-saved images share one row (`isCopyOf`,
`ServerDocumentManager.java:111, 847-860`), which also covers image-geometry BioModels saved through #5 and #6.
Across saves, an unchanged image keeps its key, and a changed one is a new version of the image. The roughly 944
existing duplicates stay until the geometry plan's cleanup. Deduplicating across saves by content would need a hash
column, which is DDL, and is not proposed. Deleting an image is refused while a geometry uses it (§5.2).

---

## 5. Delete, access, errors, telemetry

### 5.1 Delete today

`DatabaseServerImpl.delete` → `DBTopLevel.deleteVersionable` (one transaction, `DBTopLevel.java:278-303`) →
`deleteVersionableInit` (`DbDriver.java:819-866`):

| Check | Result today | v1 status |
|---|---|---|
| not readable | `ObjectNotFoundException` | 404 (MathModel, geometry, image); 500 (BioModel: not caught, `BioModelResource.java:162-174`) |
| `Archived` or `Published` | refused | 500 |
| not owner | refused | 403 |
| a later row's `versionPRef` points at it | `DependencyException` | 500 |
| geometry: a math description or application uses it | `failOnExternalRefs` (`GeomDbDriver.java:92-93`) | 500 |
| image: a geometry uses it | `failOnExternalRefs` (:126) | 500 |

Then the version row is deleted. Its link rows, cached VCML **and publication links** cascade
(`PublicationModelLinkTable.java:36-37`, `ON DELETE CASCADE`).

**Consequences of deleting a BioModel or MathModel version, read from code:**

- **A simulation that no other version links** becomes unreferenced.
  - The prod sweep deletes it once older than an hour (`DBBackupAndClean.java:796-830`).
  - The sweep also records it in `vc_simdelfromdisk`, from which a later cleanup step removes its result files
    (:1367-1488).
- **A running job** of such a simulation is aborted by the dispatcher ("failed: unreferenced simulation",
  `SimulationDispatcher.java:663, 707-720`).
- **Children shared with other versions** (incremental saves) are untouched.

### 5.2 v2 delete (#7)

- **Owner only.** An admin reads but never deletes (Phase 4 P4-24).
- **Refusals, each its own problem type:**
  - `409 document-published`, an existing type;
  - `409 document-archived` (new);
  - `409 document-in-use` (new): a geometry or image still used. The
    `detail` points to `…/referencing-documents` (Phase 4 #13);
  - `409 document-in-publication` (new, Q-7 (a)): a version that a publication links. Today the link is silently
    deleted with it.
- **Running simulations (Q-7 (b), rejected).** There is no `simulation-running` refusal. Deleting a version whose
  simulation is running keeps today's behaviour (§5.1: the dispatcher aborts the unreferenced job).
- **Where the new refusal lives (Q-7).** An app check in `DbDriver.deleteVersionableInit`, so v1 and RPC on master
  refuse the same way. v1 may change (style §6.2). Prod's 8.1 code is unchanged until the master-line release.
- **Database backstop, later (Q-7).** After the Jan 5, 2027 prod cutover, once prod no longer runs 8.1, the
  `ON DELETE CASCADE` foreign keys `vc_publicationmodellink.biomodelRef` and `mathmodelRef`
  (`PublicationModelLinkTable.java:36-37`) are replaced with non-cascading ones. This is DDL: it needs the lead
  architect's explicit OK and is rehearsed on dev first. The cascading FKs exist to protect the 8.1 server
  (shared-database rule), which is why it waits for the cutover. `database-design-patterns.md` is updated when the
  DDL lands, not before. Build step 14.
- **Repeat:** a second `DELETE` is `404`.
- **The operation's description states the result consequence** of §5.1. The desktop's confirmation dialog shows it.

### 5.3 Access (AccessPolicy)

Callers resolve as in Phase 4: reads are `@PermitAll` with `Callers.optionalLinkedUser`, writes are `@Authenticated`
with `Callers.requireLinkedUser` (style §10.7).

| Operation | Anonymous | Unlinked login | Owner | Group member | Other user, object public | Other user, not readable | Admin (not owner) |
|---|---|---|---|---|---|---|---|
| #1 list | public only | as anonymous | own + shared + public | — | — | — | as a user (own access); no "all users" scope |
| #2, #3, #29 read | 200 if public | as anonymous | **200** | 200 | 200 | 404 | 200 |
| #4 versions | readable versions of the branch | as anonymous | **200**, all | readable only | readable only | 404 | 200, all |
| #5 create | 401 | 403 `account-not-linked` | **201** | 201 (a copy, owned by the caller) | 201 (a copy; foreign children cloned) | 404 if the VCML names a base the caller cannot read | 201 (as its own document) |
| #6 new version | 401 | 403 | **201** | 403 | 403 | 404 | 403 |
| #7 delete | 401 | 403 | **204** (or 409) | 403 | 403 | 404 | 403 |

- **Read** is `AccessPolicy.canRead{BioModel,MathModel,Geometry,Image}`. Geometries and images include reach
  (style §10.4), and images also count a geometry that uses them.
- **Change** needs a new `AccessPolicy.isOwner(caller, type, key)`, so the owner check has one home (style §10.2).
- **Lists** need `AccessPolicy` list predicates (bind-parameter SQL) that equal the own-access rule, so a list and a
  direct read cannot disagree beyond the documented reach difference (§3.3). These are tested on Oracle and
  PostgreSQL.
- **Sharing and publishing** are not here: Phase 4's `…/access`, and the publications area (area 6).
- **Support staff (Q-12 (B), decided).** v1 lets a `vcellSupport` user read documents shared with the support
  account (`DatabasePolicySQL.java:306-336`). v2 gets one narrow `AccessPolicy` rule: a `vcellSupport` caller may
  **read, never change,** versions whose group includes the support account. It is built in step 2. It partly
  reverses the 2026-11-30 decision (style §10.4). Reads stay under personal, audited logins, and the desktop's
  "grant support access" keeps working. Extended to reach on 2026-12-09: support staff also read what a reader of
  such a version reaches (its simulations, their results and run status, its geometries), still read-only (§12.4).

### 5.4 Errors (problem+json)

New catalogue entries (`ProblemType`; additive, style §9.3):

| Slug | Status | When |
|---|---|---|
| `name-conflict` | 409 | #5: the caller already has a document of this type with this name. Style §9.1's example; mapped on the desktop as style §9.4 describes |
| `version-conflict` | 409 | #6: the base is no longer the latest of its branch; extension member `latestId` |
| `document-archived` | 409 | #7 on an archived version |
| `document-in-use` | 409 | #7: still referenced (§5.2) |
| `document-in-publication` | 409 | #7: a publication links the version |

Existing types used: `validation-failed` 400 (codes `invalid-vcml`, `base-mismatch`, `name-required`,
`invalid-cursor`, `invalid-id`, `scope-requires-sign-in`), `not-authenticated` 401, `account-not-linked` 403,
`forbidden` 403, `not-found` 404, `document-published` 409, `request-too-large` 413,
`too-many-requests` 429 (anonymous reads), `internal-error` 500, and `service-unavailable` 503 (lock timeout, save
limit; `Retry-After`). A save that loses a race with prod's sweep (ORA-02291, shared-database rule 5) is `409
version-conflict` when the base itself is gone, and otherwise `503` with `Retry-After`. These are not `500`s: v1
reports every one of these refusals as a `500` with a Java class name today.

### 5.5 Telemetry

- **The per-request line** (style §7.1) gives route, caller class, client name and version for every operation.
  The same line on v1 measures when v1's document routes go quiet (Phase 6b exit, Phase 7).
- **Writes are audited** (style §7.5): one `INFO` line per save and delete, with these fields:
  - `event.action` (`document-create`, `document-version`, `document-delete`) and `event.outcome`;
  - type, new key, base key, owner;
  - request bytes;
  - which children were inserted or reused (counts);
  - duration.
- **Metrics** (style §7.3, bounded labels):
  - `vcell_api_document_save_seconds{type,kind}`;
  - `vcell_api_document_save_refused_total{type,reason}`, where `reason` is a problem slug;
  - `vcell_api_document_vcml_bytes{type,direction}`;
  - `vcell_api_document_saves_in_flight`.
- **`/api/v2/capabilities`** gains `documents.library` (#1–#4, #29) and `documents.saves` (#5–#7) for pyvcell. The
  desktop does not check them (D-25).

### 5.6 Shared database

- **No DDL now.** The rows written are the ones RPC and v1 write today, through the same code, so prod's
  8.1 release reads them (rules 1 and 2).
- **Two conditional items:**
  - an index for the stale-base check and #4 (§4.3). If step 1 finds none on prod, a rehearsed `CREATE INDEX` goes
    to the lead architect;
  - the post-cutover FK change of Q-7 (build step 14): DDL, after Jan 5, 2027, rehearsed on dev, needs the lead
    architect's explicit OK. Cascading FKs protect the 8.1 server, so it waits until prod no longer runs 8.1.
- **Delete's new refusal** adds a condition, not new values. (Q-6 (A): no `Idempotency-Key` table.)
- **`database-design-patterns.md`** is updated in the steps that change SQL: steps 2, 6 and 7, and step 14 when its DDL lands.
- **Live tests run on dev,** which writes to prod's database. They use a dedicated test account and delete what
  they create (§7).

---

## 6. Migration

### 6.1 Desktop (lockstep; no v1 or RPC fallback, D-25)

A `DocumentsV2Facade` in vcell-apiclient (beside `DocumentFamiliesV2Facade`) replaces LUMDSM's v1 calls:

| LUMDSM method | v2 | Notes |
|---|---|---|
| `getVCInfoContainer` | #1 for each type, every page, `scope` all | `ClientDocumentManager.initAllDatabaseInfos` (`ClientDocumentManager.java:1653-1663`) is unchanged above the facade. Step 1 measures the login time against v1 (Q-8) |
| `get{BioModel,MathModel,Geometry,VCImage}Info(s)` | #2, #1 | mapped to the existing `*Info` types in `vcell-api-mapping` |
| `get*XML` | #3 | `If-None-Match` from the facade's cache: `ClientDocumentManager.xmlHash` already caches by key |
| `save*` (existing document, caller owns its version) | #6 with the document's version key | `200` (Q-4) → `ServerRejectedSaveException`, so `SaveDocument`'s handling stays; `409 version-conflict` → a new `DocumentVersionConflictException` (extends `DataAccessException`). `SaveDocument` catches it and offers "Save As…" or "Open latest" |
| `save*` (a document the caller does not own) and `save*As` | #5 with the name | today the server clones a foreign document on a plain save (`forceDeepDirtyIfForeign`); the facade makes that explicit |
| `delete*` | #7 | each new `409` → a `DataAccessException` with the problem's `detail`; the delete dialogs show it |
| Phase 4's re-read after a write (P4-23) | #2 | v1 leaves the desktop's document area |

The desktop's session that is not signed in lists public documents through #1 (`scope=public`), as the
anonymous-access design expects of "a v2 listing, when one exists".

### 6.2 pyvcell (its own releases; keeps a capability check, D-25 point 5)

- **Save.** `save_biomodel` and `vcml_remote` choose #6 when the model carries a version key owned by the caller
  and the name is unchanged, and #5 otherwise.
  - Behaviour change: an unchanged save is `200` (no error).
  - Behaviour change: a stale base is `409 version-conflict`, surfaced as `VCellProblemError`.
- **Reads.** `list_biomodels` uses #1 (anonymous allowed, which removes its "requires auth" guard,
  `session.py:320-331`); the VCML reads use #3.
- **Fallback.** v1 remains the fallback when `documents.*` is not listed.

### 6.3 Other consumers

- **webapp-ng:** the two `publication-edit` reads move to #2 (BioModel and MathModel). Only `name`, owner,
  `curation` and `visibility` are used, which the summary covers (`publication-edit.component.ts:141-160, 183-200`).
- **python-restclient:** regenerated. It has no in-repo consumer.
- **vcell-ai:** moving its v0 search and VCML download to #1 and #3 is its own change. It is a prerequisite for
  retiring the legacy token (D-18: "after vcell-ai moves to v2").

### 6.4 Order and release

- **Order:**
  1. server steps 2–8 reach dev;
  2. the desktop switch (step 9) ships in a full dev release (Alpha installers);
  3. webapp-ng and pyvcell follow.
- **Phase 6b is not a prerequisite of the master-line release** (plan §5.1). Whether the desktop's switch rides in
  that release is the lead architect's call, as is every prod release.

---

## 7. Testing (style §3; plan D-23)

- **Every endpoint:**
  - a generated-client test;
  - an access-matrix test from §5.3;
  - error-case tests that assert the slug;
  - spec-validated responses;
  - DB-free mapper round trips.
- **Characterization first (step 1).** These are tests on today's v1/RPC save and delete. They are later rerun
  against v2 as **equivalence tests**: the same submitted VCML saved through v1 and v2 writes the same row sets
  (keys aside). They cover:
  - a new version on the same branch inheriting the base's access;
  - Save As giving a new branch, private;
  - a name conflict;
  - an unchanged save;
  - a foreign document cloned;
  - `simsRequiringUpdates` (independent simulations);
  - `vc_image` dedupe in one save (#2212);
  - each delete refusal;
  - the publication-link cascade (the v2 refusal replaces it);
  - delete with a running simulation, which keeps today's behaviour;
  - the ownership properties of §4.7.
- **Concurrency.** Two #6 requests from one base: one `201`, one `409 version-conflict`. Both orders are forced
  with a latch inside the final transaction. Further cases:
  - a lock timeout gives `503`;
  - a save racing a delete of its base;
  - a save racing the sweep: the sweep's age guard leaves a fresh child alone, and an old unlinked child gone
    mid-save gives `409`/`503`, not `500`.
- **Oracle.** Every new or changed statement gets an `Oracle_IT` test on Oracle and PostgreSQL:
  - the stale-base lock and check;
  - the list predicates with keyset paging and their plans;
  - #4;
  - the delete guards;
  - the atomic tail of §4.4.
  - Pattern: `GroupReplaceSqlTest`, `AccessPolicySqlTest`.
- **Size and memory.** #5 and #6 are tested at the measured largest VCML with gzip, and over the limit (`413`). A
  heap measurement of one large save sizes DOC-10.
- **Live, gated** (pattern `LiveVCInfoContainerRoundTripTest`).
  - On dev: #1 with `scope=public` equals v1 `vcInfoContainer`'s public part, and #3 equals v1 VCML for a sample.
  - A save/read/delete round trip runs under a test account only, because dev writes to prod's database.
- **Each new test is run once against a deliberately broken implementation.**

---

## 8. Risks

| Risk | Mitigation |
|---|---|
| The save path is shared by RPC, v1 and v2; a regression breaks every client on master | characterization and equivalence tests (step 1); pre-merge correctness review of step 7 (plan §5.2: save is a named risky area) |
| `version-conflict` refuses saves that succeed today (two windows, two machines, pyvcell re-saving an old load) | a clear dialog with Save As; release notes; pyvcell's error; telemetry of `save_refused_total{reason}` on dev before prod |
| The publication-linked delete refusal is new | release notes; `detail` names what to do; curators told (publication links) |
| Lists replace one bulk call; desktop login may get slower | measured in step 1 and in step 9 against v1; Q-8's fallback is a named bulk view (style §1.3) |
| No index for the branch check; table scans on prod | read-only index check in step 1; DDL only with the lead architect's OK |
| Large saves exhaust a core pod's heap | 20 MB limit, save concurrency limit, measured in step 7 |
| Legacy writers (8.1 desktops) still fork branches until the cutover; the cascading FKs stay until after it | accepted; it is today's behaviour. The app check in `DbDriver` covers master's paths; the FK backstop is step 14 |
| Support read rule (Q-12 (B)) widens read access | read-only, only versions whose group includes the support account and what a reader of them reaches (extended 2026-12-09, §12.4), `vcellSupport` callers only; `Oracle_IT` tests in step 2 |
| A version saved from a published base inherits public access (Q-11) | decided 2026-12-06: today's rule; recorded; release notes |
| Equal `versionDate`s or out-of-order keys break the "newer" test | key order verified on prod data in step 1 (§4.3) |

---

## 9. Defaults taken (overturnable)

| # | Default | Why |
|---|---|---|
| DOC-1 | Core area; tags per type; DTOs in `org.vcell.api.dto.documents` | as Phase 4 |
| DOC-2 | Summary records of §4.1; no group members on the wire | P4-4; no domain types on the wire (D-5) |
| DOC-3 | List order newest first, keyset `(savedAt, id)`; `limit` 500/2000 (#1), 100/1000 (#4). _Decided 2026-12-10 (lead architect, CD-50): the per-list sizes stay as they are._ | style §1.2; the desktop pages every version at login |
| DOC-4 | List membership by own access; reach only for single reads | a library is what the caller owns or was given; v1 does the same |
| DOC-5 | Image preview as its own resource (#29, `image/gif` as stored) | keeps list pages small |
| DOC-6 | Weak `ETag` over (key, `privacy`, `versionFlag`), split as Phase 4; `private, no-cache`; `304` | content immutable; access can change |
| DOC-7 | `nameContains` needs 3+ characters; `ownerName` exact | bounds vcell-ai's search queries |
| DOC-8 | Feature groups `documents.library`, `documents.saves` | style §6.3 naming |
| DOC-9 | A save over the base's lock wait is `503` with `Retry-After: 2`. _Decided 2026-12-10 (lead architect, CD-56): the wait is **10 s** (`WAIT 10`), as sharing's (`vcell.api.sharing.lock-timeout-seconds`); it was 5 s._ | Phase 4's lock pattern |
| DOC-10 | At most 4 concurrent saves per pod; over it `503` | heap safety; tuned after step 7's measurement |
| DOC-11 | Admin reads any document version, changes nothing | P4-24 |

---

## 10. Decisions (lead architect, 2026-12-06)

Each question below was answered on 2026-12-06. The options and the original recommendation are kept for the record.

**Q-1. What does `{bioModelId}` name?**
- (A) the version key, as today and as Phase 4's `…/access`. The history is `…/{id}/versions`, and summaries carry
  `branchId`.
- (B) a new document (branch) resource, `/biomodels/{documentId}/versions/{versionId}`, which would re-key Phase 4's
  sixteen operations.

**Recommend (A):** no re-keying, and published ids stay as cited (style §10.5).

_Decided 2026-12-06 (lead architect): (A). The path id is the version key; history is under `…/{id}/versions`._

**Q-2. One save operation or two?**
- (A) one `POST /biomodels`, with the base taken from the VCML and an optional `name` (today's shape).
- (B) #5 for new documents and Save As (name required), and #6 for a new version of the version in the path.

**Recommend (B):** the intent is explicit and the base is in the URL, so it is logged by route and checked against
the VCML. It also removes today's ambiguity of `newName` equal to the current name.

_Decided 2026-12-06 (lead architect): (B). Two save operations: #5 (new document or Save As) and #6 (new version of the version in the path)._

**Q-3. Stale base on #6.**
- (A) refuse with `409 version-conflict` and `latestId`, no override.
- (B) allow the fork, as today.
- (C) refuse unless `?allowFork=true`.

**Recommend (A):** today's silent fork loses edits from the user's view. A deliberate fork is already possible with
Save As.

_Decided 2026-12-06 (lead architect): (A). A stale base on #6 is refused with `409 version-conflict` plus `latestId`, with no override._

**Q-4. Unchanged save on #6.**
- (A) `200` with the base's VCML, nothing created.
- (B) `409 document-unchanged`.

**Recommend (A):** a repeat is harmless, and pyvcell's save-then-run needs no special case. The desktop maps it to
its existing `ServerRejectedSaveException` handling.

_Decided 2026-12-06 (lead architect): (A). An unchanged save on #6 returns `200` with the base's VCML and creates nothing._
_2026-12-10 (lead architect, CD-62): a document whose stored math carries old physical-constant values is never
"unchanged" (§12.1 item 1), so its save is a `201` and a new version, by design: the stored math description is
authoritative for stored simulations, and re-saving or re-running such a model gives it a new math description._

**Q-5. Atomicity.**
- (A) keep the incremental child commits and make the final step one guarded transaction (§4.4).
- (B) one transaction for the whole save.

**Recommend (A) now, (B) as a separate refactor if ever:** (A) closes the visible failure modes (a half-made version,
a fork) without threading connections through every driver.

_Decided 2026-12-06 (lead architect): (A). Keep the incremental child commits; the final step is one guarded transaction. A whole-save transaction is a possible separate refactor later._

**Q-6. Idempotency.**
- (A) rely on `version-conflict` and `name-conflict` to expose a repeated save (§4.5).
- (B) an `Idempotency-Key` header with a store (new table, DDL).

**Recommend (A):** no DDL, and the client learns the outcome with one read.

_Decided 2026-12-06 (lead architect): (A). Rely on `version-conflict` and `name-conflict`; no idempotency-key table and no DDL._

**Q-7. Delete refusals.**
- (a) Refuse a version a publication links (`document-in-publication`) instead of cascading the link away.
- (b) Refuse while a simulation linked only by this version has an active job (`simulation-running`).
- (c) Put both in `DbDriver`, so v1 and RPC on master behave the same.

**Recommend all three:** today both are silent data loss, and each costs one bounded query. Alternative: v2 only,
leaving v1 as is until it retires.

_Decided 2026-12-06 (lead architect): MODIFIED. (a) Refuse deleting a publication-linked version through an app check in `DbDriver` now (`409 document-in-publication`; all paths on master, so (c) holds for it). In addition, AFTER the Jan 5, 2027 prod cutover (once prod no longer runs 8.1), replace the `ON DELETE CASCADE` FKs `vc_publicationmodellink.biomodelRef` and `mathmodelRef` (`PublicationModelLinkTable.java:36-37`) with non-cascading ones as a database backstop. That is DDL: it needs the lead architect's explicit OK and is rehearsed on dev first. The cascading FKs exist to protect the 8.1 server (shared-database rule), which is why this waits for the cutover. `database-design-patterns.md` is updated only when the DDL lands (build step 14). (b) REJECTED: there is no `simulation-running` refusal; delete keeps today's behaviour for running simulations._

**Q-8. `vcInfoContainer`.**
- (A) the four paged lists only. Measure the desktop's login on dev against v1, and add a named bulk view (style
  §1.3) only if the lists are measurably worse.
- (B) build a v2 bulk view now.

**Recommend (A):** style §1.3 asks for a measured need. pyvcell, webapp-ng and vcell-ai want lists, not the bulk.

_Decided 2026-12-06 (lead architect): (A). Four paged lists; measure the desktop login on dev against v1; add a bulk view only if measurably worse._

**Q-9. VCML media type (settles plan D-8 for documents).**
- (A) `application/xml`, also accepting `text/xml`, with gzip both ways.
- (B) `application/vcml+xml`.

**Recommend (A):** the generated clients and pyvcell handle it as a string today. A vendor type gains nothing a
client branches on, and needs generator checks in three languages.

_Decided 2026-12-06 (lead architect): (A). `application/xml`, also accepting `text/xml`, gzip both ways. This settles plan D-8 for documents._

**Q-10. The cached VCML's `<Version>`.**
- (A) serve the stored bytes and document the element as informational.
- (B) rewrite the element's access and flag from the rows on each read.

**Recommend (A):** (B) costs a parse or an edit of every read. v2 sharing already clears the row. The desktop takes
access from #2.

_Decided 2026-12-06 (lead architect): (A). Serve the stored bytes; the cached VCML's `<Version>` element is informational._

**Q-11. A new version's access.**
- (A) inherit the base's access from the database row for all four types (today's rule, extended to images).
- (B) every new version starts private.

**Recommend (A):** sharing carries over, as users expect.
- Note: a new version saved from a **published** base inherits public access, and so becomes a public, unreviewed
  `Current` version. That is today's behaviour, and the lead architect may prefer (B) for published bases only.

_Decided 2026-12-06 (lead architect): (A), today's rule. A new version inherits its base's access from the DATABASE ROW for all four types; images too, which are no longer taken from the client. This INCLUDES published bases: a version saved from a published base inherits public access, as today. The lead architect chose this explicitly over the private-for-published alternative._

**Q-12. Support staff reads.** v2 has no `vcellSupport` read path (decided 2026-11-30), so a document a user shares
with the support account can be opened only by signing in as that account.
- (A) confirm.
- (B) add one narrow `AccessPolicy` rule: a `vcellSupport` caller reads (never changes) versions whose group
  includes the support account.

**Recommend (B):** it is exactly the access the user granted with the desktop's support checkbox, and it keeps
support work under personal, audited logins. This reverses part of the 2026-11-30 decision, so it is the lead
architect's call.

_Decided 2026-12-06 (lead architect): (B). Add one narrow `AccessPolicy` rule: a `vcellSupport` caller may READ (never change) versions whose group includes the support account. This partly reverses the 2026-11-30 decision._

_Extended 2026-12-09 (lead architect): to reach. For a BioModel or MathModel version shared with the support account, a `vcellSupport` caller reads whatever an ordinary reader of that version reaches (simulations, results, run status, geometries and images), still never a change (§12.4, ambiguity 1)._

**Q-13. v1 `getBioModel` (JSON `BioModelRep`).**
- (A) mark it replaced by #2 (webapp-ng needs only summary fields).
- (B) port a JSON model view.

**Recommend (A).**

---

_Decided 2026-12-06 (lead architect): (A). v1 `getBioModel` (JSON) is marked replaced by #2 (the summary)._

---

## 11. Build steps

Each is one PR unless noted. Sizes are rough hand-written lines.

| # | PR | Contents | Size |
|---|---|---|---|
| 1 | Characterize and measure | Tests pinning today's save and delete (§7, characterization list; §4.7 properties). Read-only measurements, recorded in this document: the largest stored VCML per type and image size; the count and bytes of `scope=public` and of a heavy user's full list; v1 `vcInfoContainer` time and bytes on dev; prod's indexes on the four version tables; the key-versus-date order of versions in a branch (§4.3). **In progress (§12):** characterization tests merged; HTTP measurements on dev recorded; the database measurements wait on one run of `tools/devdb/run-documents-measurements.sh` by the lead architect | ~500 |
| 2 | AccessPolicy | `isOwner`; list predicates for the four types (own access); Q-12's rule (a `vcellSupport` caller reads, never changes, versions whose group includes the support account). `Oracle_IT` tests; `database-design-patterns.md` updated. **Built (§12.4):** `AccessPolicy.isOwner`, `canReadVersion`, `listPredicate` (scopes `MINE`, `SHARED_WITH_ME`, `PUBLIC`), `isVCellSupport` and the Q-12 read; `DocumentAccessSqlTest` (Oracle_IT, both databases), `DocumentAccessPolicyTest` (`init.sql`) | ~400 |
| 3 | DTOs, mappers, problem types | §4.1 records and `vcell-api-mapping` round trips; the five new `ProblemType`s and `ProblemMapper` cases (desktop exceptions, §6.1); no endpoint | ~600 |
| 4 | Reads | #2, #3, #29 for four types; `ETag`/`304`; `application/xml` in `compress-media-types`; D-20 weights for the anonymous routes | ~700 |
| 5 | Lists | #1, #4 with filters and cursors; capabilities `documents.library` | ~600 |
| 6 | Delete | #7; Q-7 (a)'s `document-in-publication` check in `DbDriver` (all paths on master); tests incl. the publication-link case, and that a running simulation does not block delete (today's behaviour) | ~400 |
| 7 | Save | #5, #6 for four types; the guarded final transaction (§4.4), stale-base check (§4.3), §4.7 ownership rules (access inherited from the base's row for all four types, Q-11), gzip requests, save limit; capabilities `documents.saves`. **Pre-merge correctness review** (plan §5.2) | ~1,000 |
| 8 | Spec and clients | regenerate Java, Python, TypeScript; webapp-ng builds; Spectral and oasdiff clean; manifest coverage rows → `replaced` | generated |
| 9 | Desktop | `DocumentsV2Facade`; LUMDSM switched (§6.1); version-conflict dialog in `SaveDocument`; P4-23 re-read on v2; login measured against v1 on dev; checked with the debug bridge | ~800 |
| 10 | webapp-ng | publication-edit on #2 | ~80 |
| 11 | pyvcell (its repository) | save, list and VCML on v2 with v1 fallback by capability | ~300 |
| 12 | vcell-ai (its repository) | search and VCML on #1 and #3; unblocks D-18's legacy-token retirement | ~200 |
| 13 | v1 deprecation | `Deprecation`/`Sunset` on the 22 v1 operations once telemetry shows supported clients off them (Phase 7) | ~100 |
| 14 | Publication-link FKs (later) | **After the Jan 5, 2027 prod cutover**, once prod no longer runs 8.1: replace the `ON DELETE CASCADE` FKs `vc_publicationmodellink.biomodelRef` / `mathmodelRef` (`PublicationModelLinkTable.java:36-37`) with non-cascading ones, as a backstop to step 6's app check. DDL: needs the lead architect's explicit OK, rehearsed on dev first; `database-design-patterns.md` updated when it lands | small |

Steps 2–3 can run in parallel; 4–6 need 2–3; 7 needs 3 and 1's measurements; 9 needs 4–8.

---

## 12. Measurements (2026-12-06)

Build step 1. Three sources: characterization tests on today's code (§12.1), anonymous HTTP reads of dev (§12.2),
and a read-only script for the shared database that the lead architect runs (§12.3). Nothing here wrote to a shared
database; no Oracle connection was made from this work.

### 12.1 Characterization tests (today's save and delete)

On the real schema (`init.sql`, PostgreSQL testcontainer, the Quarkus CI lane), through `DatabaseServerImpl`, the
path RPC and v1 share and v2 #5–#7 will call. Step 7 reruns them against v2 as equivalence tests.

- **`DocumentSaveCharacterizationTest`** (16 tests). A new document is one `Current`, private row on its own branch,
  with its cached VCML, child summary, software-version row and link rows. A new version is a new key on the base's
  branch with the base's name, and the base row is unchanged. Its access comes from the base's **database row** for
  BioModel, MathModel and geometry, also from a published base, and the new version is `Current` (Q-11). Unchanged
  children keep their keys, and a changed simulation alone gets a new row. Save As starts a new private branch and
  shares the unchanged children; Save As under the current name is a plain save. An unchanged save is refused
  (`ServerRejectedSaveException`) and writes nothing. A name the owner already uses is refused, for a new document
  and for Save As; another user may use it. Saving another user's document saves the caller's own private copy on a
  new branch, every child cloned. Along a branch, keys increase with each save and dates never decrease (§4.3).
  This path accepts a base that is no longer the newest of its branch (§4.3: #6 adds the check; RPC and v1 keep this).
- **`DocumentDeleteCharacterizationTest`** (13 tests). The owner's delete removes the version row with its link rows,
  cached VCML, metadata and software-version row; its simulations, applications and model stay for the sweep.
  Versions of one branch are deleted independently. **A publication's link to the deleted version is removed with it**
  (`ON DELETE CASCADE`) and the publication stays, for BioModels and MathModels: step 6 replaces this with
  `document-in-publication` and changes these two tests. A running job does not block the delete (Q-7 (b)). Refused:
  published, archived, another user's readable version, a version the caller cannot read (not found), a geometry an
  application uses, an image a geometry uses, a version already deleted.
- **`vc_image` rows of one save (#2212)** stay pinned by `SaveBioModelImageRowsTest`.
- **Negative controls, run once:** reading the access from the submitted document instead of the base's row fails
  the four access tests; a non-cascading `biomodelRef` foreign key fails the publication-link test (with the foreign
  key violation step 14's backstop would raise).
- The remaining §4.7 properties and `simsRequiringUpdates` are pinned in step 7, with the code that provides them.

**What the tests found that the design should know:**

1. **A BioModel whose math carries older physical constants is never "unchanged".** `saveBioModel` rewrites the
   stored math's reserved symbols to the model's current values before comparing (`MathDescription.updateReservedSymbols`,
   `ServerDocumentManager.java:1104-1113`). The submitted math keeps the values it was generated with (for example
   `_F_` 96480.0 against 96485.3321, `_R_` 8314.0 against 8314.46261815, `KMOLE` 1/602 against 0.001660538783162726).
   So every save of such a document writes new math, application and simulation rows, and an unchanged save is
   accepted as a new version. Seen with both real fixtures (`TestVCML.vcml`, and published BioModel 31584491); a
   model built in code is stable, which is why the tests use one. Effects on this design: Q-4's `200` does not happen
   for these documents (they get `201`, a new version each time); "children reused when unchanged" (§3.2, §4.8)
   holds only for math generated with the current constants; step 7's equivalence tests must use a stable fixture.
   How many stored documents carry the old constants was not measured; how simulation results follow the re-keyed
   simulations was not checked. A decision for the lead architect, not changed here (the save path is a plan §5.2
   risky area). _Decided 2026-12-10 (lead architect, contract defaults CD-62): kept as is, intentionally. The stored
   math description is authoritative for stored simulations; a model whose math carries old physical-constant values
   gets a new math description when re-saved or re-run, on purpose, so it correctly never compares as "unchanged"
   (Q-4)._
2. **No document version records a branch point.** A new document's `versionPRef` is null, and a new version copies
   its base's (null) value, not the base's key (`DbDriver.java` `insertVersionableInit`, `updateVersionableInit`).
   So §5.1's "a later row's `versionPRef` points at it" refusal, and the matching part of `document-in-use` (§5.2),
   cannot trigger for documents saved on this path; it is live for simulations (`parentSimRef`). It also means a past
   fork cannot be told from sequential saves in the rows. The script counts prod's rows with a branch point.
3. **v1 reports a not-owner delete as `500`, not `403`** (§5.1's table). `DatabaseServerImpl.delete` rethrows every
   refusal except "not found" as a plain `DataAccessException` carrying the message, so the v1 resources'
   `PermissionException` catch blocks never fire; a geometry or image still in use is a `500` too. #7 has to decide its
   refusals before this call (or below it) to give distinct problem types.
4. **Names and descriptions are stored escaped**: a `'` is stored as `&apos;` (`TokenMangler.getSQLEscapedString`),
   restored on read by `VersionTable`. Step 5's list SQL must restore them, and must escape `nameContains` the same way.
5. **The declared schema has no index on `versionBranchID`, on `(ownerRef, name)`, or on
   `vc_publicationmodellink.biomodelRef`/`mathmodelRef`** (`SQLCreateAllTables`; checked on the Oracle container by
   `DocumentsMeasurementsTest`). The last two serve step 6's check, and an unindexed foreign key makes a parent delete
   lock the child table (shared-database rule 3), which matters for step 14. Prod's actual indexes come from the script.

### 12.2 Dev over HTTP, anonymous (2026-12-06, dev `Alpha_Version_8.3.7_build_16`)

**v1 `GET /api/v1/vcInfoContainer`, anonymous (the public part only):**

| | Versions | Branches | Owners | JSON bytes (compact) |
|---|---|---|---|---|
| BioModel | 1,264 (1,029 `Current`, 228 `Published`, 7 `Archived`) | 1,059 | 326 | 1,942,140 |
| MathModel | 195 | 186 | 45 | 220,713 |
| Geometry | 146 | 91 | 32 | 63,604 |
| Image | 13 | 10 | 6 | 13,861 (8,516 of it GIF previews) |
| **Total** | 1,618 | | | **2,239,617** |

- Time: 1.16 to 2.0 s for the 2.24 MB uncompressed (first byte 0.73 to 1.24 s, three runs); 0.87 s with gzip, which
  sends 254,592 bytes (8.8 times smaller). Most of it is server time before the first byte.
- The largest BioModel summary is 46,647 bytes (81 applications, 107 simulations); the median is 1,049.
- So an anonymous `scope=public` walk of #1 is about 1,600 versions: 3 pages at the default limit of 500 for
  BioModels, one page each for the others. A signed-in desktop's list adds its own and shared versions (§12.3).
- **Key-versus-date order (§4.3), public versions only:** no branch has a later key with an earlier date (205
  BioModel pairs, 9 MathModel, 55 geometry, 3 image). Geometries have 8 consecutive versions with an **equal**
  `versionDate`, which confirms that the stale-base check must compare keys, not dates.

**Public VCML, sampled.** The 12 public BioModels with the largest summaries, through v1 `vcml_download`
(anonymous): 0.38 to 2.0 MB each, except BioModel 101963252 at **7,180,439 bytes** (1,529,916 gzipped), 0.27 to 1.4 s
each. All are under the 20 MB limit (§4.6); the largest over all documents comes from the script.

**v1 anonymous reads mostly fail with `500`.** Only `vcInfoContainer`, `bioModel/{id}` (JSON) and
`bioModel/{id}/vcml_download` answer an anonymous caller. Every `…/summaries` and `…/summary/{id}`, and the
MathModel, geometry and image VCML reads, return `500` ("Improper parameters for getVersionables", or a null user).
Two consequences: §7's live check "#3 equals v1 VCML for a sample" can compare only BioModels anonymously, and v2's
anonymous #1–#3 replace reads that v1 does not really offer.

### 12.3 The shared database: script for the lead architect

`tools/devdb/run-documents-measurements.sh` runs `tools/devdb/documents-measurements.sql` through
`DocumentsMeasurementsTest#measureOnTheSharedDatabase`, as `vcell_dev`: it prompts once for the password, makes one
connection attempt, refuses the `vcell` and `vcell_service` accounts, checks before connecting that every statement is
a single `SELECT`, and uses a read-only connection and transaction with query timeouts, rolled back at the end. The
output names owners by numeric key only. Every statement runs in CI's regression group on an Oracle container holding
the full schema (`DocumentsMeasurementsTest#theQueriesRunOnOracle`).

| Measurement | For |
|---|---|
| `version-tables`, `version-flags` | rows, branches, public versions and branches, rows with a branch point (finding 2), longest branch |
| `branch-order` | §4.3: date inversions and equal dates along branches in key order; owner and name changes within a branch |
| `vcml-size`, `vcml-largest` | §4.6: the largest and the 99th-percentile cached VCML per type, and counts over 10 and 20 MB |
| `image-size`, `image-largest` | §4.6: voxels and stored pixel bytes |
| `public-vcml-bytes` | §3.3: the VCML a walk of every public document would read |
| `heavy-owners` | Q-8: the ten largest own lists; with §12.2's public count, a heavy user's full list |
| `indexes` | §4.3, §5.6: prod's indexes on the four version tables, the cached-VCML tables and the publication links |
| `publication-links` | Q-7: links by the linked version's flag |

Results: _pending the lead architect's run; recorded here when available._

### 12.4 Build step 2: what was built, and the choices it made

`AccessPolicy` (vcell-server) gained the document rules of §5.3. The text of the rules is in its class comment and in
`database-design-patterns.md` ("Documents: owner, lists and support staff").

- **`isOwner(caller, type, key)`**: the version row's `ownerRef`, one primary-key lookup, not cached. False for
  admins and support staff on another user's version, for anonymous callers and for unknown keys.
- **`listPredicate(caller, type, alias, scopes)`**: a bind-parameter condition for #1 and #4, one per §3.3 `scope`:
  `MINE` (own), `SHARED_WITH_ME` (another owner's version shared with the caller through a group) and `PUBLIC`. Step 5
  adds the filters, keyset paging and plans around it.
- **`canReadVersion(caller, type, key)`**: the read check for #2, #3, #29 and #4: `canRead{BioModel,MathModel,Geometry,Image}`
  plus Q-12.
- **Q-12**: `isVCellSupport` reads the `vcellSupport` claim from `vc_specialusers`; such a caller also reads, and
  finds in `SHARED_WITH_ME`, versions whose group includes the support account (`vc_userinfo.userid = 'VCellSupport'`).
  Since 2026-12-09 this includes reach (ambiguity 1 below): every `canRead…` method applies it.

Choices where the design was not explicit (open to the lead architect):

1. **Q-12 adds no reach** (the step-2 default). _Superseded 2026-12-09 (lead architect): extended to reach._ Support
   read access extends to a shared model's simulations and geometry: for a BioModel or MathModel version shared with
   the support account, a `vcellSupport` caller reads whatever an ordinary reader of that version reaches: the
   simulations it links (`canReadSimulation`), their results and run status (`canReadResults`, and the run statuses
   of the version through `canReadBioModel` / `canReadMathModel`), its geometries and their images (`canReadGeometry`,
   `canReadImage`). A geometry shared with the support account likewise reaches its image. All of it is read-only:
   `isOwner` and the run-control owner-or-admin checks never include the rule, so save, delete, sharing, curation,
   start and stop stay refused (403 where the caller can see the object). A private-group (group 1) row, a share with
   another user, or a claim on the `User` object grants nothing, and `accessChanged` ends reach at once in the process
   that made the change. `canReadVersion` now equals the reach-granting `canRead…` method for every caller. Lists are
   unchanged (ambiguity 2).
2. **Support staff's lists include what Q-12 lets them read** (`SHARED_WITH_ME`): §3.3 makes a list equal the read rule
   by own access, and the desktop finds a shared document through its list.
3. **`SHARED_WITH_ME` excludes the caller's own versions** (they are `MINE`), so the scopes are disjoint except that
   `PUBLIC` includes the caller's own public versions.
4. **An admin's list is a user's list** (§5.3's table). The admin read of every version applies to single reads only.

_Decided 2026-12-10 (lead architect, contract defaults CD-58): choices 2, 3 and 4 are kept as written._ Checked the same
day: a list asking for several scopes shows each version once. `listPredicate` joins the scopes as one
`(… OR … OR …)` condition on the version row, and reads group membership with `EXISTS`, not a join, so a version
matching two scopes (the caller's own public version: `mine` and `public`) is still one row. The list endpoint (step 5)
must keep the predicate a `WHERE` condition on the version table: a join to `vc_group` would repeat a version once per
matching member. No test checks for a repeated row yet (`DocumentAccessSqlTest.list` collects into a set); step 5's
list test should.

