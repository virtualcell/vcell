# API v2 Phase 4: database families (design)

_Amended 2026-12-12 (lead architect):_ the operations built here are transitional ([style guide §0](api-style-guide.md)): the seven dictionary operations of §2.9 (`/api/v2/dictionary/…`, #2555). The other operations of this
design are final.

Status: **decided 2026-12-01** (lead architect: recommended defaults; Q-1 per its recommendation; Q-2 option B with
the tightening; Q-3–Q-5 resolved by deferring the dictionary and the testing framework, database content retained).
Proposed 2026-11-30 (PR #2314). Steps 1 (#2347), 2 (#2348), 2b (#2350), 4a (#2351), 4b (#2353) and 5 (#2357) are
built (§7); step 3 is built in #2366; step 7 is built in #2377, and its pre-merge correctness review is done; D-25's changes to it (no RPC fallback, no capability check) are in #2390. It designs plan Phase 4
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5): the database calls the desktop still makes
over `/api/v0/rpc` (inventory [`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) §3.2: B2, B5, B6, B8–B10, B12,
B13, B15–B22), under the rules of [`api-style-guide.md`](api-style-guide.md), following the pilot's patterns
(`org.vcell.restq.v2`, `vcell-api-dto`, `vcell-api-mapping`, the fallback in `LocalUserMetaDbServerMessaging`) and
the structure of the Phase 5 design ([`api-v2-run-control-design.md`](api-v2-run-control-design.md)) and the Phase 3
design ([`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md), decided 2026-12-01).

It covers the plan's §4 groups **Document sharing** (B19–B22), **Curation** (B2), **References** (B6),
**Species and reaction dictionary** (B8–B10, B12, B13, B18), **Simulation document** (B15) and **Testing framework**
(B5, B16, B17, decided by D-21). §6 lists every decision and how the lead architect ruled on it.

Line numbers are from `master` at `950d3d0b8e`. Where a behaviour was read from code and not run, the text says so.

**In short.** Every Phase 4 endpoint is in the **core** area (D-22): small database-bound requests over
`DatabaseServerImpl`, which vcell-rest already embeds. **No DDL** and **no sched change** is needed. Reading the
callers changed the work list: two of the inventory's "live" dictionary methods (B8, B10) have no caller in the
current desktop, `getSimulationXML` (B15) is used only by the testing framework, and one user-facing operation
(picking the geometry of another model) travels inside the testing-framework call `doTestSuiteOP` (B5). Phase 4
builds **16 operations in four groups** (§2: sharing, curation, references, document geometries) on the
`AccessPolicy` (#2315); a fifth group of four, version names, was added 2026-12-21 (§2.10). Decided 2026-12-01:

- **The dictionary is deferred** (B8–B10, B12, B13, B18): deprecated and probably unused, so it is dropped from
  Phase 4. It may come back in a later phase, or never be ported (§2.9). _Reversed 2026-12-10 (D-21 amended): ported
  thin v2 before the release candidate (§2.9)._
- **The testing framework is delayed indefinitely or discarded** (B5, B16, B17), and B15, whose only caller it is,
  goes with it. Only the user-facing geometry lookup inside B5 is ported (#15/#16, §1.6).
- **The database content of both is retained** (§3): no table is dropped, no row deleted.
- **v2 has no owner-publish.** The owner archives; a curator publishes through the publication workflow, which is
  tightened to require archived and public versions and to clear the cached VCML. This **changes the existing v1
  publish endpoint** (§2.7).

---

## 1. Today's behaviour

All server methods are in `DatabaseServerImpl` (`vcell-server/.../modeldb/DatabaseServerImpl.java`, "DSI" below),
which wraps `DBTopLevel` ("DBT", same package) and `DictionaryDBTopLevel`, which call `DbDriver`,
`DictionaryDbDriver` and the table classes. The desktop reaches them through `ClientDocumentManager` (vcell-core,
"CDM") → `LocalUserMetaDbServerMessaging` (vcell-apiclient, "LUMDSM") → `RpcDbServerProxy` (vcell-core,
`.../bootstrap/client/RpcDbServerProxy.java`) → `/api/v0/rpc` → the `db` pod. Every method below is in the server's
dispatch allowlist (`vcell-core/.../message/RpcMethodAllowlist.java:60-110`) and none is in the guest allowlist.

Before dispatch, `RpcRestlet` replaces every top-level `User` argument with the caller's database `SpecialUser`
(inv §2.2 item 7), so "the user" below is always the authenticated caller with the claims the database gives it.

### 1.1 Document sharing (B19–B22)

| # | Server (DSI → DBT → DbDriver) | What it does |
|---|---|---|
| B19 `groupAddUser(type, key, userName, hidden)` | DSI:989 → DBT:1172 → `DbDriver.groupAddUser` (`DbDriver.java:1902-2045`) | Adds one user to the document's access list, then re-reads the `VersionInfo` (DSI:993) |
| B20 `groupRemoveUser(type, key, userName, hidden)` | DSI:1015 → DBT:1210 → `DbDriver.java:2047-2175` | Removes one user; the last one removed makes the document private (`GROUPACCESS_NONE`, `:2105-2111`) |
| B21 `groupSetPrivate(type, key)` | DSI:1042 → DBT:1248 → `DbDriver.java:2177-2211` | `privacy = 1` |
| B22 `groupSetPublic(type, key)` | DSI:1068 → DBT:1286 → `DbDriver.java:2213-2246` | `privacy = 0` |

- **The storage model** (`docs/database-design-patterns.md`, "Privacy (GroupAccess)"): a versioned table's
  `privacy` column is `0` (public), `1` (private) or a group id in `vc_group`. A group is a set of rows
  `(groupid, userRef, isHiddenFromOwner, groupMemberHash)`. Groups are **shared between documents and never
  edited**: a change computes the hash of the new member set and reuses a group with that hash whose member rows
  equal the new set exactly, or inserts a new group (`DbDriver.groupAddUser`, `groupRemoveUser`), then points the
  document's `privacy` at it. (Before the change described in §2.6 step 4, the first group with an equal hash was
  reused without comparing its members.)
- **Authorization** (`DbDriver.permissionInit`, `:2438-2459`): only top-level types (BioModel, MathModel,
  Geometry, Image); only the **owner**; never a **published** document. The final `UPDATE` is also restricted to the
  owner's row (`DatabasePolicySQL.enforceOwnershipUpdate`).
- **Users are named, not keyed.** The target user is looked up by user name (`getUserFromUserid`, `:1908`); an
  unknown name is an error.
- **Hidden members.** A group row can be "hidden from owner". The desktop always passes `hidden = false`
  (CDM:249, :1903), and so does the admin CLI (`vcell-admin/.../cli/CLIDatabaseService.java:153-185`). No caller in
  the repository creates a hidden member; whether any exist on the shared database is counted in §7 step 1.
- **Each call is its own transaction** (DBT:1172-1200).

**Desktop.** The permissions dialog (`DatabaseWindowManager.accessPermissions`,
`vcell-client/.../client/DatabaseWindowManager.java:131-259`; menu `ListedModelActions.java:114`) edits an
`ACLState` (private / public / a list of user names, with a "VCell support" checkbox that adds
`PropertyLoader.VCELL_SUPPORT_USERID` to the list, `ACLEditor.java:181-193`). On accept it **computes the
difference** with the old list and sends one B19 per added name and one B20 per removed name (`:186-245`), collecting
per-name errors and re-opening the dialog if any failed. So one edit is N transactions, and a failure part-way
leaves a partly applied list. `ClientRequestManager.accessPermissions` (`:4771-4837`) opens the same dialog with
only the support checkbox enabled ("grant support access" from a support request). CDM replaces the cached
`VersionInfo` with the returned one and fires a database event (CDM:242-260).

**Who can read the list today.** `VersionInfo` carries the whole `GroupAccess`, members included, to anyone who
can read the document (RPC `getVersionInfos`, and v1's `GroupAccessRep`,
`vcell-rest/.../handlers/dto/GroupAccessRep.java:39-66`, which also lists hidden members with a flag).

**Support access.** Today a user with the `vcellSupport` claim can read documents shared with the support account
(`DatabasePolicySQL.getVTableDirectSelectClause`, `vcell-server/.../modeldb/DatabasePolicySQL.java:306-336`). v2
has no support-staff read path (style §10.4, decided 2026-11-30), and `AccessPolicy` has none: a document shared
with the support account is readable by that account as by any group member, and the claim grants nothing more.

### 1.2 Curation (B2)

`curate(CurateSpec)`: DSI:121 → DBT:88-120 → `DbDriver.curate` (`DbDriver.java:488-546`).

- `CurateSpec` names a BioModel or MathModel version and `ARCHIVE` or `PUBLISH`.
- **Owner only** (`:501-504`).
- **Archive:** only from `Current` (`:508-512`).
- **Publish:** the caller must hold the database claim `publicationEditors` (`SpecialUser.isPublisher`,
  `:515-518`), and the version must already be **archived and public** (`:519-522`).
- Sets `versionFlag`, then **deletes the stored VCML cache row** of that version (`vc_biomodelxml` /
  `vc_mathmodelxml`, `:533-540`), because the cached VCML carries the version's flag and access
  (`Xmlproducer.java:255`). The sharing calls of §1.1 change `privacy` without clearing it. Step 1's
  characterization (#2347, `SharingCharacterizationTest`) confirms it: after adding a member or making a model
  public over RPC the cached row stays, and every reader gets the `<Version>` access from save time, while archiving
  rebuilds it correctly. The cache is not authoritative for access (`docs/database-design-patterns.md`, "Cached
  VCML"), so authorization is unaffected, but clients that display access from the VCML show it wrong (§2.6 step 6).
- **Desktop:** `ClientRequestManager.curateDocument` (`:2356-2405`; menus `ListedModelActions.java:117-120`,
  `DatabaseWindowManager.java:268, 964`) refuses if the version is open, warns that it cannot be undone, and calls
  CDM:283-302, which replaces the cached info.
- **The other publish path.** v1 `PUT /api/v1/publications/{id}/publish`
  (`vcell-rest/.../handlers/PublicationResource.java:117-153`) → `DbDriver.publishDirectly` (`DbDriver.java:78-106`):
  a `publicationEditors` user sets the listed BioModels and MathModels public **and** published in one step, for any
  owner, without the archived precondition and without clearing the VCML cache. The two paths implement two
  different rules for the same flag. The legacy v0 publication resource (`vcell-api/.../PublicationServerResource.java:161`)
  calls the same method; the curator's screen is webapp-ng's publication editor
  (`webapp-ng/src/app/components/publication-edit/`).
- **The target (Q-2, decided 2026-12-01: option B with the tightening).** One rule for the flag, with the work split
  by role:
  - **the owner prepares** a version for publication by sharing it with everyone (`PUT …/access`, `public`) and then
    **archiving** it (`current` → `archived`, irreversible). Archiving freezes the version a paper cites;
  - **the curator publishes** through the publication workflow (v1 `PUT /api/v1/publications/{id}/publish`, and its
    v2 successor when the publications area moves, style §6.2), which **requires every listed BioModel and MathModel
    version to be archived and public** and clears their cached VCML rows, as `DbDriver.curate` does (§2.7);
  - v2 has **no owner-publish**: `PUT …/curation-status` refuses `published` (§2.4), and the desktop's Publish menu
    sends users to the publication workflow (§4.1).

### 1.3 References (B6)

`findReferences(ReferenceQuerySpec)`: DSI:290 → DBT:453-515.

- The spec names a versionable (the desktop sends only **Geometry**) or an **external data identifier** (field
  data). For field data the server finds the math descriptions that use it (DBT:686-700) and walks each one.
- `getAllReferences` builds a `VersionableFamily`: the target and every dependant (math descriptions,
  applications, BioModels, MathModels) with the relationships between them. If any top-level dependant is not
  readable by the caller, the whole call fails with "References Not Accessible" (DBT:482-493). _Measured in step 5:_
  the check reads each version with `getVersionableInfos(…, bAll = false, …)`, which is restricted to the **caller's
  own** versions, so the call fails as soon as any referencing version belongs to someone else, even a public one or one
  shared with the caller (`ReferencingDocumentsResourceTest.geometryRowsEqualRpcFindReferences` documents it).
- **For field data the call also writes:** before searching it runs `DbDriver.cleanupDeletedReferences`
  (`DbDriver.java:221-370`) and commits (DBT:466-467). That deletes the caller's simulations, applications and
  math descriptions that refer to the field data and are no longer linked from any document; a statement that
  would remove a still-linked row fails its foreign key and is ignored (`:363-367`). A read with an orphan sweep in
  it.
- **Desktop callers:**
  - "Find models using this geometry" (`DatabaseWindowManager.findModelsUsingSelectedGeometry`, `:566-668`);
  - "References to field data" before deleting it (`FieldDataWindowManager.findReferencingModels`, `:544-650`).

  Both walk the family graph to a flat list of (BioModel or MathModel version, application name) rows, and tell
  "no references" from "only references from versions no longer linked" (`DatabaseWindowManager.java:652-663`).
  **Correction to the inventory:** `ReactionCartoonTool:1099` calls `BioModel.findReferences`, a local symbol
  search, not B6.

### 1.4 Species and reaction dictionary (B8–B10, B12, B13, B18): deferred

_Decided 2026-12-01: deferred, not part of Phase 4 (§2.9). This section records today's behaviour for a later phase._

The dictionary is reference data (compounds, enzymes, proteins and their aliases, from KEGG and Swiss-Prot) in
`vc_compound`, `vc_enzyme`, `vc_protein`, their alias tables (`vc_compoundalias`, `vc_enzymealias`,
`vc_proteinalias`) and `vc_enzymereaction` (`cbit.vcell.dictionary.db`, vcell-server); a **binding**
(`vc_dbspecies`) links a dictionary entry to model species that use it.

| # | Server | What it does | Desktop caller |
|---|---|---|---|
| B9 `getDatabaseSpecies(like, isBound, type, restrict, rowLimit, onlyUser)` | DSI:497 → `DictionaryDbDriver.getDatabaseSpecies` (`DictionaryDbDriver.java:301-580`) | Two operations behind one signature: (a) a **dictionary search** of one entry type over the fields in `restrict` (a bitmask), optionally only entries with a binding (`isBound`) or only entries bound in the caller's own models (`onlyUser`, `:518-523`); at most `rowLimit` alias rows; (b) when `type` is `speciesMatchSearch`, a **document search**: the ids of BioModels whose species names match all of several patterns (`:303-350`) | (a) `SpeciesQueryPanel.java:62` (`rowLimit` 200, flags from the dialog, `:1680-1721`), opened from the reaction wizard (`DBReactionWizardPanel.java:3327`); (b) `DatabaseSearchPanel.java:167-197`, the species-name box that filters the BioModel list (`VCDocumentDbTreePanel.java:478-480`) |
| B18 `getUserReactionDescriptions(ReactionQuerySpec)` | DSI:854 → `DictionaryDbDriver.java:886-897` → `ReactStepTable.getUserReactionListQuery` (bound parameters since 2026-12-12) | Reactions in BioModels **the caller can read** (owner, shared, public: `enforceOwnershipSelect(…, true)`, `:536`) whose participants match name patterns by role, or dictionary entries; one `ReactionDescription` per reaction and BioModel; no row limit | `DBReactionWizardPanel.searchUserReactions` (`:2873-2900`) |
| B13 `getReactionStepInfos(KeyValue[])` | DSI:711 → `DictionaryDbDriver.java:853-880` → `ReactStepTable.java:252-310` | Owner, BioModel name and date, reaction name, structure type of given reactions, limited to readable BioModels | `DBReactionWizardPanel.java:544` (CDM `getUserReactionStepInfos`, :1265-1272), after B18, for the reactions behind one list entry |
| B12 `getReactionStepAsModel(key)` | DSI:691 → DBT:893 → `ReactStepDbDriver.getReactionStepAsModel` (`ReactStepDbDriver.java:206-225`) | Returns the **whole physiology (`Model`) that contains the reaction**, as VCML | `DBReactionWizardPanel.java:2641`; the wizard extracts the one reaction and rebinds it |
| B8 `getBoundSpecies(DBFormalSpecies)` | DSI:479 → `DictionaryDbDriver.java:127-175` | Get-or-**create** a binding row | **none**: CDM:804 has no caller |
| B10 `getDictionaryReactions(ReactionQuerySpec)` | DSI:525 → `DictionaryDbDriver.java:625-639` | Search of the dictionary's own reaction table | **none**: the only call is commented out (`DBReactionWizardPanel.java:2841`) |

**Corrections to the inventory:** B8 and B10 are not live in the current desktop (the inventory lists callers for
both). Whether older installed clients call them is a telemetry question for whoever picks the dictionary up again.

### 1.5 Simulation document (B15)

`getSimulationXML(key)`: DSI:790 → DBT:923 → `SimulationDbDriver.getSimulationSQL` (`:144-175`). Its only desktop
caller is `CDM.getSimulation(SimulationInfo)` (CDM:1174-1206), which is called only by the testing framework
(`TestingFrameworkWindowManager.java:600-601, 1309, 1409, 3022`); `HybridSolverTester` (vcell-core, a test harness)
is the other user. **Correction to the inventory**, which describes it as loading a simulation "from the job list":
it is testing-framework only. _Decided 2026-12-01 (Q-4): not ported; it goes with the testing framework._

### 1.6 Testing framework (B5, B16, B17) and the geometry lookup inside B5

D-21 (decided 2026-11-28) left the testing framework out: dropped if prod telemetry showed no calls for 30 days,
otherwise an admin-only endpoint later. _Decided 2026-12-01:_ the testing framework was valuable once but has not
been run in years; it is **delayed indefinitely or discarded**, with no telemetry test (Q-3 is moot). Its RPC
handlers stay until RPC retires (Phases 7–8) and its tables and rows are retained (§3).

- `doTestSuiteOP(TestSuiteOP)` (DSI:270 → DBT:413-445) is limited to the VCell test account and database admins
  (`DBTopLevel.mayRunTestSuiteOP`, DBT:390-411; `docs/database-design-patterns.md`, "Administrative operations")
  **except** `ModelGeometryOP`.
- **`ModelGeometryOP` is not a testing-framework operation.** It returns the geometry key of a BioModel application
  or a MathModel (`DbDriver.java:3319-3361`). Its only callers are
  `ClientRequestManager.getGeometryFromDocumentSelection` (`:1116-1180`), used when a user creates or replaces a
  geometry by picking an existing model's (`:219`). Ordinary users make this call.
- **The geometry lookup is still needed in Phase 4.** Checked 2026-12-01: besides the testing framework's own
  operations, `ModelGeometryOP` has exactly one live caller, the geometry picker above (`ClientRequestManager.java:1142,
  1168`); the other mention, `DatabaseWindowManager.java:1171-1173`, is commented out. Dropping the testing framework
  does not remove that user operation, and it must reach v2 before the `doTestSuiteOP` handler retires, so #15/#16
  stay in Phase 4. The rest of B5 is not ported.
- **D-21's telemetry rule no longer applies.** The RPC log line records the method name only (`rpc.method`,
  `vcell-api/.../rpc/RpcCallTelemetry.java:67-86`), so "no `doTestSuiteOP` calls for 30 days" could never hold while
  users pick geometries. With the testing framework deferred without a telemetry test, that no longer matters (Q-3).

### 1.7 What vcell-rest has today

- `DatabaseServerImpl` is constructed in-process with the Agroal connection factory (e.g.
  `vcell-rest/.../v2/users/PreferencesService.java:18-21`), so every Phase 4 call is reachable without messaging.
- `Callers.requireLinkedUser` (`vcell-rest/.../v2/auth/Callers.java:29-48`) returns the linked `User`, without
  database claims. `DbDriver.curate` checks `SpecialUser` claims (§1.2), so the v2 service must build the caller's
  claims **from the database** (style §10.7), never from the token.
- **`AccessPolicy` exists** (`vcell-server/.../org/vcell/access/AccessPolicy.java`, #2315; style §10.2). It has
  `canReadBioModel` and `canReadMathModel` (owner, `GroupAccess`, public; no support rule, §1.1), `canReadResults`
  (reachability, style §10.4) and `isAdmin` (the database `admins` claim). It has no rule yet for geometries and
  images or for the `publicationEditors` role; one `AccessPolicy` PR adds them (Q-1, decided).
- The v1 summary endpoints the desktop already uses (`GET /api/v1/bioModel/{id}/summary` and the MathModel,
  geometry and image equivalents; LUMDSM:271, :421, :643) map to `VersionInfo` in `DtoModelTransforms`.

---

## 2. Proposed v2 resources

All paths are in the **core** area (`/api/v2/…`). DTOs go in a new sub-package, `org.vcell.api.dto.documents`;
mappers in `org.vcell.api.mapping.documents`.

### 2.1 Endpoints

| # | Method and path | operationId | Success | Replaces |
|---|---|---|---|---|
| 1 | `GET /api/v2/biomodels/{bioModelId}/access` | `getBioModelAccess` | `200` `DocumentAccess`, `ETag` | (read side of B19–B22) |
| 2 | `PUT /api/v2/biomodels/{bioModelId}/access` | `replaceBioModelAccess` | `200` `DocumentAccess`, `ETag` | B19–B22 |
| 3, 4 | the same for `/api/v2/mathmodels/{mathModelId}/access` | `getMathModelAccess`, `replaceMathModelAccess` | as 1, 2 | |
| 5, 6 | the same for `/api/v2/geometries/{geometryId}/access` | `getGeometryAccess`, `replaceGeometryAccess` | as 1, 2 | |
| 7, 8 | the same for `/api/v2/images/{imageId}/access` | `getImageAccess`, `replaceImageAccess` | as 1, 2 | |
| 9 | `GET /api/v2/biomodels/{bioModelId}/curation-status` | `getBioModelCurationStatus` | `200` `CurationStatus` | |
| 10 | `PUT /api/v2/biomodels/{bioModelId}/curation-status` | `replaceBioModelCurationStatus` | `200` `CurationStatus` | B2 |
| 11, 12 | the same for `/api/v2/mathmodels/{mathModelId}/curation-status` | `getMathModelCurationStatus`, `replaceMathModelCurationStatus` | as 9, 10 | B2 |
| 13 | `GET /api/v2/geometries/{geometryId}/referencing-documents` | `listGeometryReferencingDocuments` | `200` `ReferencingDocumentPage` | B6 (geometry) |
| 14 | `GET /api/v2/field-data/{fieldDataId}/referencing-documents` | `listFieldDataReferencingDocuments` | `200` `ReferencingDocumentPage` | B6 (field data) |
| 15 | `GET /api/v2/biomodels/{bioModelId}/geometries` | `listBioModelGeometries` | `200` `DocumentGeometries` | `ModelGeometryOP` (B5) |
| 16 | `GET /api/v2/mathmodels/{mathModelId}/geometries` | `listMathModelGeometries` | `200` `DocumentGeometries` | `ModelGeometryOP` (B5) |
| 22 | `GET /api/v2/biomodels/{bioModelId}/version-name` | `getBioModelVersionName` | `200` `VersionName` | (new, §2.10) |
| 23 | `PUT /api/v2/biomodels/{bioModelId}/version-name` | `replaceBioModelVersionName` | `200` `VersionName` | (new, §2.10) |
| 24, 25 | the same for `/api/v2/mathmodels/{mathModelId}/version-name` | `getMathModelVersionName`, `replaceMathModelVersionName` | as 22, 23 | (new, §2.10) |
Twenty operations on 12 paths: the sixteen of the plan, and #22–#25, added 2026-12-21. Numbers #17–#21 belonged to the dictionary and are retired, not reused, so earlier
reviews' references stay unambiguous. Not ported (decided 2026-12-01): the dictionary, B8–B10, B12, B13, B18
(§2.9); the testing framework, B5 except `ModelGeometryOP`, B16, B17; and B15, which only the testing framework calls
(Q-4).

Notes:

- **Sharing is one replacing `PUT` of the whole access setting** (style §1.1 names exactly this:
  "sharing changes an **access setting** (`PUT /biomodels/{id}/access`)"). The desktop already edits the whole list
  in one dialog; v2 applies it in **one transaction** instead of N, so a failed name no longer leaves a partly
  applied list (P4-1).
- **Curation is a state, not an action**: `PUT …/curation-status` with the target state. The owner can only move
  `current` → `archived`; `published` is reported by `GET` but never accepted by `PUT` (the curator publishes through
  the publication workflow, §1.2, §2.7). Repeating the current state answers `200` unchanged, so the `PUT` stays
  repeatable (style §1.1). No named action is needed (P4-7).
- **References** are a flat, paginated list of the document versions that use the object, the shape both desktop
  dialogs build today from the family graph (§1.3). No write happens on this `GET` (P4-10).
- **#15/#16 are bounded lists of one document's own links** (one entry per spatial application; one for a
  MathModel), like `Preferences`; they are not paginated collections.
- **Tags** (style §5.1): sharing and curation operations go under their document's tag (BioModels, MathModels,
  Geometries, Images); #13 under Geometries, #14 under Field data, #15/#16 under their document's tag (P4-20). No
  **Dictionary** tag is added in Phase 4.

### 2.2 Query parameters

| Endpoint | Parameters |
|---|---|
| #13, #14 | `limit` (default 100, max 500), `cursor` |

- **Keyset paging** (style §1.2): references newest first, by a key that identifies one row. A BioModel version gives
  one row per application, so the key includes the application: `(savedAt, documentId, applicationId)`, with
  `applicationId` the application's key (a fixed placeholder for MathModel rows, which have none). The cursor holds
  the last row's three values. The comparison is written out, not as a row-value comparison, so Oracle uses it as
  written: `savedAt < ? OR (savedAt = ? AND documentId < ?) OR (savedAt = ? AND documentId = ? AND applicationId <
  ?)`.
- **`unreadableCount` is per page**: the referencing rows the walk skipped while building this page. A total would
  mean walking every page's worth of rows on each request, which keyset paging exists to avoid; the owner's question
  ("is anything I cannot see blocking the delete?") is answered by any page with a non-zero count, and a client
  that wants the total sums the pages it reads (the desktop reads them all, §4.1).

### 2.3 Records (names checked against `tools/openapi.yaml` and `vcell-api-dto`; none is a v1 schema name)

v1 already has `GroupAccessRep`, `GroupMemberRep`, `VersionRep`, `UserRep`, `User`, `BioModelSummary`,
`BiomodelRef`, `MathmodelRef`, `ModelType` and `Status`; none of those names is used.

```java
// org.vcell.api.dto.documents
enum AccessVisibility { PRIVATE, PUBLIC, SHARED, UNKNOWN }      // wire: private, public, shared
record SharedUser(String userId, String userName)                 // request: userName required; userId optional, checked
record DocumentAccess(
        AccessVisibility visibility,
        List<SharedUser> sharedWith)    // SHARED: the members, by name; empty otherwise.
                                        // null in responses to callers other than the owner and admins (P4-4)

enum CurationState { CURRENT, ARCHIVED, PUBLISHED, UNKNOWN }     // wire: current, archived, published
record CurationStatus(CurationState state)

enum DocumentKind { BIOMODEL, MATHMODEL, UNKNOWN }
record ReferencingDocument(
        DocumentKind kind, String documentId, String name, String ownerName, OffsetDateTime savedAt,
        String applicationName)         // BioModels: the application that uses the object; null for MathModels
record ReferencingDocumentPage(
        List<ReferencingDocument> items, String nextCursor,
        Boolean hasUnlinkedReferences,  // references from rows no document links any more (§1.3); owner and admins only, else null (step 5)
        Integer unreadableCount)        // on this page: referencing rows the caller cannot read (§2.2); owner and admins only, else null

record DocumentGeometry(String applicationName /* null for a MathModel */, String geometryId,
        String geometryName, int dimension)
record DocumentGeometries(List<DocumentGeometry> geometries)
```

- Enum wire values are lowercase kebab-case (`archived`); every DTO enum has `UNKNOWN`, never sent (style §2.2
  rule 1). `CurationState.PUBLISHED` appears in responses only; no request may set it (§2.7).
- **No group ids, hashes or hidden members on the wire.** Groups are a storage detail shared between documents
  (§1.1); hidden members are hidden from the owner by definition, and no current caller creates them (P4-3).
- `DocumentAccess` is the record for both `GET` and `PUT` (style §1.3). In a request, `sharedWith[].userName`
  identifies the user (the desktop's ACL editor works in names); `userId`, if sent, must match. The response fills
  both.

### 2.4 Status codes and problem types

New catalogue entries (`org.vcell.api.dto.problem.ProblemType`; additive, style §9.3):

| Slug | Status | When |
|---|---|---|
| `document-published` | 409 | `PUT …/access` on a published document: published documents stay public (§1.1 `permissionInit`) |
| `version-name-locked` | 409 | `PUT …/version-name` changes the name of an archived or published version (frozen), or of one saved before 2005 (no `vc_softwareversion` row); §2.10 |
| `curation-transition` | 409 | `PUT …/curation-status` asks for a transition this resource does not make: a backward step, or `published` from any state (the curator publishes through the publication workflow; `detail` says so and names `/api/v1/publications`). `detail` names the allowed step |

**Why `409 curation-transition` and not `403 forbidden` for an owner's `published`** (Q-2). `403` means "this caller
may not do this to the resource" (style §9.2) and implies that someone with more rights could: the desktop maps it to
`PermissionException`, and a curator sending the same request would get the same `403`, which would read as a
missing role. No caller can publish through this resource; the request asks for a transition the resource's rules
do not offer, which is what `409` covers ("the resource's state does not allow the operation") and what
`curation-transition` already names for backward steps. One type for every refused transition keeps the client's
mapping to a single case, and the `detail` points the user to the publication workflow. A separate slug is not
needed: nothing a client would do differs between "backward" and "publish here" except read the `detail`.

Existing types used:

- `validation-failed` 400, with `errors[]` per field and these codes:
  - access: `unknown-user` (a name with no VCell account; the whole `PUT` is refused and nothing changes),
    `owner-in-list`, `duplicate-user`, `user-id-mismatch`, `members-not-allowed` (members given with `private` or
    `public`), `members-required` (`shared` with none);
  - queries: `invalid-cursor`, `invalid-id` (a path id that is not a key), out-of-range `limit`.
- `not-authenticated` 401; `account-not-linked` 403.
- `forbidden` 403: the caller can read the document but is not its owner, so may not change its access or curation
  state (§2.5).
- `not-found` 404: no such object, or not readable by the caller (style §10.3).
- `request-too-large` 413: more than 100 `sharedWith` entries.
- `precondition-failed` 412: a stale `If-Match` on `PUT …/access` (P4-5). In the catalogue since build step 2 (#2348;
  style §9.2 already lists `412`).
- `internal-error` 500.

`503` is not used (the pilot's rule: no `503` until a failure can be told to be transient), with one exception, added
in build step 3: a sharing replace (`PUT …/access`) that waits past `vcell.api.sharing.lock-timeout-seconds` for a
version row's lock another writer holds, or that the database ends as a deadlock, is `503 service-unavailable` with
`Retry-After: 2`, nothing written (a lock held elsewhere is transient; §7.2). A shared-row race with
prod's cleanup (a document deleted between the check and the write, `docs/database-design-patterns.md`, "Shared
database" rule 5) maps to `404 not-found`.

### 2.5 Access matrix

Resolution: endpoints that admit anonymous callers resolve an optional user; the others are `@Authenticated` +
`Callers.requireLinkedUser` (style §10.7). "Readable" is the `AccessPolicy` rule for the object: owner, a member of
its `GroupAccess`, public, and for geometries and images also reachability through a
document version that links them (style §10.4). Roles come from the database. Admin means the database `admins`
claim.

| Endpoint | Anonymous | Unlinked login | Owner | Group member | Other user, object public | Other user, not readable | Admin (not owner) | Publication editor (not owner) |
|---|---|---|---|---|---|---|---|---|
| 1, 3, 5, 7 get access | 200 if public, `sharedWith` null | as anonymous | **200**, members | 200, `sharedWith` null | 200, `sharedWith` null | 404 | 200, members | as other user |
| 2, 4, 6, 8 replace access | 401 | 403 `account-not-linked` | **200** (409 if published) | 403 | 403 | 404 | 403 | 403 |
| 9, 11 get curation | 200 if public | as anonymous | **200** | 200 | 200 | 404 | 200 | 200 |
| 10, 12 replace curation | 401 | 403 | **200** to `archived`; `published` is 409 `curation-transition` | 403 | 403 | 404 | 403 | 403 |
| 13 geometry references | 401 | 403 | **200**, readable items + `unreadableCount` | 200, readable items | 200, readable items | 404 | 200, all items | as other user |
| 14 field-data references | 401 | 403 | **200** | 404 | — | 404 | 200 | 404 |
| 15, 16 document geometries | 200 if public | as anonymous | **200** | 200 | 200 | 404 | 200 | 200 |
| 22, 24 get version name | 200 if public | as anonymous | **200** | 200 | 200 | 404 | 200 | 200 |
| 23, 25 replace version name | 401 | 403 `account-not-linked` | **200** (409 `version-name-locked` if archived, published or saved before 2005) | 403 | 403 | 404 | 403 | 403 |

- **Changing access or curation is the owner's alone** (style §10.3 "Change: owner only"), as today. An admin
  reads, never changes (P4-24); emergency changes stay with the admin CLI (§1.1).
- **No owner-publish in v2** (Q-2, decided; P4-8). The owner archives; publishing is the curator's, through v1's
  publications publish (tightened, §2.7), which gets its v2 equivalent when the publications area is worked on
  (style §6.2). A publication editor who owns the version is still refused `published` here.
- **Readers see whether a document is shared, not with whom** (P4-4). v1 summaries still list members until v1
  retires; v1 may be tightened during the transition (style §6.2) if the lead architect wants it earlier.
- **The `ETag` follows the same line** (step 3, after its pre-merge review). The owner and administrators get the full
  tag of (key, `privacy`, curation state), which a replace's `If-Match` is compared with. Any other reader gets a tag
  made only from what it is shown: the key, the visibility (`private`, `public` or `shared`, not the group) and the
  curation state. A change of the members of a shared version alone does not change that reader's tag.
- **#13 for non-owners** lists only readable versions; `unreadableCount` is given only to the owner (who needs it
  to know why a delete is refused) and admins. _Step 5 default:_ so is `hasUnlinkedReferences` (null for anyone
  else), because for another reader it would tell "only rows I cannot see" from "no rows".
- **Page shape for non-owners.** For a caller who is neither the object's owner nor an admin, a page of #13 can end
  before `limit` because of the bounded scan (§2.8). The page shape can therefore indicate that rows the caller
  cannot read exist in that window, but never their names, keys or owners. Accepted by the lead architect on
  2026-12-01 as a property of bounded paging.
- **#14 is owner-only**, like field data itself (#2279 DM-17: field data has no sharing in storage).

### 2.6 Sharing: semantics of `PUT …/access`

One transaction (build step 3 adds `DbDriver.groupReplace`, beside the existing group methods):

1. Load the version (key, owner, `privacy`, `versionFlag`); 404 if missing or not readable; 403 if not the owner;
   409 `document-published` if published.
2. Resolve every `sharedWith[].userName` to a user; refuse the request with `400` if any is unknown, the owner,
   duplicated, or (with `userId`) mismatched. Nothing is written.
3. Compute the target: `public` → `privacy = 0`; `private` → `1`; `shared` → the member set = the requested names
   **plus the existing hidden members**, unchanged (P4-3). If the set is empty after that (only possible with no
   hidden members), it is `private`.
4. Find a group to reuse, or insert a new one exactly as `groupAddUser` does (same columns, same hash
   (`GroupAccess.calculateHash`, the same function as today), same hidden flags). **A `vc_group` is reused only if its
   member rows exactly equal the requested set** of (`userRef`, `isHiddenFromOwner`); otherwise a new group is
   created. The hash alone is only a lookup hint: two different sets with an equal hash must not share a group.
   The legacy RPC methods `groupAddUser` and `groupRemoveUser` follow the same rule
   (`DbDriver.findGroupWithExactMembers`): every group with the hash is compared row for row with the target set,
   and the lowest matching group id is reused. Before that change they reused the first group with an equal hash.
   That change (#2356) is on master only: it is not backported to the prod line (plan §5.1 rule 6, exception decided
   2026-12-02), so prod's 8.1 code keeps its existing group reuse on the shared database until prod moves to the
   master line.
   `vc_group` has no index on `groupMemberHash` in the repository's DDL (only `grp_grpid` on `groupid`), so this
   lookup scans the table, as the previous lookup did.
5. Update the version's `privacy` with `enforceOwnershipUpdate`. The `If-Match` precondition and the "not published"
   check are part of this final `UPDATE`, not only checked at load time: `… WHERE id = :key AND versionFlag <>
   Published`, plus `AND privacy = :expected` when `If-Match` was sent (`:expected` is the `privacy` the matching
   `ETag` stands for). The row count is checked; a count of 0 means the row changed after step 1, and the
   transaction is rolled back: `409 document-published` if the version is now published, `404 not-found` if it is
   gone (§2.4), otherwise `412`.
6. Delete the version's cached VCML row in the same transaction, so readers get a `<Version>` matching the new
   access. The cache is not authoritative for access (`docs/database-design-patterns.md`, "Cached VCML"), but
   clients display it; #2347 (`SharingCharacterizationTest`) shows that RPC sharing leaves it stale.
7. Answer `200` with the new `DocumentAccess` and an `ETag` (P4-5).

- **No new row formats.** Group rows, hashes and `privacy` values are the ones prod's release writes and reads
  (`docs/database-design-patterns.md`, "Shared database" rule 2); the equivalence test in §5.2 compares them.
- **Optimistic concurrency.** `ETag` is an opaque hash of (version key, `privacy`, `versionFlag`). `If-Match` is
  optional; when sent and stale, `412`. The desktop sends it (it read the access when it opened the dialog), so two
  editors cannot silently overwrite each other. The precondition is enforced by the final `UPDATE` (step 5), not
  only at load time.
- **Only the requested version changes.** Every saved version of a document has its own `privacy` (as today);
  sharing version 7 does not share version 6.

### 2.7 Curation: semantics of `PUT …/curation-status`

| Current | Requested | Result |
|---|---|---|
| any | the same | `200`, unchanged (including `published` on a version a curator already published) |
| `current` | `archived` | `200`; `versionFlag = Archived`; VCML cache row deleted |
| `current` or `archived` | `published` | `409 curation-transition` ("a curator publishes through the publication workflow": share the version with everyone, archive it, and ask for it to be published with its publication) |
| `archived` or `published` | an earlier state | `409 curation-transition` ("only an administrator can undo curation", as the desktop's warning says, `ClientRequestManager.java:2371-2373`) |

Archiving does not require the version to be public; the curator path below refuses it until it is, and an archived
version's access can still be changed (only published ones are frozen, §1.1).

Implemented by calling `DatabaseServerImpl.curate` with `CurateSpec.ARCHIVE` only, so the archive rule stays in one
place (`DbDriver.curate`) for RPC and v2. v2 never sends `CurateSpec.PUBLISH`; the RPC handler keeps today's
owner-publish for released clients until RPC retires (Phases 7–8).

**The curator path: v1 `PUT /api/v1/publications/{id}/publish` (Q-2 tightening, decided 2026-12-01).**
`DbDriver.publishDirectly` (`DbDriver.java:78-106`) changes, in one transaction (`DBTopLevel.publishDirectly`):

1. The caller must hold `publicationEditors` in the database (as today, `:79-83`).
2. **Every model key must belong to the publication**: a `vc_publicationmodellink` row of that publication (the
   publication's own `biomodelRefs` / `mathmodelRefs`, which v1 uses when the request lists no keys). A request that
   lists any other key is refused and nothing is written. Today the request's keys are used as sent
   (`PublicationResource.java:129-141`).
3. Every listed BioModel and MathModel version must exist and be **archived and public** (`versionFlag = Archived`
   and `privacy = 0`), or already published (repeating a publish stays harmless). If any is not, **nothing is
   written** and the request is refused with a message naming the versions and what each lacks; v1 answers it
   **`409`** (`ConflictWebException`, the v1 error body with the message; _default taken 2026-12-01, the lead
   architect may overturn it:_ the request asks for a change the versions' state does not allow, which is what `409`
   means, as v1 `startSimulation` already answers its conflict; a `500` read as a server fault and logged an ERROR
   stack trace for an expected outcome. The refusal is `PublishRefusedException` and is logged at INFO). This
   replaces "its existing `DataAccessWebException`" (500). A caller without `publicationEditors` gets `403`
   (`PermissionException`), an unknown publication `404`. No privacy change is made any more: the precondition already requires
   public, so today's `UPDATE … privacy = 0` goes.
4. **The precondition is in the `UPDATE` itself**, not only in a check before it: per version,
   `UPDATE … SET versionFlag = Published WHERE id = ? AND privacy = 0 AND versionFlag IN (Archived, Published)`,
   with bind parameters instead of today's joined key list. Each statement must update exactly one row; any other
   count rolls the whole request back (a version changed between the check and the write).
5. Delete their cached VCML rows (`vc_biomodelxml` / `vc_mathmodelxml`), as `DbDriver.curate` does
   (`docs/database-design-patterns.md`, "Cached VCML"), **in the same transaction**: all of steps 4 and 5 commit
   together or not at all.

- **Built in #2353** (step 4b, §7): steps 1–5 as written; the precondition, key membership and cache delete each have a test that fails without them.
- **The owner's side of the same race (review of #2353).** The RPC sharing calls (`groupSetPrivate`, `groupSetPublic`,
  `groupAddUser`, `groupRemoveUser`) refuse a published version only in `permissionInit`, at read time; a publish
  committed between that read and their `UPDATE … SET privacy` could leave a version published and private. Their
  `UPDATE` now carries `AND versionFlag <> Published` and checks the row count; a lost race is refused as
  `permissionInit` refuses ("Cannot change permission of PUBLISHED documents") and nothing changes. Everything else
  in those methods is unchanged by this fix; group reuse was changed separately in #2356 (§2.6 step 4).
- **The operation's OpenAPI description changes** (`publishBioModels`, `PublicationResource`) to state the
  precondition and the refusal. The change is behaviour only, so oasdiff does not flag it; the PR gets the
  `api-breaking-change` label by hand (style §6.2).
- **Prod keeps the untightened v1 publish until the master-line release** (the release that carries step 4b, plan
  §5.1; it replaced the proposed R3 on 2026-12-03), and RPC
  owner-publish (B2 `PUBLISH`) until RPC retires (Phases 7–8).

- **This changes an existing v1 endpoint's behaviour.** v1 publish will refuse unarchived or non-public versions,
  which it accepts today. Changing v1 during the transition is allowed (decided 2026-11-30, "v1 may change"), but it
  is a **user-facing workflow change for curators**: a publication whose models the owner has not archived and made
  public can no longer be published in one step. The owner does it first, or asks the curator to wait. The legacy
  v0 publication resource calls the same method (§1.2), so it changes too. The release notes say so, and curators
  are told before the release that carries it.
- **It writes in place to saved document rows** (`versionFlag`, plus the cached VCML), a plan §5.2 risky area
  ("in-place edits of saved document rows"), so its build step (4b, §7) needs a **pre-merge correctness review**.

### 2.8 References: what #13 and #14 compute

- Same graph walk as today (`DBTopLevel.getAllReferences`), flattened on the server to the rows the dialogs show:
  for each BioModel version, each application whose math or geometry uses the object; for each MathModel version,
  one row.
- **Unreadable versions are filtered, not fatal** (today the whole call fails, DBT:482-493); counted in
  `unreadableCount` for the owner.
- `hasUnlinkedReferences` is today's "internal database references from previously linked models"
  (`DatabaseWindowManager.java:658-662`): rows that use the object but are no longer linked from any document, which
  block deletion until the daily cleanup removes them.
- **Walk or SQL: SQL (decided in step 5, 2026-12-01).** One flattened query with keyset paging
  (`cbit.vcell.modeldb.ReferencingDocumentsQuery`), not a page cut from the walk. Why:
  - **It gives the walk's rows exactly.** Written out, the walk lists a BioModel application, or a MathModel's math
    description, when it links an object *of the queried type* that the walk reached, and objects of that type are
    reached only through `versionPRef` (branch descendants). So: for geometry T, with F = T and every geometry whose
    `versionPRef` chain leads to T, the applications whose `geometryRef` is in F and the MathModels whose math's
    `geometryRef` is in F; for field data, with F = the math descriptions that link it (`vc_mathdescextdata`) and their
    branch descendants, the applications and MathModels whose `mathRef` is in F. F is a recursive common table
    expression (`WITH RECURSIVE` on PostgreSQL, `WITH` with a column list on Oracle).
    `ReferencingDocumentsSqlTest` (`Oracle_IT`, Oracle and PostgreSQL, the real tables) compares every geometry and
    field data of its fixture with the walk (`DbDriver.getAllReferences`, merged per math description as
    `findReferences` does, flattened by `ReferencingDocumentMapper`): several applications per version, the
    application that reaches the geometry only through its math (not listed, #2348), branches two levels deep, a math
    branched from one that uses the geometry (not listed), cross-owner and shared versions, unlinked rows, field data
    through a branched math, and `hasUnlinkedReferences`. A version that links two applications with the same name
    is one row in the walk (it keys rows by name) and two here; a BioModel cannot hold two applications with one name.
  - **One statement per page**, paged in the database. The walk issues one statement per node and table that may refer
    to it, recursively, and reads `versionPRef` of every table it passes (BioModels, applications, math descriptions,
    geometries), which no index serves; paging it would repeat the whole walk for every page.
  - **Plans** (PostgreSQL, 20,000 unrelated rows per table, sequential scans off): with prod's three indexes
    (`vc_simcontext(geometryRef)`, `vc_biomodelsimcontext(simContextRef)`, `vc_mathmodel(mathRef)`, declared in
    `SQLCreateAllTables` by #2354; the SQL test builds its own tables and creates them itself) every table of the geometry query is read through an index except
    `vc_geometry` in the recursive branch (`versionPRef`, no index anywhere). The field-data query also reads
    `vc_math` by `versionPRef` and `vc_simcontext` by `mathRef` without an index, and `vc_mathdescextdata` through the
    whole of `md_ed_unq (mathDescRef, extDataRef)`; the walk reads the same columns the same way. No index is proposed
    here (no DDL); if field-data references turn out slow on prod, `vc_simcontext(mathRef)` is the candidate, under
    "Shared database" rule 4.
- **Paging rules** (`ReferencingDocumentsService`; revised after #2357's pre-merge review):
  - Rows come in key order and each is shown only if the caller can read its version
    (`AccessPolicy.canReadBioModel` / `canReadMathModel`, cached).
  - **A bounded scan.** One request examines at most 4 × max(`limit`, 100) rows (400 to 2,000; `SCAN_FACTOR`,
    `MIN_SCAN`). A page ends when it holds `limit` items or the budget is spent, so it can hold fewer items than asked
    for, even none, and still carry a `nextCursor`. Each read of the query asks for the rest of the budget plus one row,
    and rows past a full page are not examined, so a request usually reads the query once (twice at most when a read
    ends exactly at the budget), however many rows are hidden (`ReferencingDocumentsResourceTest` counts the reads).
  - **What a short page shows.** For a caller who is neither the object's owner nor an admin, a page that ends before
    `limit` with a `nextCursor` indicates that rows the caller cannot read exist in that window; it never gives their
    names, keys or owners (`unreadableCount` and `hasUnlinkedReferences` stay null for that caller). Accepted by the
    lead architect on 2026-12-01 as a property of bounded paging (§2.5).
  - **The cursor** is the last *examined* row's key. It leaves the server
    sealed (`org.vcell.restq.v2.CursorCodec`: AES-256-GCM, a fresh nonce, bound to the listing, i.e. the object kind
    and key): opaque and integrity-protected, so a cursor that this deployment did not issue for this listing is `400
    invalid-cursor`. The key is `vcell.api.cursor.key` (deployment `VCELL_API_CURSOR_KEY`, base64 of at least 32 bytes,
    the same on every replica). _Since review round 8:_ the vcell-rest build refuses to start without it outside the
    `dev` and `test` profiles (`CursorKeyCheck`, `CursorCodec.requireKey`); only there, and in the exporter build
    (which serves no `/api/v2` listing), an unset key logs an ERROR and falls back to a per-process random key, so a
    cursor then opens only on the pod that issued it. The text sealed is fixed-width
    (`r1|uuuu-MM-dd'T'HH:mm:ss.SSSSSS|<documentId, 19 digits>|<applicationId, 19 digits>`), so every cursor has the
    same length, and only that form opens. _Known limit:_ a position dated before 1970 or after 9999 cannot be sealed; a
    page whose last examined row has such a date ends with `nextCursor` null and a WARN (#2370), as the job queries do
    since #2367. No saved version predates VCell's database, so this is not expected to occur.
  - **`unreadableCount`** counts the rows left out among those the request examined; with the cursor above, the pages'
    counts add up to the total.
  - **`hasUnlinkedReferences`** is true only when no row at all uses the object, readable or not, and something still
    refers to it (step 2's rule). Like the count, it is given to the object's owner and admins only, and is null for
    anyone else (default taken in step 5).
  - **The end of the rows** is decided by the database's row count, not the deduplicated one: `vc_biomodelsimcontext`
    has no unique constraint on (`biomodelRef`, `simContextRef`), so a duplicated link is one row in the list but two in
    the read; a duplicate split across two reads is excluded by the strict keyset comparison.
  - **No connection is held while `AccessPolicy` runs** (it takes its own on a cache miss): each read takes a pooled
    connection and returns it before the rows are checked, and the owner lookup and `hasDependants` use their own short
    connections, so concurrent requests cannot starve the pool waiting on each other.
  - **Dates are wall-clock times end to end.** `savedAt` is read with `getObject(…, LocalDateTime.class)` and bound
    with `setObject` (Oracle) or as text cast to `timestamp` (PostgreSQL: pgjdbc 42.6 sends a `LocalDateTime` with an
    offset from the JVM's zone), never through `java.sql.Timestamp`. Pods run with
    `-Duser.timezone=America/New_York` (#2335); a version saved in the spring-forward gap would otherwise move by an
    hour and repeat or skip rows (`ReferencingDocumentsSqlTest.daylightSavingGap`, under `@ResourceLock
    ("jvmDefaultTimeZone")`, which `EventLogSqlTest` takes too). The response's `savedAt` is that wall-clock time read in the
    server's zone and sent **in UTC** (`ReferencingDocumentMapper`: `toInstant().atOffset(ZoneOffset.UTC)`), still
    without `java.sql.Timestamp`. _Corrected 2026-12-10 (lead architect, contract defaults CD-66: the shape defaults
    are kept; this text said the server's zone)._
- **No orphan sweep on `GET`** (P4-10). #14 reports such rows through `hasUnlinkedReferences`; the sweep stays in the
  RPC handler for released clients and in the daily cleanup.

### 2.9 The dictionary (B8–B10, B12, B13, B18): ported thin v2 (2026-12-10)

_Decided 2026-12-01: deferred. Reversed 2026-12-10 (lead architect; plan D-21 amended, §5.1.1 G10): a thin v2 port
before the release candidate, so the Jan 5 desktop makes no dictionary RPC call with its switch on._ Q-5 stands: B8
and B10 have no desktop caller and are not ported.

One endpoint per RPC call the desktop makes, the same semantics, under `/api/v2/dictionary` (tag **Dictionary**,
after Field data). All of them need a signed-in caller with a linked account (401
`not-authenticated`, 403 `account-not-linked`), as RPC did: none of these methods is on RPC's guest allowlist.
Results are bounded collections with a `truncated` flag, not cursors (style guide §6: the desktop shows one page and
asks the user to narrow the search, as it does today).

| Endpoint | RPC | Feature group | Rule |
|---|---|---|---|
| `GET …/compounds`, `…/enzymes`, `…/proteins` | B9 a, `getDatabaseSpecies` for a dictionary type | `dictionary.species` | `pattern` (SQL LIKE; `/` escapes `%`, `_` or `/` and nothing else, refused with 400 before the query, where Oracle would fail), `field` (which columns), `scope` `all`/`bound`/`mine`, `limit` (names read, 1–1000, default 200, as RPC's row limit; `truncated` when it is reached). Same SQL as RPC (`DictionaryDbDriver`). |
| `GET …/species-name-matches` | B9 b, `speciesMatchSearch` | `dictionary.species` | BioModel versions with, for every `speciesName` pattern (1–20), a species matching it, newest first, bounded. Own SQL: only versions the caller can read (`AccessPolicy.listPredicate`), and the match ignores case (RPC lowered the names but not the pattern, and used Oracle-only `SELECT UNIQUE`). |
| `GET …/reactions` | B18, `getUserReactionDescriptions` | `dictionary.reactions` | Search by any participant or by role (not both), by name pattern or dictionary entry id; readable BioModel versions only (RPC's own SQL and access clause, with the caller's database roles); bounded (1–5000, default 1000). A flux's species is sent once. |
| `GET …/reaction-sources` | B13, `getReactionStepInfos` | `dictionary.reactions` | 1–200 reaction ids; the readable versions that contain them, as RPC. |
| `GET …/reactions/{reactionId}/model` | B12, `getReactionStepAsModel` | `dictionary.reactions` | The VCML `<Model>`, `application/xml`. Readable by reach: the caller can read a BioModel version that links the model (`AccessPolicy.canReadPhysiology`); otherwise 404, as for an unknown reaction. The model row's own `privacy` is not used (it is not maintained when a BioModel is shared or published). |

DTOs are in `org.vcell.api.dto.dictionary`; mappers to the RPC domain types the desktop uses
(`DBFormalSpecies[]`, `ReactionDescription[]`, `ReactionStepInfo[]`) are in `org.vcell.api.mapping.dictionary`, so the
desktop facade returns what RPC returned. Tests: `DictionaryResourceTest` (vcell-rest), the mapper tests
(vcell-api-mapping).

Not done: an index on `vc_biomodel.modelRef`, which the reach check reads, is not known to exist on prod; a read-only
check is proposed before the desktop switch goes on in REL (§3: no DDL here). On PostgreSQL a model with a
dictionary-bound species cannot be loaded by any path (`DictionaryDbDriver` compares `UPPER(id)` with a number, which
only Oracle accepts); a blocker for the PostgreSQL switch, not for prod.

### 2.10 Version names (#22-#25; added 2026-12-21)

_Added for the desktop's Official and Backup versions (#2541), after the column was applied
(`vc_softwareversion.givenName`, `nvarchar2(255)`, #2542). Not an RPC port: no API had this. `/api/v1` gets no new
endpoints (style §6.2), so renaming is here; the v1 summaries carry the name read-only (below)._

**The resource.** A version's name is a state of the version, read and replaced whole, like its curation state:
`GET` and `PUT /api/v2/{biomodels|mathmodels}/{id}/version-name`, record `VersionName` with one optional field,
`name`. A version with a name is an **Official** version; one without is a **Backup** version, unless it was saved
before versions could have names (before VCell 8.4): it counts as Official too, which the desktop works out from the
version's `softwareVersion`. `PUT {"name": "…"}` names or renames it; `PUT {}` (or `"name": null`) removes the name. A
`PUT` with no body at all, or a JSON `null`, is `400` with `required`: a mistake must not remove a name. The `PUT` is
repeatable: the name the version already has answers `200` and writes nothing. The sub-resource is `version-name`, not
`name`, because a BioModel's `name` is the model's own name, shared by every version.

**Rules** (`DocumentVersionName.outcome`, applied by `VersionNameService`):

- Read: whoever can read the version (§2.5's "get curation" row); anyone else `404`.
- Replace: the owner only. A reader who is not the owner gets `403 forbidden`, administrators included; a caller who
  cannot read the version `404`; anonymous `401`; a login with no linked account `403 account-not-linked`.
- A name is 1 to 255 UTF-16 code units (Java's `String.length()`, the column's size), not blank (spaces of
  any kind and invisible format characters alone count as blank), with no control characters (line breaks, tabs), line
  or paragraph separators, or unpaired surrogates: `400 validation-failed` with `too-long` or `invalid-value`. It is
  stored as sent, not trimmed. Unicode throughout: the column is `nvarchar2` on Oracle, the value always bound
  (`SoftwareVersionTable.bindGivenName`), never escaped.
- An archived or published version is frozen: changing its name is `409 version-name-locked`. So is naming a version
  saved before 2005, which has no `vc_softwareversion` row (its `softwareVersion` is `NOT NULL`, and inventing one
  would misstate the version). Asking either for the name it already has is `200`.
- One `UPDATE` of one row, which changes the name only while the version is current (`DocumentVersionName.write`): a
  version archived or published between the check and the write keeps its name, and the caller gets the `409`. Two
  concurrent renames: the last wins, as for any setting. The name is not in the VCML, so the cached VCML row stays (docs/database-design-patterns.md "Cached VCML" does not apply), and
  the version keeps its key: a rename is not a save.

**Reading names in lists.** The info queries (`BioModelTable`, `MathModelTable`) already join `vc_softwareversion`
and now select `givenName`; `BioModelInfo` and `MathModelInfo` carry it (`VCDocumentInfo.getGivenName`), and the v1
`BioModelSummary` and `MathModelSummary` gain an optional `givenName` field, read-only (style §6.2: v1 may change
additively during the transition). Issue #2541 tracks moving the version lists to `/api/v2`.

**Saving with a name** is two calls: the save as today (v1), then `PUT …/version-name` on the new version. v1's save
gets no new parameter. If the second call fails, the version is saved as a Backup version and the desktop says so;
naming it again is safe, since the `PUT` is repeatable.

**Desktop.** `ClientDocumentManager.nameVersion` → `UserMetaDbServer.nameVersion` → `DocumentFamiliesV2Facade`
(`PUT`, then the v1 summary re-read, as archiving does), with the same reporting: a refusal's detail is shown, a
transport failure or `5xx` is reported as possibly done.

**Tests.** `VersionNameResourceTest` (access matrix, name, rename and remove, Unicode and the 255 limit, invalid names,
no body, frozen and pre-2005 versions, the name in the info the summaries carry), `VersionNameMapperTest`,
`DocumentVersionNameSqlTest` (the read and the write on Oracle and PostgreSQL, a frozen version included),
`DocumentFamiliesV2FacadeTest` and `DocumentFamiliesV2FacadeHttpTest` (the desktop's calls), `ProblemTypeTest`.

---

## 3. Shared database and backend

- **No DDL.** Every table exists; v2 writes the same rows as RPC (§2.6). Any index a later measurement asks for is
  proposed separately under "Shared database" rule 4 (lead architect's OK, Oracle rehearsal), not assumed here.
- **Retired features keep their data** (decided 2026-12-01; `docs/database-design-patterns.md`, "Shared database").
  No table drop, no row deletion and no cleanup job touches the tables of the dictionary or the testing
  framework, now or when their code retires:
  - dictionary: `vc_compound`, `vc_compoundalias`, `vc_enzyme`, `vc_enzymealias`, `vc_enzymereaction`,
    `vc_protein`, `vc_proteinalias`, `vc_dbspecies` (`cbit.vcell.dictionary.db`, vcell-server);
  - testing framework: `vc_tftestsuite`, `vc_tftestcase`, `vc_tftestcriteria`, `vc_tftestresult`
    (`TFTestSuiteTable`, `TFTestCaseTable`, `TFTestCriteriaTable`, `TFTestResultTable`, `cbit.vcell.modeldb`).

  The testing framework's own delete operations (`DbDriver`, reached through `doTestSuiteOP` by the test account
  and admins) stay as they are while its RPC handler exists; nothing new deletes from these tables.
- **No sched change, no messaging.** All calls are in-process database work in core pods.
- **Writes.** Sharing (#2, 4, 6, 8) and curation (#10, 12) are the only v2 writes; both are audited (style §7.5)
  with the per-request log line plus an `INFO` line naming the document, the old and new state, and the caller. The
  tightened v1 publish (§2.7) logs the same `INFO` line per published version.
- **Statement style.** New SQL (the group replace, the flattened reference query, keyset paging) uses bind
  parameters; existing statements are reused as they are.

---

## 4. Migration

### 4.1 Desktop (D-24)

> **Superseded in part, 2026-12-02 (plan D-25, the lead architect): the desktop has no RPC fallback.** It never
> retries a failed v2 call over RPC (not on transport errors, `5xx` or `401`, in any session, signed in or not), and
> it no longer reads `GET /api/v2/capabilities` to choose between v2 and RPC per group: it uses v2 for #1–#16. RPC
> stays only for what has no v2 endpoint (the dictionary and the testing framework, below), as its only path.
> Desktop installers ship in lockstep with the server version, so a desktop never meets a server without these
> endpoints. The capability check, the per-call read fallback, "Guests" and "Compatibility" below record what was
> designed and built in step 7 (#2377); #2390 removes them (`DocumentFamiliesV2Facade` keeps the v1 summary reads and the
> test-suite operations other than `ModelGeometryOP` on its `Legacy` seam; `replacesDocumentAccess()` is always true).

**Facade.** `LocalUserMetaDbServerMessaging` (vcell-apiclient) switches the methods below to v2, keeping the RPC
call as fallback until Phase 6 (_superseded 2026-12-02, D-25: no fallback_).

**Capability check (D-16, decided 2026-11-30; plan §3.0).** _Superseded for the desktop 2026-12-02 (D-25): no
capability check; the groups below stay listed for other clients._ Once per session the desktop reads
`GET /api/v2/capabilities` (#2297) and uses v2 for a group only if its feature group is listed:

| Feature group | Endpoints | Added by build step |
|---|---|---|
| `documents.access` | #1–#8 | 3 |
| `documents.curation` | #9–#12 | 4 |
| `documents.references` | #13, #14 | 5 |
| `documents.geometries` | #15, #16 | 5 |
| `documents.version-names` | #22–#25 | added 2026-12-21 (§2.10); the desktop calls them without asking |

A missing endpoint, or a group not listed, means RPC for that group for the session. An unknown v2 path answers
`404`, the same as "no such document" (Phase 5 §4.1), so the facade never infers a missing endpoint from a `404`.

**Rules per call.** _Amended 2026-12-02 (D-25): no call falls back to RPC. Reads and writes alike report the failure;
the read rule below is superseded, the write rule and the status mappings stand._

- **Reads** (#9, 13–16) fall back to RPC per call on a transport failure, `5xx` or `401` (a guest); #1 (the access
  read) never falls back (no RPC read carries a tag). A `404` or `403` is final
  (the facade never repeats over RPC what the v2 policy refused). `400` and `413` are reported.
- **Writes** (#2, 4, 6, 8, 10, 12) **never fall back per call** after an ambiguous failure (timeout, `5xx`); the
  error is reported, as Phase 5 does for start and stop. Problems map back to the exceptions the dialogs already show
  (`document-published`, `curation-transition` → `DataAccessException` with `detail`; `forbidden` →
  `PermissionException`; `unknown-user` → one line per name, as the dialog's error list does today).

**Method by method.**

| Desktop path today | v2 |
|---|---|
| `DatabaseWindowManager.accessPermissions` diff loop (B19/B20 per name, B21, B22) | a new `DocumentManager.replaceAccess(VersionInfo, ACLState)` that sends **one** `PUT …/access` with `If-Match`; on servers without `documents.access` it runs today's loop unchanged. The dialog calls only the new method (P4-22) |
| CDM `addUserToGroup`/`removeUserFromGroup`/`setGroupPrivate`/`setGroupPublic` | kept for the fallback; with v2 they become `GET`, modify, `PUT` with `If-Match` |
| the `VersionInfo` CDM caches after a change | re-read through the v1 summary the facade already maps (§1.7), so `GroupAccess` mapping stays in one place (P4-23) |
| `curate` (B2), Archive | `PUT …/curation-status` with `archived`; then the v1 summary re-read |
| `curate` (B2), Publish (menus `ListedModelActions.java:117-120`, `DatabaseWindowManager.java:268, 964`) | **no call.** The menu item explains the curator workflow (make it public, archive it, then ask a curator to publish it with its publication) and says to contact VCell support (vcell_support@uchc.edu); the website's `/publications` pages are not offered. The desktop no longer sends B2 `PUBLISH`, whatever the server. Released desktops keep their RPC owner-publish until RPC retires |
| `findReferences` (B6) for a geometry or field data | #13 or #14 (all pages). Both dialogs move from walking a `VersionableFamily` to a flat list; one helper builds the same flat list from the RPC graph for the fallback |
| `ModelGeometryOP` (B5) in `getGeometryFromDocumentSelection` | #15 or #16; the desktop already has the application names and dimensions from the child summary, and matches the chosen application in the response |
| `getDatabaseSpecies` (B9 a and b), B12, B13, B18 (the dictionary, §2.9) | `/api/v2/dictionary/…` behind the desktop's dictionary switch (2026-12-10); RPC is its off position. B8 and B10: no caller |
| B15, B16, B17, B5 except `ModelGeometryOP` (the testing framework) | unchanged (RPC); _since 2026-12-10 (plan D-21, amended):_ not sent, the desktop's testing-framework UI and its client calls are removed; server handlers, tables and rows kept |

**Guests.** A desktop guest calls v2 without a token. #1, #9, #15, #16 answer public documents; the others answer
`401`, and the guest stays on RPC for them, which refuses them too (none is in the guest allowlist).
_Superseded 2026-12-02 (D-25): the `401` is reported; the guest does not go to RPC._

**Compatibility.** A new desktop against an older server (prod lags master) finds no feature group and uses RPC.
(_Superseded 2026-12-02, D-25: a desktop is never deployed against a server older than its own version; lockstep,
`RELEASING.md`._)
An old desktop against a new server keeps using RPC, which keeps working (plan §6). The RPC handlers stay until
telemetry by client version shows no calls (D-24, Phase 7).

**As built (step 7, PR #2377).** The table above is followed, with these shapes and defaults:

- **Where the switch lives.** `org.vcell.api.messaging.DocumentFamiliesV2Facade` (vcell-apiclient) holds the
  decision and the rules; `LocalUserMetaDbServerMessaging` delegates `curate`, `doTestSuiteOP` and the four group
  methods to it, and its RPC bodies become the facade's `Legacy` seam. The v2 calls are one seam too
  (`DocumentsClient`, over the generated client with a 15 s read timeout and a 30 s write timeout, longer than the
  server's 10 s wait for the version row's lock, so a busy row answers `503` before the desktop gives up).
  `GET /api/v2/capabilities` is read once per session for all four groups; a server that does not answer it, or
  does not serve the `core` area, means RPC for every group. `-Dvcell.api.v2.documents=v2|rpc` overrides the check
  for testing, as 8a's `vcell.api.v2.runControl` does.
- **`replaceAccess`.** `DocumentManager.replaceAccess(VersionInfo, DocumentAccessSetting read,
  DocumentAccessSetting requested)` and `DocumentManager.getAccess(VersionInfo)`. _Default:_ the design's `ACLState` is a vcell-client class that vcell-core
  cannot see, so the setting is a vcell-core record (`cbit.vcell.server.DocumentAccessSetting`: visibility, member
  names, and the `ETag` of the read it came from); `ACLState` converts to and from it. The dialog reads the access
  when it opens (over v2 with its tag; otherwise the summary this session holds, without a tag) and calls only
  `replaceAccess`. On servers without `documents.access` that runs the dialog's former loop unchanged, now in
  `ClientDocumentManager`; its per-user errors are thrown together at the end. "Specific users" with nobody listed
  stays a shared setting with no members, so on a public or private version the loop changes nothing, as before.
- **No v2 replace without `If-Match`** (review of #2377). The facade refuses a replace whose setting has no tag.
  When the dialog's setting has none (it was built from the summary before a reconnect switched the session to v2,
  or the answer lost its `ETag`), `replaceAccess` reads the access again first and sends the change with the fresh
  tag only if the access is still what the dialog was built from; otherwise it reports `CHANGED_ELSEWHERE`.
- **What the dialog guards over v2** (`AccessPermissionsChange`, review of #2377). Nothing changed in the dialog:
  nothing is sent (a version shared only with members hidden from its owner shows an empty list, and replacing it
  would drop them). A shared version that would become private (the list emptied, or Private chosen): the user
  confirms first. "Specific users" with nobody on a private or public version: nothing is sent, as the loop did.
  On older servers the dialog does exactly what it did before.
- **Hidden members are not shown and not changed by the dialog over v2** (review round 8). The v2 read never lists
  members hidden from the owner (P4-3), and a v2 replace keeps them. A dialog built from the session's summary (a
  session that switched to v2 while it was open) lists them, as the RPC dialog always did, but they are compared and
  sent as visible members only: the access counts as unchanged if only hidden members differ, and their names are
  left out of the request. Making the version private or public drops them, as RPC's `groupSetPrivate` and
  `groupSetPublic` do.
- **Sharing refusals** (`cbit.vcell.server.AccessChangeRefusedException`, with a reason): `412` is followed by one
  fresh read; if the version already has exactly the access asked for (the JDK client resent a `PUT` whose first copy
  took effect), the change is reported as made; otherwise the user is told the access changed elsewhere, nothing was
  changed, and the dialog opens again on a fresh read, where edits not yet applied must be made again; `409 document-published` says
  published versions stay public; `503` says another change holds the version and to try again in a moment
  (_default:_ no automatic retry, the dialog is not reopened); `400`/`413` list one line per refused name, as the
  loop's error list did, and the dialog opens again. A transport failure, a timeout or another `5xx` is reported as
  "may or may not have been made". No sharing write is repeated over RPC.
- **The access read is not answered from RPC** (_default_): RPC has no read of one version's access, and the summary
  the desktop holds carries no tag, so a replace based on it could overwrite a change made elsewhere. A failed read
  is reported and the dialog does not open.
- **The group methods** (`groupAddUser` ...) are read, change, replace with `If-Match` over v2. _Default:_ a hidden
  member cannot be added or removed over v2 (not on the wire, P4-3; no desktop caller does).
- **After a change** the version's summary is read over v1 and replaces the cached one (P4-23); the cached document
  XML is dropped, as the RPC path does. If that read fails after the change (or an archive) was made,
  `ChangedButNotRefreshedException` tells the user it was made and to reconnect to refresh, as information, not an
  error; the cached summary and XML are dropped.
- **Flat references.** `DocumentManager.findReferencingDocuments` answers `cbit.vcell.server.ReferencingDocuments`
  (rows, `hasUnlinkedReferences`, `unreadableCount` summed over the pages). Over v2 it reads every page of #13/#14
  (500 a page; a guard stops after 10,000 pages); a transport failure, `5xx` or `401` on any page reads the whole list
  over RPC instead (_superseded 2026-12-02, D-25: the failure is reported_), flattened by `ReferencingDocumentMapper.toPage`, the helper the server's rows are checked
  against. Both dialogs show the rows newest first. _Defaults:_ the field-data dialog lists one row per application,
  as §7's step 2 allows; when the owner is told of versions it cannot read (`unreadableCount`), the dialogs say how
  many and that they keep the object from being deleted.
- **`UserMetaDbServer`** gains default methods for the whole-setting access calls and the flat list, so vcell-server's
  `LocalUserMetaDbServer` is unchanged (no server change); only the desktop's connection implements them.
- **Publish.** `RequestManager.showPublicationWorkflow`: the menu item (label kept) explains the three steps for the
  selected version: make it public, archive it, then contact VCell support (vcell_support@uchc.edu, the address
  Help > Contact VCell Support opens) with the publication's reference and the model's ID. The website's
  `/publications` pages are not offered: they need a sign-in and are read-only for anyone who is not a curator
  (review of #2377). Every Publish entry point goes there (the model list's menu, the database window,
  `curateDocument(PUBLISH)`), and the facade refuses `CurateSpec.PUBLISH` whatever the server, with the same text.
- **Tests.** `DocumentFamiliesV2FacadeTest` (fakes: capability on, off, absent, per group, override; each fallback
  rule; `If-Match`, `412`, `409`, `503`, `400`, ambiguous writes; Publish never sent; flat lists equal to the RPC
  helper's; document geometries), `DocumentFamiliesV2FacadeHttpTest` (the generated client against a stub server:
  `ETag` read and sent back, cursor, problem bodies), `ReplaceAccessTest` (vcell-core: one replace with the group, the
  re-read of a setting without a tag, the unchanged loop without the group), `AccessPermissionsChangeTest` (what the
  dialog sends, asks and reopens on), `PublicationWorkflowTest` and `ListedModelActionsTest` (vcell-client), a
  flat-list test whose server rows are written out by hand, not built by the helper, and
  `DocumentFamiliesDesktopClientTest` (vcell-rest, PostgreSQL: the facade over the generated client against the real
  server, with `DatabaseServerImpl` as the RPC side: real tags, `412`, `409`, `400`, the v1 summary after a change,
  and the flat list and document geometries equal to the RPC fallback's). vcell-rest gains vcell-apiclient as a
  test-scoped dependency for it. The negative controls, each failing its guard test, are listed in the PR.
- **Not done here:** the debug-bridge check on dev, which needs a dev release that carries #2366 and this PR.

### 4.2 Other consumers

- **webapp-ng:** no v2 use today. The regenerated TypeScript client gives it sharing, curation and references for a
  future "my models" page. Its publication editor (`publication-edit`, `publication.service.ts`) is the curator's
  caller of v1 publish; with the tightening (§2.7) it must show the refusal's message naming the versions that are
  not archived and public (checked in build step 4b).
- **pyvcell:** none planned; it can add sharing later from the same spec.
- **vcell-admin CLI:** keeps calling `DatabaseServerImpl` directly (§1.1).

---

## 5. Test plan (style §3)

### 5.1 Every endpoint (§3.1)

- **Generated-client test** of #1–#16.
- **Access-matrix test** per endpoint, parameterized by §2.5's rows. Fixtures in the test database:
  - an owner's private, shared, public and published BioModel versions, and the same for a MathModel, a geometry
    and an image;
  - a geometry reachable only through another user's public BioModel;
  - a group member; a user with the `vcellSupport` claim and a document shared with the support account (the claim grants no
    read, §1.1); users
    with `admins` and with `publicationEditors` (set in the test database, style §10.7); an unlinked login;
  - field data used by a private model, and an orphaned simulation row that still refers to it.

  Each row is checked once against a deliberately broken implementation (the pilot's practice).
- **Error cases** (status and problem type only, never messages): every `validation-failed` code of §2.4;
  `document-published`; each `curation-transition` row of §2.7, including `published` from an owner who also holds
  `publicationEditors` (still `409`); `412` on a stale `If-Match`; `413`; 404 for unknown,
  unreadable and malformed ids.
- **Response validation** against `tools/openapi.yaml` with the RestAssured filter (style §3.1.4).
- **Mapper round trips**, DB-free in `vcell-api-mapping`: `DocumentAccess` ↔ `GroupAccess` (normal members only;
  hidden members dropped one way, preserved by the server); `CurationStatus` ↔ `VersionFlag`; `ReferencingDocument`
  list ↔ the flat list the dialogs build; every enum including an unknown value.
- **The tightened v1 publish** (build step 4b, `PublicationResource` tests, PostgreSQL and `Oracle_IT`): a
  publication editor publishing a list that holds one version that is current, one archived but private, and one
  archived and public is refused and **writes nothing** (`versionFlag`, `privacy` and the cached VCML rows counted
  before and after); the same list with only archived and public versions publishes them all and deletes their
  cached VCML rows; an already published version in the list is accepted unchanged; a caller without
  `publicationEditors` is refused as today. The first case is written first against today's code and marked
  expected to fail (today it publishes all three and makes the private one public).

### 5.2 Equivalence with RPC

- **Sharing.** For a sequence of dialog edits (add two users, remove one, add the support account, make public,
  make private, share again), run today's add/remove sequence on one copy of the fixture and one `PUT` per edit on
  another; the stored `privacy` values, group rows and hashes are equal, and an existing group is reused in both.
  Run on PostgreSQL and in the `Oracle_IT` group on Oracle (the shared database's engine).
- **Hidden members survive a `PUT`.** A fixture with a hidden member; after any `PUT` it is still in the group.
- **A group is reused only for an equal member set** (§2.6 step 4). Two different member sets whose rows carry an
  equal `groupMemberHash` must not share a group: the `PUT` creates a new one. The fixture needs member sets whose
  hashes really are equal (users with chosen keys, as in `SharingGroupReuseTest`): a group row with a forced hash
  cannot be used, because the group reader (`DbDriver.getGroupAccessFromGroupID`) loads every group and refuses one
  whose stored hash does not match its members. The RPC add/remove path follows the same rule (`SharingGroupReuseTest`, `GroupExactMembersSqlTest`), so v2 and
  RPC agree here.
- **The final `UPDATE` carries the preconditions** (§2.6 step 5). With `If-Match` sent, `privacy` changed between
  the load and the write: nothing is written, `412`. The version published between the load and the write: nothing
  is written, `409 document-published`.
- **Curation.** `PUT` to `archived` and RPC `curate` with `ARCHIVE` produce the same `versionFlag` and both remove
  the VCML cache row.
- **References.** For the fixtures, #13/#14 equal the flat list the desktop builds from RPC `findReferences`
  (readable caller), and #14 leaves every row in place (counted before and after).

### 5.3 Behaviour that today's code gets wrong (written first, build step 1)

- **A partly applied access list.** Today a dialog edit with one unknown name applies the others; with v2 nothing
  changes (asserted on both paths, the RPC one marked expected).
- **The VCML cache after a sharing change** (§1.2): done in step 1 (#2347, `SharingCharacterizationTest`). RPC
  sharing leaves the cached `<Version>` access stale; archiving rebuilds it. So §2.6 step 6 deletes the cached row.

### 5.4 Downstream and live

- Java, Python and TypeScript clients regenerated; `mvn compile test-compile -pl vcell-rest -am`; webapp-ng builds.
- Facade tests mirroring `LocalUserMetaDbServerMessagingPreferencesTest`: v2 path, each feature group missing →
  RPC, `404` final, per-call fallback on `5xx` for reads only, `If-Match` sent on access writes. (_The feature-group
  and fallback cases are superseded 2026-12-02 by plan D-25._)
- The permissions dialog, archive, the Publish menu (it sends no B2 `PUBLISH`; it explains the curator workflow and names VCell support),
  "find models using geometry" and field-data references checked in the running client against dev through the
  debug bridge (`tools/debug-bridge/`).
- **Live, gated test** against dev (pattern `LiveVCInfoContainerRoundTripTest`): for a sample of the caller's own
  and public documents, #1 equals the access in the v1 summary.
- An old-client check (plan §8): a released 8.1 desktop shares, archives, publishes (RPC owner-publish, unchanged)
  and searches the dictionary against the new server (RPC).

---

## 6. Decisions

### 6.1 Recommended defaults

_Decided 2026-12-01: the lead architect approved every default below, except those the dictionary deferral
withdraws (P4-15 to P4-18, P4-21, and the dictionary parts of P4-20 and P4-25) and P4-8, which Q-2 replaced._

| # | Decision | Default | Why |
|---|---|---|---|
| P4-1 | Sharing shape | one replacing `PUT …/access` of the whole setting, one transaction | style §1.1 names it; the dialog edits the whole list; no partly applied lists |
| P4-2 | How members are named in a request | user name (required), user id (optional, checked) | the ACL editor and its support checkbox work in names; ids returned for clients that have them |
| P4-3 | Hidden members | not on the wire; preserved by every `PUT` | hidden from the owner by definition; no caller creates them; a replace must not delete what its caller cannot see |
| P4-4 | Who sees the member list | owner and admins; other readers get the visibility only | least disclosure; nothing needs other people's lists (v1 summaries keep them until v1 retires) |
| P4-5 | Concurrent edits | `ETag` on access, optional `If-Match`, `412` when stale; the desktop always sends it | two editors of one document cannot overwrite each other silently |
| P4-6 | Published documents | access cannot change: `409 document-published` | today's rule (`permissionInit`) |
| P4-7 | Curation shape | `GET`/`PUT …/curation-status` with the target state; forward only; same state = `200` | a state, not an action; repeatable `PUT`; no listed exception to style §1.1 |
| P4-8 | Publish rule | _replaced by Q-2 (decided 2026-12-01):_ no owner-publish in v2 (`published` is `409 curation-transition`); the curator publishes through v1 publications, tightened to require archived and public versions and to clear the cached VCML (§2.7) | one rule for the flag; archiving is the owner's freeze, publishing the curator's |
| P4-9 | References shape | flat, paginated list of referencing versions; unreadable ones filtered and counted for the owner | what both dialogs build; today's all-or-nothing failure hides the readable ones |
| P4-10 | Writes inside reads | none: #14 does not sweep orphans; they are reported (`hasUnlinkedReferences`) and left to the daily cleanup | `GET` is safe (style §1.1); the RPC path keeps its sweep for released clients |
| P4-11 | `ModelGeometryOP` | its own document endpoints (#15/#16), in Phase 4 | a user operation that only rides the testing-framework call; the testing framework is deferred (§1.6) but this lookup is not |
| P4-12–P4-14 | _moved to §6.2 as Q-3–Q-5 (review round 4): scope decisions, not defaults_ | | |
| P4-15–P4-18 | _withdrawn 2026-12-01 with the dictionary (§2.9): dictionary resources, reactions, B12 content, the species-name document search_ | | |
| P4-19 | Area | all Phase 4 endpoints in `core` | database-bound; no storage |
| P4-20 | Tags | document operations under their document's tag; a **Dictionary** tag after Field data (_2026-12-10: added with the dictionary's port, §2.9; originally withheld while the dictionary was deferred_) | style §5.1; a tag is a class name in every client |
| P4-21 | _withdrawn 2026-12-01 with the dictionary (anonymous dictionary and reaction search)_ | | |
| P4-22 | Desktop sharing | a new `DocumentManager.replaceAccess`, the dialog's only call; today's loop is its fallback | one atomic write instead of a client-side diff |
| P4-23 | `VersionInfo` after a write | re-read through the v1 summary the facade already maps | `GroupAccess` mapping stays in `DtoModelTransforms`; one extra `GET` per edit |
| P4-24 | Admin | reads access, curation and references of any document; changes nothing | support work; style §10.3 "change: owner only"; the admin CLI remains for repairs |
| P4-25 | Limits | ≤100 `sharedWith`; references 100/500 | bounded collections (style §8.3) |
| P4-26 | `412` | add `precondition-failed` (412) to the catalogue | style §9.2 lists `412`; the catalogue has no entry yet |

### 6.2 Questions for the lead architect

All five were decided on 2026-12-01; each carries its _Decided:_ line. Q-3 to Q-5 were defaults in §6.1 until
review round 4 moved them here, because they changed D-21's telemetry test or left out methods that the inventory
lists as live.

**Q-1. How Phase 4 reaches the objects `AccessPolicy` does not cover.** `AccessPolicy` (#2315, §1.7) covers
documents: `canReadBioModel` and `canReadMathModel` serve the document access, curation and document-geometry
endpoints (#1–#4, #9–#12, #15, #16), and `isAdmin` the admin column of §2.5. It has no rule for **geometries and
images** (their own access **or** reachability through a document version that links them, style §10.4: #5–#8,
#13), for **a reaction's model** (reachability through the BioModel version that contains the reaction: #20, #21), or
for the **`publicationEditors` role** (#10, #12). The question is how those are reached. Options: (A) one PR, before
step 3, adds them all to `AccessPolicy`, with the same pre-merge correctness review as #2315; (B) each Phase 4 step
adds to `AccessPolicy` the rule it needs. Either way the rules live in `AccessPolicy` (style §10.2), never in an
endpoint. _Recommendation:_ (A), so the inner-object rule of style §10.4 is set and reviewed once. If reachability
through the link tables needs indexes, they are shared-database DDL and need the lead architect's OK first.

_Decided 2026-12-01: (A)._ One `AccessPolicy` PR covers geometries and images and the `publicationEditors` role,
built ahead of the Phase 4 step that first needs it (step 3, §7), with a pre-merge correctness review. An image is
reached through the chain document version → geometry (`vc_geometry.imageRef`) → image. A rule for a reaction's
model is not built; it comes with the dictionary if the dictionary is ever ported (§2.9). v2 curation no longer
checks `publicationEditors` (Q-2); the role rule serves the tightened v1 publish (step 4b), which may check it
through `AccessPolicy` instead of `DbDriver.getSpecialUsers`.

_Built (step 2b, #2350):_ `AccessPolicy.canReadGeometry` and
`canReadImage`, with no endpoint using them yet.
- **Geometry:** readable by its own owner, `privacy` and group, **or** through a readable BioModel version
  (`vc_biomodelsimcontext` → `vc_simcontext.geometryRef`) or MathModel version (`vc_mathmodel.mathRef` →
  `vc_math.geometryRef`). These are the links the legacy server follows (`GeometryTable.getParentsPermissionSQL`).
- **Image:** no document links an image directly. It is readable by its own access; through a geometry that uses it
  (`vc_geometry.imageRef`), readable by that geometry's own access; or through a readable document version → geometry
  → image. The geometry branch follows the legacy server, which loads a readable geometry's image unchecked.
  _Confirmed by the lead architect, 2026-12-01_ (style §10.4).
- **Cross-owner:** a readable document makes the geometry it links, and that geometry's image, readable whoever owns
  them (style §10.4: reach is through the document version).
- **Admins and anonymous callers** are handled as for documents. A `vc_group` row for group 1 grants nothing; the
  legacy direct check differs here, as it does for documents.
- **Left out:**
  - **the reaction rule:** the dictionary was deferred (§2.9), so no endpoint used it. _2026-12-10:_ the dictionary's
    reaction model is read by reach instead, `canReadPhysiology` (§2.9);
  - **the `publicationEditors` check:** step 4b's row does not route it through `AccessPolicy`, and v2 curation no
    longer uses it. Step 4b adds it to `AccessPolicy` if it wants it there.
- **Order of checks:** the object's own row first (a primary-key lookup). The reach query runs only if that says
  no, so own and public objects never run the joins.
- **Indexes (checked 2026-12-01: prod has all five; "No DDL" above holds).** Three reach lookups had no index declared
  in `SQLCreateAllTables`: `vc_simcontext(geometryRef)`, `vc_biomodelsimcontext(simContextRef)` and
  `vc_mathmodel(mathRef)`.
  - Without them, PostgreSQL and Oracle both read those three tables in full.
  - Oracle runs every branch of the reach union even after one returns a row.
  - Prod has a `VALID`, `VISIBLE` index leading with each of the five lookup columns (`VC_SIMCONTEXT_GEOMETRYREF`,
    `VC_BMSIMCONT_SIMCONTEXTREF`, `VC_MATHMODEL_MATHREF`, `GEOM_IMAGEREF`, `MATHDESC_GEOMREF`). The three are now
    declared in `SQLCreateAllTables` under prod's names, so `init.sql` matches prod.
- **Hard precondition for steps 3 and 5: met (2026-12-01).** Endpoints #5–#8 and #13 could not use `canReadGeometry`
  or `canReadImage` until the read-only check in `docs/database-design-patterns.md` (DDL log, "AccessPolicy geometry
  and image lookups") had run on prod. It ran on 2026-12-01 and found all five indexes, so no DDL was needed.

**Q-2. Should the owner keep a "Publish" action at all?** Two rules set the same flag today (§1.2): owner-publish
(owner with the `publicationEditors` claim, archived and public first) and curator-publish through v1 publications
(any owner's models, public and published in one step, no archive step). The code cannot say which one VCell's
curation process intends. Options: (A) keep both, as P4-8 proposed; (B) v2 drops owner-publish, and the desktop's
Publish menu sends users to the publication workflow; (C) one rule for both paths. This changes a user-facing
workflow, so it needs the lead architect's ruling.

_Decided 2026-12-01: (B), with a tightening._ The owner's pre-publication action is sharing the version with
everyone and then archiving it (irreversible; archiving freezes the version a paper cites). v2 has no owner-publish:
`PUT …/curation-status` accepts `archived` from the owner and answers `published` with `409 curation-transition`
pointing to the publication workflow (§2.4 explains the choice over `403`). The curator publishes through v1
`PUT /api/v1/publications/{id}/publish` (and its v2 successor later), which now requires every listed version to be
archived and public and clears the cached VCML (§2.7). That **changes an existing v1 endpoint**, allowed during the
transition, and is a user-facing workflow change for curators. The desktop's Publish menu sends users to the
publication workflow (§4.1). Built in steps 4a, 4b and 7 (§7); 4b's pre-merge correctness review is done.

**Q-3 (was P4-12). D-21's telemetry test for B5.** D-21 drops the testing framework if prod telemetry shows no calls
for 30 days, but `doTestSuiteOP` also carries `ModelGeometryOP`, which ordinary users make (§1.6), so the test as
written can never pass. Options: (A) count `doTestSuiteOP` only from the test account and admins (`user.name`) until
#15/#16 ship to prod; (B) keep D-21's test as written and start its 30 days only after #15/#16 reach prod and the
desktops that still send `ModelGeometryOP` are retired. _Recommendation:_ (A); otherwise ordinary users' geometry
lookups keep the testing framework alive indefinitely. It changes the wording of a decided rule (D-21), so it needs the
lead architect's ruling.

_Decided 2026-12-01: moot._ The testing framework (B5, B16, B17) is delayed indefinitely or discarded, without a
telemetry test; its RPC handlers stay until RPC retires and its tables and rows are retained (§1.6, §3). The geometry
lookup is ported anyway (#15/#16, P4-11), because ordinary users make it.

**Q-4 (was P4-13). B15 `getSimulationXML`.** The inventory lists it as live (loading a simulation from the job
list); its only desktop caller is the testing framework (§1.5). _Recommendation:_ not ported; it follows the testing
framework under D-21. A public simulation document, if wanted later, is designed with reachability (style §10.4).

_Decided 2026-12-01: not ported._ B15 goes with the testing framework, its only caller.

**Q-5 (was P4-14). B8 `getBoundSpecies`, B10 `getDictionaryReactions`.** The inventory lists both as live; neither
has a caller in the current desktop (§1.4), and B8 is a write behind a read name. _Recommendation:_ not ported; their
client stubs are deleted with D-21's dead stubs (step 8), if step 1's telemetry shows no current or released client
calls them.

_Decided 2026-12-01: not ported_, with the rest of the dictionary (§2.9). Their RPC handlers and client stubs stay
until RPC retires (Phases 7–8); the proposed step 8 is withdrawn.

---

## 7. Build order

Each step is one PR, reviewable alone. Sizes are rough, hand-written lines excluding generated clients. No step
touches sched or needs DDL. Steps that touch authorization get a pre-merge correctness review (plan §5.2, risky
areas).

| # | PR | Contents | Size |
|---|---|---|---|
| 1 | Characterize today | **Built in #2347** (results: §7.1): the §5.3 tests (the VCML cache after a sharing change: #2347's `SharingCharacterizationTest` shows RPC sharing leaves it stale, §1.2); read-only counts on dev: hidden group members, documents shared with the support account, and BioModel and MathModel versions listed in not-yet-published publications that are not archived or not public (the curators' backlog under the tightened publish, §2.7); telemetry on dev by method and client version for every Phase 4 method | ~300 |
| 2 | DTOs and mappers | **Built in #2348**: `org.vcell.api.dto.documents` (§2.3's records, `DocumentAccess.MAX_SHARED_WITH` = 100), the catalogue entries `document-published` (409), `curation-transition` (409) and `precondition-failed` (412), with `ProblemMapper` mapping all three back to a `DataAccessException` carrying the detail (§4.1) and a framework `412` to `precondition-failed`; `org.vcell.api.mapping.documents` (`DocumentAccessMapper`, `CurationStatusMapper`, `ReferencingDocumentMapper`, `DocumentGeometriesMapper`) with round trips; style guide §9.3 lists the new types. No endpoint, so the spec changes only in the `Problem` description. Shape defaults taken: below | ~500 |
| 2b | `AccessPolicy` rules (Q-1) | geometries and images, in `AccessPolicy`: own access first (a primary-key lookup), then reachability through a readable document version, for an image through the chain document version → geometry (`vc_geometry.imageRef`) → image; tests. No rule for a reaction's model: it comes with the dictionary if the dictionary is ever ported (§2.9). The `publicationEditors` role is not built here (Q-1, "Built": step 4b adds it if it checks the role through `AccessPolicy`). **Hard precondition for steps 3 and 5: met (2026-12-01).** The read-only prod index check (Q-1, "Built"; `docs/database-design-patterns.md` DDL log) ran and found all five indexes, so no DDL was needed. **Before step 3. Needs a pre-merge correctness review** (authorization), as #2315 had | ~400 |
| 3 | Sharing | **Built in #2366**; its pre-merge correctness review is done (plan §5.2): `org.vcell.restq.v2.documents` `DocumentAccessService` and one resource per type (BioModels, MathModels, Geometries, and the new **Images** tag); reads through `AccessPolicy` (`canReadBioModel`, `canReadMathModel`, `canReadGeometry`, `canReadImage`, `isAdmin`), never holding a pooled connection while it runs; the row and group read by `DocumentAccessRow` (vcell-server; bind parameters; not the process-wide group cache of `getGroupAccessFromGroupID`), never from cached VCML; the write is `DbDriver.groupReplace` in one transaction: names resolved and checked first (`DocumentAccessMapper.validateRequest`, `validateMembers`; the §2.4 codes are now `FieldError` constants), the current group kept when its rows equal the target set, otherwise `findGroupWithExactMembers` or a new group with RPC's columns and hash, then `UPDATE … SET privacy = ? WHERE id = ? AND versionFlag <> ? AND privacy = ? AND ownerRef = ?` (one row expected) and the delete of the version's cached VCML row; feature group `documents.access`. Defaults taken: see §7.2. Tests: `GroupReplaceSqlTest` (`Oracle_IT`, Oracle and PostgreSQL: exact-member reuse, an equal hash with other members, hidden members, the `UPDATE`'s conditions, every type, ids beyond int range, the reads), `DocumentAccessResourceTest` (PostgreSQL: access matrix of §2.5 for the four types and reach for geometries and images, every §2.4 code, 413, one unknown name changes nothing beside the RPC loop's partial edit, cached VCML deleted and rebuilt with the new access, group reuse, hidden members, the §5.2 sequence equal to RPC for the four types, `ETag`/`If-Match`, and the races: a change or a publish between the read and the write), `DocumentAccessApiTest` (generated client), `DocumentAccessMapperTest`. Planned: #1–#8, `DbDriver.groupReplace` and its PostgreSQL and `Oracle_IT` tests, the §5.2 equivalence test, access-matrix and error tests, regenerated spec and clients; feature group `documents.access`. Uses step 2b's geometry and image rules (#5–#8); their prod index precondition is met (2026-12-01). A risky area under plan §5.2 (in-place edit of saved document rows, `privacy`, and the cached VCML) | ~900 |
| 4a | Curation (v2) | **Built in #2351**; its pre-merge correctness review is done (plan §5.2): `org.vcell.restq.v2.documents` (`CurationStatusService`, one resource per document type under the new **BioModels** and **MathModels** tags), the owner and flag read from the version row by `DocumentCurationRow` (vcell-server; one bind-parameter lookup by key, `Oracle_IT` test `DocumentCurationRowSqlTest`), never from cached VCML; the archive goes through `DatabaseServerImpl.curate` with `CurateSpec.ARCHIVE`, unchanged, whose `UPDATE` of `versionFlag` and `DELETE` of the cached VCML row share one connection with auto-commit off and one commit (`DBTopLevel.curate0`); a concurrent archive that wins the race answers `200` (the state asked for is stored), a lost race to a curator's publish `409 curation-transition`; review fix: `DbDriver.curate`'s `UPDATE` is now a compare-and-set on the flag it read (`updateVersionFlagIfUnchanged`), so an archive never overwrites a concurrent publish (RPC shares it: only the lost race now fails, instead of overwriting; `docs/database-design-patterns.md`, "Cached VCML"); `CurationStatusMapper.validateRequest` for the body; feature group `documents.curation`. Tests: access matrix (§2.5), transition table (§2.7), cached VCML deleted and rebuilt with the new flag, equivalence with RPC `curate(ARCHIVE)`, a `publicationEditors` owner refused `published`, generated client. Negative controls (owner allowed `published`; cache delete skipped) fail the tests as they should. | ~350 |
| 4b | Tightened v1 publish (Q-2) | **Built in #2353**; its pre-merge correctness review is done (plan §5.2): `DbDriver.publishDirectly` takes the publication key (v1 from the path, v0 from its request attribute) and, in `DBTopLevel.publishDirectly`'s one transaction, refuses any key not linked to the publication, then any version not archived-or-published and public (one message naming each version and what it lacks; nothing written), then per version in key order runs `UPDATE … SET versionFlag = ? WHERE id = ? AND privacy = ? AND versionFlag IN (?, ?)` (one row expected, else thrown and all rolled back) and deletes the cached VCML row; no `privacy` write. v1 answers a refusal `409` (`ConflictWebException`, a default taken in place of §2.7's 500, see there; logged at INFO, no stack trace), a non-curator `403` and an unknown publication `404`; privacy is read as a long (group ids exceed int range); the RPC sharing calls' `UPDATE` now carries `AND versionFlag <> Published`, closing the owner side of the race (`SharingPublishRaceTest`); the `publishBioModels` description states the rule (spec and clients regenerated, Spectral 0 new, one baseline entry gone); webapp-ng's publication editor no longer says publishing makes models public and keeps the refusal on screen; the release-note text is in the PR (CHANGELOG is written at release cut). Tests: `PublishModelsTest` (PostgreSQL: happy paths, each refusal changes nothing, cache cleared or kept, the owner-makes-private race, v0's entry point) and `PublishDirectlySqlTest` (`Oracle_IT`, Oracle and PostgreSQL). Negative controls (no in-`UPDATE` precondition; no key-membership check; no cache delete) each fail tests. **Changes an existing v1 endpoint's behaviour** (and the legacy v0 publication resource's). Prod keeps the untightened v1 publish until the master-line release, and RPC owner-publish until RPC retires | ~300 |
| 5 | References and document geometries | **Built in #2357**; its pre-merge correctness review is done (plan §5.2): walk vs SQL decided for SQL (§2.8). `ReferencingDocumentsQuery` (vcell-server; recursive family on `versionPRef`, expanded keyset comparison, bind parameters, no write) and `DocumentGeometriesQuery`; `AccessPolicy.canReadFieldData` (owner and admins, style §10.3; #14); `org.vcell.restq.v2.documents` `ReferencingDocumentsService` (§2.8's paging rules) and `DocumentGeometriesService` (step 2's mappers; the stored child summary gives the order, the version's links the keys; no summary: from the links, by name, logged); resources under the new **Geometries** and **Field data** tags and the BioModels and MathModels tags; `ReferencingDocumentQueryMapper` (`limit` 1–500, default 100; the position `r1\|savedAt\|documentId\|applicationId` inside the sealed cursor); feature groups `documents.references` and `documents.geometries`. Review fixes (same PR): end of rows by the database's count (duplicated link rows), no connection held during access checks, a bounded scan with a sealed cursor (`CursorCodec`, `vcell.api.cursor.key`), `hasUnlinkedReferences` for the owner and admins only, wall-clock dates without `java.sql.Timestamp` (§2.8). Tests: `ReferencingDocumentsSqlTest` (`Oracle_IT`: equivalence with the walk, paging with 1–3 rows a page, a duplicated link row, a version saved in New York's daylight-saving gap, plans), `CursorCodecTest`, `AccessPolicySqlTest` (field-data rows), `ReferencingDocumentsResourceTest` (access matrix for #13–#16, unreadable rows counted per page, opaque cursors, a bounded scan with empty pages, a duplicated link row, paging where three and two applications share a `(savedAt, documentId)`, forged cursors, `limit` bounds, equivalence with RPC `findReferences` and `ModelGeometryOP`, `GET` deletes nothing, generated client), `ReferencingDocumentQueryMapperTest`. Negative controls (the application key dropped from the keyset; the access checks skipped; branch descendants dropped; the deduplicated count deciding the end; dates through `Timestamp`; unsealed cursors; an unbounded scan; `hasUnlinkedReferences` for every reader) each fail tests. #13 uses step 2b's geometry rule; its prod index precondition is met (2026-12-01) | ~700 |
| 7 | Desktop | **Built in #2377**; its pre-merge correctness review is done (plan §5.2) (ships to prod only with the server release that carries steps 3–5; as built: §4.1): facade switches, `replaceAccess`, flat reference lists with the RPC helper, capability checks, fallback rules (_the capability checks and fallback rules are superseded by plan D-25, 2026-12-02; removed in #2390_); the Publish menu explains the curator workflow, says to contact VCell support, and no longer sends B2 `PUBLISH` (§4.1); user help (`vcell-client/UserDocumentation/pages/DatabaseSources/VCellDatabase.md`) updated for the Publish menu; facade tests; debug-bridge check on dev | ~950 |

Step 6 (dictionary and reactions) and step 8 (B8/B10 stubs) of the proposal are withdrawn (§2.9, Q-5).

- **Step 2's shape defaults** (where §2.3 left a field open; review in steps 3 and 5, when the spec shows them):
  - **Members are sorted** by user name (case-insensitive, then exact, then id), so a response does not depend on the
    stored group's row order.
  - **`sharedWith` is `[]`, not null,** for the owner and administrators when the version is `private` or `public`;
    null means "not shown to you" (P4-4).
  - **A group whose members are all hidden** reads as `shared` with `sharedWith: []` to its owner; a replace keeps
    the hidden members (`DocumentAccessMapper.hiddenMembersOf`), and `shared` with no member at all, hidden ones
    included, stores `private` (§2.6 step 3).
  - **Wire to `GroupAccess`** needs every member's `userId` (the server resolves names first, §2.6 step 2) and,
    for `shared`, the group id the server found or created; the hash is `GroupAccess.calculateHash`, so the rows equal
    RPC's. Members with `private`/`public`, an unknown visibility, or a missing id are an `IllegalArgumentException`
    (the service answers `validation-failed` before it maps).
  - **`CurationState.UNKNOWN` maps back to no `VersionFlag`** (`IllegalArgumentException`): guessing could show a
    frozen version as editable. The retired flag value 2 reads as `current`, as `VersionFlag.fromInt` does. Which
    transitions a `PUT` may ask for is step 4a's rule, not the mapper's.
  - **References follow the desktop dialogs' walk** exactly, one rule for both: a BioModel application (or a
    MathModel's math description) is listed when it is of the queried type or links one directly. An application
    that reaches a geometry only through its math is not listed, as today (in stored models an application's math
    has the application's geometry, so §2.8's "math or geometry" gives the same rows). Rows are unique per
    (document, application); the field-data dialog's one-row-per-document table is a display choice, and v2 lists
    every application.
  - **Order** is `savedAt` descending, then document id descending, then application name; step 5's keyset cursor
    needs the application name too, since a BioModel version has a row per application. _Step 5 orders the server's
    list by §2.2's key instead: the last component is the application's **key**, descending (0 for a MathModel row),
    not its name, so the key is numeric on both engines. Only the order of one version's applications differs from
    the mapper's `NEWEST_FIRST`, which the RPC fallback still uses._
  - **`hasUnlinkedReferences`** from the RPC graph is today's dialog rule: true only when there is no row and
    something still uses the object (a dependant, or for field data the math description itself). Step 5 may compute
    it from its own query.
  - **`savedAt`** is the version date in UTC.
  - **Document geometries list spatial geometries only** (dimension 1 to 3), BioModel applications in the child
    summary's order; a compartmental MathModel gives an empty list, not one entry. The desktop maps an entry back to
    `ModelGeometryOPResults`; a missing application is an `ObjectNotFoundException`.
  - **The `validation-failed` codes of §2.4** (`unknown-user`, `owner-in-list`, …) are not yet `FieldError`
    constants; step 3 adds them with the endpoint that sends them.

- **Steps 3, 4a, 4b and 5 can merge in any order after steps 2 and 2b**; each server step adds its own feature
  group, so the desktop (step 7) switches each group as its server side exists. Step 4b has no feature group: it
  changes v1, and step 7's Publish menu does not depend on it.
- **Release.** Steps 3–7 reach prod together in the master-line release (plan §5.1, decision A of 2026-12-03), with the desktop
  switch in the same release as the server (rule 3). Curators are told about step 4b before that release.
- **Retiring the RPC handlers** of B2, B6, B19–B22 follows plan Phases 7–8 on telemetry; the dictionary's (B8–B10,
  B12, B13, B18) and the testing framework's (B5, B15–B17) stay until RPC retires (Phases 7–8), and then go without a
  v2 replacement, except `ModelGeometryOP` (#15/#16); the field-data orphan sweep goes with the B6 handler. Their
  tables and rows stay (§3).

### 7.1 Step 1 results and how to repeat them

_Built in step 1 (tests only, no production code). The test classes say what each check does._

- **§5.3 tests** (`vcell-rest/.../v2/documents/SharingCharacterizationTest.java`, `@QuarkusTest` on PostgreSQL,
  through `DatabaseServerImpl` as the RPC `db` handler calls it):
  - **Partly applied list: confirmed.** The dialog's loop with one unknown name adds the other names, and a later
    edit still runs its removals after an add failed. Step 3 adds the v2 side (nothing changes).
  - **Cached VCML after a sharing change: stale.** After B19 and after B22 the `vc_biomodelxml` row stays, and every
    reader, the new member included, is served the access of the save (private). `curate` deletes the row and the
    next read regenerates it with the current access and flag. So §2.6 step 5 is a fix for VCML readers, not only a
    precaution (access decisions never read the cached VCML: `docs/database-design-patterns.md`, "Cached VCML").
- **Read-only counts on dev** (`vcell-server/.../modeldb/DatabaseFamiliesDevCountsTest.java`): hidden group members
  and the versions that use them; versions shared with the support account (as a normal or a hidden member); cached
  VCML older than a sharing change ((a) a lower bound from key order, always; (b) each cached row's own `<Version>`
  compared with the version row, only with `VCELL_DEVDB_XMLCHECK=1`, because the database scans every cached CLOB);
  the curators' backlog. Gated exactly as `DevDatabaseCountsTest` (#2343): never in CI, `vcell_dev` only, one
  connection attempt, read-only transaction, `SELECT` only. Run by the lead architect on 2026-12-01 as `vcell_dev`
  against the shared Oracle schema, from master `07c1a0f69f`, without `VCELL_DEVDB_XMLCHECK` (so (b) was not run):

  | Count | Result on dev | Reading |
  |---|---|---|
  | 1. Hidden members | 0 `vc_group` rows hidden from the owner; 0 versions of any type shared with such a group | Hidden-member handling has no live cases. |
  | 2. Shared with `VCellSupport` | BioModels 449 (138 owners; all as a normal member; 0 published), MathModels 13 (11 owners), geometries 4 (1 owner), images 0 | |
  | 3a. Cached VCML older than its group | `vc_biomodelxml` 94,117 rows, 9,561 shared with a group, 995 with the group created after the row; `vc_mathmodelxml` 24,126, 5,269, 125 | At least 1,120 cached documents predate their sharing group, a lower bound. The cached VCML is not authoritative for permissions (`database-design-patterns.md`, "Cached VCML"). |
  | 4. Curators' backlog | 250 publications, 164 with a linked version, 22 not yet published, with 33 unpublished versions: BioModel current not public 1, BioModel current public 30, MathModel current public 1, MathModel archived not public 1 | None of the 33 is archived and public. Under step 4b none can be published until it is archived (32 are current) or made public (1 is archived but not public). Decided 2026-12-01 (lead architect): this is the intended workflow. The owner archives first (v2 curation, step 4a), then the curator publishes; the publish rule stays as built in step 4b. |

  ```
  VCELL_DEVDB_COUNTS=1 VCELL_DEVDB_URL=jdbc:oracle:thin:@//<host>:1521/<service> \
  VCELL_DEVDB_USER=vcell_dev VCELL_DEVDB_PASSWORD='<from the lead architect>' [VCELL_DEVDB_XMLCHECK=1] \
  mvn test -pl vcell-server -am -Dtest=DatabaseFamiliesDevCountsTest -Dsurefire.failIfNoSpecifiedTests=false
  ```
- **Telemetry: no new code.** The RPC line (`rpc call`, #2254; style §7.1) already carries `rpc.method`,
  `user.name` and `user_agent.name`/`.version`. Those fields are in the JSON body, while `message` is Loki
  structured metadata: select with `| message="rpc call"` (a line filter on the body misses lines) and parse with
  `| json` (dots become underscores). Phase 4's RPC methods by method and client version on dev (the `loki-query`
  skill sets up `logcli`; a query covers at most 30 days):

  ```
  logcli instant-query --now=<RFC3339Z> 'sum by (rpc_method, user_agent_name, user_agent_version)
    (count_over_time({namespace="dev", container="api"} | message="rpc call" | json
     | rpc_method=~"groupAddUser|groupRemoveUser|groupSetPrivate|groupSetPublic|curate|findReferences|doTestSuiteOP"
     [30d]))'
  ```

  Add `user_name` to the `by` list to tell the test account and admins from ordinary users on `doTestSuiteOP`; the
  line has no operation type, so `ModelGeometryOP` cannot be separated from the rest of B5. The curator path is the
  vcell-rest line: `{namespace="dev"} | message="http request" | json | http_route=~".*/publications/.*"`.
  **Read 2026-12-01:** dev has written the RPC line since 2026-11-28, 33 calls in all (`getPreferences`,
  `getSimulationStatus`, `getSpecialUsers`, from developers' 8.3.5–8.3.7 desktops). **None of the Phase 4 methods
  was called**, and no publication route was. Prod's release does not write the line yet, so the numbers that
  decide retiring the RPC handlers (Phases 7–8) start when it does.

### 7.2 Step 3 defaults (sharing)

_Taken while building step 3, where §2.4–§2.6 left a choice open. The lead architect may overturn any of them._

- **The final `UPDATE` always compares `privacy` with the value read**, not only when `If-Match` is sent
  (`docs/database-design-patterns.md`, "Cached VCML": an in-place edit is a compare-and-set on the value it read). The
  hidden members a shared replace keeps are those of the group read, so a write over a concurrent change could
  otherwise drop or invent one. When the compare fails: `If-Match` sent, `412`; no `If-Match`, the request reads the
  version again and retries (at most 3 attempts, then `412`), so without a precondition the last writer wins, as §2.6
  intends.
- **The owner restriction is a bind parameter** (`… AND ownerRef = ?`), the condition
  `DatabasePolicySQL.enforceOwnershipUpdate` writes with the owner's key inlined.
- **A replace that changes nothing writes nothing**: the same visibility, or for `shared` a member set equal to the
  current group's rows (hidden members included), answers `200` without an `UPDATE`, and the cached VCML row stays.
  Every replace, changing or not, first takes the version's row lock in its transaction with a locking read
  (`DocumentAccessRow.readForUpdate`: `FOR UPDATE` on Oracle, `FOR NO KEY UPDATE` on PostgreSQL), which waits for
  any writer of the row, and confirms the
  row is still what was read: a version deleted meanwhile is `404`; one whose `privacy` or curation state changed
  meanwhile is handled as a lost compare-and-set (`409` if published, `412` with `If-Match`, otherwise read again and
  retried), so a `200` never shows another writer's setting as this request's result. The guarded `UPDATE` keeps its
  own conditions (not published, `privacy` as read, the owner's row) as a second line, tested in `GroupReplaceSqlTest`.
- **The wait for the version row's lock is bounded, by the database.** The locking read waits at most
  `vcell.api.sharing.lock-timeout-seconds` (default 10; checked at start-up, at least 1) for the version row's lock
  another writer holds: `FOR UPDATE WAIT n` on Oracle (ORA-30006), `lock_timeout` set for the transaction on
  PostgreSQL (SQLState `55P03`, which then also limits every later statement of the transaction). Past it, nothing is
  written and the answer is `503 service-unavailable` with `Retry-After` (a lock held elsewhere is transient).
  `DbDriver.isLockTimeout` recognizes both (`GroupReplaceSqlTest`). The limit is on the version row's lock only: on
  Oracle the cached VCML delete can still wait briefly for a cached VCML row that a concurrent cache writer holds.
  A JDBC query timeout (`setQueryTimeout`) was tried first and dropped: against the Oracle test container it did not
  end a statement waiting for a row lock (the test hung until killed), so the limit is set where the wait happens.
- **PostgreSQL locks the row `FOR NO KEY UPDATE`, not `FOR UPDATE`** (second review of #2366). Inserting a child row
  (a cached VCML row of the version in `vc_biomodelxml`, a new version whose `versionPRef` is this one) takes `FOR KEY
  SHARE` on the version's row, which `FOR UPDATE` conflicts with: a concurrent cache write could deadlock with a
  replace, and an owner's save could hold a replace into a false `503`. `FOR NO KEY UPDATE` still excludes every
  other writer of the row (`aConcurrentCachedVcmlInsertDoesNotBlockTheReplace`, and `GroupReplaceSqlTest` on both
  engines). As a safety net, a deadlock the database breaks (PostgreSQL `40P01`, Oracle ORA-00060;
  `DbDriver.isDeadlock`) is also answered `503` with `Retry-After`, nothing written.
- **Groups v2 writes are the groups RPC writes.** The equivalence test also runs v2 first: RPC, reaching the same
  member set one user at a time, reuses the group v2 wrote, and RPC's reader `DbDriver.getGroupAccessFromGroupID`
  (which checks each group's stored hash against its rows) builds it. `GroupReplaceSqlTest` checks every stored hash
  against `GroupAccess.calculateHash` computed in the test, not with v2's own helper.
- **`public` and `private` drop hidden members**, as RPC's `groupSetPublic` and `groupSetPrivate` do and as step 2's
  mapper documents (`DocumentAccessMapper.toGroupAccess`); only a `shared` replace keeps them (§2.6 step 3, P4-3). A
  `private` that kept them would read back as `shared` to the owner. Dev has no hidden members (§7.1, count 1).
- **Geometries and images have no cached VCML row of their own**, so a change of their access deletes nothing. The
  cached VCML of the documents that embed them is not cleared: §2.6 step 6 names the version's own row, and the
  cached VCML is not authoritative for access.
- **Order of the checks**: the path id and the body's shape first (`400`, `413`), then readability (`404`), owner
  (`403`), published (`409`) and `If-Match` (`412`) on the row read, then the names (`400`, in the write's
  transaction, before anything is written).
- **`ETag`**: a strong tag, the first 16 bytes of SHA-256, in hex: of `key|privacy|versionFlag` for the owner and
  administrators, of `key|visibility|versionFlag` for any other reader (§2.5). `If-Match` follows RFC 9110: `*`
  matches any existing version, a list matches if any entry does, a weak tag never matches.
- **Weak tags through the ingress: not an issue on dev (checked 2026-12-01, read-only).** nginx turns a strong `ETag`
  weak when it compresses a response. Dev's ingress-nginx controller ConfigMap (`kube-system/rke2-ingress-nginx-controller`)
  does not set `use-gzip`, which defaults to off, and no annotation on dev's ingress mentions gzip; a 166 KB
  `application/json` response (`GET /api/v1/publications`) requested with `Accept-Encoding: gzip` came back with no
  `Content-Encoding`. So `If-Match` keeps strict comparison. If compression is ever turned on, accepting `W/"x"` as
  matching `"x"` here would be safe (the tag is computed from row state, not from the bytes sent), as a documented
  deviation from RFC 9110.
- **Prod too (checked 2026-12-10, read-only; lead architect, contract defaults CD-65: strict `If-Match` kept).**
  Neither the `rke2-ingress-nginx-controller` ConfigMap nor any prod, stage or dev Ingress turns on gzip or brotli,
  so ingress-nginx's default (gzip off) applies and strong tags reach clients strong. Any future ingress compression
  must be re-checked against the strong `ETag`s (style §9.2's rule, CD-54) before it is turned on.
- **`unknown-user` names the entries it refuses** (`sharedWith[i].userName` and the name in the message): the same
  information RPC's `groupAddUser` gives, one name at a time, to the owner who sent the names.
- **A concurrent reader can put back a cached VCML row with the earlier access.** A reader that loaded the version
  before the change commits, and writes the missing cache row after the change's delete, stores the VCML of the
  earlier access. This is acceptable because the cached VCML is not authoritative for access (§2.6 step 6;
  `docs/database-design-patterns.md`, "Cached VCML"), and `DbDriver.curate` has the same window.
- **Members are read with their names straight from `vc_group` and `vc_userinfo`** (`DocumentAccessRow.access`,
  bind parameter), not through `DbDriver.getGroupAccessFromGroupID`, which loads every group into a process-wide
  cache. A group with no rows, or whose stored hash does not match its rows, is a `500`, as RPC's reader refuses it.
- **The publication editor column of §2.5** is tested by making `vcellNagios` a publication editor for one test: it
  reads and is refused as any other user. The role is not consulted by these endpoints.
- **An access change flushes every reach decision on the pod** (review round 8). After a replace that changes the
  access, `AccessPolicy.accessChanged` forgets, on the pod that made it, the version's own decisions and every
  cached results, geometry and image decision of every caller, since which of them reach through the version is not
  known locally. A burst of real changes therefore makes the pod re-run those queries. The rate limits of D-20 (plan
  §D-20) must cover `PUT …/access` (#2, #4, #6, #8) for this reason, as well as for the writes themselves.
