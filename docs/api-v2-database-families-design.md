# API v2 Phase 4: database families (design)

Status: **proposed** 2026-11-30 (PR #2314). Nothing here is built. It designs plan Phase 4
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5): the database calls the desktop still makes
over `/api/v0/rpc` (inventory [`api-v0-rpc-inventory.md`](api-v0-rpc-inventory.md) §3.2: B2, B5, B6, B8–B10, B12,
B13, B15–B22), under the rules of [`api-style-guide.md`](api-style-guide.md), following the pilot's patterns
(`org.vcell.restq.v2`, `vcell-api-dto`, `vcell-api-mapping`, the fallback in `LocalUserMetaDbServerMessaging`) and
the structure of the Phase 5 design ([`api-v2-run-control-design.md`](api-v2-run-control-design.md)) and the open
Phase 3 design (`docs/api-v2-dataset-metadata-design.md`, PR #2279).

It covers the plan's §4 groups **Document sharing** (B19–B22), **Curation** (B2), **References** (B6),
**Species and reaction dictionary** (B8–B10, B12, B13, B18), **Simulation document** (B15) and **Testing framework**
(B5, B16, B17, decided by D-21). §6 lists every decision with a recommended default, and the questions for the lead
architect.

Line numbers are from `master` at `950d3d0b8e`. Where a behaviour was read from code and not run, the text says so.

**In short.** Every Phase 4 endpoint is in the **core** area (D-22): small database-bound requests over
`DatabaseServerImpl`, which vcell-rest already embeds. **No DDL** and **no sched change** is needed. Reading the
callers changed the work list: two of the inventory's "live" dictionary methods (B8, B10) have no caller in the
current desktop, `getSimulationXML` (B15) is used only by the testing framework, and one user-facing operation
(picking the geometry of another model) travels inside the testing-framework call `doTestSuiteOP` (B5). So Phase 4
proposes **21 operations in six groups** (§2), leaves the testing framework out (D-21), recommends leaving B8, B10
and B15 out too (scope decisions for the lead architect, §6.2 Q-4, Q-5), and builds on the `AccessPolicy` (#2315).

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
  edited**: a change computes the hash of the new member set and reuses any group with that hash, or inserts a new
  group (`DbDriver.java:1936-2014`, `:2083-2154`), then points the document's `privacy` at it.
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
  (`Xmlproducer.java:255`). The sharing calls of §1.1 change `privacy` without clearing it (read from code; whether a
  later read serves the stale access is checked in §7 step 1).
- **Desktop:** `ClientRequestManager.curateDocument` (`:2356-2405`; menus `ListedModelActions.java:117-120`,
  `DatabaseWindowManager.java:268, 964`) refuses if the version is open, warns that it cannot be undone, and calls
  CDM:283-302, which replaces the cached info.
- **The other publish path.** v1 `PUT /api/v1/publications/{id}/publish`
  (`vcell-rest/.../handlers/PublicationResource.java:117-153`) → `DbDriver.publishDirectly` (`DbDriver.java:78-106`):
  a `publicationEditors` user sets the listed BioModels and MathModels public **and** published in one step, for any
  owner, without the archived precondition and without clearing the VCML cache. The two paths implement two
  different rules for the same flag.

### 1.3 References (B6)

`findReferences(ReferenceQuerySpec)`: DSI:290 → DBT:453-515.

- The spec names a versionable (the desktop sends only **Geometry**) or an **external data identifier** (field
  data). For field data the server finds the math descriptions that use it (DBT:686-700) and walks each one.
- `getAllReferences` builds a `VersionableFamily`: the target and every dependant (math descriptions,
  applications, BioModels, MathModels) with the relationships between them. If any top-level dependant is not
  readable by the caller, the whole call fails with "References Not Accessible" (DBT:482-493).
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

### 1.4 Species and reaction dictionary (B8–B10, B12, B13, B18)

The dictionary is reference data (compounds, enzymes, proteins and their aliases, from KEGG and Swiss-Prot) in
`vc_dbcompound`, `vc_dbenzyme`, `vc_dbprotein` and alias tables; a **binding** (`vc_dbspecies`) links a dictionary
entry to model species that use it.

| # | Server | What it does | Desktop caller |
|---|---|---|---|
| B9 `getDatabaseSpecies(like, isBound, type, restrict, rowLimit, onlyUser)` | DSI:497 → `DictionaryDbDriver.getDatabaseSpecies` (`DictionaryDbDriver.java:301-580`) | Two operations behind one signature: (a) a **dictionary search** of one entry type over the fields in `restrict` (a bitmask), optionally only entries with a binding (`isBound`) or only entries bound in the caller's own models (`onlyUser`, `:518-523`); at most `rowLimit` alias rows; (b) when `type` is `speciesMatchSearch`, a **document search**: the ids of BioModels whose species names match all of several patterns (`:303-350`) | (a) `SpeciesQueryPanel.java:62` (`rowLimit` 200, flags from the dialog, `:1680-1721`), opened from the reaction wizard (`DBReactionWizardPanel.java:3327`); (b) `DatabaseSearchPanel.java:167-197`, the species-name box that filters the BioModel list (`VCDocumentDbTreePanel.java:478-480`) |
| B18 `getUserReactionDescriptions(ReactionQuerySpec)` | DSI:854 → `DictionaryDbDriver.java:886-897` → `ReactStepTable.getSQLUserReactionListQuery` (`ReactStepTable.java:324-541`) | Reactions in BioModels **the caller can read** (owner, shared, public: `enforceOwnershipSelect(…, true)`, `:536`) whose participants match name patterns by role, or dictionary entries; one `ReactionDescription` per reaction and BioModel; no row limit | `DBReactionWizardPanel.searchUserReactions` (`:2873-2900`) |
| B13 `getReactionStepInfos(KeyValue[])` | DSI:711 → `DictionaryDbDriver.java:853-880` → `ReactStepTable.java:252-310` | Owner, BioModel name and date, reaction name, structure type of given reactions, limited to readable BioModels | `DBReactionWizardPanel.java:544` (CDM `getUserReactionStepInfos`, :1265-1272), after B18, for the reactions behind one list entry |
| B12 `getReactionStepAsModel(key)` | DSI:691 → DBT:893 → `ReactStepDbDriver.getReactionStepAsModel` (`ReactStepDbDriver.java:206-225`) | Returns the **whole physiology (`Model`) that contains the reaction**, as VCML | `DBReactionWizardPanel.java:2641`; the wizard extracts the one reaction and rebinds it |
| B8 `getBoundSpecies(DBFormalSpecies)` | DSI:479 → `DictionaryDbDriver.java:127-175` | Get-or-**create** a binding row | **none**: CDM:804 has no caller |
| B10 `getDictionaryReactions(ReactionQuerySpec)` | DSI:525 → `DictionaryDbDriver.java:625-639` | Search of the dictionary's own reaction table | **none**: the only call is commented out (`DBReactionWizardPanel.java:2841`) |

**Corrections to the inventory:** B8 and B10 are not live in the current desktop (the inventory lists callers for
both). Whether older installed clients call them is a telemetry question (§7 step 1).

### 1.5 Simulation document (B15)

`getSimulationXML(key)`: DSI:790 → DBT:923 → `SimulationDbDriver.getSimulationSQL` (`:144-175`). Its only desktop
caller is `CDM.getSimulation(SimulationInfo)` (CDM:1174-1206), which is called only by the testing framework
(`TestingFrameworkWindowManager.java:600-601, 1309, 1409, 3022`); `HybridSolverTester` (vcell-core, a test harness)
is the other user. **Correction to the inventory**, which describes it as loading a simulation "from the job list":
it is testing-framework only.

### 1.6 Testing framework (B5, B16, B17) and the geometry lookup inside B5

D-21 (decided 2026-11-28) leaves the testing framework out: dropped if prod telemetry shows no calls for 30 days,
otherwise an admin-only endpoint later.

- `doTestSuiteOP(TestSuiteOP)` (DSI:270 → DBT:413-445) is limited to the VCell test account and database admins
  (`DBTopLevel.mayRunTestSuiteOP`, DBT:390-411; `docs/database-design-patterns.md`, "Administrative operations")
  **except** `ModelGeometryOP`.
- **`ModelGeometryOP` is not a testing-framework operation.** It returns the geometry key of a BioModel application
  or a MathModel (`DbDriver.java:3319-3361`). Its only callers are
  `ClientRequestManager.getGeometryFromDocumentSelection` (`:1116-1180`), used when a user creates or replaces a
  geometry by picking an existing model's (`:219`). Ordinary users make this call.
- **Consequence for D-21's telemetry rule.** The RPC log line records the method name only (`rpc.method`,
  `vcell-api/.../rpc/RpcCallTelemetry.java:67-86`), so "no `doTestSuiteOP` calls for 30 days" can never hold while
  users pick geometries. The test needs `user.name` (test account and admins only), or the geometry lookup moved
  first (§2.5).

### 1.7 What vcell-rest has today

- `DatabaseServerImpl` is constructed in-process with the Agroal connection factory (e.g.
  `vcell-rest/.../v2/users/PreferencesService.java:18-21`), so every Phase 4 call is reachable without messaging.
- `Callers.requireLinkedUser` (`vcell-rest/.../v2/auth/Callers.java:29-48`) returns the linked `User`, without
  database claims. `DbDriver.curate` checks `SpecialUser` claims (§1.2), so the v2 service must build the caller's
  claims **from the database** (style §10.7), never from the token.
- **`AccessPolicy` exists** (`vcell-server/.../org/vcell/access/AccessPolicy.java`, #2315; style §10.2). It has
  `canReadBioModel` and `canReadMathModel` (owner, `GroupAccess`, public; no support rule, §1.1), `canReadResults`
  (reachability, style §10.4) and `isAdmin` (the database `admins` claim). It has no rule yet for geometries and
  images, for a reaction's model, or for the `publicationEditors` role, which Phase 4 also needs (§6.2 Q-1).
- The v1 summary endpoints the desktop already uses (`GET /api/v1/bioModel/{id}/summary` and the MathModel,
  geometry and image equivalents; LUMDSM:271, :421, :643) map to `VersionInfo` in `DtoModelTransforms`.

---

## 2. Proposed v2 resources

All paths are in the **core** area (`/api/v2/…`). DTOs go in two new sub-packages, `org.vcell.api.dto.documents`
and `org.vcell.api.dto.dictionary`; mappers in `org.vcell.api.mapping.documents` and `.dictionary`.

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
| 17 | `GET /api/v2/dictionary/compounds` | `listDictionaryCompounds` | `200` `DictionaryCompoundPage` | B9 (a) |
| 18 | `GET /api/v2/dictionary/enzymes` | `listDictionaryEnzymes` | `200` `DictionaryEnzymePage` | B9 (a) |
| 19 | `GET /api/v2/dictionary/proteins` | `listDictionaryProteins` | `200` `DictionaryProteinPage` | B9 (a) |
| 20 | `GET /api/v2/reactions` | `listModelReactions` | `200` `ModelReactionPage` | B18, B13 |
| 21 | `GET /api/v2/reactions/{reactionId}/model` | `getModelReactionModelVcml` | `200` VCML (`Model` element) | B12 |

Twenty-one operations on 15 paths. Not ported: the testing framework (D-21); B8, B10 (no live caller) and B15, if
the lead architect agrees (§6.2 Q-4, Q-5); and the document search of B9 (b), which waits for the v2 BioModel list
(P4-18).

Notes:

- **Sharing is one replacing `PUT` of the whole access setting** (style §1.1 names exactly this:
  "sharing changes an **access setting** (`PUT /biomodels/{id}/access`)"). The desktop already edits the whole list
  in one dialog; v2 applies it in **one transaction** instead of N, so a failed name no longer leaves a partly
  applied list (P4-1).
- **Curation is a state, not an action**: `PUT …/curation-status` with the target state. Transitions only go
  forward (`current` → `archived` → `published`); repeating the current state answers `200` unchanged, so the `PUT`
  stays repeatable (style §1.1). No named action is needed (P4-7).
- **References** are a flat, paginated list of the document versions that use the object, the shape both desktop
  dialogs build today from the family graph (§1.3). No write happens on this `GET` (P4-10).
- **#15/#16 are bounded lists of one document's own links** (one entry per spatial application; one for a
  MathModel), like `Preferences`; they are not paginated collections.
- **Dictionary entries are three resources**, because compounds, enzymes and proteins have different fields; one
  endpoint with a `type` parameter would change the response shape with a parameter (style §1.3).
- **One reaction collection serves B18 and B13**: B13's "infos for these reaction ids" is the same collection
  filtered by repeated `id` parameters (style §1.2), and every item already carries B13's fields (BioModel name,
  owner, date, structure type), so the desktop's second call can be answered without it (P4-16).
