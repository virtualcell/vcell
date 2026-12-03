# Publications and Model Curation

## Overview

Publications in VCell link scientific papers to the computational models (BioModels and MathModels) that were used or described in those papers. The publication system also drives the **curation workflow**, which controls model visibility and permanence.

## Domain Concepts

### Publication

A publication record represents a scientific paper and its metadata:

- **title**, **authors**, **year**, **citation** - bibliographic information
- **pubmedid**, **doi**, **url** - external identifiers and links
- **biomodelRefs** - array of BioModel references linked to this publication
- **mathmodelRefs** - array of MathModel references linked to this publication

Publications are managed by curators (users with the `publicationEditors` special claim).

### Model References (BiomodelRef / MathmodelRef)

Model references are lightweight pointers to BioModels or MathModels that are associated with a publication. Each reference includes:

- **key** (`bmKey` / `mmKey`) - the model's database identifier
- **name** - model name
- **ownerName** / **ownerKey** - the model owner
- **versionFlag** - the model's curation status (see below)

### VersionFlag (Curation Status)

`VersionFlag` represents a model's position in the curation lifecycle. It is **not** access control - that is handled separately by `GroupAccess`.

| State | Int Value | Description |
|-------|-----------|-------------|
| **Current** | 0 | Default state. Model is in active development. Can be modified or deleted. |
| **Archived** | 1 | Model has been archived. Cannot be deleted without admin intervention. |
| **Published** | 3 | Model has been curated and published. Cannot be deleted without admin intervention. |

**Key constraint**: Archived and Published models cannot be deleted through the normal API. This ensures the permanence of curated scientific models.

### GroupAccess (Access Control)

`GroupAccess` controls who can view a model. It is independent of `VersionFlag`.

| Type | GroupID | Description |
|------|---------|-------------|
| **GroupAccessAll** | 0 | Public - visible to everyone |
| **GroupAccessNone** | 1 | Private - visible only to the owner |
| **GroupAccessSome** | (hash) | Shared with a specific group of users |

## Curation Workflow

Publishing is split by role (docs/api-v2-database-families-design.md §2.7, Q-2):

1. **The owner prepares** each version: shares it with everyone (`GroupAccessAll`, groupid = 0) and **archives** it
   (`VersionFlag` `Archived`, value 1; irreversible).
2. **The curator publishes** the publication's models: `VersionFlag` becomes `Published` (value 3). Publishing does
   not change access.

The curator's publish (`PublicationService.publishDirectly()` → `DbDriver.publishDirectly()`, also reached from the
legacy v0 publication page) is all or nothing, in one transaction. It refuses the whole request, and changes
nothing, if any listed key is not linked to the publication (`vc_publicationmodellink`), or any listed version is not
archived (or already published) and public; v1 answers `409`, and the error message names each refused version and
what it lacks (a caller without `publicationEditors` gets `403`, an unknown publication `404`). Each
version's `UPDATE` repeats that precondition (`WHERE id = ? AND privacy = 0 AND versionFlag IN (1, 3)`), so a version
made private or un-archived while the publish runs refuses it too. The cached VCML rows (`vc_biomodelxml`,
`vc_mathmodelxml`) of the published versions are deleted in the same transaction. Publishing an already-published
version is harmless. The other side of the race is closed too: an owner's sharing change refuses a version published
while it ran (its `UPDATE` carries `AND versionFlag <> 3`), so a published version stays public.

_Before API v2 step 4b_ the publish made each version public and published in one step, whatever its state; prod
keeps that behaviour until the release that carries step 4b (the master-line release, plan §5.1).

### Selective Publishing

Curators can publish all models linked to a publication at once, or selectively choose which models to publish by providing specific model keys in the `PublishModelsRequest`.

## REST API

Base path: `/api/v1/publications`

| Method | Path | Operation | Auth | Description |
|--------|------|-----------|------|-------------|
| GET | `/` | getPublications | Public | List all publications |
| GET | `/{id}` | getPublicationById | Public | Get a single publication |
| POST | `/` | createPublication | Curator | Create a new publication |
| PUT | `/` | updatePublication | Curator | Update publication metadata and model links |
| DELETE | `/{id}` | deletePublication | Curator | Delete a publication |
| PUT | `/{id}/publish` | publishBioModels | Curator | Publish models linked to a publication |

### Publish Endpoint

`PUT /api/v1/publications/{id}/publish`

Request body (`PublishModelsRequest`, optional):
```json
{
  "biomodelKeys": [12345, 67890],
  "mathmodelKeys": [11111]
}
```

- If the request body is null or keys arrays are empty, **all** models linked to the publication are published.
- If specific keys are provided, only those models are published.

## Key Source Files

| File | Purpose |
|------|---------|
| `handlers/PublicationResource.java` | REST endpoint definitions |
| `services/PublicationService.java` | Business logic for publication CRUD and publishing |
| `models/Publication.java` | Publication REST model |
| `models/BiomodelRef.java` | BioModel reference REST model |
| `models/MathmodelRef.java` | MathModel reference REST model |
| `models/PublishModelsRequest.java` | Request body for selective publishing |
| `vcell-core/.../VersionFlag.java` | Curation status enum |
| `vcell-core/.../GroupAccess.java` | Access control base class |
| `vcell-server/.../DbDriver.java` | Database-level publish logic |