- **#21 is VCML** (D-8 is open; the media type follows whatever D-8 decides for model documents, `application/xml`
  until then).
- **Tags** (style §5.1): sharing and curation operations go under their document's tag (BioModels, MathModels,
  Geometries, Images); #13 under Geometries, #14 under Field data, #15/#16 under their document's tag; #17–#21
  under a new tag **Dictionary**, placed after Field data (P4-20).

### 2.2 Query parameters

| Endpoint | Parameters |
|---|---|
| #13, #14 | `limit` (default 100, max 500), `cursor` |
| #17 compounds | `q` (pattern, required; `*` and `?` wildcards, case-insensitive), `field` (repeated: `name`, `kegg-id`, `cas-id`, `formula`; default all), `scope` (`dictionary` default, `bound`, `mine`), `limit` (default 200, max 1000), `cursor` |
| #18 enzymes | as #17, `field`: `name`, `ec-number`, `cas-id`, `reaction`, `systematic-name` |
| #19 proteins | as #17, `field`: `name`, `accession`, `swiss-prot-id`, `organism`, `keyword`, `description` |
| #20 reactions | `id` (repeated, max 200; exclusive with the search parameters), `participantName`, `reactantName`, `productName`, `catalystName`, `participantDictionaryId`, `reactantDictionaryId`, `productDictionaryId`, `catalystDictionaryId`, `kind` (`reaction`, `flux`), `limit` (default 200, max 1000), `cursor` |

- `scope` filters which entries are returned, with one response shape (style §1.3 allows filters, not modes):
  `dictionary` is every entry, `bound` only entries bound to a species in some model, `mine` only entries bound in
  the caller's own models (today's `isBound` and `onlyUser`).
- Patterns are mapped to SQL `LIKE` with escaping on the server; callers never send SQL wildcards. A pattern
  shorter than 2 characters (wildcards excluded) is `400 validation-failed`, code `pattern-too-short`, so a search
  cannot ask for the whole table.
- **Keyset paging** (style §1.2): dictionary entries by entry id (today's query is already ordered by id so that
  alias rows group, `DictionaryDbDriver.java:533-542`), reactions by `(reactionId, bioModelId)`, references by
  `(savedAt, documentId)`, newest first.
- `limit` 200 for the dictionary matches today's `rowLimit` (`SpeciesQueryPanel.java:59`), but counts entries, not
  alias rows, so the "last entry may be missing aliases" truncation (`:66-80`) goes away.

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
        boolean hasUnlinkedReferences,  // references from rows no document links any more (§1.3)
        Integer unreadableCount)        // referencing versions the caller cannot read; owner and admins only, else null

record DocumentGeometry(String applicationName /* null for a MathModel */, String geometryId,
        String geometryName, int dimension)
record DocumentGeometries(List<DocumentGeometry> geometries)

// org.vcell.api.dto.dictionary
record DictionaryCompound(String compoundId, List<String> names /* preferred first */, String keggId,
        String casId, String formula, Double molecularWeight, String bindingId /* null when unbound */)
record DictionaryEnzyme(String enzymeId, List<String> names, String ecNumber, String casId, String reaction,
        String systematicName, String bindingId)
record DictionaryProtein(String proteinId, List<String> names, String accession, String swissProtId,
        String organism, String keywords, String description, Double molecularWeight, String bindingId)
record DictionaryCompoundPage(List<DictionaryCompound> items, String nextCursor)
record DictionaryEnzymePage(List<DictionaryEnzyme> items, String nextCursor)
record DictionaryProteinPage(List<DictionaryProtein> items, String nextCursor)

enum ReactionKind { SIMPLE_REVERSIBLE, SIMPLE_IRREVERSIBLE, FLUX_REVERSIBLE, FLUX_IRREVERSIBLE, UNKNOWN }
enum ParticipantRole { REACTANT, PRODUCT, CATALYST, FLUX, UNKNOWN }
record ReactionParticipant(ParticipantRole role, int stoichiometry, String speciesContextName,
        String speciesName, String dictionaryId /* null when not bound */)
record ModelReaction(String reactionId, String name, ReactionKind kind, String structureId,
        String structureType,           // feature, membrane, contour (as stored)
        List<ReactionParticipant> participants,
        String bioModelId, String bioModelName, String ownerName, OffsetDateTime savedAt)
record ModelReactionPage(List<ModelReaction> items, String nextCursor)
```

- Enum wire values are lowercase kebab-case (`simple-reversible`); every DTO enum has `UNKNOWN`, never sent (style
  §2.2 rule 1).
- **No group ids, hashes or hidden members on the wire.** Groups are a storage detail shared between documents
  (§1.1); hidden members are hidden from the owner by definition, and no current caller creates them (P4-3).
- `DocumentAccess` is the record for both `GET` and `PUT` (style §1.3). In a request, `sharedWith[].userName`
  identifies the user (the desktop's ACL editor works in names); `userId`, if sent, must match. The response fills
  both.
- `molecularWeight` is a number in JSON; the dictionary never stores non-finite values, so `Double` (not `Float64`)
  is enough.
- The exact field lists of the three dictionary records follow `CompoundInfo`, `EnzymeInfo` and `ProteinInfo`
  (vcell-core `cbit.vcell.dictionary`) and are fixed in build step 2 with the mapper round trips.

### 2.4 Status codes and problem types

New catalogue entries (`org.vcell.api.dto.problem.ProblemType`; additive, style §9.3):

| Slug | Status | When |
|---|---|---|
| `document-published` | 409 | `PUT …/access` on a published document: published documents stay public (§1.1 `permissionInit`) |
| `curation-transition` | 409 | `PUT …/curation-status` asks for a backward step, or for `published` when the version is not archived and public. `detail` names what is missing |

Existing types used:

- `validation-failed` 400, with `errors[]` per field and these codes:
  - access: `unknown-user` (a name with no VCell account; the whole `PUT` is refused and nothing changes),
    `owner-in-list`, `duplicate-user`, `user-id-mismatch`, `members-not-allowed` (members given with `private` or
    `public`), `members-required` (`shared` with none);
  - queries: `pattern-too-short`, `invalid-cursor`, `invalid-id` (an `id` or path id that is not a key),
    `conflicting-parameters` (`id` with search parameters on #20), out-of-range `limit`.
- `not-authenticated` 401; `account-not-linked` 403.
- `forbidden` 403: the caller can read the document but may not change its access or curation state (§2.5).
- `not-found` 404: no such object, or not readable by the caller (style §10.3).
- `request-too-large` 413: more than 100 `sharedWith` entries; more than 200 `id` parameters on #20.
- `precondition-failed`: **not in the catalogue yet**; `412` for a stale `If-Match` on `PUT …/access` (P4-5). Added
  as a catalogue entry with build step 2 (style §9.2 already lists `412`).
- `internal-error` 500.

`503` is not used (the pilot's rule: no `503` until a failure can be told to be transient). A shared-row race with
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
| 10, 12 replace curation | 401 | 403 | **200** to `archived`; to `published` only with the `publicationEditors` claim, else 403 | 403 | 403 | 404 | 403 | 403 |
| 13 geometry references | 401 | 403 | **200**, readable items + `unreadableCount` | 200, readable items | 200, readable items | 404 | 200, all items | as other user |
| 14 field-data references | 401 | 403 | **200** | 404 | — | 404 | 200 | 404 |
| 15, 16 document geometries | 200 if public | as anonymous | **200** | 200 | 200 | 404 | 200 | 200 |
| 17–19 dictionary | 401 | 403 | 200 (`scope=mine`: the caller's own bindings) | — | — | — | 200 | 200 |
| 20 reactions | 401 | 403 | 200, reactions in BioModel versions the caller can read | | | | 200, as any user (no extra rows) | 200, as any user |
| 21 reaction's model | 401 | 403 | **200** | 200 | 200 | 404 | 200 | as other user |

- **Changing access or curation is the owner's alone** (style §10.3 "Change: owner only"), as today. An admin
  reads, never changes (P4-24); emergency changes stay with the admin CLI (§1.1).
- **Publish keeps today's rule** (owner, `publicationEditors` claim, archived, public; P4-8). The curator path for
  other owners' models remains v1's publications publish, which gets its v2 equivalent when the publications area
  is worked on (style §6.2). Q-2 asks whether the owner path should stay.
- **Readers see whether a document is shared, not with whom** (P4-4). v1 summaries still list members until v1
  retires; v1 may be tightened during the transition (style §6.2) if the lead architect wants it earlier.
- **#13 for non-owners** lists only readable versions; `unreadableCount` is given only to the owner (who needs it
  to know why a delete is refused) and admins.
- **#14 is owner-only**, like field data itself (#2279 DM-17: field data has no sharing in storage).
- **#20 and #21 follow the documents.** A reaction is visible when a BioModel version the caller can read contains
  its physiology; #21 checks the same before returning the model (style §10.4, "any other inner object exposed
  later"). B12's reply is the physiology of that BioModel version, which the caller could open anyway.
- **Dictionary and reaction searches need a login** in Phase 4 (P4-21). They are `LIKE` searches over large
  tables; anonymous access waits for D-20's cost limits, as #2279 DM-22 does for data reads.

### 2.6 Sharing: semantics of `PUT …/access`

One transaction (build step 3 adds `DbDriver.groupReplace`, beside the existing group methods):

1. Load the version (key, owner, `privacy`, `versionFlag`); 404 if missing or not readable; 403 if not the owner;
   409 `document-published` if published.
2. Resolve every `sharedWith[].userName` to a user; refuse the request with `400` if any is unknown, the owner,
   duplicated, or (with `userId`) mismatched. Nothing is written.
3. Compute the target: `public` → `privacy = 0`; `private` → `1`; `shared` → the member set = the requested names
   **plus the existing hidden members**, unchanged (P4-3). If the set is empty after that (only possible with no
   hidden members), it is `private`.
4. Find a group with the member set's hash (`GroupAccess.calculateHash`, the same function as today) or insert a new
   one exactly as `groupAddUser` does (same columns, same hash, same hidden flags), then update the version's
   `privacy` with `enforceOwnershipUpdate`.
5. Delete the version's stored VCML cache row, as `curate` does (§1.2), so a later read does not serve the old access
   (subject to §7 step 1's check).
6. Answer `200` with the new `DocumentAccess` and an `ETag` (P4-5).

- **No new row formats.** Group rows, hashes and `privacy` values are the ones prod's release writes and reads
  (`docs/database-design-patterns.md`, "Shared database" rule 2); the equivalence test in §5.2 compares them.
- **Optimistic concurrency.** `ETag` is an opaque hash of (version key, `privacy`, `versionFlag`). `If-Match` is
  optional; when sent and stale, `412`. The desktop sends it (it read the access when it opened the dialog), so two
  editors cannot silently overwrite each other.
- **Only the requested version changes.** Every saved version of a document has its own `privacy` (as today);
  sharing version 7 does not share version 6.

### 2.7 Curation: semantics of `PUT …/curation-status`

| Current | Requested | Result |
|---|---|---|
| any | the same | `200`, unchanged |
| `current` | `archived` | `200`; `versionFlag = Archived`; VCML cache row deleted |
| `archived`, public | `published` | needs the `publicationEditors` claim (403 otherwise); `200`; `versionFlag = Published`; cache row deleted |
| `archived`, not public | `published` | `409 curation-transition` ("make it public first") |
| `current` | `published` | `409 curation-transition` ("archive it first") |
| `archived` or `published` | an earlier state | `409 curation-transition` ("only an administrator can undo curation", as the desktop's warning says, `ClientRequestManager.java:2371-2373`) |

Implemented by calling `DatabaseServerImpl.curate` with a `SpecialUser` built from the database claims (§1.7), so
the rule stays in one place (`DbDriver.curate`) for RPC and v2.

### 2.8 References: what #13 and #14 compute

- Same graph walk as today (`DBTopLevel.getAllReferences`), flattened on the server to the rows the dialogs show:
  for each BioModel version, each application whose math or geometry uses the object; for each MathModel version,
  one row.
- **Unreadable versions are filtered, not fatal** (today the whole call fails, DBT:482-493); counted in
  `unreadableCount` for the owner.
- `hasUnlinkedReferences` is today's "internal database references from previously linked models"
  (`DatabaseWindowManager.java:658-662`): rows that use the object but are no longer linked from any document, which
  block deletion until the daily cleanup removes them.
- **No orphan sweep on `GET`** (P4-10). #14 reports such rows through `hasUnlinkedReferences`; the sweep stays in the
  RPC handler for released clients and in the daily cleanup.

---

## 3. Shared database and backend

- **No DDL.** Every table exists; v2 writes the same rows as RPC (§2.6). If §7 step 1's measurement of the reaction
  and dictionary searches shows that an index is needed, it is proposed separately under "Shared database" rule 4
  (lead architect's OK, Oracle rehearsal), not assumed here.
- **No sched change, no messaging.** All calls are in-process database work in core pods.
- **Writes.** Sharing (#2, 4, 6, 8) and curation (#10, 12) are the only writes; both are audited (style §7.5) with
  the per-request log line plus an `INFO` line naming the document, the old and new state, and the caller.
- **Statement style.** New SQL (the group replace, the flattened reference query, keyset paging) uses bind
  parameters; existing statements are reused as they are.

---

## 4. Migration

### 4.1 Desktop (D-24)

**Facade.** `LocalUserMetaDbServerMessaging` (vcell-apiclient) switches the methods below to v2, keeping the RPC
call as fallback until Phase 6.

**Capability check (D-16, decided 2026-11-30; manifest pending table).** Once per session the desktop reads
`GET /api/v2/capabilities` (#2297) and uses v2 for a group only if its feature group is listed:

| Feature group | Endpoints | Added by build step |
|---|---|---|
| `documents.access` | #1–#8 | 3 |
| `documents.curation` | #9–#12 | 4 |
| `documents.references` | #13, #14 | 5 |
| `documents.geometries` | #15, #16 | 5 |
| `dictionary.species` | #17–#19 | 6 |
| `dictionary.reactions` | #20, #21 | 6 |

A missing endpoint, or a group not listed, means RPC for that group for the session. An unknown v2 path answers
`404`, the same as "no such document" (Phase 5 §4.1), so the facade never infers a missing endpoint from a `404`.

**Rules per call.**

- **Reads** (#1, 9, 13–21) fall back to RPC per call on a transport failure or `5xx`. A `404` or `403` is final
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
| `curate` (B2) | `PUT …/curation-status`; then the v1 summary re-read |
| `findReferences` (B6) for a geometry or field data | #13 or #14 (all pages). Both dialogs move from walking a `VersionableFamily` to a flat list; one helper builds the same flat list from the RPC graph for the fallback |
| `ModelGeometryOP` (B5) in `getGeometryFromDocumentSelection` | #15 or #16; the desktop already has the application names and dimensions from the child summary, and matches the chosen application in the response |
| `getDatabaseSpecies` (B9 a) | #17–#19 by type; `restrict` bits → `field` values; `isBound`/`onlyUser` → `scope`; the facade maps entries to `DBFormalSpecies`/`DBSpecies` |
| `getDatabaseSpecies` (B9 b), the species-name document search | stays on RPC until the v2 BioModel list exists (P4-18) |
| `getUserReactionDescriptions` (B18) | #20 with the search parameters; mapped to `ReactionDescription[]` |
| `getUserReactionStepInfos` (B13) | #20 with `id=…`; mapped to `ReactionStepInfo[]` |
| `getReactionStepAsModel` (B12) | #21; the VCML is parsed as today (CDM:1127-1140) |
| B8, B10, B15, B16, B17, B5 except `ModelGeometryOP` | unchanged (RPC) |

**Guests.** A desktop guest calls v2 without a token. #1, #9, #15, #16 answer public documents; the others answer
`401`, and the guest stays on RPC for them, which refuses them too (none is in the guest allowlist).

**Compatibility.** A new desktop against an older server (prod lags master) finds no feature group and uses RPC.
An old desktop against a new server keeps using RPC, which keeps working (plan §6). The RPC handlers stay until
telemetry by client version shows no calls (D-24, Phase 7).

### 4.2 Other consumers

- **webapp-ng:** none today. The regenerated TypeScript client gives it sharing, curation and references for a
  future "my models" page.
- **pyvcell:** none planned; it can add sharing later from the same spec.
- **vcell-admin CLI:** keeps calling `DatabaseServerImpl` directly (§1.1).

---

## 5. Test plan (style §3)

### 5.1 Every endpoint (§3.1)

- **Generated-client test** of #1–#21.
- **Access-matrix test** per endpoint, parameterized by §2.5's rows. Fixtures in the test database:
  - an owner's private, shared, public and published BioModel versions, and the same for a MathModel, a geometry
    and an image;
  - a geometry reachable only through another user's public BioModel;
  - a group member; a user with the `vcellSupport` claim and a document shared with the support account (the claim grants no
    read, §1.1); users
    with `admins` and with `publicationEditors` (set in the test database, style §10.7); an unlinked login;
  - field data used by a private model, and an orphaned simulation row that still refers to it;
  - a small dictionary (two compounds, enzymes and proteins with aliases, one bound in the owner's model, one in
    another user's private model) and reactions in private, shared and public BioModels.

  Each row is checked once against a deliberately broken implementation (the pilot's practice).
- **Error cases** (status and problem type only, never messages): every `validation-failed` code of §2.4;
  `document-published`; each `curation-transition` row of §2.7; `412` on a stale `If-Match`; `413`; 404 for unknown,
  unreadable and malformed ids.
- **Response validation** against `tools/openapi.yaml` with the RestAssured filter (style §3.1.4).
- **Mapper round trips**, DB-free in `vcell-api-mapping`: `DocumentAccess` ↔ `GroupAccess` (normal members only;
  hidden members dropped one way, preserved by the server); `CurationStatus` ↔ `VersionFlag`; the three dictionary
  records ↔ `DBFormalSpecies`/`DBSpecies`; `ModelReaction` → `ReactionDescription` and `ReactionStepInfo`;
  `ReferencingDocument` list ↔ the flat list the dialogs build; every enum including an unknown value.

### 5.2 Equivalence with RPC

- **Sharing.** For a sequence of dialog edits (add two users, remove one, add the support account, make public,
  make private, share again), run today's add/remove sequence on one copy of the fixture and one `PUT` per edit on
  another; the stored `privacy` values, group rows and hashes are equal, and an existing group is reused in both.
  Run on PostgreSQL and in the `Oracle_IT` group on Oracle (the shared database's engine).
- **Hidden members survive a `PUT`.** A fixture with a hidden member; after any `PUT` it is still in the group.
- **Curation.** `PUT` and RPC `curate` produce the same `versionFlag` and both remove the VCML cache row.
- **References.** For the fixtures, #13/#14 equal the flat list the desktop builds from RPC `findReferences`
  (readable caller), and #14 leaves every row in place (counted before and after).
- **Dictionary and reactions.** #17–#20 against RPC `getDatabaseSpecies` and `getUserReactionDescriptions` /
  `getReactionStepInfos` on the fixture: the same entries, aliases and reactions (order aside), and the same
  visibility.

### 5.3 Behaviour that today's code gets wrong (written first, build step 1)

- **A partly applied access list.** Today a dialog edit with one unknown name applies the others; with v2 nothing
  changes (asserted on both paths, the RPC one marked expected).
- **The VCML cache after a sharing change** (§1.2): read the VCML of a version, change its access through RPC, read
  again; record whether the access in the VCML is stale. The result decides whether step 5 of §2.6 is a fix or a
  precaution.

### 5.4 Downstream and live

- Java, Python and TypeScript clients regenerated; `mvn compile test-compile -pl vcell-rest -am`; webapp-ng builds.
- Facade tests mirroring `LocalUserMetaDbServerMessagingPreferencesTest`: v2 path, each feature group missing →
  RPC, `404` final, per-call fallback on `5xx` for reads only, `If-Match` sent on access writes.
- The permissions dialog, archive, publish, "find models using geometry", field-data references and the reaction
  wizard checked in the running client against dev through the debug bridge (`tools/debug-bridge/`).
- **Live, gated test** against dev (pattern `LiveVCInfoContainerRoundTripTest`): for a sample of the caller's own
  and public documents, #1 equals the access in the v1 summary; record the slowest dictionary and reaction searches.
- An old-client check (plan §8): a released 8.1 desktop shares, archives and searches the dictionary against the new
  server (RPC).

---

## 6. Decisions

### 6.1 Recommended defaults

| # | Decision | Default | Why |
|---|---|---|---|
| P4-1 | Sharing shape | one replacing `PUT …/access` of the whole setting, one transaction | style §1.1 names it; the dialog edits the whole list; no partly applied lists |
| P4-2 | How members are named in a request | user name (required), user id (optional, checked) | the ACL editor and its support checkbox work in names; ids returned for clients that have them |
| P4-3 | Hidden members | not on the wire; preserved by every `PUT` | hidden from the owner by definition; no caller creates them; a replace must not delete what its caller cannot see |
| P4-4 | Who sees the member list | owner and admins; other readers get the visibility only | least disclosure; nothing needs other people's lists (v1 summaries keep them until v1 retires) |
| P4-5 | Concurrent edits | `ETag` on access, optional `If-Match`, `412` when stale; the desktop always sends it | two editors of one document cannot overwrite each other silently |
| P4-6 | Published documents | access cannot change: `409 document-published` | today's rule (`permissionInit`) |
| P4-7 | Curation shape | `GET`/`PUT …/curation-status` with the target state; forward only; same state = `200` | a state, not an action; repeatable `PUT`; no listed exception to style §1.1 |
| P4-8 | Publish rule | today's: owner, `publicationEditors` from the database, archived and public; the rule stays in `DbDriver.curate` | one implementation for RPC and v2; the curator path stays v1 publications until that area moves |
| P4-9 | References shape | flat, paginated list of referencing versions; unreadable ones filtered and counted for the owner | what both dialogs build; today's all-or-nothing failure hides the readable ones |
| P4-10 | Writes inside reads | none: #14 does not sweep orphans; they are reported (`hasUnlinkedReferences`) and left to the daily cleanup | `GET` is safe (style §1.1); the RPC path keeps its sweep for released clients |
| P4-11 | `ModelGeometryOP` | its own document endpoints (#15/#16), in Phase 4 | a user operation that only rides the testing-framework call; moving it lets D-21's telemetry test mean what it says |
| P4-12–P4-14 | _moved to §6.2 as Q-3–Q-5 (review round 4): scope decisions, not defaults_ | | |
| P4-15 | Dictionary resources | three typed collections; `q` + repeated `field` + `scope` filter; keyset by entry id; min pattern length 2 | different fields per type (style §1.3); filters, not modes; bounded searches |
| P4-16 | Reactions | one collection for B18 and B13 (`id` filter, max 200); items carry B13's fields | one response type; the wizard's second call becomes optional |
| P4-17 | B12 content | the physiology VCML of the containing BioModel version, as today, after a reachability check | same bytes the caller could open; a reaction-only extract changes what the wizard rebinds |
| P4-18 | Species-name document search (B9 b) | waits for the v2 BioModel list (a `speciesName` filter there); RPC until then | one list resource with filters rather than a one-off id search; the box is optional UI |
| P4-19 | Area | all Phase 4 endpoints in `core` | database-bound; no storage |
| P4-20 | Tags | document operations under their document's tag; dictionary and reactions under a new **Dictionary** tag after Field data | style §5.1; a tag is a class name in every client |
| P4-21 | Anonymous dictionary and reaction search | not in Phase 4; revisited with D-20 | unindexed `LIKE` over large tables; D-20 sets cost limits first |
| P4-22 | Desktop sharing | a new `DocumentManager.replaceAccess`, the dialog's only call; today's loop is its fallback | one atomic write instead of a client-side diff |
| P4-23 | `VersionInfo` after a write | re-read through the v1 summary the facade already maps | `GroupAccess` mapping stays in `DtoModelTransforms`; one extra `GET` per edit |
| P4-24 | Admin | reads access, curation and references of any document; changes nothing | support work; style §10.3 "change: owner only"; the admin CLI remains for repairs |
| P4-25 | Limits | ≤100 `sharedWith`; references 100/500; dictionary and reactions 200/1000; `id` ≤200 | bounded collections (style §8.3); dictionary default matches today's 200 |
| P4-26 | `412` | add `precondition-failed` (412) to the catalogue | style §9.2 lists `412`; the catalogue has no entry yet |

### 6.2 Open questions for the lead architect

Q-2 has no defensible default; the others carry a recommendation. Q-3 to Q-5 were defaults in §6.1 until review
round 4 moved them here: they change D-21's telemetry test or leave out methods that the inventory lists as live and
D-21 does not cut, so they are scope decisions, not defaults.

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

**Q-2. Should the owner keep a "Publish" action at all?** Two rules set the same flag today (§1.2): owner-publish
(owner with the `publicationEditors` claim, archived and public first) and curator-publish through v1 publications
(any owner's models, public and published in one step, no archive step). The code cannot say which one VCell's
curation process intends. Options: (A) keep both, as P4-8 proposes; (B) v2 drops owner-publish, and the desktop's
Publish menu sends users to the publication workflow; (C) one rule for both paths. This changes a user-facing
workflow, so it needs the lead architect's ruling.

**Q-3 (was P4-12). D-21's telemetry test for B5.** D-21 drops the testing framework if prod telemetry shows no calls
for 30 days, but `doTestSuiteOP` also carries `ModelGeometryOP`, which ordinary users make (§1.6), so the test as
written can never pass. Options: (A) count `doTestSuiteOP` only from the test account and admins (`user.name`) until
#15/#16 ship to prod; (B) keep D-21's test as written and start its 30 days only after #15/#16 reach prod and the
desktops that still send `ModelGeometryOP` are retired. _Recommendation:_ (A); otherwise ordinary users' geometry
lookups keep the testing framework alive indefinitely. It changes the wording of a decided rule (D-21), so it needs the
lead architect's ruling.

**Q-4 (was P4-13). B15 `getSimulationXML`.** The inventory lists it as live (loading a simulation from the job
list); its only desktop caller is the testing framework (§1.5). _Recommendation:_ not ported; it follows the testing
framework under D-21. A public simulation document, if wanted later, is designed with reachability (style §10.4).

**Q-5 (was P4-14). B8 `getBoundSpecies`, B10 `getDictionaryReactions`.** The inventory lists both as live; neither
has a caller in the current desktop (§1.4), and B8 is a write behind a read name. _Recommendation:_ not ported; their
client stubs are deleted with D-21's dead stubs (step 8), if step 1's telemetry shows no current or released client
calls them.

---

## 7. Build order

Each step is one PR, reviewable alone. Sizes are rough, hand-written lines excluding generated clients. No step
touches sched or needs DDL. Steps that touch authorization get a pre-merge correctness review (plan §5.2, risky
areas).

| # | PR | Contents | Size |
|---|---|---|---|
| 1 | Characterize today | the §5.3 tests; read-only counts on dev: hidden group members, documents shared with the support account, documents whose stored VCML cache is older than a sharing change; telemetry on dev by method and client version for every Phase 4 method, `doTestSuiteOP` split by caller class, and B8/B10 | ~300 |
| 2 | DTOs and mappers | `org.vcell.api.dto.documents` and `.dictionary`, catalogue entries (`document-published`, `curation-transition`, `precondition-failed`), mappers and round trips, the **Dictionary** tag | ~700 |
| 3 | Sharing | #1–#8, `DbDriver.groupReplace` and its PostgreSQL and `Oracle_IT` tests, the §5.2 equivalence test, access-matrix and error tests, regenerated spec and clients; feature group `documents.access`. **Depends on Q-1** for geometries and images (#5–#8); the document rules exist in `AccessPolicy` | ~900 |
| 4 | Curation | #9–#12 through `DatabaseServerImpl.curate` with database claims; tests; `documents.curation`. **Needs a pre-merge correctness review** (plan §5.2 risky area "in-place edits of saved document rows"): it edits a saved version's row in place (`versionFlag`), so the matching cached VCML row must be cleared in the same transaction, as `DbDriver.curate` does inside `DBTopLevel.curate`'s (`docs/database-design-patterns.md`, "Cached VCML") | ~400 |
| 5 | References and document geometries | #13–#16, the flattened reference query with keyset paging, no sweep; tests; `documents.references`, `documents.geometries` | ~700 |
| 6 | Dictionary and reactions | #17–#21, pattern handling, keyset paging, reaction reachability; equivalence tests; dev timing of the slowest searches recorded here; `dictionary.species`, `dictionary.reactions` | ~1,000 |
| 7 | Desktop | facade switches, `replaceAccess`, flat reference lists with the RPC helper, capability checks, fallback rules; facade tests; debug-bridge check on dev | ~900 |
| 8 | Dead stubs | **only if Q-5 is answered as recommended:** delete the B8 and B10 client stubs (and CDM/`DocumentManager` methods) with D-21's dead stubs, if step 1's telemetry shows no current client calls them | ~150 |

- **Steps 3–6 can merge in any order after step 2**; each adds its own feature group, so the desktop (step 7)
  switches each group as its server side exists.
- **Release.** Steps 3–7 reach prod together in R3 (plan §5.1, PROPOSED scope: Phases 4 and 5), with the desktop
  switch in the same release as the server (rule 3).
- **Retiring the RPC handlers** of B2, B6, B9, B12, B13, B18–B22 follows plan Phases 7–8 on telemetry; B5, B15–B17
  follow D-21; the field-data orphan sweep goes with the B6 handler.
