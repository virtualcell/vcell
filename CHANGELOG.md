# Changelog

All notable changes to VCell are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
VCell uses a 4-part version `MAJOR.MINOR.PATCH.BUILD`; see
[`docs/RELEASING.md`](docs/RELEASING.md) for what each part means, the
release-cut procedure, and how this file relates to the user-facing
narratives under `release-notes/major/`.

Each section opens with a `Highlights.` paragraph (the user-facing story)
followed by flat Keep-a-Changelog categories. API consumers should scan
`Changed` and `Removed` for breaking changes.

## [9.0.0.01] - 2026-12-29

**Highlights.** The first VCell 9 build. VCell keeps recovery copies of open models and offers them after it stops
unexpectedly, and File > Version History lists them. VCell asks to update only when an update is required or
recommended, and "Update Now..." installs it. On macOS, Cmd-Q asks to save.

### Added
- **Recovery versions** (#2715): autosave every five minutes while a model has unsaved changes, plus copies kept on
  save, before a model is replaced and on closing without saving, all on the user's computer (`~/.vcell/recovery`).
  After an unexpected stop, VCell offers the models that were open. **File > Version History** lists the copies beside
  the saved versions, to open or compare.
- **A minimum recommended client version** per site, `VCELL_CLIENT_MINIMUM_RECOMMENDED_VERSION` (#2725). A desktop
  below it still connects, but the installer's updater opens at start and a warning stays in its windows. Unset:
  nobody is asked. See `docs/RELEASING.md`.
- **"Update Now..."** in the update notice and in the "You must update VCell" dialog (#2725): VCell closes as Exit
  does, asking to save, and opens the installer's updater.
- `/api/v2` version names (#2716): `GET` and `PUT /api/v2/{biomodels|mathmodels}/{id}/version-name`, with capability
  `documents.version-names`. The desktop doesn't use them yet.
- Right-clicking a BioModel's **New Application** row lists the kinds of application to create; the menu used to be
  empty (#2711).

### Changed
- **An ordinary newer version no longer opens the updater when VCell starts** (#2725). It is a quiet notice in the
  window's footer, shown once the installer is published. Desktops up to 8.3.28 still ask at every start.
- Undo and Redo keep the selected object and the keyboard where they were (#2714).
- The January release is named VCell 9; the splash screen says so (#2724).

### Fixed
- **macOS: Cmd-Q, Quit VCell and the Dock's Quit lost unsaved changes without asking** (#2691). They now run the same
  exit as File > Exit, and Cancel keeps VCell open.
- Tests: intermittent HTTPS failures in the vcell-apiclient tests when classes ran in parallel (#2726).

### Notes for API consumers
- `GET /api/v2/version` has a new optional field, `minimumRecommendedClientVersion`.
- The v1 `BioModelSummary` and `MathModelSummary` have a new optional, read-only field, `givenName`.
- `version-name` answers `409 version-name-locked` (a new problem type) for archived, published and pre-2005 versions.

## [8.3.28.01] - 2026-12-22

**Highlights.** The worker-event proxy starts: in 8.3.27.01 it ignored its configuration and could not run.

### Fixed
- **The worker-event proxy read none of its settings** (`workerevent`, 8.3.27.01): it stopped at startup with
  "required System property vcell.jms.artemis.host.internal not defined" although its deployment set it. It now
  reads the `VCELL_*` environment like every other service, and a test checks that each service does (#2689). Nothing
  used the proxy yet.

### Changed
- Release builds retry an image push that ghcr.io refuses with "unknown blob", instead of failing the release (#2688).

## [8.3.27.01] - 2026-12-22

**Highlights.** The worker-event proxy, the piece that lets the `activemqsim` broker be retired: batch jobs can report
progress and results over HTTP to a small service that forwards them to Artemis. Off by default; dev switches to it
in a separate configuration change.

### Added
- **The worker-event proxy, so `activemqsim` can be retired** (`docs/MESSAGING.md` §2b). A small HTTP service
  (service image arg `workerevent`) accepts the worker events batch jobs post, in the form the native solvers have
  always used, and puts them on Artemis. The Java side of a batch job can post the same way
  (`VCELL_JMS_SIM_TRANSPORT=http`), so nothing outside the cluster connects to a broker. Off by default: every site
  keeps `activemqsim` until it changes four settings; dev switches first. SLURM scripts now name the transport
  (`jms_sim_transport`).

## [8.3.26.01] - 2026-12-22

**Highlights.** Simulation dispatch moves to the Artemis broker: sched hands jobs to submit through `artemismq`
instead of ActiveMQ Classic `activemqint`. A dispatched simulation that never reaches the compute cluster now fails
after an hour with a request to run it again, instead of waiting a year.

### Changed
- **sched and submit's int broker traffic is on Artemis by default** (D-28). The `simJob` queue (sched dispatches,
  submit takes the job and runs sbatch) and what sched publishes on the same connection (`clientStatus`, stop messages
  on `serviceControl`) move from ActiveMQ Classic `activemqint` to `artemismq`. `VCELL_JMS_INT_BROKER=activemq` rolls
  back without a rebuild. `activemqsim` (worker events) is unchanged.
  - **Deployment:** sched and submit must roll out together. Afterwards, `activemqint`'s `simJob` queue should be
    empty; a job still there was dispatched by the old sched and is failed after an hour (below)
    (`docs/MESSAGING.md` §2a). Nothing else uses `activemqint`; it is deleted after a dev soak.
- **A dispatched simulation that never reaches the cluster fails after an hour** instead of 365 days. A job sched
  dispatched but submit never handed to SLURM (no batch job id: its message was lost with a broker restart, or
  stranded by the broker switch above) is failed with "not submitted to the compute cluster within an hour; please
  run it again", and stops counting against its owner's running jobs. Jobs waiting in SLURM's queue are unaffected.
  sched's dispatch message now expires after 50 minutes on `simJob`, so a submit that comes back late can never
  sbatch a job sched has already failed.

### Removed
- `docs-misc/` (the RPC-era flow-control notes and the Eclipse-era release steps) and README links to files that no
  longer existed (#2681); the committed Quarkus CLI plugin cache, `.quarkus/` (#2682).

## [8.3.25.01] - 2026-12-21

**Highlights.** The legacy vcell-api server is gone: `/api/v0` is served by vcell-rest on its own deployment,
`rest-v0`. The `/api/v0/health` canary now clears its leftover models a few at a time instead of all at once.

### Fixed
- **`/api/v0/health` canary cleanup is capped** (#2677). Each attempt first deletes the canary account's stale
  `test_<ms>` models; with no limit, its first attempt on dev deleted a backlog of 12,234 (2020-2026) in about five
  minutes on the shared database. It now deletes at most 10 per attempt, oldest first.

### Removed
- **vcell-api** (the legacy Restlet `/api/v0` server), its Restlet jars (#2261) and the service image's `api` role
  (D-27). vcell-rest serves the same `/api/v0` URLs (#2658), on its own deployment, `rest-v0`.
  - **Deployment:** a site moving to this release must drop its `api` Deployment (the image exits 64 for `api`)
    and send `/api/v0/` and `/swversion` to `rest-v0` in the same change; `rest-v0` runs the `/health` canary
    (`VCELL_HEALTH_CANARY_ENABLED=true`, safe to enable from this release on, #2677).

## [8.3.24.01] - 2026-12-21

**Highlights.** vcell-ai's per-application BNGL downloads get the application they ask for: `/api/v0` `.bngl` now
takes `appname`. The v0 model exports answer `404` for a missing BioModel or application. The webapp's publication
list links math models to their VCML.

### Fixed
- **`/api/v0/biomodel/{id}/biomodel.bngl` takes `appname`** (#2672). It always wrote the first application, as
  vcell-api did, so every per-application BNGL download (vcell-ai's included) was the first application's file.
  Without `appname` it still writes the first.
- **`.sbml` and `.bngl` answer `404`** for a BioModel that is missing or not readable by the caller ("biomodel not
  found", as `.vcml` and `/diagram`), and for an unknown `appname` ("application not found") (#2672). Before, both
  were `500`s, the first naming the server's internal anonymous user. SBML export refusing a model it can't express
  stays a `500`.
- **Webapp, publications:** math model links go to `/api/v1/mathModel/{id}` (the model's VCML) instead of
  `/api/v0/mathmodel/{id}`, which never had a route (#2671).

### Changed
- CI: `EventLogSqlTest`'s Oracle plan fixture is 202,000 rows, so the owner index wins by a margin and the
  regression gate no longer fails about one run in five (#2670).

## [8.3.23.01] - 2026-12-21

**Highlights.** vcell-rest's `/api/v0` routes handle rule-based models on a deployed site, which 8.3.22.01 meant to
deliver: VCell's settings no longer need a writable home directory.

### Fixed
- **Rule-based math in vcell-rest** (#2667). The deployed pod runs as a user with no writable home, so VCell's
  settings file (`~/.vcell/vcellconfig.properties`) could not be created, and BioNetGen's `perl` lookup then failed
  with a `NullPointerException` on every call. The settings are now kept in memory when the file can't be created
  or read. On dev this fixes:
  - `/api/v0/biomodel/{id}/simulation/{simId}` for a rule-based model, which listed raw math constants instead of
    the model's parameters;
  - `/api/v0/biomodel/{id}/biomodel.sbml` for a rule-based model, which answered that error instead of "has
    reaction rules, SBML Export is not supported".

## [8.3.22.01] - 2026-12-21

**Highlights.** Undo and Redo in BioModel and MathModel windows, with each step named for what it changes, and a
reworked Compare Models window. Reactome pathways import again, now as BioPAX Level 3. vcell-rest's `/api/v0` now
handles rule-based models: the model's parameters on the simulation page, and the usual SBML refusal.

### Added
- **Undo and Redo** in BioModel and MathModel windows (Edit menu and the platform's keys), and in the VCML editor
  (#2627). Each step is named from its change to the model. Undo and Redo shortcuts in the Shortcuts wizard.
- **Compare Models** (#2627): opens as a VCell window with one tree, a key to its markings, "Only differences", a
  Side by Side view, renamed items matched, and a help page.
- **vcell-rest image: BioNetGen** (perl and `BNG2.pl`, +15 MB), and `vcell.installDir` set in its
  `application.properties` (`VCELL_INSTALLDIR` overrides) (#2665). Rule-based math generation now works in vcell-rest:
  - `/api/v0/biomodel/{id}/simulation/{simId}` lists a rule-based model's parameters with their model symbols, not
    raw math constants;
  - `/api/v0/biomodel/{id}/biomodel.sbml` gives "has reaction rules, SBML Export is not supported", as vcell-api did;
  - `POST /api/v1/solver/getFVSolverInputFromVCML` and `…FromSBML` (pyvcell) accept a VCML with a rule-based
    application.
- **Database:** a nullable `vc_softwareversion.givenName` column (`nvarchar2(255)`, applied 2026-12-18) for named
  versions (#2542). Saves write null until a later release saves names.

### Fixed
- **Reactome pathway import** (Tools > Pathway Tools > Pathway Lookup): Reactome's BioPAX Level 2 export now
  answers 404, so imports use Level 3, and Level 3 references resolve correctly (#2626).
- **Saved versions' dates** are read as New York time, no longer 5 hours early (#2627).
- **macOS idle CPU:** the desktop client used 20–28% of a core while idle; now under 0.5% (#2614). Closed models
  are freed from memory.

### Changed
- CI: the Quarkus tests run in five shards, log at INFO, and two timing-flaky tests are fixed (#2630).

## [8.3.21.01] - 2026-12-21

**Highlights.** vcell-rest can now serve the public `/api/v0` routes (model pages and downloads, publications,
simulation status and health) at the same URLs, so vcell-api can be retired in January (#2658). This release turns
them on for dev only. The FEniCSx solver now refuses a simulation with microscope post-processing (convolutions,
projections, a measured point spread function), which only the finite-volume solvers compute, and says so.

### Added
- **vcell-rest serves `/api/v0`** (#2658), the same URLs and responses as vcell-api, hidden from `openapi.yaml`:
  - JSON reads and downloads: `/biomodel` (list and one), `.vcml`, `.sbml`, `.bngl`, `/diagram`,
    `/biomodel/{id}/simulation/{simId}`, `/modelbrick`, `/publication`, `/simstatus`, `/simtask`, `/simdata`.
    `.omex` answers `501`, as before. JSON unless the client prefers `text/html`, which gets the page.
  - `/health` (`check=sim`, `check=all`), with its canary simulation as a scheduled job, **off unless
    `VCELL_HEALTH_CANARY_ENABLED=true`**. Set it on `rest` only (never `rest-data`), in the same change that scales
    `api` to 0. Each attempt first deletes the canary account's own stale `test_*` models.
  - `/swversion`, `/api/v0/swversion`, `/api/v0`: the software version, as before.
  - `410 Gone`, with the replacement named, for the routes not ported: simulation start, stop and save; the legacy
    sign-in routes (`login`, `loginform`, `logout`, `registrationform`, `newuser`, `newuserverify`, `lostpassword`,
    `access_token`, `auth/user`); `webapp`, `scripts`, `admin/jobs`, `admin/stats`, `n5data`.
  - Sign-in is the usual Auth0 token; the legacy v0 token is not accepted (it gets `401`, or the `410` on a gone
    route). `maxRows` is capped at 1000. The model conversions, VCML, simulation, `/modelbrick` and data values count
    as heavy routes under the anonymous limits.
  - **Deployment:** a site serves these only once its Ingress sends `/api/v0/` and `/swversion` to vcell-rest.

### Changed
- The FEniCSx solver refuses a simulation whose math has data generators (convolutions, projections) or `vcConv`,
  with a message naming them (#2651, #2650).
- vcell-api no longer requires `vcell.simdataCacheSize` (`VCELL_SIMDATACACHESIZE`) at startup. Its in-process
  results reader uses a fixed 500 KB cache and never read the setting. Found by review round 13.

## [8.3.20.01] - 2026-12-19

**Highlights.** The reaction search no longer fails with a server error on a public model whose reaction it cannot
represent, and a reaction search started while not signed in offers Sign in. The desktop soak's signed-in scenarios
now run end to end.

### Fixed
- The reaction search (`GET /api/v2/dictionary/reactions`) no longer fails with a server error when a matching
  public model has a reaction with a reactant or product of stoichiometry below 1. That reaction is left out of the
  results instead.
- Desktop: a reaction search started while not signed in says it is the search that needs a sign-in, and offers
  Sign in.

### Changed
- `tools/desktop-soak`: a signed-out refusal must offer Sign in and name its feature (hard checks, were notes).

## [8.3.19.01] - 2026-12-19

**Highlights.** The servers no longer use RPC at all (plan D-26): the data service and the RPC queues are gone, and an
8.1 desktop that connects to a site on this release is told to update, with the site's message. With 8.3.18.01's
desktop, nothing in VCell's own clients or servers speaks RPC any more. A desktop that is not signed in now says
clearly when an export or a dictionary search needs a sign-in, with a Sign in button.

### Changed
- The 8.1 refusal (`VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE`) is served by **vcell-rest** at the same path,
  `POST /api/v0/rpc`, byte for byte as vcell-api answered it (500, the serialized exception that 8.1 shows as one
  line). Unset, and for every other call, the route answers `404`. It reads no request body and authenticates
  nobody (the 8.1 legacy token is not checked). **Deployment:** the setting moves from `api.env` to `rest.env`, and
  each site's Ingress must send `/api/v0/rpc` to `rest`, ahead of `/api/v0/` to `api`. The refusal log line
  ("refused legacy desktop login") is now in the rest pods' log.
- `tools/release/send-broadcast.sh`: `--to v2` is the default; `--to legacy` and `--to both` are refused for dev and
  stage (the master line has no `/api/v0/events`, so the legacy broadcast reached nobody) and warn on prod.

### Removed
- **Server RPC** (plan §5.1.2 item 3, D-26). Nothing sends RPC since 8.3.18.01; the servers no longer answer it:
  - vcell-api: `/api/v0/rpc` (now vcell-rest's refusal, above), `/api/v0/events` and `/api/v0/contactus` (now `404`),
    and its JMS connection. The api pod no longer needs the `VCELL_JMS_*` settings.
  - The **data** service (`SimDataServer`) and its `data` entry in the service image, with its `dataReq` queue and
    the legacy export retention sweep (`VCELL_EXPORT_LEGACY_RETENTION_*`, enabled nowhere).
  - The **db** service's RPC consumer on `dbReq`. The db service stays, only for the periodic database cleanup
    (`VCELL_DB_CLEANUP_ENABLED`, on for prod); it no longer needs `VCELL_JMS_*`.
  - sched's `simReq` consumer. Runs start and stop through run requests in the database, as before.
  - The RPC framework: `VCRpcRequest`, `VCRpcMessageHandler`, `RpcMethodAllowlist`, the RPC proxies, temporary reply
    queues, and the RPC wire-compatibility gate (`RpcWireCompatibilityTest`, `docs/rpc-wire-compatibility.md`).
  - vcell-api's `PollLogAggregator` (`vcell.api.v0.events.logWindowSeconds`), which windowed the `/events` log lines.
  - `POST /api/v1/users/bearerToken` (`getLegacyApiToken`, #1979) **stays** until vcell-api is deleted in January:
    a signed-in 8.1 login fetches it before reaching the refusal, and VCell-AI still calls it.
  - **Deployment:**
    - **Remove the `data` Deployment in the same vcell-fluxcd change as the image bump, or before it.** The new
      image's entrypoint exits 64 for `data`, so a `data` pod on the new image crash-loops and fails the release
      verification.
    - `simReq`/`dataReq`/`dbReq` can go from `ACTIVEMQ_STATIC_QUEUES` on every site; the `db` Deployment can go
      wherever the cleanup is off (dev, stage).
    - **sched without a `simReq` consumer must not reach prod while prod's 8.1 vcell-api still sends RPC**: an 8.1
      start or stop would wait for a reply that never comes. The all-at-once cutover on Jan 5 (master-line api, sched
      and desktops together) covers this; never move prod's sched alone.

### Fixed
- Desktop: exporting while not signed in shows "Sign in to export simulation results." with a Sign in button. Before,
  the first attempt showed nothing at all (the refusal was only logged), and later ones said "Sign in to view these
  results.". A dictionary search while not signed in asks to sign in, with the button, instead of showing a bare
  "Authentication required". Any other export start failure is shown too, where it used to be only logged. Found by
  the scripted desktop soak (#2638).

## [8.3.18.01] - 2026-12-19

**Highlights.** The desktop no longer uses RPC or `/api/v0` at all: every feature goes through `/api/v1` and
`/api/v2`, on every site, with no switches left to turn it back (plan D-26, the RPC-free release candidate). The
legacy `/api/v0` server reads its public results and job status without RPC too. SLURM jobs gain one more setting so the
Test site can run on the new cluster.

### Changed
- Servers: the `MODULEPATH` a SLURM job exports is a setting too, and **required**: `VCELL_SLURM_MODULEPATH` (today's
  value: `/isg/shared/modulefiles:/tgcapps/modulefiles`). Empty, the job exports none and keeps the path the cluster's
  module init gives it. On slurm26 the fixed path hid the `apptainer` module, which lives on the init's default spack
  path, so every job still exited 127 (`singularity: command not found`) after 8.3.17.01.
- vcell-api (`/api/v0`) no longer sends RPC on its public paths (plan §5.1.2 item 2, D-26), so the data and db
  services and sched's `simReq` consumer can be removed later:
  - `/health`: the canary starts (and, if it does not finish, stops) its simulation with a run request in the database,
    as `/api/v2` run control does, and reads its results in-process. Its check also waits for sched's next dispatch pass
    (at most 5 s) to pick the request up.
  - `/simstatus`, `/simtask`: read from the database only.
  - `/simdata/{id}`, `/simdata/{id}/jobindex/{n}`: read in-process with `DataSetControllerImpl`, as rest-data reads.
    **Deployment:** the api pod now needs `VCELL_PRIMARYSIMDATADIR_INTERNAL` (required; it does not start without it)
    and `VCELL_SECONDARYSIMDATADIR_INTERNAL` in its config, the same values as rest's (`/simdata`,
    `/simdata_secondary`, already mounted in the api pod).
    Its results cache holds 250 datasets, as rest-data's, not the 5,000 `VCELL_SIMDATACACHESIZE` gives the data
    service.
- vcell-rest: the start and stop request checks and inserts moved to `vcell-server` (`SimRunRequestWriter`), shared
  with vcell-api; behaviour unchanged.

### Removed
- v0 `POST /api/v0/biomodel/{id}/simulation/{simid}/startSimulation` and `/stopSimulation` answer `410 Gone`; start
  and stop simulations with `/api/v2` run control.
- Desktop: the desktop speaks only `/api/v1` and `/api/v2` (plan D-26). It sends no RPC, makes no `/api/v0` request
  and asks for no legacy token, signed in or not; the connection's user comes from `GET /api/v2/users/me`.
  - Gone: the RPC branches of the data, export, post-processing, time-series, viewer-data, non-spatial, field-data,
    dictionary, document and run-control facades; the client's RPC transport (`VCellApiClient.sendRpcMessage`, the RPC
    senders); the v0 `/events` poll (`V0EventsOnDemand`); error reports to v0 `/contactus` (they go to
    `POST /api/v2/support/error-reports`); the `--api-prefix-v0` option and `vcell.serverPrefix.v0`.
  - Gone: every `vcell.desktop.*` on/off switch (`dataV2` and its groups, `eventsV2`, `identityV2`, `errorReportsV2`,
    `dictionaryV2`) and their installer gates (`_client_*_enabled` in `serverconfig-uch.sh`, `VCELL_*_ENABLED`, the
    install4j variables). Kept: the field viewer and FEniCSx gates, and the tuning properties
    `vcell.desktop.dataV2.timing` and `vcell.desktop.events.exportPollMillis`.
  - Refused locally with a message, where `/api/v2` has no path: merged and old-style datasets, exports of anything
    but a simulation's results, D19/D20 (`getDataSetMetadata`, `getDataSetTimeSeries`; no desktop caller), the test-suite operations other than
    geometry, and user-database methods the desktop does not call.
  - The installers of every site, prod included, now use `/api/v2` for all of these; there is no RPC position to fall
    back to. The server's RPC and `/api/v0` endpoints, and the legacy-token endpoint, stay for older clients.

## [8.3.17.01] - 2026-12-19

**Highlights.** A Test-site (stage) release so that site can move to the new SLURM cluster. The job scripts' module
setup is now a setting, which is what that move needs. Rule-based models gain creation and decay rules without false
warnings, and the model tables can copy a selection or its BioNetGen definition.

### Added
- Desktop: right-click **Copy Selection** and **Copy BioNetGen Definition** in the Reactions, Species, Molecules and
  Observables tables. (#2609)

### Changed
- Servers: the environment-modules setup in SLURM job scripts is configurable, and **required**:
  `VCELL_SLURM_MODULES_INIT` names the init script a job sources before `module load
  $VCELL_SLURM_SINGULARITY_MODULE_NAME` (today's value: `/usr/share/Modules/init/bash`; submit refuses to start without
  it). Empty, the job sets no `MODULEPATH` and sources nothing; an empty module name skips `module load`. The new SLURM
  cluster (slurm26) keeps its modules under `/usr/share/modules` and has no system `singularity`, so its jobs exited 127
  with the fixed path. Langevin batch jobs now load the module before their singularity check.

### Fixed
- Rule-based models: a creation rule (nothing on the reactant side) or a decay rule (nothing on the product side) is
  legitimate. It no longer raises an issue for its empty side, and its empty pattern is saved as `0`. An empty
  pattern anywhere else is now reported as a warning rather than an error. Renaming a reaction rule renames its shape
  in the diagrams too. (#2609)

## [8.3.16.01] - 2026-12-18

**Highlights.** With every `/api/v2` switch on, the desktop's results data no longer calls RPC.
- **Images and animations:** GIF, JPEG, animated GIF and QuickTime exports go over `/api/v2`, with the display masks computed by the server.
- **Rare data cases:** the last ones are refused locally with a message, or served from `/api/v2`.
- **Time plots of large results:** they need far fewer requests. The read's cost is now estimated from what it actually reads, the shared read skips instead of reading, and a request is capped at 512 saved times.
- **Exports finish sooner over `/api/v2`:** the desktop reads an export's status while it runs, and the export pod keeps the datasets it has read.
- **Events:** every site's installers, prod included, take the desktop's events from `/api/v2`.
- **Retention:** a retention sweep for v2 export files, on for dev.

### Added
- Export pod: a retention sweep for `/api/v2` export files (exports design §4.5, EX-9), **off by default**. When on
  (`VCELL_EXPORT_RETENTION_SWEEP_ENABLED=true`), every 6 hours it removes `<v2 export dir>/<id>/` of this site's
  completed exports whose 30-day expiry has passed, at most 500 a run (`VCELL_EXPORT_RETENTION_SWEEP_MAX_REMOVALS`),
  and records it in the job row, so the download answers `410 export-expired`. It is driven by this site's job rows
  only: it never lists the shared directory, never removes another site's export, a directory without a row, or
  anything outside the v2 directory, and N5 exports are not swept. Off, it only logs at INFO what it would remove
  (count, ids, bytes). It is turned on per site with the lead architect's OK.

### Changed
- Desktop: the events switch (`vcell.desktop.eventsV2`, gate `VCELL_EVENTS_V2_ENABLED`) is on for every site's
  installers, prod (REL) included (lead architect, 2026-12-18): desktops take their heartbeat and events from
  `/api/v2` and read v0 `/events` only while an export or time series still goes to RPC.
- Desktop: while an export sent over `/api/v2` is outstanding, the desktop polls its event feed every second rather
  than every 3 s (with the events switch `vcell.desktop.eventsV2` on; off, the v0 poll stays at 3 s), so it sees the export finish sooner (exports design §7.4, decided 2026-12-18). It is the same single
  poll, however many exports run; it returns to 3 s when the last one completes or fails, and after 30 minutes from an
  export's start even if no final event arrives. A failed poll still retries at 3 s, and an export's start does not bring that retry forward. The interval is the system
  property `vcell.desktop.events.exportPollMillis` (default 1000, at least 250). The export latency budget becomes
  absolute, v2 ≤ RPC + 5 s, replacing ≤ 1.2 × RPC; the faster poll still needs a dev re-measure.
- Time series (desktop time plots, `/api/v2` `time-series/query`, and RPC, which shares the read): reading a few points
  over many saved times no longer reads far more than it returns. The reader opened every results zip of the run
  for any window, reading a header per saved time of the whole run (a cold window of a 3,001-time result answered
  `503` after 30 s on dev), and a skip inside a saved file read every byte it passed, so a point cost the file up to
  its variable. Now only the window's zips are opened, without reading every entry's header, and skips seek; values
  are unchanged. The v2 server measures a few-point read by the 8 KB pages it actually reads instead of whole fields,
  so such plots are no longer refused `413` (a 6-point plot of 22402940 was estimated at 796 million values, now 12
  million) and are debited by the anonymous limiter for what they read; the desktop sizes its windows by that measure
  and by at most 512 saved-time files a window (12 requests instead of ~24 for that plot, 2 instead of 301 on a
  10-million-element mesh). One cap is new: a time-series or region-statistics request reads at most 512 saved times
  (`vcell.api.data.time-series.max-times`, counted after the window's `every`; decided by the lead architect
  2026-12-18), so a cold request stays inside the 30 s storage timeout; above it `413 too-large` with the cap. The
  desktop's windows never reach it; if a site lowers it, the desktop splits by the returned cap. (#2617;
  time-series design §5.2, §7.3)
- Exports: GIF, JPEG, animated GIF and QuickTime exports go over `/api/v2` too when the desktop's exports switch
  (`vcell.desktop.dataV2.exports`) is on, so with it on no export of simulation results uses RPC (N5 stays on its v1
  call). The export pod now computes each image and animation variable's display mask (where the variable is outside
  its compartment or membrane, drawn in the "not in domain" colour, and left out of an automatic scale), as the
  desktop computes it for RPC: equal bit for bit, and the frames equal RPC's, for results with and without a
  `.subdomains` file (for the latter it reads the simulation's stored geometry). On Chombo results each frame is
  masked by the exported variable's own undefined values at that frame's time; RPC masked every frame by the values
  on screen when Export was pressed, and through rules that often counted every element as defined (a variable
  without a domain; a compartment whose geometry handle is 0), so the two can differ where values are undefined. (#2612; exports design §4.2)
- Desktop: the field data viewer's output functions are read over `/api/v2`
  (`POST /api/v2/data/field-data/{id}/field-values/query`), as a simulation's are; as there, a function's values
  outside its domain are missing (shown as 0) where RPC computed them. Results data that has none to give is now
  answered by the desktop without an RPC call: the mesh, fields and particles of non-spatial and COMSOL results (the
  mesh of non-spatial results is still none, as RPC answered), and particles of field data, with RPC's message where
  it had one a person can read, and otherwise the server's words or RPC's wording for the same case. (#2608; 3D viewer
  data design §10)
- Desktop: with every data switch on, the desktop's results data makes no RPC call. The last rare cases are refused
  with a message saying what is not available for this kind of data and why: a mesh with contour elements or without
  regions, a mesh of an unknown kind, the mesh of field data made from Chombo results, contour variables, point
  functions and other variables without field values, results stored in a format this version does not know, time
  series and line scans of COMSOL or non-spatial results, contour line scans, and a line scan of a nonspatial
  variable. A kymograph or line scan of a well-mixed (region) variable across a membrane now shows the region values;
  over RPC it could fail on the rare lines where it detected a crossing. With a switch off these are read over RPC as
  before. (Lead architect, 2026-12-16, superseding CD-20; plan §5.1.1 G2, G5)
- Exports over `/api/v2` (`vcell.desktop.dataV2.exports`) finish sooner. On the 2026-12-18 dev soak every v2 export
  took 3-9 s longer than RPC's. The desktop learned of completion only from the event feed, which returns an event
  once it is 5 s old, so every completion waited 5-8 s after the export pod recorded it; the 1 s poll while an
  export is outstanding (above) shortens only the poll's share. The desktop now also reads the export's status
  (`GET /api/v2/data/exports/{exportJobId}`) on the poll's tick as the export runs (every tick while it is young,
  then a tenth of its age apart, at least every 30 s; no request between ticks) and offers the download as soon as
  either says it finished. And the export pod read results with no cache, rebuilding the dataset and re-reading its mesh
  for each time of each variable (a 26-time CSV ran 1-4 s longer than RPC's); it now keeps up to 20 datasets read, with
  their meshes, for 20 minutes after their last use (`vcell.export.cache-datasets`), as the data service does for RPC. Not yet re-measured on dev.
  (#2623; exports design §7.4)

### Fixed
- Desktop (found in the signed-in soak, 2026-12-18):
  - Time Plot window: deselecting every Y-axis variable sent a time series of no variables, which RPC failed with an
    index out of bounds, and then the plot threw a `NullPointerException`. Nothing is sent now and the plot is empty.
    Such a request is refused with one clear message: by the desktop before any request (over `/api/v2` or RPC), and
    by the data server (`DataSetControllerImpl`).
  - Export panel: switching the format (CSV to HDF5) with a variable selected made the variable list throw a
    `NullPointerException` on every repaint; the list's check boxes are now rebuilt when it draws a row it has none for.
  - `-Dvcell.desktop.dataV2.timing=true` now shows its per-call timing lines: they are logged at WARN (they were at
    INFO, below the desktop's WARN root logger, so they never appeared).
  - Exports over `/api/v2` (`vcell.desktop.dataV2.exports`) carry every user function, as RPC's do, so a CSV's header
    lists the same variables and functions as RPC's (a function no exported variable used was missing; the exported
    values were already the same). If the server would refuse one of them, if one uses a function defined after it, or
    if all of them would take the request over the server's size limit, the export still carries only the functions it
    uses, as before. (exports design §6, "As built")

### Notes for API consumers
- `/api/v2` time series and region statistics (`.../time-series/query`, `.../region-statistics/query`, for simulation
  results and field data): a window of more than 512 saved times (after `every`) is now `413 too-large`, and that
  problem carries a new extension member `maxTimes`, the most saved times one request may read (the `Problem` schema
  gains the optional `maxTimes`; additive). Split the window into requests of at most `maxTimes` saved times. Other
  `413`s carry no `maxTimes`. Post-processing time series and line scans are unchanged. (#2617)

## [8.3.15.01] - 2026-12-16

**Highlights.** FEniCSx moves to vcell-fenics 0.4.1, on the desktop and on the dev and stage servers. Moving
boundaries now run on 3D image-based geometries with species outside the moving compartment or on its membrane: the
moving membrane's own surface mesh is rebuilt as it moves, its species carried over with their amounts kept. A
membrane the mesh cannot follow stops the run with an error that names the reason. Moving-mesh runs are reproducible
bit for bit, and species totals are kept to round-off. VCell math gains `normalZ()`, so a 3D membrane can move along
its full normal; a solver that cannot evaluate a membrane normal now refuses such math before the run. The desktop
gathers its notices (the administrators' notice, a version mismatch) into one list in every window's footer, in
three levels, and the welcome window greets the signed-in user.

### Added
- Math: `normalZ()`, the Z component of a membrane's unit normal, is a math function as `normalX()` and `normalY()`
  are: it parses, and it reads back from the VCML and the math XML. A BioModel whose 3D surface moves along its normal
  (the surface's Kinematics use the Surface Normal) now generates `normalZ()`. FEniCSx moves such a front along all
  three components of its normal: a sphere growing along its normal keeps the exact radius `r0 + c t` at every point.
  The math of every other model is unchanged (MathGen_IT over the VCML corpus). (#2603; closes issue #2598)
- Desktop: notices in three levels, *notification*, *warning* and *alert*. Every window's footer shows the most
  severe notice's sign with a count; clicking it lists them all, most severe first, each with its explanation and an
  action or help button. The sign flashes when the first notice, or a more severe one, arrives. The administrators'
  notice (the vcell.org notice page) becomes a warning in this list, replacing the model windows' blinking red note,
  and a version mismatch becomes an alert, replacing the caution sign beside the welcome window's logo. (#2600)

### Changed
- A solver given math that uses a membrane normal it has no value for refuses it before the run, with a remedy,
  instead of failing inside the solver: every solver but FEniCSx (the normal in the moving membrane's velocity; Z in
  3D only) and Moving Boundary (`normalX()` and `normalY()`). The check is a new issue in the simulation's Problems
  (`MembraneNormal_NotSupported`), and it also stops such a run when the solver is started on a server or from the
  command line (`SolverFactory`). (#2603)
- FEniCSx: the refusal of a moving membrane that carries all of the model's species and moves along its normal now
  names `normalZ()` too, and its remedy no longer says only `normalX()`, `normalY()` can be used. (#2603)
- FEniCSx: the desktop's default FEniCSx image is `vcell-fenics:0.4.1` (was `0.4.0`). In 3D, a moving membrane with
  species outside it or on it now has its own surface mesh rebuilt as it moves, its species carried over with their
  amounts kept (vcell-fenics ADR 028 increment 2), instead of stopping when that mesh degrades. A membrane the mesh
  cannot follow stops the run with an error that names the reason: `MembraneRemeshTooCoarse` (a groove or crease
  narrower than the mesh; the message suggests a finer mesh size; a sharp furrow at an ordinary mesh size ends this
  way by design), `MembraneRemeshContact`, `MembraneRemeshTooPoor` or `MembraneRemeshLoop`. Moving-mesh runs are
  reproducible bit for bit, and the method-of-lines integrators keep every species total to round-off. A moving-cell
  (force-balance) run shortens its time step when the front needs it (ADR 030) and stops ("cannot take a stable
  step"), naming the next step to try, only when even that cannot keep the front stable; VCell's own applications do
  not write moving-cell models yet. Results of runs without a moving boundary agree with 0.4.0 to 1e-14. The servers'
  pin (`htc_vcellfenics_apptainer_image`) is `vcell-fenics_singularity:0.4.1` on dev and stage (vcell-fluxcd #91,
  merged with this release) and in the prod configuration for the cutover (vcell-fluxcd #75, not yet merged). (#2602)
- FEniCSx: a 3D image geometry whose moving-boundary simulation has species outside the moving compartment or on its
  membrane is no longer refused, and a new simulation of one defaults to FEniCSx (it used the Moving Boundary
  solver). A server still on vcell-fenics 0.4.0 stops such a run at its start. Still refused on a 3D image: a moving
  membrane that carries all of the model's species, which FEniCSx would run without rebuilding its surface mesh
  (`FenicsSolver.loneMembraneOnA3DImageRefusal`). (#2602)
- Help: *FEniCSx Finite Element Solver* (the normal's Z component and which solvers read the normal; a new section,
  "When a moving-boundary run stops part-way", on each named stop; the 3D image limitation removed), *Running FEniCSx
  Simulations* (the 0.4.1 image) and *Surface Object Kinematics Properties Pane*. (#2602, #2603)
- Desktop: the welcome window says "Welcome, *name*" (or *Not signed in*, *Signing in...*, *Offline*) at the top right
  above the account buttons, has a footer like the model windows' status bar (notices left, memory right), and
  **Learn VCell** is renamed **Learn How to Use VCell**. While VCell waits for the browser to finish signing in at
  start-up, the welcome window shows *Signing in...* and a **Cancel** button instead of a separate notice window.
  The help page *Login* is updated. (#2600)
- Release docs: prod's minimum client version (`VCELL_CLIENT_MINIMUM_VERSION`) will be the Jan 5 desktop's own
  version, set in its own vcell-fluxcd change once that release's installers are published and download (lead
  architect, 2026-12-16; it was to stay unset). Dev and stage keep the per-release rule. (#2601)

### Fixed
- A BioModel whose 3D surface moves along its normal can generate its math: it used to write the placeholder
  `normalZ_not_implemented()`, an unknown function, and math generation failed. (#2603)
- Tests: `AnonymousLimitObserveQueueTest` waits for the limiter's counts rather than for its queue to empty, which
  raced on slower CI runners (test only). (#2602)

### Notes for API consumers
- No `/api/v1/` or `/api/v2` schema changes in this build.
- VCML and math XML: `normalZ()` is a new math function name. A math that calls it does not load in an older desktop,
  server or command-line tool. No stored model contains it before this build (such math could not be generated). On
  prod the Jan 5 desktop will be the minimum client version (#2601), so no older master-line desktop meets such math
  there. Dev and stage have no minimum set: desktops older than this build cannot open a model saved with it.
  (#2603)
- `/api/v2` client functions (`ClientFunctions.ALLOWED_CALLS`) still list `normalX` and `normalY` only; no data path
  evaluates a membrane normal. (#2603)

## [8.3.14.01] - 2026-12-15

**Highlights.** FEniCSx moves to vcell-fenics 0.4.0, on the desktop and on the dev and stage servers. On a 3D
analytic geometry, a moving membrane with species outside it or on it now remeshes as it moves instead of stopping at
the first tangle, and membrane species on a 3D front that moves along its normal dilute evenly. Error reports sent
over `/api/v2` (the dev and stage desktops) reach VCell support again: none had been delivered since that path
opened. They now go out from `"vcellserver" <VCell_Support@uchc.edu>`, and the desktop tells the user when a report
could not be sent.

### Changed
- FEniCSx: the desktop's default FEniCSx image is `vcell-fenics:0.4.0` (was `0.3.0`). On a 3D analytic geometry a
  moving membrane with species outside it or on it now remeshes both sides as it moves, instead of stopping at the
  first tangle; a membrane that is stretched or crowded still stops, saying its surface mesh has degraded, until
  vcell-fenics renews the membrane's own surface mesh. Membrane species on a 3D front that reads the normal dilute
  evenly (a fitted normal, vcell-fenics ADR 029). Prescribed fronts are second order in time, a failed solve stops
  the run with a message, and a stride never exceeds the time step. Results of runs without a moving boundary are
  unchanged. The servers' pin (`htc_vcellfenics_apptainer_image`) is `vcell-fenics_singularity:0.4.0` on dev and
  stage (vcell-fluxcd #90), and 0.4.0 in the prod configuration for the cutover (vcell-fluxcd #75, not yet merged).
  Known limit: VCell math has no `normalZ()`, so a 3D front moving along its normal can read only the normal's X and
  Y components (#2598). (#2597)
- FEniCSx: a 3D image geometry with species outside the moving compartment or on its membrane is still refused
  before the run; only the refusal's reason changes (0.4.0 remeshes the 3D volume on both sides but not yet the moving
  membrane's own surface, which an image membrane needs). (#2597)
- FEniCSx: a moving membrane that carries all of the model's species and moves along its own normal (`normalX()`,
  `normalY()`) is refused before the run, with a remedy, and a new simulation of it defaults to the Moving Boundary
  solver. FEniCSx stopped it at its start before (vcell-fenics 0.3.0 and 0.4.0 alike). (#2597)
- Help pages *FEniCSx Finite Element Solver*, *Running FEniCSx Simulations* (the 0.4.0 image) and *Kinematics*
  (FEniCSx runs image geometries too) updated. (#2597)

### Fixed
- `/api/v2` error reports reach VCell support. They were mailed from the bare name `vcellserver`, which the mail
  client refuses, so every report since 8.3.12.01 was answered `503` and none was delivered. The sender is now
  `"vcellserver" <the site's support address>` (`VCELL_SMTP_EMAILADDRESS`, default `VCell_Support@uchc.edu`; property
  `vcell.api.support.error-report-from`), and a sender or recipient the mail client would refuse stops vcell-rest at
  startup instead. A new test sends reports through the real mail client to an SMTP server in the test. (#2596)
- Desktop: when a report the user chose to send is not accepted, over `/api/v2` or v0 `/contactus`, a message now
  says so and gives VCell support's address ("Your report could not be sent. Please email it to
  VCell_Support@uchc.edu."); before, the failure was only logged. (#2596)

### Notes for API consumers
- No `/api/v1/` or `/api/v2` schema changes in this build.
- `POST /api/v2/support/error-reports` now delivers what it accepts with `202`; before this build it answered `503`
  for every report. (#2596)

## [8.3.13.01] - 2026-12-12

**Highlights.** FEniCSx runs moving-boundary models on image-based geometries (vcell-fenics 0.3.0, now the default
FEniCSx image): in 2D as on an analytic geometry, in 3D with every species inside the moving compartment. On dev and
stage, four more parts of the desktop can talk to `/api/v2` instead of RPC or `/api/v0`: post-processing results, the
species and reaction dictionary, and error reports for VCell support, plus exports of tables and volumes on dev only.
All four switches are off in prod installers. Post-processing results of runs with many saved times are no longer slow
to list or to refuse. `/api/v2` marks its 28 RPC-shaped operations as transitional: they will be replaced after the
Jan 5 cutover and must not be built on. The surface viewer's Define ROI no longer crashes on a surface with no
membrane mapped to it.

### Added
- Desktop: post-processing results (the post-processing tab, the "Data Processing Output" statistics plot,
  VirtualFRAP import) over `/api/v2` behind `-Dvcell.desktop.dataV2.postProcessing` (default off: RPC). The installers
  set it per site: on for dev and stage, off for prod until the release candidate decides. New per-site gate
  `_client_datav2_postprocessing_enabled` in `docker/swarm/serverconfig-uch.sh` (site config key
  `VCELL_DATAV2_POSTPROCESSING_ENABLED`). A time series larger than one v2 call carries (16 variables, 65,536 indices,
  a 64 KB body, the values one call reads) is split into several calls and put back together, so it answers as RPC
  does; so are statistics larger than one response (`statisticsFromTimeIndex`, a page at a time), and values and time
  series read no statistics at all. (#2554)
- Desktop: with the new exports switch on (`vcell.desktop.dataV2.exports`; installer gate
  `VCELL_DATAV2_EXPORTS_ENABLED`, on for dev only; stage and prod follow the prod decision), an export
  of a simulation's results as a table (CSV, HDF5) or a volume (NRRD, UCD, VTK, PLY) is sent to
  `POST /api/v2/data/exports/{format}` instead of RPC, its progress comes from
  the `/api/v2` event feed (and `GET /api/v2/data/exports/{id}` when the feed is silent), and the file is streamed
  to disk through the signed-in session. Images and animations, N5 exports and exports of merged datasets keep the
  old path for now. (#2574)
- FEniCSx: moving-boundary applications on image-based geometries are offered (vcell-fenics ADR 025;
  vcell-fenics 0.3.0, to which the FEniCSx image pins move).
  In 2D as on an analytic geometry; in 3D only with every species inside the moving compartment, which VCell checks
  before the run: a 3D image geometry with species outside the moving compartment or on its membrane is a new
  refusal, of models that no VCell solver ran before. A new simulation of such an application defaults to FEniCSx.
  The moving membrane's shape (one closed curve or surface) is checked by the solver on its mesh.
  The Moving Boundary solver's refusals now send the user to FEniCSx (only when FEniCSx would take the simulation),
  and the error dialog shows each FEniCSx or Moving Boundary refusal's remedy under its message. (#2578; issue #2262)

### Changed
- Desktop: error reports (signed in or not) go to `POST /api/v2/support/error-reports` instead of v0 `/contactus` when
  `-Dvcell.desktop.errorReportsV2=true` (CD-118). The dev (`alpha`) and stage (`test`) installers are built with it
  **on**; prod (`rel`) installers keep it **off** until the Dec 29 release candidate decides. New per-site gate
  `_client_errorreports_v2_enabled` in `docker/swarm/serverconfig-uch.sh` (site config key
  `VCELL_ERRORREPORTS_V2_ENABLED`, install4j compiler variable `errorReportsV2Enabled`); every step falls back to
  `false`. A report the server accepts with `202` is no longer logged as a failure. (#2546)
- Desktop: the species and reaction dictionary (the reaction wizard's species and reaction searches, the BioModel
  list's species filter, and copying a reaction from a saved model) goes over API v2 when
  `-Dvcell.desktop.dictionaryV2=true`: on in dev and stage installers, off on prod until the switch is turned on
  there (RPC is its off position). A new per-site gate, `_client_dictionary_v2_enabled` in
  `docker/swarm/serverconfig-uch.sh` (site config key `VCELL_DICTIONARY_V2_ENABLED`, install4j compiler variable
  `dictionaryV2Enabled`), carries it into the four launcher vmoptions blocks. The dialogs are unchanged. Over v2 the
  BioModel species filter ignores case, and the searches return at most 1,000 dictionary names, 10,000 BioModels and
  5,000 reactions (plan D-21, §5.1.1 G10). A slash typed in a species search or the species filter now matches
  itself, over RPC too (it failed with a database error before). (#2556)
- Desktop: the data viewer reads a simulation's post-processing image variables over `/api/v2` `field-values`
  instead of RPC, whenever `vcell.desktop.dataV2` is on. (#2554)
- Desktop data (with `vcell.desktop.dataV2`): a moving boundary point object's position is read over `/api/v2`
  field values (FM-20); a nonspatial or undetermined variable of a spatial result is refused with a message instead
  of being read over RPC (FM-21; its time series once `vcell.desktop.dataV2.timeSeries` is on too). (#2554)
- The desktop's default FEniCSx image is `vcell-fenics:0.3.0` (was `0.2.0`). The servers' pin
  (`htc_vcellfenics_apptainer_image`) is `vcell-fenics_singularity:0.3.0` on dev and stage (vcell-fluxcd #89). (#2578)
- `/api/v2`: the 28 operations that are as-is ports of RPC calls are marked transitional (`x-vcell-transitional: true`
  and a "Transitional (RPC-shaped)" banner at the start of each description), with a paragraph in the spec's
  `info.description`, the Simulation data and Dictionary tag descriptions, a new style guide §0, and three Spectral
  rules in the `api-contract` job that hold the list to those 28. Descriptions and `x-` extensions only; see Notes for
  API consumers. (#2590)
- OpenAPI: the **Exports** tag is declared after Simulation data, before Admin (CD-108 order); a test now fails any
  tag left out of the order. (#2581)
- Operator tooling: `tools/release/send-broadcast.sh` checks a `--base-url` against the named site (a known site
  host must belong to that site, and a prod host needs `--confirm-prod`), and checks the v2 announcement's stored
  size before sending. (#2585)
- Developer tooling, the desktop's local debug bridge (off unless `-Dvcell.debugBridge=true`, loopback only, off in
  installers): queries scoped to a window (`window=`, `within=`) with a compact output; unknown or repeated
  parameters refused with a 400 naming them; acting endpoints report new and closed windows and exceptions;
  `/waitFor` waits on text, a new window or the session state; new `/session` and `/checkList`; `launch-client.sh`
  takes `--home`, `-D` options, `--client-name` and `--switches`, and runs repo modules from `target/classes`
  (#2589). An action blocked by a modal dialog returns `pending` with the dialog instead of hanging; new `/dialogs`,
  `/answer` and `/sysprop` (an allowlist of `vcell.desktop.*` and the two installer feature gates) (#2591).
- Docs: the API v2 migration plan's RPC-free gap table refreshed to 2026-12-11, review round 11 recorded with its
  corrections, and a release checklist step for the RPC-free check. (#2580, #2583, #2588)

### Removed
- Desktop: the unused client wrappers `findReferences`, `getBoundSpecies` and `getDictionaryReactions` (RPC B6, B8,
  B10) are deleted from `DocumentManager` and `ClientDocumentManager`. The server handlers, proxies and allowlist
  entries are kept (plan §5.1.1 G16). (#2582)

### Fixed
- API v2 post-processing info (P1) answers its `413 too-large` from the catalogue, before reading every statistic's
  values: an over-limit request on a run of many saved times no longer costs that read. Answers are unchanged.
  (#2594)
- A dataset's variable list (RPC `getDataIdentifiers`, API v2 `info`) and post-processing images and time series no
  longer read every post-processing statistic's values: one HDF5 dataset per saved time, which took minutes and most
  of the heap on a run of ~16k times (seen on dev, 2026-12-11). Only the statistics read itself (RPC's post-processing
  info, API v2 P1) reads them; RPC's answers are unchanged. (#2586)
- API v2 exports: a job failed as stale while it waited in the export pod's queue is no longer run afterwards (it left
  an orphaned file); the staleness sweep counts from the job's start, not its claim, and never fails a job waiting in
  its own pod's queue; a job unchanged for `vcell.export.timeout` + 1 h stops counting toward a user's active
  exports (was a fixed 5 h); a completion arriving after a timeout is dropped quietly instead of failing with an error. (#2587)
- The `/api/v2` announcement and the event log's payloads keep characters that Windows-1252 lacks (arrows, emoji and
  the like): they are stored as ASCII escapes and read back as the original text. Before, the database replaced them
  with `¿`. Rows written before read back as they were. (#2585)
- Desktop: in a 3D simulation's Surface View, Define ROI's Area of Interest no longer crashes on a surface with no
  membrane mapped to it; such a surface is listed under its geometry name. Apply with a blank analytic expression
  asks for one instead of logging parse errors, and the dialog's fields have labels for keyboard use. (#2579)

### Security
- Use bound parameters in dictionary queries (`/api/v2/dictionary` and the RPC dictionary methods). (#2592)
- Refuse browser-originated requests to the desktop's local debug bridge. (#2593)
- Desktop sign-in: don't log the token request parameters. (#2585)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.
- `/api/v2` (descriptions and extensions only; no path, parameter, schema or behaviour change; `info.version` stays
  `2.0.0`): **28 operations are transitional**, marked `x-vcell-transitional: true` with a description that starts
  "**Transitional (RPC-shaped).**": the 3D viewer's VTU, FEniCSx bundle and Chombo mesh file operations; the
  non-spatial tables, Langevin and NFSim operations; the three post-processing operations; the six time-series,
  region-statistics and line-scan queries (on simulations and on field data); and every Dictionary operation. They
  are temporary ports of RPC calls for the Jan 5, 2027 desktop, not the final shape of the API. Do not model new
  clients or endpoints on them; each will be replaced by properly designed resources after the cutover. They are
  exempt from additive-only for their retirement: a transitional operation is marked `deprecated` (with `x-sunset`)
  when its replacement ships, and removed once telemetry shows no callers. The other 62 operations, including the
  per-format exports, `getExportFile` and `getMyAccount`, are final. The contract gate
  (`tools/oasdiff/check-breaking.sh`) now allows removing an operation the base spec marks transitional, and still
  refuses any other breaking change to one. Generated clients: doc comments only. (#2590)
- `/api/v2`: the **Exports** tag moves before Admin in the spec's tag list; the generated clients are unchanged.
  (#2581)
- `PUT /api/v2/admin/announcement`: the message is also refused with `400 too-long` when its stored form (each
  character outside ASCII as a 6-byte escape, an emoji 12) or its event payload is over 4,000 bytes, so a message
  of mostly non-ASCII characters can be refused below 1,000 characters. The description still says "at most 1000
  characters". (#2585)
- `GET …/post-processing` (P1): an over-limit request gets the same `413` text as before, without the cost of reading
  the statistics first. (#2594)

## [8.3.12.01] - 2026-12-11

**Highlights.** The server side of several more `/api/v2` areas: a species and reaction dictionary, post-processing
results, moving-boundary point variables, error reports for VCell support, and exports (built, but off until a site
turns them on). Functions that read field data now see a replaced field data set at once. VCML saved to the VCell
database keeps characters outside Windows-1252 (superscripts, Greek letters, other scripts) instead of losing them.
On dev and stage, the desktop reads time plots, region statistics and line scans, its events, and its signed-in
identity over `/api/v2`; these switches are off in prod installers. The desktop's testing framework is removed.
VirtualFRAP imports VCell post-processing data again.

### Added
- API v2: the species and reaction dictionary (tag **Dictionary**, feature groups `dictionary.species` and
  `dictionary.reactions`), a thin v2 of RPC `getDatabaseSpecies`, `getUserReactionDescriptions`,
  `getReactionStepInfos` and `getReactionStepAsModel`. The endpoints are listed under Notes for API consumers.
  (#2555)
- API v2: post-processing results, thin v2 of RPC `doDataOperation` (docs/api-v2-exports-postprocessing-design.md §5):
  `GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/post-processing` (times, statistics with their values,
  image grids), `…/post-processing/images/{variable}?timeIndex=` (one image, JSON or Arrow) and
  `POST …/post-processing/time-series/query` (values at pixels over a window of post-processing times, JSON or Arrow).
  Answers equal RPC's; public results readable signed out. `info.outputs.postProcessing` says whether a run has them
  (`400 no-output` otherwise). Capability feature `data.post-processing`; `vcell.api.data.post-processing=false`
  turns the endpoints off. (#2536)
- API v2 `GET …/post-processing`: optional `statisticsFromTimeIndex` reads the statistics a page at a time (as many
  whole times as fit within `json-max-values`); at or past the last time, the times and images without statistic
  values, which are not held to the page limit. Without it, P1 is unchanged (`413` when the statistics do not fit).
  (#2557, #2566)
- API: `POST /api/v2/support/error-reports` (`createErrorReport`, tag **Support**) takes an error report for VCell
  support, from a desktop signed in or not, and mails it as `POST /api/v0/contactus` does (same address, sender
  `vcellserver`, subject and layout); `202` once the mail server has it, `503` with `Retry-After` when it cannot or does not answer within
  30 s (`vcell.api.support.error-report-send-timeout`); `400` for layout-2 parts without `reportVersion` 2. Public; for
  callers who are not signed in it costs the heavy anonymous weight (10 tokens, as each report is an email). The body
  is at most 4 MB (`vcell.api.support.error-report-max-bytes`; `411` without `Content-Length`, `413
  request-too-large`, code `too-many`, over it); nothing of a report is logged. New feature group
  `support.error-reports`. The desktop moves to it in a later release; `/api/v0/contactus` stays for released
  desktops (CD-118). The sender is `vcell.api.support.error-report-from` (default `vcellserver`). (#2545, #2576)
- API v2 exports (docs/api-v2-exports-postprocessing-design.md §4), **off by default**: twelve
  `POST /api/v2/data/exports/{format}` (`csv`, `hdf5`, `n5`, `nrrd`, `gif`, `animated-gif`, `jpeg`, `quicktime`,
  `ply`, `ucd`, `vtk-image`, `vtk-unstructured`; tag **Exports**), `GET /api/v2/data/exports/{exportJobId}` and
  `GET …/{exportJobId}/file/{fileName}`, a thin v2 of RPC `makeRemoteFile`. A request takes an `Idempotency-Key`, is
  checked whole (read access on every simulation it names, times, variables, options) before anything is queued, and
  a user has at most 4 active exports (`429`). Only the creator reads a job and downloads its file, which re-checks
  read access and supports `Range`. The job is a row in the new table `vc_exportjob` (additive DDL, applied to the
  shared database 2026-12-11; request and problem text stored as ASCII); the export pod runs it from its own Artemis
  address, `export.request.v2`, separate from v1's `export.request.queue`. v1 exports are unchanged. Turned on by
  `vcell.api.data.exports.enabled` (`VCELL_API_DATA_EXPORTS_ENABLED`); off, every endpoint answers `404` and
  `data.exports` is not listed in the capabilities. Not yet: display masks for image and animation exports, N5 (a v2
  N5 job fails with a clear problem), and the retention sweeper. (#2550, #2561, #2562, #2569, #2570, #2573)

### Changed
- API v2 data: a moving boundary point object's position variables (kind `point`) are served by field values (one
  value, `kind: point`; a `subdomain` is `400 invalid-value`) and by the time-series query (`indices: [0]`), equal to
  RPC's blocks. Generated clients: only the `FieldValues` and `IndexPoints.indices` descriptions change (FM-20).
  (#2572)
- Generated clients (Java, Python, Angular): `getPostProcessingInfo` takes the optional `statisticsFromTimeIndex`;
  the Java client's method gains an `Integer` parameter before `ifNoneMatch`. (#2565)
- Desktop: time plots, region-statistics plots, kymographs and line scans read results over API v2 when
  `-Dvcell.desktop.dataV2.timeSeries=true` (installer gate `VCELL_TIMESERIES_V2_ENABLED`: on in dev and stage
  installers, off for prod until the lead architect turns it on). Long jobs are read in time windows with progress and
  can be cancelled between windows; time statistics are not offered over v2. The surface movie reads one frame at a
  time. **Release notes:** time plots of functions of time are now evaluated at the plotted time (RPC used the wrong
  time when plotting from a later saved time or with a step); region statistics count only elements in the variable's
  domain, and a NaN value makes min and max NaN; on Chombo results "no value" is NaN instead of 1.23456789e300;
  moving-boundary time plots of small regions, which failed, work. (#2528)
- Desktop, time series over API v2 (switch on): a request over one query's limits (more than 64 series, more than
  65,536 points in a series, or a large index list) is split into several v2 queries instead of going to RPC, and
  statistics of a volume-region or membrane-region variable are computed in the desktop from its v2 values, equal to
  RPC's. Only other result formats, contour selections and kymographs or line scans across a membrane on a
  volume-region variable still use RPC. (#2553)
- Desktop: with the new events switch on (`vcell.desktop.eventsV2`; installer gate `VCELL_EVENTS_V2_ENABLED`, on for
  dev and stage, off for prod until the release candidate decides), a signed-in session's connection check is its
  `/api/v2` event poll, and it reads `/api/v0/events` only while an export or background time series it sent over
  RPC waits for its events. With every other `/api/v2` switch on, it makes no `/api/v0/events` request. Notices to
  these desktops go through the `/api/v2` announcement; `send-broadcast.sh --to legacy` does not reach them (EV-1).
  (#2552)
- Desktop: with the new identity switch on (`vcell.desktop.identityV2`; installer gate `VCELL_IDENTITY_V2_ENABLED`,
  on for dev and stage, off for prod until the release candidate decides), a signed-in connection learns its user
  from `GET /api/v2/users/me` and the power-user checks read it there instead of RPC `getSpecialUsers`; the legacy
  `/api/v0` token is requested only when an RPC or a v0 `/events` read first needs it (G8, G9). (#2560)
- `/api/v2` contract rulings of 2026-12-10 (`docs/api-v2-contract-defaults.md`, PR #2537): the contract's open
  defaults are settled before it freezes for the Jan 5 release. Wire changes are listed under Notes for API
  consumers. (#2543, #2547, #2548)
- `/api/v2` data: outside its domain, a Chombo function's value is now missing (`null` in JSON, a cleared Arrow
  validity bit), as on finite-volume results; it was NaN. Chombo results cannot tell that from a NaN the expression
  produces inside the domain, so every NaN of a Chombo function is sent as missing (stated in the schema). The desktop
  is unaffected (it fills missing Chombo values with NaN, as RPC returns them). (#2543, #2548)
- API docs (description text only; no contract change): the anonymous `429` text in the spec now gives the real
  per-address concurrency, 64 at once (was "4 at once"); the time-series, region-statistics and line-scan operations
  say they serve finite-volume, Chombo and moving-boundary results (was "Finite-volume results only"). Design and
  config comments brought in line with the code (the fix list of the API v2 contract-defaults ruling sheet, #2537).
  (#2538)
- Operator tooling: `tools/release/send-broadcast.sh` gains `--to legacy|v2|both` (default `legacy`, as before).
  `--to v2` sets, shows or clears the site's `/api/v2` announcement as a VCell administrator (token from
  `--token-file` or `VCELL_API_TOKEN`, never printed); `--to both` sends one notice both ways, v2 first, so it reaches
  8.1 desktops and desktops with the events switch on alike. `--dry-run` prints the requests with the token redacted.
  Sending to prod now needs `--confirm-prod`. Usage and how to get an admin token: `tools/release/README.md`. (#2571)

### Removed
- Desktop: the numerics testing framework (File > Testing Framework..., shown only to the VCell test account) is
  removed, with its window and the client calls it alone made (`getTestSuite`, `getTestSuiteInfos`,
  `getSimulationXML` and the test-suite operations of `doTestSuiteOP`). The server's RPC handlers, their allowlist
  entries and the testing framework's database tables and rows are kept (plan D-21, amended 2026-12-10). Picking a
  geometry from another model is unaffected (it goes over `/api/v2`). (#2551)
- Desktop: the Simulation Jobs dialog no longer sends any query over RPC (`getSimpleJobStatus`). Its queries all go
  over `/api/v2`; one that `/api/v2` cannot answer, or one made while not signed in, is refused with a message ("Sign
  in to VCell to view your simulation jobs."), and the dialog now shows a failed query's own error (it used to show
  a NullPointerException) (plan §5.1.1, G12). (#2551)

### Fixed
- VCML saved to the VCell database (the stored model XML and its metadata) keeps characters that Windows-1252 lacks
  (superscripts, Greek letters, CJK and the like): on Oracle they are written as XML character references, which load
  as the original text. Before, the database replaced each with `¿` or a lookalike, and the original was lost.
  Windows-1252 text is stored byte for byte as before; names and other plain-text columns are not covered yet. (#2563)
- VirtualFRAP's import of a VCell simulation's post-processing data failed ("Call isAllTimePoints or
  isSpecificTimePoints before using this method"), and a 3D image would have imported its first plane rather than the
  chosen slice: the post-processing reader again answers every time for an all-times request, and one slice or
  specific indexes when asked (as before it was rewritten). Time series of post-processing variables read through
  `SimulationData` get the values at their indexes again, not whole images. A post-processing image that is not
  square again reports its width as x and its height as y (they were swapped, shearing the image in the
  post-processing viewer, VirtualFRAP and exports; API v2's post-processing image sizes too). (#2558)
- Post-processing time plots (the PDE data viewer's "Post Processing" tab, RPC `doDataOperation` time series): a time
  window that does not start at the first post-processing time, or a time step above 1, failed with an error; a request
  whose variables have different numbers of points failed, or gave extra rows of zeros; a step of 0 never answered.
  They now answer each selected time's values at each variable's own points (step 0: the start time only, as other
  time series). The whole window with step 1 and one point count is unchanged
  (`docs/api-v2-exports-postprocessing-design.md` §3.4). (#2532)
- API v2: a function that reads field data (`vcField`), stored with the results or defined in a query, now reserves
  the memory of resampling a field data set larger than the results' mesh (GET and `POST …/field-values/query`, time
  series and line scans), and its cached values and `ETag` change when the field data set it reads is replaced under
  the same name. Before, the resampled set's own block was not counted, and a replaced set could be served from the
  field cache for up to 20 minutes (CD-19). (#2544)
- API v2 non-spatial results: a request waiting on another request's read of the same results table could, when that
  read failed, answer the other request's `503` as its own instead of reading the table itself; it now reads it
  itself. (#2575)

### Security
- Database service: improved access checks. (#2567)
- Error reports: performance hardening. (#2545)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.
- `/api/v2` (additive): new tags **Dictionary**, **Support** and **Exports**, and new capability feature groups
  `dictionary.species`, `dictionary.reactions`, `support.error-reports`, `data.post-processing` and `data.exports`
  (the last listed only on a site with exports turned on).
- `/api/v2` (additive): the species and reaction dictionary: `GET /api/v2/dictionary/compounds`, `…/enzymes`,
  `…/proteins`, `…/species-name-matches`, `…/reactions`, `…/reaction-sources` and `…/reactions/{reactionId}/model`.
  Signed-in callers with a linked account only, as over RPC. Compared with RPC, the BioModel species-name search ignores
  case; a reaction's model is readable when the caller can read a BioModel that contains it (RPC now checks read
  access on both too, #2567).
- `/api/v2` (additive): `POST /api/v2/support/error-reports` (public; see Added).
- `/api/v2` (additive): post-processing results under `…/jobs/{jobIndex}/post-processing` (see Added), and
  `statisticsFromTimeIndex` on `getPostProcessingInfo` (the Java client's method gains an `Integer` parameter).
- `/api/v2` exports are in the spec and the generated clients but **stay disabled** (every endpoint `404`, no
  `data.exports` capability) until a site sets `vcell.api.data.exports.enabled=true`. New problem types
  `not-complete` (409), `export-expired` (410) and `idempotency-key-reused` (422); new `errors[].code` values
  `invalid-options` and `unsupported-selection`.
- `/api/v2` data: a moving boundary point variable (kind `point`) is served by field values and the time-series query
  (see Changed).
- `/api/v2` (breaking, dev and stage only): `VariableKind`'s value `postprocessing` is now `post-processing`, spelled
  as in `FunctionOrigin` and `VtuDomainKind`. A client built before this reads the new value as `unknown`. An older
  8.3.x dev or stage desktop then lists a simulation's post-processing variables as variables of unknown type in the
  results viewer's variable list (its Post Processing tab is unaffected); prod 8.1 desktops do not use `/api/v2`.
- `/api/v2` (breaking): every size or work cap answers `413`. A field-values query body over 64 KB
  (`…/field-values/query`, on simulations and on field data) and a 3D-viewer bundle query body over 1 MB are now
  `413 request-too-large` with `errors[{field: "body", code: "too-many"}]` (were `400 too-many`); a client function
  over the work limit (`vcell.api.data.function-max-work`) and a 3D-viewer samples query whose one JSON row is more
  values than one JSON reply are now `413 too-large` (were `400 too-many` and `400 invalid-value`). So are a client
  function over the complexity limit (10,000 operations or 250 levels with its functions substituted; `errors` still
  names the function with code `too-many`) and a located-samples query whose first row is more values than one reply
  (were `400`). `400 too-many` remains for counts inside a request of valid size (more than 50 functions, too many
  indices). A line scan over the server's JSON limit (`json-max-values`, unreachable at the default 100,000) is now
  `413 too-large`.
- `/api/v2`: the `errors[].code` values are catalogued (`FieldError` constants; the full list is in the spec's
  `FieldError.code` description and style guide §9.3). No code changed.
- `/api/v2`: the anonymous `429` text no longer quotes numbers; the member `reason` (`rate`, `hourly`, `concurrency`)
  says which limit applied.
- Spec: `info.version` is now `2.0.0` (was `1.0.1`; style guide §6.1's scheme) and the placeholder `termsOfService`
  is removed. Generated clients show it in their READMEs and file headers only; their package versions are unchanged.
  The v2 tags keep their names (they are class names in the generated clients) and are declared in a fixed order,
  Simulation data after Simulations. Description text added: `no-results` 404s, JSON or Arrow negotiation on bulk
  reads, `FieldValues.kind`, short pages on job and reference listings, run-request retention.
- `/api/v2` anonymous limits (CD-116, ruled 2026-12-11): the anonymous share of in-flight bytes stays 96 MiB of
  256 MiB, so functions with field arguments on public 3D results above roughly 3.5-5M elements need sign-in; stored
  variables and functions without field arguments of every public spatial result measured on dev read signed out.
  No setting changed. (#2576)
- Desktop switches: the new events (`VCELL_EVENTS_V2_ENABLED`), identity (`VCELL_IDENTITY_V2_ENABLED`) and time-series
  (`VCELL_TIMESERIES_V2_ENABLED`) installer gates default off and are off for prod; dev and stage installers turn them
  on.

## [8.3.11.01] - 2026-12-10

**Highlights.** `/api/v2` now serves time series, region statistics and line scans of finite-volume, Chombo and
moving-boundary results (and field data), with JSON and Arrow answers. `GET /api/v2/users/me` returns the signed-in
user's VCell account and roles, and the unused v1 `getMe` is removed. Support staff can read the simulations, results
and geometry of models shared with VCell support. A new simulation of a moving-boundary application now defaults to
FEniCSx where FEniCSx can solve it. While a run is still writing its results, the results show as "not available yet"
instead of a server error, and the "all times" display range on results without post-processing output turns itself off
with a warning instead of failing.

### Added
- API: `GET /api/v2/users/me` (`getMyAccount`) answers the signed-in user's VCell account: `linked`, `userId`,
  `userName`, `linkedAt` and `roles` (`admin`, `power-user`, `publication-editor`, `support`). Roles come from VCell's
  database (`vc_specialusers`), never from a claim in the sign-in token, and a change shows within a minute. A login
  with no linked VCell account gets `200` with `linked: false` and no roles; anonymous callers get `401`. New feature
  group `users.me` in `GET /api/v2/capabilities` (`docs/api-v2-identity-events-design.md`, build step 1).
- API v2: time series, region statistics and line scans (docs/api-v2-time-series-design.md):
  `POST /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/time-series/query`, `…/region-statistics/query` and
  `…/line-scan/query`, and the same under `/api/v2/data/field-data/{fieldDataId}`; JSON, and Arrow for the first two.
  Finite-volume, Chombo and moving-boundary results. Caps (413): a 1 MB body, 64 series or regions, 65,536 points, 2^24 result values and
  2^27 values read (a quarter for signed-out callers). Capability feature `data.time-series`.

### Changed
- `/api/v2`: support read access extends to a shared model's simulations and geometry. For a model a user has shared
  with VCell support, support staff can now also read its simulations' results and run status and its geometry, as
  any reader of the model can; still read-only (no save, delete, sharing, curation, start or stop).
- RPC `getSpecialUsers` returns only the caller's own entries (the same type, so every released desktop reads it
  unchanged: both of its callers ask only whether the signed-in user is a power user). Server code that needs every
  user's entries reads them in-process (`docs/api-v2-identity-events-design.md` ID-3).
- API v2 region statistics follow the statistics contract P-4 (TS-7), so they can differ from the desktop's RPC
  answers: only elements in the variable's own domain count (with `count` and `missingCount`); a NaN value makes `min`
  and `max` NaN; each region of a request uses its own variable's weights (RPC used the first variable's, and failed when
  regions differed in length). A function of time read from a time other than the first saved one, or with a step, is
  evaluated at the time read (RPC evaluated it at the wrong saved time).
  On Chombo results the solver's "no value" sentinel is NaN in time series and missing in region statistics (FM-8;
  RPC returned it as the number 1.23456789e300). Moving-boundary time series of small regions, which fail over RPC,
  are served.
- Desktop: a new simulation of moving-boundary math (in a BioModel application or a MathModel) defaults to FEniCSx
  when FEniCSx is offered (`vcell.fenics.enabled` is not false) and solves it (no refusal: 2D or 3D analytic geometry,
  one moving membrane, every species diffusing, math stating `Dilution`); otherwise to Moving Boundary, as before. Its
  settings are those the solver list sets when FEniCSx is picked there. Saved simulations, copies and the database
  read path keep their solver (`SolverDescription.getDefaultSolverDescription(Simulation)`); no wire or server change.

### Removed
- API consumers: `GET /api/v1/users/me` (`getMe`) is removed, with its `Identity` schema, from the spec and the
  generated Java, Python and TypeScript clients (`UsersResourceApi.getMe`, `get_me`). No VCell client called it. Use
  `GET /api/v2/users/me` (`getMyAccount`) for the signed-in user's account and VCell roles; `GET
  /api/v1/users/mappedUser` stays for now (`docs/api-v2-identity-events-design.md` ID-9).

### Fixed
- Desktop results viewer: choosing the "all times" display range on a spatial result without post-processing output
  (MovingBoundary, FEniCSx, spatial Smoldyn) failed with "Failed to open file 'SimID_…_.hdf5'. Is it a HDF5 file?".
  It now turns "all times" off with the usual "has no PostProcessing Data" warning, as before 7.5.0.109. The server
  answers a request for post-processing info with "none" when the run wrote no post-processing file, and a request for
  its values with "has no post-processing output". Server results are fixed by the server update alone; local
  (quick-run) results need the new desktop.
- Data service: showing the results of a running moving-boundary (or Chombo) simulation could fail with "Reading the
  description of simulation … failed: Unexpected server error" (`500` on `/api/v2/data/.../info`). The solver writes
  its HDF5 results file on a batch node, and over NFS the data service can see the file before its header arrives
  (seen on dev for the first ~30 s of a run). While the run is not done, `/api/v2` info, mesh, field values, time
  series and the other data reads now answer `404 no-results` ("still being written … Try again shortly") instead of
  `500`; a run that has ended keeps the `500`. The desktop shows "The results of '…' are not available yet" as a
  notice, not an error. RPC behaviour change: a failed read of a results mesh file no longer sticks in the data
  service's cache (a later read at the same modification time parsed nothing and answered no mesh); it is read again.

### Notes for API consumers
- `/api/v1`: `GET /api/v1/users/me` (`getMe`) and its `Identity` schema are removed from the spec and the generated
  Java, Python and TypeScript clients; use `GET /api/v2/users/me` (`getMyAccount`). No other `/api/v1/` schema changes
  in this build.
- `/api/v2`: new `GET /api/v2/users/me` (capability feature `users.me`) and the time-series, region-statistics and
  line-scan queries (capability feature `data.time-series`). v2 region statistics follow contract P-4 and can differ
  from the RPC answers (see Changed).
- `/api/v2` data: a results file that a running simulation is still writing is now `404` `no-results` instead of
  `500`; a request for post-processing info on a result with no post-processing file answers "none".
- RPC: `getSpecialUsers` returns only the caller's own entries (same type; released desktops are unaffected).

## [8.3.10.01] - 2026-12-09

**Highlights.** Dev and stage desktop installers now read non-spatial results (ODE, stochastic, NFSim, SpringSaLaD)
and the 3D viewer's data over `/api/v2`, so signed-out users of those sites can open public non-spatial results and
view public FEniCSx, Chombo and moving-boundary results in the 3D viewer; prod installers keep both switches off until
the Dec 29 release candidate decides. `rest-data` keeps per-pod caches of parsed non-spatial tables and FEniCSx meshes
for faster re-reads. RPC data reads and `/api/v0/simdata` check read access by the same rules as `/api/v2`. Export ids
are now random, and an optional export file retention sweep is available, off by default. FEniCSx gets help pages and
is listed as "FEniCSx Finite Element". Functions of Chombo results now open in the 3D viewer, and the RPC wire
pins restore the desktop's job list for running jobs.

### Added
- Desktop (#2504): the 3D viewer's data can be read over `/api/v2` (thin v2 step 10,
  `docs/api-v2-3d-viewer-data-design.md`), behind a new switch that is **off by default**:
  `-Dvcell.desktop.dataV2.viewerData=true`. With it on, the FEniCSx bundle reads (file, files, samples, located
  samples) and the VTU reads of Chombo and moving-boundary results (variables, meshes, field values) go to the v2
  endpoints instead of RPC, with RPC's answers unchanged (an absent bundle file is still `null`, batched reads still
  answer a prefix). A signed-out user can then view public Chombo and moving-boundary results in the 3D viewer. With it
  off (the default) these calls stay on RPC.
- Desktop (#2520): a Chombo result's mesh is read over `/api/v2` (`meshes/{meshId}/chombo-file`) whatever the 3D viewer
  switch says (lead architect, 2026-12-09); only `-Dvcell.desktop.dataV2=false` sends it to RPC. A signed-out user can
  open public Chombo results in the 2D viewer with the 3D viewer switch off, as 8.1's guests could.
- Data service (#2523): an optional daily retention sweep for the legacy export directory, **off by default**
  (`VCELL_EXPORT_LEGACY_RETENTION_ENABLED`). When on, it removes export files (`<id>.<ext>` directly in the directory)
  older than `VCELL_EXPORT_LEGACY_RETENTION_DAYS` (default 30) by modification time, and is a dry run that only logs
  counts and bytes unless `VCELL_EXPORT_LEGACY_RETENTION_DRYRUN=false`. Sites that share an export volume enable it on
  one site only. See `docs/RELEASING.md` (export retention).
- Desktop (#2521): non-spatial results (ODE, stochastic, NFSim, SpringSaLaD) can be read over `/api/v2` (NS-6, desktop
  step 6 of `docs/api-v2-nonspatial-results-design.md`), behind a new switch that is **off by default**:
  `-Dvcell.desktop.dataV2.nonSpatial=true`. With it on, opening a non-spatial result reads its table
  (`…/tables/values`), the Langevin batch tables, the SpringSaLaD trajectory and the NFSim species from the v2
  endpoints instead of RPC (`getODEData`, `getLangevinBatchResultSet`, `getLangevinTrajectory`,
  `getNFSimMolecularConfigurations`), deciding from the dataset's `info` which to read, so an ODE open is two requests
  instead of four RPCs. A signed-out user can then open and plot public non-spatial results, as 8.1 guests could
  (`RELEASING.md` item 13). With it off (the default) these calls stay on RPC, and `-Dvcell.desktop.dataV2=false` turns
  it off too. Failures are reported, never retried over RPC.
- Help (#2517): pages for the FEniCSx finite-element solver (what it supports and does not, when to choose it), for
  running it on the servers or as a Docker quick run, and for the browser 3D field viewer. They are linked from the
  contents, Numerical Solvers, the Simulation Editor, the spatial results overview, Geometry and Kinematics, and the
  Solver tab's "?" for FEniCSx opens the FEniCSx page.
- Developers (#2503): the access rules the `/api/v2` documents endpoints will use (`AccessPolicy.isOwner`,
  `listPredicate`, `canReadVersion`, documents design build step 2). No endpoint and no DDL yet.

### Changed
- Desktop installers (#2522): dev (`alpha`) and stage (`test`) installers are now built with non-spatial results over
  `/api/v2` **on** (`-Dvcell.desktop.dataV2.nonSpatial=true`, NS-6), so a signed-out user of those sites can open and
  plot public ODE, stochastic, NFSim and SpringSaLaD results; prod (`rel`) installers keep it **off** until the Dec 29
  release candidate decides. A new per-site gate, `_client_datav2_nonspatial_enabled` in
  `docker/swarm/serverconfig-uch.sh` (site config key `VCELL_DATAV2_NONSPATIAL_ENABLED`, install4j compiler variable
  `dataV2NonSpatialEnabled`), carries it into the four launcher vmoptions blocks exactly as the 3D viewer data gate
  does; every step falls back to `false`.
- Desktop installers (#2509): dev (`alpha`) and stage (`test`) installers are now built with the 3D viewer's data over
  `/api/v2` **on** (`-Dvcell.desktop.dataV2.viewerData=true`), so a signed-out user of those sites can open public
  FEniCSx, Chombo and moving-boundary results in the 3D viewer; prod (`rel`) installers keep it **off** until the
  Dec 29 release candidate decides, after a soak on dev (lead architect, 2026-12-09). A new per-site gate,
  `_client_datav2_viewerdata_enabled` in `docker/swarm/serverconfig-uch.sh` (site config key
  `VCELL_DATAV2_VIEWERDATA_ENABLED`, install4j compiler variable `dataV2ViewerDataEnabled`), carries it into the four
  launcher vmoptions blocks, as the field viewer and FEniCSx gates do; every step falls back to `false`.
- Desktop installers (#2502): prod (`rel`) installers are now built with the browser 3D field viewer and FEniCSx **on**
  (`-Dvcell.fieldViewer.enabled=true`, `-Dvcell.fenics.enabled=true`), like dev and stage; both go live on prod at the
  Jan 5, 2027 cutover (team decision 2026-12-07, superseding #2471's prod default). The per-site gates stay in
  `docker/swarm/serverconfig-uch.sh` as a kill switch. Affects only prod installer builds.
- API v2 (`rest-data`, NS-7, #2505): re-reads of a non-spatial table (`GET .../jobs/{job}/tables/{table}`, ODE `values`
  and the SpringSaLaD batch tables) are answered from a per-pod cache of parsed tables instead of re-parsing the
  results file. The dev soak found re-reads of 173 MB and 612 MB `.ida` results 21x slower than RPC, whose data service
  caches the parsed block. The cache is keyed by the table's version (the `ETag`'s basis: the files' `stat`s and the
  task id), so a changed result is never served from it; it holds at most `vcell.api.data.table-cache-bytes` (64 MB),
  least recently used first, inside the existing `inflight-bytes` memory budget, and gives way to reads that need that
  budget. Concurrent reads of one table parse it once. A cached read reserves only what its response holds, not the
  parse's upper bound. RPC and the shared `Cachetable` are unchanged.
- rest-data (#2515): `located-samples/query` (B4, the 3D viewer's located FEniCSx samples) keeps parsed segment meshes
  for re-reads instead of re-parsing the VTU mesh on every request (new `vcell.api.data.mesh-cache-bytes`, 64 MB,
  retained from `inflight-bytes` like the non-spatial table cache; `vcell_api_data_mesh_cache_bytes` gauge). The dev
  soak found it slower than RPC D10 (p50 96 vs 56 ms) on a 23,205-tetrahedron moving mesh; on a mesh of that size a
  re-read now takes about half the time and allocates 10 MB less. Answers are unchanged.
- Exports (RPC and `/api/v1/export`, #2523): export job ids, which also name the export files, are now random positive
  63-bit values from `SecureRandom`, as decided for v2 exports (EX-4). They stay numeric (`long`), so desktops,
  the event mapper and the desktop's export history are unchanged; ids are now up to 19 digits long.
- Desktop (#2517): the FEniCSx solver is listed as "FEniCSx Finite Element", no longer "(Experimental)". Only the label
  shown changes; VCML and the database keep the name `FEniCSx`. `/api/v2` job summaries carry the label, so the former
  one is still recognized when mapped back (`SolverDescription.fromDisplayLabel`).

### Fixed
- Data service (#2519): functions of Chombo results in the 3D viewer (VTU field values,
  `/api/v2/data/.../vtu/field-values` and RPC `getVtuMeshData`) failed with `500` ("unable to find data for variable
  x"): the evaluation looked every name up as a variable stored in the cell's own domain. Functions are now evaluated
  as the 2D viewer evaluates them: `x`, `y`, `z` are the cell centre, `t` the time, a function of other functions is
  substituted, and a variable stored only in another domain is NaN there. A function that has no values on the VTU
  mesh (a size or field function, a Chombo membrane function, which RPC answered as all zeros) is now `400`
  `unsupported-variable` with the reason, shown by the desktop. Moving-boundary membrane variables answer "no VTU
  values" (`400`) instead of failing to evaluate (`500`).
- RPC wire (#2518): the desktop's jobs dialog (`getSimpleJobStatus`) reads job lists that include a running job
  again. `RunningStateInfo` and `RefinementRoi` are pinned back to their earlier `serialVersionUID`s (equal to
  8.1.9.03's), and the 32 other classes that reply carries are pinned at their current values (wire unchanged).
  `getSimpleJobStatus` is now in the wire gate's live scope.
- Desktop (#2517): each FEniCSx refusal now gives its own remedy instead of "Choose another spatial solver, or use an
  analytic geometry", which read as if image geometries were refused. A CSG geometry is told to convert to an image or
  analytic geometry, an image geometry in a moving-boundary application to use an analytic one, and the
  moving-boundary refusals (more than one moving membrane, non-diffusing species, math without Dilution) get remedies
  of their own.

### Security
- Data service (#2524): RPC data reads (results, field data, exports) check read access, by the same rules as `/api/v2`.
- Legacy API (#2526): `/api/v0/simdata` checks read access to a simulation's results, by the same rules as `/api/v2`.

### Notes for API consumers
- No `/api/v1/` schema changes in this build. `/api/v1/export` job ids are now random and up to 19 digits long (still
  a `long`); clients that stored them as 32-bit integers must widen them.
- `/api/v2` data: VTU field values (`.../vtu/field-values`) of a Chombo function are now answered instead of `500`; a
  function with no values on the VTU mesh, and a moving-boundary membrane variable, are `400` `unsupported-variable`.
  Non-spatial table and FEniCSx located-sample answers are unchanged; re-reads are served from per-pod caches.
- RPC wire: `RunningStateInfo` and `RefinementRoi` return to their earlier `serialVersionUID`s. Dev and stage desktops
  8.3.7.14 through 8.3.9.01 (8.3.7.19 and later for `RefinementRoi`) fail to read a job list containing a running job
  until they update to this build; prod (8.1) desktops are unaffected.

## [8.3.9.01] - 2026-12-08

**Highlights.** Long Langevin (SpringSaLaD) batch runs show their estimated duration as soon as the solver
reports it, instead of waiting for the first progress, and the progress dialog's Cancel button shows the
normal arrow cursor while a task runs.

### Fixed
- Desktop (#2500): a Langevin batch run shows its estimated duration in the simulation status while its
  progress is still 0. The client used to ignore job events that changed only the estimate, so on a long
  batch, where progress can stay at 0 for hours, no estimate appeared until progress moved.
- Desktop (#2500): the Cancel button of the progress dialog shows the arrow cursor; the rest of the window
  keeps the busy cursor while the task runs.

### Changed
- Developers (#2501): CLAUDE.md rule to list AI-written help changes in DOCUMENTATION-TO-REVIEW when they
  are merged.

## [8.3.8.01] - 2026-12-08

**Highlights.** The model editor's tables get a delete (and, where it applies, copy or duplicate) button on each row
and an Add row at the bottom, in place of the tool-bar buttons. Parameter estimation tasks are listed, and each task
is a node in the Model Navigator. Server failures are reported in plain words, with the error report offered.

### Changed
- Desktop (#2499): the Applications & Simulations tab shows the applications above the Run Queue (it was beside
  it). Each application's row has a copy button (Copy, Copy As) and a trash can that asks before deleting; the last
  row, **Add Application...**, offers the kinds of application. **Compare Applications...**, **Open Detailed Run
  View...** and a search share the Run Queue's title line, which counts the runs listed ("2 Running: 5 Total (40%)").
  Selecting applications lists only their runs; clicking a table's empty space clears its selection.
- Desktop (#2499): the same row buttons in the Physiology tables (Structures, Reactions, Species, Molecules,
  Observables: Delete, and Duplicate where a row can be duplicated, each asking before deleting), in Simulations
  (Copy and Delete, Delete not offered while a simulation runs) and in Parameter Estimation's Parameters (remove a
  parameter from the estimation). Each table's last row adds an item (e.g. "Add Reaction or Rule...", **Add
  Simulation**, **Add Parameters...**), replacing the tool bar's New buttons and the Species table's "(add new here)"
  row. In each of these tables the Delete key deletes the selected rows, and Shift+F10 opens a menu of the row's
  buttons.
- Desktop (#2499): Parameter Estimation lists the application's tasks (what each estimates, its data, its best
  fit), with Copy and Delete on each row and **Add Task...** as the last row; the task combo box and its
  New/Copy/Delete buttons are gone. Each task is a node under Parameter Estimation in the Model Navigator, with
  Parameters, Experimental Data Import, Experimental Data Mapping and Run Task under it; choosing a section in the
  tree opens its tab, and choosing a tab moves the tree. The task, data and run icons are COPASI's (Artistic
  License 2.0, with a README giving their source).
- Desktop help (#2499): the Applications, Compare Applications, Simulations, the five Physiology tables and the
  parameter estimation pages are updated to match.

### Fixed
- Desktop (#2499): a failure answered by the server is said plainly. A gateway's 502, 503 or 504 reads "The VCell
  server is not answering right now ... please try again in a few minutes"; any other status shows the status and
  its page's title, instead of the server's whole HTML page. A server failure (any 5xx) offers the error report.
- Desktop (#2499): an error dialog that asks the user to tell Virtual Cell about a problem always offers the error
  report, also when there is no exception to send; the report then says where the dialog was raised.

## [8.3.7.19] - 2026-12-07

**Highlights.** Anonymous callers of `/api/v1` read public documents again instead of getting `500`, and Chombo
simulations saved before 2017 load their task description. The desktop client opens straight into anonymous mode with a
redesigned welcome window and New Application form, and a sign-in left waiting in the browser no longer blocks it.

### Changed
- Desktop (#2453): the welcome window opens straight into anonymous mode and signs in again if you did not log out last
  time; Personal is split into Private, Shared With Others, Shared With Me and Public, with an option to list each model
  on one line. The model window shows who owns the model (status bar and title bar) and no longer saves on closing when
  you cancel saving someone else's model; *Open Model Database Explorer* is split into **Welcome Window** and
  **Database Explorer**, and the Model Explorer opens shallow. In the BioModel editor the navigator has its own icons
  and a **New Application** row in place of the [+] buttons; New Application is a three-column form (name, kind,
  starting point and geometry; description, spatial or not, and a first simulation with its solver; warnings and
  errors), available on your own models only (on someone else's, Save As... is offered). The reaction diagram folds its
  tools into groups, physiology tables get a tool bar, expressions in tables are drawn sharp with superscript
  exponents, rule-based depictions scale with the text, and files open in the system's own file dialog. The help pages
  are updated to match.

### Fixed
- RPC wire compatibility: the desktop's job list (`getSimpleJobStatus`, still sent over RPC for queries `/api/v2`
  cannot answer) works again for desktops 8.2.0.09 to 8.3.7.13 when a listed job is running (earlier builds, 8.1 included, have a
  different `SimulationMessage` UID and are refused at the prod cutover). #2451 had changed the computed
  `serialVersionUID` of `RunningStateInfo`, so those desktops failed with `InvalidClassException`; it is pinned back to
  its earlier value (the added `estimatedDurationSec` reads as `null` on either side). `RefinementRoi`, whose UID #2496
  changed the same way, is pinned back too. `getSimpleJobStatus` now belongs to the wire gate's live scope, which pins
  the 32 other classes it carries at their current values (wire unchanged). Desktops 8.3.7.14 to 8.3.9.01 (dev and
  stage builds only) have the changed values and fail on such a job list until they update.
- Desktop: a sign-in left waiting in the browser no longer blocks the client. Started with a saved sign-in whose
  browser session had expired, VCell waited up to 10 minutes for the browser while holding its task dispatcher, so a
  results viewer opened meanwhile stalled behind a modal "PDEDataViewer Setup..." progress dialog, again at every
  parameter-scan job change, even after the user continued without signing in. Signing in again at VCell's start now
  waits for the browser on a thread of its own, with a small non-modal *Signing in to VCell* notice whose
  **Continue without signing in** cancels the wait and connects without signing in. Continuing without signing in,
  signing in or up again, logging out and working offline each cancel any browser sign-in still waiting, which ends
  quietly (no error dialog, and it never replaces the connection the user chose).
- Chombo simulations saved before 2017 have a task description the reader refused, so the simulation loaded without
  one (logged at `ERROR` with the whole text): a `MeshRefinement` of `RefinementLevel` blocks (written 2012-2015), or
  `RefinementRoi` blocks that carry their own `TagsGrow` (2015-2017; "unexpected identifier 2"). Both now read into
  the current form: each legacy level becomes a membrane ROI at that level (its ROI expression, or `1.0` without one),
  and a legacy `TagsGrow` becomes the spec's `TagsGrow` unless the spec sets its own. The written format is unchanged.
- `/api/v1`: anonymous reads of public documents answered `500` ("Improper parameters for getVersionables"):
  `GET /bioModel/summaries`, `/bioModel/{id}/summary`, `/geometry/summaries`, `/geometry/{id}`, `/image/summaries`
  and `/image/{id}`. Every v1 document read now resolves an anonymous caller the same way
  (`UserRestService.getReaderFromIdentity`). `GET /bioModel/{id}/summary` answers `404` for a model the caller cannot
  read (it answered `500`). `GET /geometry/summary/{id}` and `/image/summary/{id}` still read the caller's own
  geometries and images only, so an anonymous caller gets `404` there (it got `500`).

## [8.3.7.18] - 2026-12-07

**Highlights.** Public Chombo results that answered `500` on `/api/v2` (and most likely through RPC, which shares the
readers) now read: the post-processing statistics of runs with an exact solution, meshes with empty tables, and 2014-era
meshes without `featurephasevols`. The VTU endpoints answer `400 unsupported-format` for Chombo results saved only in
VCell's format, and a failed `squeue` is named in the sched log instead of an NPE.

### Added
- `/api/v2` `info.outputs.vtu` (additive): true for moving boundary results and for Chombo results saved in Chombo's
  format; false for Chombo results saved in VCell's format (`SaveChomboOutput=false`). If the `.simtask.xml` cannot be
  read the flag stays true (logged at warn).

### Fixed
- `/api/v2` VTU (`vtu/variables`, `vtu/meshes`, `vtu/field-values`, #2491): a Chombo result saved in VCell's format has no
  Chombo HDF5 files to build VTU from; the three endpoints now answer `400 validation-failed`, code
  `unsupported-format`, before any VTU read, instead of `500` (53 of 93 public Chombo results on dev). The Chombo mesh
  file and the field values still serve these results. RPC is unchanged (`SimulationData.hasChomboFormatOutput()` is the
  extracted check `getChomboFiles` already made).
- Chombo readers (#2492), three failures on public results, each an `info` `500` (30 of 33 runs) or a VTU `500`:
  `Hdf5PostProcessor.StatisticType` knew neither `l2Error` nor `L2Error` nor `maxError` (post-processing files of runs with
  an `EXACT` solution), and variables are now numbered in the order their names appear instead of by `channel / 4`
  (Chombo writes 2, 4 or 6 statistics per variable, Smoldyn 2); `CartesianMeshChombo` and `ChomboFileReader` read a
  mesh table with zero rows as an empty table (`ArrayIndexOutOfBoundsException: 1` after the HDF5 library switch);
  `ChomboFileReader.readMesh` no longer throws an NPE on meshes written before `featurephasevols`. RPC goes through the
  same readers, so it most likely failed the same way.
- sched (#2486): a failed `squeue` (ssh failing on every host) is reported as `squeue failed (exit N): stderr`, and empty
  `squeue` output as an `IOException`, instead of an NPE on the missing header. Log message only: every caller takes
  the same catch path as before; the state machine, dispatch and kill decisions are unchanged.

### Notes for API consumers
- `/api/v2`: `info.outputs` gains `vtu` (additive). The VTU endpoints answer `400` `unsupported-format` where they
  answered `500` for Chombo results saved in VCell's format; check `info.outputs.vtu` first.
- Desktop RPC wire is unchanged.

## [8.3.7.17] - 2026-12-06

**Highlights.** The `/api/v2` data area gains the non-spatial results (ODE, stochastic, NFSim and Langevin tables and
files) and the 3D viewer's remaining data (VTU, FEniCSx bundles, Chombo mesh), server side only: the desktop still uses
RPC for them until a later switch after a dev soak. The v1 MathModel endpoints no longer answer `500` to anonymous
callers, and an unsupported `Accept` header answers `406` instead of `500`. The RPC wire-compatibility gates (core and
strong tier) land, and the Database service checks read access when returning a simulation.

### Added
- RPC wire compatibility, core tier (docs/rpc-wire-compatibility.md): server releases must stay wire-compatible with
  desktops from the 2027-01-05 master-line release on, as long as the desktop still uses RPC. The 186 unpinned classes
  that the live RPC calls can carry now declare `serialVersionUID`, each pinned to the value it already computed, so
  the wire is unchanged. A new Fast test, `RpcWireCompatibilityTest` (vcell-server), walks that closure and fails on a
  missing pin, a changed UID, a changed serialized field list or custom-serialization hook, a class entering or leaving
  the wire, a changed enum constant list, or a new implementor of an interface or abstract class on the wire. Accept a
  deliberate change with `-Drpc.wire.update=true` and review it against the policy.
- RPC wire compatibility, strong tier (docs/rpc-wire-compatibility.md): 26 golden serialized samples of the classes the
  core tier cannot fully see (the custom stream formats of `SimDataBlock`, `CartesianMesh` and its subclasses and
  `BigString`; `ODESimData` with function columns, the Langevin batch results and trajectory; time series specs and
  results; `ParticleDataBlock`; an `OutputContext` with varied expressions; one `ExportSpecs` per format; the
  `VCellApiRpcBody` envelope), written by the baseline code. A Fast test, `RpcWireSamplesTest` (vcell-server), reads
  them with the current code and checks the current writer; a new workflow, `rpc-wire-reverse`
  (`tools/rpc-wire-reverse-check.sh`), checks that the baseline release's jars read what the current code writes. The
  baseline is one value, `rpc-wire/baseline-ref`: `master` until the 2027-01-05 release tag exists.
- `/api/v2` non-spatial results, server side (docs/api-v2-nonspatial-results-design.md, thin v2; NS-1 to NS-6 decided
  2026-12-06): `GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/tables/{table}` (`getNonSpatialTable`;
  `values`, the results table of ODE, stochastic, NFSim and Langevin results, replacing RPC `getODEData`, and the seven
  Langevin batch tables `mean`, `min`, `max`, `std-dev`, `cluster-counts`, `cluster-mean`, `cluster-overall`, replacing
  `getLangevinBatchResultSet`), as Arrow or JSON, function columns as expressions only (the client evaluates them, as
  today); `…/langevin-trajectory` and `…/langevin-trajectory/site-ids` (`getLangevinTrajectory`, `getLangevinSiteIds`:
  the SpringSaLaD viewer file and `SiteIDs.csv`, streamed as stored, replacing `getLangevinTrajectory`);
  `…/nfsim-species` (`getNfsimSpecies`, replacing `getNFSimMolecularConfigurations`). `info.outputs` gains `tables`,
  `langevinTrajectory` and `langevinSiteIds` (its `resultsVersion` representation is now `dataset-info/4`, and covers
  the batch files). Public results are readable signed out, as every data endpoint. Limits: tables at
  `vcell.api.data.field-max-values` (2^24 values) and the JSON cap, files at the new `vcell.api.data.file-max-bytes`
  (256 MB), `413` pointing to the export; reads take the data area's byte reservations and D-20 size debits (a file its
  length). Table reads never enter the shared `Cachetable`; the multi-trial statistics file (`hdf5FileBytes`) is not
  served (NS-4). Feature group `data.nonspatial`. The desktop keeps RPC for these until a later PR switches it after a
  dev soak; the RPC handlers are unchanged on the wire.
- `/api/v2` data area: the 3D viewer's remaining data as thin v2 (docs/api-v2-3d-viewer-data-design.md, decisions
  VD-1 to VD-6), server side only; the desktop still uses RPC for these until its switch, after a dev soak and
  measurement. Under `/api/v2/data/simulations/{simulationId}/jobs/{jobIndex}`: `vtu/variables`, `vtu/meshes` (Arrow
  table of domain, time, VTU bytes, or JSON) and `vtu/field-values` for Chombo and moving boundary results (RPC
  `getVtuVarInfos`, `getEmptyVtuMeshFiles`, `getVtuMeshData`), the VTU written into a pod-local scratch directory, never
  into storage (`vcell.api.data.vtu-scratch-dir`, `vtu-scratch-bytes`, default 2 GiB, swept least recently used first;
  `vtu-max-bytes`, 128 MB); `fenics-bundle/file` (streamed, `bundle-file-max-bytes`, 128 MB), `fenics-bundle/files/query`,
  `samples/query` and `located-samples/query` for FEniCSx bundles (RPC `getFenicsBundleFile(s)`,
  `getFenicsBundleSamples`, `getFenicsBundleLocatedSamples`), documented as desktop transport, not a stable contract;
  `meshes/{meshId}/chombo-file`, the Chombo `.mesh.hdf5` as stored. And `POST /api/v2/data/field-data/{fieldDataId}/field-values/query`,
  the caller's own functions over field data. Capabilities feature groups `data.vtu` and `data.fenics-bundle`. The same
  access, D-20 anonymous shares and memory reservations as the other data endpoints. The RPC methods stay in the RPC
  wire gate's live scope (VD-6).

### Changed
- `/api/v2` `field-values`: post-processing variables are served as stored, on their own grid (`kind`
  `postprocessing`, `meshId` `post-processing`, no subdomain), instead of `400 unsupported-variable`
  (docs/api-v2-3d-viewer-data-design.md VD-5). Contour variables are still refused.
- vcell-rest gzips `application/xml` responses (a FEniCSx bundle's VTU meshes).
- `DerivativeNode.symbolTableEntryVariable` is `transient`, like `ASTIdNode`'s binding, so a derivative expression no
  longer serializes its symbol table. Compatible both ways with desktops that still send the field.

### Fixed
- `/api/v1`: an anonymous `GET /api/v1/mathModel/{id}` (and `/summary/{id}`, `/summaries`) answered `500` ("Improper parameters
  for getVersionables"); it now behaves like the BioModel endpoints (public models readable, others refused). An
  unsupported `Accept` header (e.g. `application/xml` on bioModel `vcml_download`) answered `500`; the catch-all mapper
  now keeps the status of a 4xx `WebApplicationException` (`406`, `405`, `415`, ...). #2458, #2459

### Security
- Database service: `getSimulationXML` checks read access when returning a simulation.

### Changed (docs)
- Characterization tests and measurement scripts for the `/api/v2` documents design (#2482); tests and docs only, no
  behaviour change.

### Notes for API consumers
- `/api/v1`: `vcml_download` (and other endpoints) called with an unsupported `Accept`, e.g. `Accept: application/xml` on
  bioModel `vcml_download`, now answers `406` instead of `500`. Anonymous `GET /api/v1/mathModel/...` follows the
  BioModel rules instead of answering `500`.
- `/api/v2`: new data endpoints (feature groups `data.nonspatial`, `data.vtu`, `data.fenics-bundle` in capabilities).
  `dataset-info/4` replaces the previous representation, so a dataset's info ETag changes once after this release.
- Desktop RPC wire is unchanged.

## [8.3.7.16] - 2026-12-06

**Highlights.** Stopping a simulation now kills only the batch jobs that the stop actually ended, so a run started right
after a stop is no longer killed with it (#2468). The scheduler also keeps stopping a simulation's remaining jobs when
one job's status cannot be re-read, and a job-status insert that hits a broken database connection is retried once
instead of being silently lost. Desktop installers get per-site switches for the 3D field viewer and FEniCSx, off for
prod (#2471).

### Fixed
- sched, stop (#2468, issue #2442): a stop kills the exact batch jobs (`V_<site>_<simKey>_<job>_<task>`) of the tasks
  it set to STOPPED (new `HtcProxy.killJobsNamed`, which compares whole names, so `..._1_1` never matches `..._1_16`).
  When recording the stop failed, or the simulation had no active job, it still kills by the old `_<simKey>_` pattern,
  so a stop never leaves a solver running. A stop refused because the caller does not own the simulation now kills
  nothing (before, it killed the batch jobs while the rows stayed active).
- sched, `onStopRequest` (#2468): a database error while re-reading one job no longer ends the loop over the
  simulation's jobs; the rest are still stopped and the first error is reported afterwards.
- `AdminDBTopLevel.insertSimulationJobStatus` (both variants, #2468): on a broken connection it now retries once, like
  every other method there, instead of returning as if the row had been written. If the first insert did commit, the
  retry fails on the `(simref, jobindex, taskid)` unique key and the error is reported.
- Slurm job listing (#2468): `squeue` lists job names up to 128 characters (was 25), so long names are no longer cut,
  which the exact-name kill and the ZombieKiller both rely on.

### Changed
- Desktop installers: the browser 3D field viewer and FEniCSx gates (`-Dvcell.fieldViewer.enabled`,
  `-Dvcell.fenics.enabled`) are now set per site instead of hard-coded on. Prod (`rel`) installers are built with both
  off; dev (`alpha`) and stage (`test`) keep both on. The rule is in `docker/swarm/serverconfig-uch.sh` (config keys
  `VCELL_FIELDVIEWER_ENABLED` / `VCELL_FENICS_ENABLED`, install4j compiler variables `fieldViewerEnabled` /
  `fenicsEnabled`, default `true`). Turning them on for prod is a one-line change there plus a new `rel` installer
  build and publish; see `docker/build/installers/README.md`.
- vcell-rest, anonymous limiter: the code default of `vcell.api.anonymous.concurrent-per-client` (requests in progress per
  address) goes from 16 to 64. The D-20 dev trial's 20 desktops opening results together from one address held about 60
  requests in flight, and a cap of 16 refused 15 of the 20 opens (`429 concurrency`); at 64 none was refused. Crawlers
  stay bounded by the token buckets and the per-pod cap. Sites that set the value are unchanged. Results in
  `docs/api-v2-anonymous-limits-design.md` §4.1.3.

### Removed
- Dead v0 client stubs (#2467, plan Phase 6 / D-21): vcell-api's unused `RpcDbServerProxy`, and the uncalled client
  methods `deleteGeometry`, `deleteResultSetExport`, `getAllReferences`, `saveSimulation` and the array
  `getSimulationStatus` (proxy, `LocalUserMetaDbServerMessaging`, and where unused `UserMetaDbServer` /
  `LocalUserMetaDbServer`). Server handlers and the RPC allowlist are unchanged, so older desktops keep working.

### Changed (docs)
- Lead-architect rulings of 2026-12-05 recorded (#2466): Phase 6b accepted, three v1 drops decided (D-18 fully decided),
  the stage-rehearsal exception for urgent security fixes, the step 2c defaults confirmed.

### Notes for API consumers
- No endpoint, schema, database or message changes. Desktop installers built for prod hide the 3D field viewer and
  FEniCSx; dev and stage installers are unchanged.

## [8.3.7.15] - 2026-12-04

**Highlights.** Anonymous reads of results on secondary storage now wait briefly for a permit instead of being refused at
once (#2454). The dev trial of 8.3.7.13 had still refused 18 of 20 anonymous desktops opening results together, because
their results were on secondary storage, whose anonymous permits were not covered by the waiting added in 8.3.7.13. A
request never holds one share's permit while waiting for another's, so a stalled secondary storage cannot hold up
anonymous reads of primary storage.

### Changed
- vcell-rest, anonymous secondary-storage waits (#2454): when the anonymous secondary-storage permits (3 by default) are
  busy, an anonymous read of a dataset on secondary storage gives up its storage worker before touching secondary
  storage, waits on the request thread for a permit (first come first served; `vcell.api.data.anonymous-queue-wait`,
  `vcell.api.data.anonymous-queue-max`), then reads. It gives back its worker-share permit while it waits for the
  secondary one; all of a request's waits draw on one `anonymous-queue-wait` budget, so the combined startup check
  (`capacity-wait` + `anonymous-queue-wait` at most 20 s) still bounds it. Signed-in reads never wait. New gauge
  `vcell_api_data_anonymous_secondary_waiting`.

### Changed (build and CI)
- Tests: `SchedEventLogSqlTest` (Oracle and PostgreSQL, regression only) expects 8.3.7.14's first-progress event (#2456).

### Notes for API consumers
- Anonymous data requests for results on secondary storage may now wait up to the queue wait (10 s by default) where they
  were refused with `503` at once. No endpoint, schema, database, message or solver changes.

## [8.3.7.14] - 2026-12-04

**Highlights.** The Langevin solver's estimated run duration reaches the desktop again, through the v2 event log, and the
desktop shows a run's first progress without waiting out the 30 s event interval (#2451). Tagged for alpha at the
#2451 merge.

### Fixed
- Langevin estimated duration in v2 job events (#2451): since the desktop takes job status from the v2 event log, the
  solver's estimate (sent on the v0 `StatusMessage` only) no longer reached the desktop's "Duration" column.
  `SimulationStateMachine` now carries `workerEvent.getEstimatedTime()` into `RunningStateInfo` (new
  `estimatedDurationSec`, total duration in seconds; data only, no transition or dispatch change), and `JobEventWriter`
  puts it on the event. A progress update inside the 30 s coalescing interval still gets an event when the estimate first
  appears or moves by more than 5% from the last emitted event's estimate; smaller changes stay coalesced.
- The first progress update after a job's "running" event is never coalesced (#2451): the desktop shows a progress bar
  at once instead of after up to 30 s (one more event per job run, every solver).

### Notes for API consumers
- v2 `simulation-job` events carry `estimatedDurationSeconds` for Langevin runs (#2451). No database, message or solver
  changes.

## [8.3.7.13] - 2026-12-04

**Highlights.** Anonymous callers are no longer refused the moment a per-pod capacity is full: they wait briefly, in
arrival order, and are refused only if the wait runs out or too many are already waiting (#2450). A dev trial on 8.3.7.12
had shown 18 of 20 anonymous desktops opening results together from one address refused at once. The desktop now retries
a `503` that carries a short `Retry-After`, up to three attempts, before reporting "server busy" (#2450). Every anonymous
limit and data-share number is now a runtime setting, overridable per site by environment variable, and each pod logs its
effective values at startup (#2450). A rare hang of large responses over cleartext HTTP/2, seen in tests, is worked around
(#2449); deployed pods are reached over HTTP/1.1 by the ingress and were not affected.

### Changed
- vcell-rest, anonymous capacity waits (#2450): a request within its address's limits that finds the pod's anonymous
  concurrency full waits for a slot, first come first served, up to `vcell.api.anonymous.capacity-wait` (default 10 s;
  at most `vcell.api.anonymous.capacity-queue-max`, default 50, waiting per pod); then `503` with `Retry-After`. The wait
  suspends the request without holding a thread. `429` refusals (rate, hourly, per-address concurrency) stay immediate. In
  `observe` mode nothing waits; the would-be refusals it counts are a lower bound of `enforce`'s under sustained load.
- vcell-rest, anonymous data share waits (#2450): an anonymous read that finds the share's workers busy waits, first come
  first served, up to `vcell.api.data.anonymous-queue-wait` (default 10 s; at most `vcell.api.data.anonymous-queue-max`,
  default 50); a request waits at most once and holds one share permit for all its storage reads. The wait comes after the
  access check and before a storage worker is taken, so it holds no database connection and no worker. Signed-in reads
  never wait. Startup checks: `capacity-wait` + `anonymous-queue-wait` at most 20 s, and `unwritten-timeout` at least
  `anonymous-queue-wait` + `timeout` + 10 s.
- vcell-rest, limits as settings (#2450): values that were constants become settings with the same defaults: the
  limiter's `Retry-After`s (`capacity-retry-after` 2, `concurrency-retry-after` 1), the route weights (`heavy-weight` 10,
  `heavy-routes`, `free-routes`), the data share's `Retry-After` (5) and its secondary-storage cap, and the client address
  header. The full table, with environment variable names, is in `docs/api-v2-anonymous-limits-design.md` §4.5. New
  gauges and counters: `vcell_api_anonymous_waiting`, `vcell_api_data_anonymous_waiting`,
  `vcell_api_anonymous_waits_total{mode,outcome}`, `vcell_api_anonymous_wait_milliseconds_total{mode}`.
- Desktop, `503` retry (#2450): a `503` with a `Retry-After` of at most 10 s is sent again, up to three attempts in all,
  each wait ±20%, at most 20 s of waits, never on the Swing event thread and only for requests whose body can be sent
  again; then "server busy", as for `429`. System properties `vcell.api.retry.503-attempts`, `.max-total-wait-seconds`,
  `.jitter`, `.max-wait-seconds`.

### Fixed
- vcell-rest, large responses over cleartext HTTP/2 could stop mid-body (#2449): a race in Quarkus 3.5.2's response output
  stream (fixed upstream in 3.7.2, quarkusio/quarkus#37807) lost the "writable again" notification, so the writer waited
  until the idle timeout. A request filter registers a drain handler on every response first, as the upstream fix does.
  Seen in `FieldDataAPITest` (tests use h2c); the ingress talks HTTP/1.1 to the pods, where the race does not occur.
  To remove at the Quarkus upgrade.

### Notes for API consumers
- Anonymous requests that used to get an immediate `503` (capacity) may now wait up to 10 s, or up to 20 s for data
  requests that also wait for the data share, before answering. `429` is unchanged. No endpoint or schema changes.
- Operators: every anonymous limit can be tuned per site in vcell-fluxcd (`rest.env`, `rest-data.env`) without a new image;
  dev's values are written out in vcell-fluxcd #79.
- No database, message or solver changes.

## [8.3.7.12] - 2026-12-04

**Highlights.** On the desktop, field data viewing (the field data window) and the field data underlay of ROI painting
now read over `/api/v2/data/field-data/...` instead of through the RPC message services (#2439); field data
`OutputContext` functions not stored with the data, and particle reads, stay on RPC, which is their only path. Operators
should note three server changes. The vcell-rest readiness check no longer borrows a connection from the request pool:
it keeps one database connection of its own, so each pod holds one more database session, and the probe stays UP while
the pod's request pool is exhausted, by design (#2443); a new setting, `vcell.health.database-connect-timeout-seconds`
(default 10), bounds that connection's driver timeouts. The default of the per-address anonymous concurrency limit rises
from 4 to 16, and `GET /api/v2/announcement` is charged 0 tokens by the anonymous limiter (#2447). A desktop that is not
signed in now polls the announcement every 60 s instead of every 3 s, and a desktop that signs in polls events at 3 s at
once (#2447). Solver input, the sbatch time limit and generated names no longer depend on the JVM's default locale (#2438).

### Added
- Desktop, field data over `/api/v2` (#2439): `SimulationDataClient` gains the five calls of the field data endpoints
  added in #2434 (`getFieldDataInfo`, `getFieldDataMesh`, `getFieldDataMeshVolumeElements`,
  `getFieldDataMeshMembraneElements`, `getFieldDataFieldValues`), and `SimulationDataV2Facade` keys its datasets by kind
  (simulation or field data), so a simulation and a field data set of the same number never share a cache entry. For an
  `ExternalDataIdentifier` (exact class) the facade reads `GET .../field-data/{id}/info` (variable, function, time and
  particle-existence lists, VTU times), the mesh (`meshes/0`, `volume-elements`, `membrane-elements` with all columns) and
  the values of a stored variable or stored (copied) function (`field-values`). The caches and the `If-None-Match`
  revalidation are those of simulation data.
- vcell-rest, setting `vcell.health.database-connect-timeout-seconds` (#2443), default 10: the driver timeouts of the
  readiness check's own connection (PostgreSQL `connectTimeout`, `loginTimeout`, `socketTimeout`; Oracle
  `oracle.net.CONNECT_TIMEOUT` and `oracle.jdbc.ReadTimeout`; and the connection's network timeout), so that a database
  that accepts TCP and never answers releases the probe. It is separate from `vcell.health.database-timeout-seconds`
  (default 2), the time a check waits for its answer.
- `tools/d20-trial/` (#2446): `traffic.py` (scripted anonymous traffic, a classroom and a crawl, against dev; a cap of
  10,000 requests per run) and `summarize.py` (the limiter's metrics and log lines before, during and after a run), with
  a README and a list of public simulations on dev. Developer tooling.

### Changed
- Desktop, field data (#2439): the field data window and ROI painting's "field data as the underlay image" read over
  `/api/v2` through the same facade as results (#2428); the vcell-client code of ROI painting is unchanged, as it reads
  through the connection's data set controller. Same rules as results: no RPC fallback and no capability check, a `404`
  is final, a `429` is reported as "The server is busy; try again shortly.". A session that is not signed in gets `404`
  (`ObjectNotFoundException`) for field data where RPC said to sign in; both callers list field data over `/api/v1`
  first, which needs a sign-in. Still on RPC: a field data `OutputContext` function that is not stored with the data
  (the field data viewer's output functions), particle reads, merged datasets, old-style identifiers and any subclass of
  `ExternalDataIdentifier`. `-Dvcell.desktop.dataV2=false` sends field data to RPC too.
- vcell-rest, readiness (#2443): `DatabaseReadinessCheck` validates one connection of its own, opened outside the request
  pool with the pool's driver, URL, properties and credentials (`AgroalConnectionFactory.openUnpooledConnection`), and
  opens a new one when it is not valid; a bad one is discarded with `abort`, not `close`. Before, it took a pooled
  connection and waited for it, up to the pool's acquisition timeout (20 s on prod), and answered DOWN at the bound, so a
  pod whose requests held every connection went unready. Consequences: each vcell-rest pod holds one more database session;
  the check is UP while the pod's request pool is exhausted or leaking, or holds stale connections after a database
  failover, which show only in the data source's metrics; a database that refuses or does not answer is still DOWN within
  `vcell.health.database-timeout-seconds`. While the previous probe is still blocked, a check answers DOWN without starting
  another.
- vcell-rest, `VCell-Api-Areas` header (#2443): the path is classified with matrix parameters dropped (`/api/v2;x/data` as
  `/api/v2/data`), as RESTEasy Reactive routes it; before, a request served as `/api/v2` with a matrix parameter got no
  header. `ApiAreaGate` changes only in a comment on its path handling.
- vcell-rest, anonymous limiter (#2447): `GET /api/v2/announcement` (and `HEAD`) costs 0 tokens
  (`RouteWeights.FREE_ROUTES`). It is not exempt: it is admitted through the limiter, holds a per-address and a per-pod
  concurrency slot, can be refused for concurrency (`429`) or pod capacity (`503`), and is counted and logged; it cannot be
  refused for `rate` or `hourly`, even when an address's balance is below zero after a size debit. It does not increment
  `vcell_api_anonymous_tokens_total`.
- vcell-rest, anonymous limiter (#2447): the default of `vcell.api.anonymous.concurrent-per-client` (requests in progress per
  address) is 16, was 4, in the code default and in `application.properties`. The per-pod cap
  `vcell.api.anonymous.concurrent` (default 10) is unchanged.
- Desktop, signed-out heartbeat (#2447): a session that is not signed in polls the announcement every 60 s
  (`SIGNED_OUT_POLL_SECONDS`) after a successful poll, where it polled every 3 s. Unchanged: a signed-in session's event
  poll (3 s) and the retry after a failed poll (3 s; three failures in a row reconnect). Starting polling and the
  not-connected path reset the interval to 3 s, so a session that signs in does not wait out a signed-out interval before
  its first event poll.
- Locale (#2438): `String.format` and `DecimalFormat` calls whose output is parsed back or used as a name use `Locale.ROOT`:
  the Langevin `.lngv` site lines (`IOHelp.DF`, `IOHelp.scientificFormat`), the sbatch `--time` string
  (`SlurmProxy.computeSlurmTimeLimit`), `MathematicsSummary.formatValue` (a decimal-comma locale threw
  `NumberFormatException`), the date-time stamp of generated image and geometry names (`BeanUtils.generateDateTimeString`)
  and the generated simulation-context name of `SedMLImporter`. UI labels, log and exception messages and similar display
  text are not changed.

### Changed (build and CI)
- vcell-rest's surefire and failsafe pass `maven.multiModuleProjectDirectory` to the test JVM, and the repository gains
  `.mvn/` (#2441), so that Quarkus's test bootstrap finds the vendored repository `lib/maven-repo` when `mvn` is run in
  `vcell-rest` (as `ci.yml` does) and under Maven 3.10, whose local-repository records Quarkus 3.5's resolver does not
  recognise. `.mvn/README.md` explains the directory; keep it.
- Tests: `LocaleIndependentSolverInputTest`, `SlurmTimeLimitLocaleTest`, `MathematicsSummaryLocaleTest` (#2438);
  `DesktopFieldDataFacadeEquivalenceTest`, and field data cases in `SimulationDataV2FacadeTest`,
  `SimulationDataClientHttpTest` and `FieldDataDatasetResourceTest` (#2439); `DatabaseReadinessPoolExhaustedTest` and
  path-normalization tests of the area gate (#2443); `AsynchMessageManagerV2PollTest` and limiter tests (#2447). The 429
  retry test no longer asserts that the retry reuses the connection (#2444).
- Docs: `docs/api-v2-field-values-mesh-design.md` and `docs/api-v2-dataset-metadata-design.md` (#2439, #2443); D20-12
  amended in `docs/api-v2-anonymous-limits-design.md` and `docs/RELEASING.md`: the dev trial is scripted traffic plus a
  check of prod's anonymous traffic in Loki, not a few days on dev (#2445); `docs/api-v2-anonymous-access-design.md` and
  `docs/api-v2-anonymous-limits-design.md` for the heartbeat, the free route and the default (#2447).

### Notes for API consumers
- No `/api/v1` or `/api/v2` endpoint or schema is added, removed or renamed in this build; the OpenAPI spec and the
  generated clients are unchanged.
- **Operators, readiness (#2443)**: each vcell-rest pod holds one more database session (Oracle on prod) for the readiness
  check. The readiness probe (`/q/health/group/database`) now stays UP while the pod's own request pool is exhausted; this
  is intended, so that a load spike does not take every replica out of service, and means pool exhaustion has to be
  watched in the data source's metrics (`quarkus.datasource.metrics.enabled`: acquisition timeouts, active connections)
  rather than in readiness. A database that refuses or does not answer is DOWN as before. New setting
  `vcell.health.database-connect-timeout-seconds` (default 10, upper-snake environment variable
  `VCELL_HEALTH_DATABASE_CONNECT_TIMEOUT_SECONDS`); `vcell.health.database-timeout-seconds` (default 2) is unchanged.
- **Operators, limiter (#2447)**: the default of `VCELL_API_ANONYMOUS_CONCURRENT_PER_CLIENT` is now 16; a site that sets it
  explicitly keeps its value. Where a pod's own cap is lower (`vcell.api.anonymous.concurrent`; 5 on `rest-data`, as the
  design sets it in vcell-fluxcd), that cap is the effective bound for one address. `GET /api/v2/announcement` no longer
  spends tokens, so `vcell_api_anonymous_requests_total` counts it while `vcell_api_anonymous_tokens_total` does not.
- **Desktop and server versions**: field data over `/api/v2` has no RPC fallback, so a desktop of this release needs a
  server with the field data endpoints of #2434 (8.3.7.11 or later).
- No database schema changes, no message changes, no solver changes.

## [8.3.7.11] - 2026-12-04

**Highlights.** On the desktop, the results viewers (the lists of variables, functions and saved times, the spatial mesh,
and the values of a variable at a saved time, including functions the viewer defines) now read their data over
`/api/v2/data` instead of through the RPC message services (#2428). There is no fallback to RPC for what `/api/v2`
serves, so a desktop needs a server of at least this release. A desktop that is not signed in reads public results
anonymously. Field data, merged datasets, Chombo meshes and non-spatial results still go over RPC, which is their only
path. The server now limits anonymous callers of `/api/v1` and `/api/v2` per client address and answers `429
too-many-requests` with `Retry-After` over the limit (#2436), and anonymous data reads take a reserved share of the data
area's workers and memory, so signed-in users keep the rest (#2435). The data area gains five endpoints that read a field
data set as a dataset (#2434); the desktop does not use them yet. Saving a BioModel whose applications share one image
now writes one `vc_image` row instead of one per application (#2212).

### Added
- vcell-rest, anonymous limiter (#2436): a filter on `/api/v1/**` and `/api/v2/**` that limits anonymous callers, that
  is, requests with no token and logins with no linked VCell account, per client address (the `X-Real-IP` header set by
  the ingress, otherwise the peer address; IPv6 addresses by their /64 prefix). An address has two token buckets and a
  limit on its requests in progress; a pod has a limit on all anonymous requests in progress. A request costs 1 token,
  and 10 for `GET /api/v1/bioModel/{id}`, its `vcml_download`, `GET /api/v1/vcInfoContainer` and `POST /api/v1/solver/*`
  (`HEAD` costs what `GET` costs). Linked VCell users and `GET /api/v2/version` are never charged. Over the address's
  share the answer is `429` with `Retry-After`; when the pod's anonymous capacity is full it is `503` with
  `Retry-After: 2`. Refusals are logged once per address and reason in 5 minutes, not on the per-request line;
  anonymous request lines gain `client.ip` and `url.path`. Metrics `vcell_api_anonymous_*`. Design:
  `docs/api-v2-anonymous-limits-design.md`.
- Problem type `too-many-requests` (`429`, #2436) and a `reason` member of `Problem`, set only for it: `rate` (the
  short-term bucket), `hourly` (the hourly bucket) or `concurrency` (too many of the address's requests in progress). The
  OpenAPI spec documents `429` and `503`, each with `Retry-After`, on the operations that admit anonymous callers, `/api/v1`
  ones included, and the three generated clients are regenerated. `ProblemMapper` maps the type to a `DataAccessException`
  with the message "The server is busy; try again shortly.".
- vcell-rest settings of the limiter (#2436), each set per site by its UPPER_SNAKE environment variable
  (`VCELL_API_ANONYMOUS_LIMITS` and so on). All numbers are per pod; a value out of range stops startup.

  | Property | Default | Meaning |
  |---|---|---|
  | `vcell.api.anonymous.limits` | `enforce` | `enforce`: charge and refuse. `observe`: charge and count as `enforce` does and log the would-be refusals, but refuse nothing. `off`: do nothing (no charge, no count, no `client.ip` on the request line). |
  | `vcell.api.anonymous.burst` | 120 | capacity of the burst bucket, in tokens |
  | `vcell.api.anonymous.rate` | 3 | refill of the burst bucket, tokens per second |
  | `vcell.api.anonymous.hourly` | 3000 | capacity and hourly refill of the hourly bucket |
  | `vcell.api.anonymous.concurrent-per-client` | 4 | requests in progress per address |
  | `vcell.api.anonymous.concurrent` | 10 | anonymous requests in progress per pod |
  | `vcell.api.anonymous.tracked-clients` | 50000 | addresses remembered, each forgotten 1 hour after its last request |
  | `vcell.api.anonymous.bytes-per-token` | 8388608 | a data read is charged 1 more token per this many bytes it reserves |
  | `vcell.api.client-address-header` | `X-Real-IP` | header holding the client's address; blank: always the peer |

  The test profile runs the limiter in `observe`.
- vcell-rest, anonymous shares of the data area (#2435): a data read for an anonymous caller takes a permit of
  `vcell.api.data.anonymous-workers` (default 4 of the 16 `vcell.api.data.workers`) and its bytes from
  `vcell.api.data.anonymous-inflight-bytes` (default 100663296, 96 MB, of the 256 MB `vcell.api.data.inflight-bytes`),
  each in addition to the pod-wide permit, so signed-in reads keep at least 12 workers and 160 MB at the defaults. An
  anonymous read also holds one of `min(anonymous-workers, secondary-workers - 1)` secondary-storage permits. A full share
  of workers or bytes is `503` with `Retry-After: 5`; an anonymous read that needs more than the byte share is `413
  too-large` ("Sign in to read fields this large, or export the results"). The pod-wide `503`s keep their `Retry-After`
  of 30 and 10 s. vcell-rest refuses to start unless each share is at least 1 and leaves signed-in reads at least 1 worker
  and 64 MB, and `vcell.api.data.secondary-workers` is at least 2. Each byte reservation of an anonymous read is also
  charged to its address as the limiter's size debit (1 token per `bytes-per-token` of the reservation's peak; the balance
  may go below zero), once, when the response starts or the reservation is released. Gauges
  `vcell_api_data_anonymous_workers_busy` and `vcell_api_data_anonymous_inflight_bytes`. A login with no linked account
  takes the anonymous shares.
- `/api/v2` data area, field data read as a dataset (#2434), under `/api/v2/data/field-data/{fieldDataId}`, all in the
  new capability group `data.field-data` (area `data`): `GET .../info` (`getFieldDataInfo`),
  `GET .../meshes/{meshId}` (`getFieldDataMesh`), `GET .../meshes/{meshId}/volume-elements`
  (`getFieldDataMeshVolumeElements`), `GET .../meshes/{meshId}/membrane-elements?columns=`
  (`getFieldDataMeshMembraneElements`) and `GET .../field-values?variable=&timeIndex=[&subdomain=]`
  (`getFieldDataFieldValues`), tag Simulation data. They share the code of the simulation endpoints, so limits,
  reservations, write deadline, `ETag` and `304` behave as there. A field data set is readable by its owner and by
  administrators (`AccessPolicy.canReadFieldData`, then the `vc_externaldata` row); everyone else, anonymous callers
  included, gets `404 not-found`, never `403`. A set whose files are missing is `404 no-results`. `info` lists the
  functions stored with the set (a copy of a simulation's results keeps its functions), and `field-values` evaluates them
  as it does for a simulation, `vcField` included. There is no `POST .../field-values/query` and no particles endpoint
  under `field-data`. New `FieldDataDbDriver` (vcell-server), one primary-key lookup of `vc_externaldata` joined to
  `vc_userinfo`; no DDL. `FieldDataLookup` gains `fieldData(KeyValue)`.
- Desktop, results over `/api/v2` (#2428): `SimulationDataV2Facade` and `SimulationDataClient` in vcell-apiclient.
  `LocalDataSetControllerMessaging` delegates eight calls to them (the PR's D1, D2, D3, D5, D13, D14, D15 and D24, which
  cover the variable, function and time lists, the mesh, and a variable's values at a time). Dataset `info` is read once
  per dataset and revalidated with `If-None-Match` after 1 s; the mesh and the values (Arrow, `Accept-Encoding: gzip`) are
  cached on the client within 32 MB each; a function the viewer defines goes to `field-values/query` with the functions it
  uses. `FieldValuesMapper.blockFromArrow` reads Arrow directly into a `SimDataBlock`. `-Dvcell.desktop.dataV2=false`
  sends the eight calls back to RPC and `-Dvcell.desktop.dataV2.timing=true` logs one line per v2 call; both exist for
  measurement.

### Changed
- Desktop, results (#2428): the eight calls above no longer go through RPC for a `VCSimulationDataIdentifier`. There is no
  RPC fallback, no retry and no capability check: a `404` is final (`not-found` becomes `ObjectNotFoundException`,
  `no-results` a `DataAccessException`), every other failure is a `DataAccessException`, a `401` is not retried after a
  token refresh, and a `429` is reported as "The server is busy; try again shortly." after the client's own wait and one
  retry. A desktop JVM started without `--add-opens java.base/java.nio=ALL-UNNAMED` fails every bulk read with one message
  that names the option; the installers' launchers, `vcell.sh` and `vcell.bat` already pass it (#2379). Still on RPC, the
  only path for them: field data, merged datasets and datasets with an old-style identifier, Chombo meshes, COMSOL and
  non-spatial formats, variables of kinds other than the field kinds (post-processing, contour), post-processing
  functions, VTU calls, and a mesh the server answers `400 unsupported-mesh`.
- Desktop, a session that is not signed in reads public results anonymously (#2428).
- Desktop, HTTP client (#2428): `VCellApiClient` and `AuthApiClient` are now built on the new `SharedHttpClientApiClient`
  in vcell-restclient, which builds one `java.net.http.HttpClient` and reuses it. The generated `ApiClient` builds a new
  one on every call, so each request opened its own connection; the shared client keeps connections alive, and the retry
  of a `429` after `Retry-After` (at most 10 s, once) applies to them.
- `/api/v2` data area, `413` descriptions of the endpoints that reserve memory (#2435) state that an anonymous caller may
  be refused for asking for more than the anonymous share.
- `saveBioModel` writes one `vc_image` row per image (#2212). VCML inlines a copy of the geometry, image included, into
  every application, so a model whose N applications share a never-saved image used to insert N rows, all but the first
  renamed with a random suffix. Within one save, a never-saved image now reuses a row inserted earlier in the same save
  when the submitted name and description are equal, the extent, size and pixels are equal, and the pixel classes are
  equal one for one in order by name and pixel value; anything else keeps its own row. An image that already has a key,
  `saveMathModel` and `saveGeometry` are unchanged. No DDL. The duplicate rows already in the database are not touched.

### Changed (build and CI)
- vcell-apiclient's surefire runs with `--add-opens=java.base/java.nio=ALL-UNNAMED` (#2428).
- Tests: `AnonymousLimitFilterTest`, `AnonymousLimiterTest`, `AnonymousRefusalLogTest` and others (#2436);
  `AnonymousDataSharesTest` (#2435); `FieldDataDatasetResourceTest`, `FieldDataDbDriverSqlTest` (tag `Oracle_IT`) and
  `FieldDataLookupTest` (#2434); `SimulationDataV2FacadeTest`, `DesktopDataFacadeEquivalenceTest` and
  `SimulationDataClientHttpTest` (#2428); `SaveBioModelImageRowsTest` (#2212).
- Docs: `docs/api-v2-anonymous-limits-design.md` (#2436, #2435), `docs/api-v2-field-values-mesh-design.md` and
  `docs/api-v2-dataset-metadata-design.md` (#2428, #2434), `docs/database-design-patterns.md` (#2212, #2434).

### Notes for API consumers
- **`429 too-many-requests`** is new, on `/api/v1` and `/api/v2`, for callers with no token or no linked VCell account
  only. The body is `application/problem+json` with `reason` (`rate`, `hourly` or `concurrency`) and the header
  `Retry-After`; wait that many seconds and retry, or sign in. pyvcell's generated client has no `Problem` model, and the
  new member does not affect it.
- **`503 service-unavailable`** with `Retry-After` is also documented on those operations: 2 s when the pod's anonymous
  capacity is full, 5 s when an anonymous share of the data area is full. The generated clients now send
  `Accept: application/json, application/problem+json` on the `/api/v1` operations that gained these responses.
- **Operators**: the limiter is on by default (`enforce`) wherever vcell-rest runs; `VCELL_API_ANONYMOUS_LIMITS=observe`
  counts and logs without refusing, `off` disables it. Numbers are per pod, so a client of a site with 2 replicas gets
  about twice them. A pod that serves the data area on its own can set a smaller `VCELL_API_ANONYMOUS_CONCURRENT` (the
  design's value for `rest-data` is 5); the code does not derive it.
- **Capabilities**: `GET /api/v2/capabilities` lists the new group `data.field-data` (area `data`). The groups
  `data.mesh` and `data.field-values` keep their meaning.
- **Field data endpoints**: five new operations, listed above; the clients are regenerated. An anonymous or non-owner
  caller gets `404`, as for a missing set. The desktop does not call them yet.
- **Desktop and server versions**: this desktop reads results over `/api/v2` with no RPC fallback, so it needs a server
  of at least this release; the desktop's JVM needs `--add-opens java.base/java.nio=ALL-UNNAMED`, which the installers
  pass.
- No `/api/v1` endpoint or schema is removed or renamed; the `/api/v1` changes are the documented `429` and `503`
  responses and the `Problem.reason` member.
- No database schema changes, no message changes, no solver changes.

## [8.3.7.10] - 2026-12-04

**Highlights.** The `/api/v2` field values endpoints now answer for a function stored with the results that reads field
data (`vcField`), where they answered `500`, and a query's function may use such a stored function. The same lookup is
installed in the RPC data service of the server processes (`VCellServerModule`), which had none. A field values
response now reports the kind of the values it carries, which differs from the declared kind for a function whose
declared kind the mesh has no elements of (a constant function of a Chombo mesh, a membrane function of a mesh without
membranes); the `ETag` of every field-values response changes once because of it. Arrow responses compress better:
gzip works on 1 MiB chunks instead of 8 KB ones, and a missing value's slot is written as 0.0.

### Added
- vcell-rest, `FieldDataLookup` (#2427): installs at startup the lookup of the results' owner's field data
  identifiers that `DataSetControllerImpl` uses to resolve a `vcField(...)` call, read through vcell-rest's database
  and by the owner of the results, not by the caller. `ExternalDataIdentifierService` gains
  `getExternalDataIdentifiers(User)`, which by default reads `getAllExternalDataIdentifiers()` and returns the user's
  entry, so an implementation may read only one owner's.
- `/api/v2` field values query: a function stored with the results that reads field data may be used by a query's
  function, directly or through another function of the body (#2431). Its `vcField` enters only through the stored
  function's expansion and is read as `GET .../field-values` reads that stored function; the read is reserved and
  counted in the work limit. A shared or public result's reader can therefore get values derived from the owner's field
  data through the owner's stored functions, as on RPC (decision A, recorded in
  `docs/api-v2-field-values-mesh-design.md`).

### Changed
- `/api/v2` field values, kind (#2429): `FieldValues.kind` and the Arrow schema metadata `vcell.kind` are the kind of the
  values read, which for a function is the kind its evaluation produced. That is the declared kind except where the mesh
  has no elements of it: storage then evaluates the function over its arguments' kind, or over every volume element
  when it has none (Chombo's `KFlux_nm_cyt = 1.0`, declared `volume-region`, is 512 volume values), as RPC answers it.
  `info` and `DatasetVariable.kind` still list the declared kind. `subdomain` is checked against the evaluated kind
  when it differs, the domain masking uses it, and a function whose size is not known before the read is reserved at
  its upper bound. `VALUES_REPRESENTATION_VERSION` is now `field-values/2`, so every `valuesVersion` (the `ETag`)
  changes once and a client's conditional request is answered `200`, not `304`.
- vcell-rest, `quarkus.resteasy-reactive.output-buffer-size` is 1048576 (#2432). Vert.x deflates each chunk of a
  response separately, and the default buffer made a chunk of every 8 KB, which capped gzip near 250:1: a field of
  10,000,000 repetitive values was served as 323 KB where gzip of the whole body is 123 KB; it is now 124 KB, at the
  same level (6). The setting applies to every RESTEasy Reactive response, not only Arrow; its comment states that the
  buffer grows in small pieces up to the size and that an Arrow stream is still flushed after each record batch.
- Arrow writers, `ArrowStream.float64Column` and `MeshMapper` (#2432): a missing value's slot holds 0.0 and is marked
  null, where it held the previous batch's value. The wire format and the decoded values are unchanged (the validity
  bitmap marks the slot missing); the stale values only made gzip larger (a sparse field of 256398845: 7.56 MB to
  4.05 MB gzipped, as stated in the design record).

### Fixed
- `/api/v2` `GET .../field-values` and `POST .../field-values/query` answered `500` for a function stored with the
  results that uses `vcField`, because the field data lookup of `DataSetControllerImpl` was never installed in
  vcell-rest; they now answer (#2427). The exporter's and `/api/v1`'s reads of such a function in the same process had
  the same failure. In a process where no lookup is installed, the failure is now a `DataAccessException` that says so
  (#2427).
- RPC data service: `VCellServerModule` now requests static injection of `DataSetControllerImpl`, so a function that
  uses `vcField` resolves its field data in the server processes that use that module, where the lookup stayed unset
  (#2430). Covered by `VCellServerModuleTest`.

### Changed (build and CI)
- Test instrumentation (#2427): `FunctionEvaluationProbe`, which is off in every real run, also counts the resampled field
  data arrays that `DataSetControllerImpl` holds while it evaluates a function.
- Tests: `StoredFieldDataFunctionTest` (#2427, #2431), `FieldReaderTest` cases for the evaluated kind (#2429),
  `ClientFunctionsTest` cases for decision A (#2431), `VCellServerModuleTest` (#2430), `ArrowStreamTest` and
  `ArrowStreamResponseTest` cases for the missing slot and the gzip chunks (#2432).
- Docs: `docs/api-v2-field-values-mesh-design.md` records the evaluated kind (#2429), decision A (#2431) and the
  gzip and missing-slot corrections after the first measurement (#2432).

### Notes for API consumers
- **`/api/v2` field values: `kind` and `ETag`.** `FieldValues.kind` and `vcell.kind` of a function may now differ from
  the `kind` that `info` lists for it; take the kind from the field values response. Every `valuesVersion` changes
  once with this build, so cached copies are refetched. No schema, endpoint or client changes; no `/api/v1` schema
  changes.
- **`POST .../field-values/query`**: a function of the body that writes `vcField` or `field` is still refused
  (`expression-rejected`); one that uses a stored function reading field data is accepted, which it refused before.
- **Compression**: the `Content-Encoding: gzip` bodies of Arrow responses are smaller; the wire format and the values
  read are unchanged.
- No database, message or solver changes.

## [8.3.7.09] - 2026-12-03

**Highlights.** Two desktop fixes: a model whose parameter estimation task has reference data columns never mapped to
the model now opens (the task reports the unmapped columns as warnings, and plotting, saving the solution and running
are refused with a message until they are mapped), and clicking a table that does not yet have the focus no longer
goes through `java.awt.Robot`, which crashed the desktop on macOS 27 with a native SIGSEGV. The `/api/v2` data area
gains three read endpoints for spatial results: the values of one variable at one saved time, the same with functions
of the caller's own, and the particle positions of Smoldyn results. `GET /api/v2/capabilities` now reports the areas of
the whole site, so it stays accurate when the data area is served by a separate deployment, and the data area's
scheduled jobs no longer run on pods that do not serve it. The rest is documentation and CI.

### Added
- `GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/field-values` (`getFieldValues`, tag Simulation data,
  feature group `data.field-values`; #2415): the values of one variable, or one function stored with the results, at one
  saved time (`timeIndex`, an index into the dataset's `info.times`): one value per element of the variable's kind in
  element index order, or only those of one compartment or membrane with `subdomain`. Arrow IPC stream
  (`application/vnd.apache.arrow.stream`, one float64 column `value`, schema metadata `vcell.*`) or JSON (`413` above
  the JSON limit). A missing value is `null` in JSON and a cleared validity bit in Arrow. The `ETag` is the
  `valuesVersion`; `If-None-Match` answers `304`. Post-processing and contour variables and non-spatial results have no
  field values (`400`). Readable by whoever can read the dataset's info. `FieldValuesMapper` in vcell-api-mapping reads
  the Arrow form back, as the desktop will.
- `POST .../jobs/{jobIndex}/field-values/query` (`queryFieldValues`; #2422): the same, for a variable that may also be
  one of up to 50 functions the body defines (a body of at most 64 KB): expressions of the dataset's variables, its
  stored functions, `t`, `x`, `y`, `z` and each other in VCell's infix syntax, evaluated on the server
  (`ClientFunctions`, `FunctionEvaluationProbe`), each optionally on one compartment or membrane and of a stated kind.
  An expression may call only the built-in math functions and `vcRegionVolume`, `vcRegionArea`, `normalX`, `normalY` and
  `vcGrad` (field data functions are refused), and is limited in operations (10,000), depth (250 levels) and evaluation
  work. Not cached: no `ETag`, conditional headers ignored. New problem codes include `expression-rejected`,
  `duplicate` and `too-many`; a chunked body is `411`, a non-JSON body `415`. Schemas `FieldValuesQuery` and
  `FunctionDefinition`.
- `GET .../jobs/{jobIndex}/particles` (`getParticles`, feature group `data.particles`; #2421): the particle positions
  `[x, y, z]` in micrometres at one saved time of spatial stochastic (Smoldyn) results, per species, or of one
  `species`. Arrow (columns `species`, `x`, `y`, `z`) or JSON (`413` above the limit), `ETag` and `304` as above;
  results without particle positions are `400` (code `no-particles`). Schemas `Particles` and `ParticleSpecies`.
- vcell-rest, `vcell.api.site-areas` (`VCELL_API_SITE_AREAS`; #2423): the areas the whole site serves through any
  deployment. `GET /api/v2/capabilities` reports it, and those areas' feature groups. Unset, it equals the pod's own
  `vcell.api.areas`, so a single deployment behaves as before. It must name known areas and include every area the pod
  serves, or startup fails. The `VCell-Api-Areas` header and the gate still use the pod's own areas.
- Parameter estimation, unmapped reference data (#2414): each reference data column with no model association is a
  warning in the Problems list ("Parameter estimation task 'name': reference data column 'column' has no model
  association; map it in the 'Experimental Data Mapping' tab."), replacing the single "There is unmapped experimental
  data column." warning, which did not name the column. Documented in the Appendix, Errors.

### Changed
- vcell-rest, data-area scheduled jobs (#2423): `data-field-write-deadline` and `data-storage-saturation` are skipped
  (`DataAreaNotServed`) on a pod that does not serve the data area. They used to build the data store within seconds of
  startup on such a pod, although a core-only pod is meant never to build the data area's beans.
- OpenAPI, `Float64` (#2415): a floating-point value in a JSON response that can be NaN, infinite or missing is now
  described by the reusable schemas `Float64` (a number, or the strings `"NaN"`, `"Infinity"`, `"-Infinity"`) and
  `Float64OrNull`. This corrects the spec for `FieldValues.values` and the membrane table's metric columns, which were
  declared `type: number` although the server sends `null` and these strings. `Float64SchemaFilter` (vcell-rest) writes
  the schemas; the Java client maps them to `Double`, the Python client to `float` (`tools/float64-nullable-fix.py`
  makes `Float64OrNull` `Optional[float]`), the Angular client to hand-written `float64.ts` and `float64-or-null.ts`.
- Help: the File → Import, File → Export and Window pages are brought up to date: spatial and stochastic applications
  export to SBML and which applications are refused; SBML models keep their unit system on import (and the two
  exceptions); SED-ML/OMEX import; the theme, font size and font settings. (#2207)

### Fixed
- Parameter estimation: a model whose task has reference data columns never associated with the model could not be
  opened (#2414). It now opens, and saved estimation results can be viewed. Plot, "Save solution as new Simulation" and
  running the estimation stay unavailable until every column, including time, is mapped, and each says which columns
  lack a model association.
- Desktop, macOS: clicking a table that did not have the focus crashed the client with a native SIGSEGV in
  `java.awt.Robot.mousePress` (macOS 27.0.1, arm64; #2416, #1848). `ScrollTable` no longer uses `Robot`: when the focus
  arrives, the click is replayed on the table itself (button 1 only, not with Ctrl or Cmd held, and not if the focus is
  refused), so one click still both focuses the table and acts on the cell.
- Help: the Langevin application page showed its geometry expressions literally as `z &lt; 0.09` (double-escaped
  since #2198). (#2207)

### Changed (build and CI)
- CI: the weekly Zenodo drift check is on again, with a tolerance of 35 days (`max_lag_days`). Archiving happens at a
  production deploy, so the newest release is usually not yet archived; drift is reported only when a release newer
  than the last archived one has waited longer than that (#2176).
- Tools: `tools/devdb/run-prod-event-volume.sh` and `ProdEventVolumeTest` measure the event-log rows per minute that
  prod's scheduler would write, from the job rows of the shared `vc_simulationjob` table (read-only, as `vcell_dev`;
  RELEASING item 4; #2420).
- Tests: `ParameterEstimationIncompleteMappingTest` (#2414); `ScrollTableFocusClickTest` (#2416); `FieldValuesArrowTest`
  and `FieldValuesResourceTest` (#2415); `ClientFunctionsTest`, `DatasetInfoMapperTest` and `FieldValuesMapperTest`
  cases (#2422); `ParticlesArrowTest` and `ArrowStreamTest` cases (#2421); `ApiAreasTest`, `DataAreaNotServedTest` and
  `CoreAreaOnlyTest`, which runs the production core-pod configuration (#2423).
- Docs: the field-values and mesh design records steps 6, 7 and 8 and the defaults decided (FM-19; #2415, #2417, #2421,
  #2422); `RELEASING.md` records the decisions for the first master-line production release (#2418), stage B (#2425)
  and a Flux operations note, with a corrected CI/CD section in `CLAUDE.md` (#2424); new `docs/SECURITY-FIXES.md`, how
  to land a security fix (#2239); a design proposal for limits on anonymous callers (D-20; #2419); the geometry-memory
  incident, measurements and options (#2025); the dataset-metadata design's stage B settings (#2423); and the CHANGELOG
  backfill for 8.2.1.01 to 8.3.2.01 with the help pages above (#2207).

### Notes for API consumers
- **Three new endpoints in the `data` area, all additive**: `getFieldValues`, `queryFieldValues` and `getParticles`
  (tag Simulation data), with the matching `SimulationDataApi` methods and the schemas `FieldValues`,
  `FieldValuesQuery`, `FunctionDefinition`, `Particles`, `ParticleSpecies`, `Float64` and `Float64OrNull` in the Java,
  Python and Angular clients. The feature groups `data.field-values` and `data.particles` appear in
  `/api/v2/capabilities` where the data area is served. No `/api/v1` schema changes. The desktop does not call these
  endpoints yet.
- **Spec correction**: `FieldValues.values` and the membrane table's metric columns are now `Float64OrNull` items rather
  than `type: number`; the wire format is unchanged.
- **New setting, vcell-rest**: `VCELL_API_SITE_AREAS`. Unset, nothing changes. When the data area is split into its own
  deployment, set it on every pod to the areas the site serves in all (for example `core,data`), so that
  `/api/v2/capabilities` describes the site. A value that names an unknown area, or omits an area the pod serves, stops
  the pod at startup.
- No database, message or solver changes.

## [8.3.7.08] - 2026-12-02

**Highlights.** A new sign-in experience in the desktop: the welcome window offers **"Sign in / Sign up"** or
**"Continue without signing in"**, and a session that continues without signing in can browse and open public models,
then sign in at any time from the "Not signed in — Sign in" control or any "Sign in to …" prompt **without losing its
open models**. "Login as Guest" is gone from the desktop: a desktop that is not signed in sends no token, makes no RPC
or `/api/v0` calls, and uses the `/api/v2` announcement as its heartbeat. **Desktops must match the server's version**:
at connect the desktop reads the new `GET /api/v2/version`; below the site's minimum client version it shows a
blocking "You must update VCell to continue" dialog with the download page (and the server answers its `/api/v2`
requests `426 client-too-old`), and it refuses to connect to a server of an older release. SpringSaLaD (Langevin)
simulations show an estimated duration for local runs and single runs as well as batches, with the solver moved to
Langevin 1.4.18, and the Duration column says "(estimated)" or "(actual)", including for failed and stopped runs.
Sched keeps the slurm job id of a newly submitted job, and two desktop exceptions on opening a model are fixed.
**Before deploying**, see the operator notes under Notes for API consumers: new vcell-rest settings, the desktop's
refusal of older servers, and the 1.4.18 batch image.

### Added
- `GET /api/v2/version` (`getVersion`, tag Server, public, `Cache-Control: max-age=60`; #2402): answers `VersionInfo`
  with `serverVersion` (`vcell.softwareVersion`, as in `/api/v2/capabilities` and `/api/v0/swversion`),
  `minimumClientVersion` (null for none), `currentClientVersion` and `downloadUrl`. Never refused by the `426` filter
  below. New vcell-rest settings `VCELL_CLIENT_MINIMUM_VERSION`, `VCELL_CLIENT_CURRENT_VERSION` and
  `VCELL_CLIENT_DOWNLOAD_URL` (see Notes for API consumers).
- vcell-rest, forced update (`ClientVersionGate`, #2402): an `/api/v2` request with `VCell-Client: vcell-desktop` and a
  `VCell-Client-Version` below the site's minimum gets `426` with the new problem type `client-too-old`, whose detail
  reads "This version of VCell is no longer supported. Please download the current version from <download URL>."
  `GET /api/v2/version`, other clients (pyvcell, the webapp, scripts), requests without the headers and unreadable
  versions are never refused, nor is anything while no minimum is set; `/api/v1` and `/api/v0` are not gated. Each
  refusal is counted (`vcell_api_client_too_old`); the first per client version is logged at INFO. Versions compare
  by MAJOR.MINOR.PATCH.BUILD (`ClientVersions`, vcell-api-mapping, shared with the desktop); `Rel_Version_8.3.7_build_01`
  and `8.3.7.01` are both accepted.
- Desktop client, version check at connect (#2402): the desktop reads `GET /api/v2/version`, without a token, at
  connect and at each automatic reconnect, instead of `/api/v0/swversion`:
  - below the minimum client version: no connection, and a blocking "You must update VCell to continue." dialog with
    the download URL in a selectable field and an "Open Download Page" button; offline work goes on;
  - a server of an older release (MAJOR.MINOR.PATCH), or one that answers `404` for the endpoint: no connection, and
    a blocking "The VCell server hasn't been updated to this version yet, so VCell can't connect.";
  - at or above the minimum but of an older release than the current version: connects with the existing
    non-blocking "newer version available" notice (a newer BUILD of the same release gives none);
  - the endpoint failing otherwise (`5xx`, the network): connects, as the `/swversion` check did; logged.
  A `426` to an `/api/v2` request mid-session (`ClientTooOldWatch`) disconnects the session it came on and shows the
  must-update dialog once per connection.
- Desktop client, welcome window (anonymous-access steps 5 and 6, #2404): two choices, **"Sign in / Sign up"** (the
  default button) and **"Continue without signing in"**, which replaces "Try as Guest" and "Use Offline" (the session
  is offline only if the server cannot be reached). Continuing is never remembered: the next start offers the two
  choices again, and a saved login still logs in without them. The start-up dialog shown when VCell starts with a model
  to open offers the same two choices; closing it continues without signing in.
- Desktop client, a persistent sign-in control (#2404): the welcome window's account button reads "Not signed in —
  Sign in" (or "Offline — Sign in", which retries the connection first), and every document window's status bar has
  the same button until the user signs in. The Account menu's "Login" becomes "Sign in...".
- Desktop client, signing in keeps open models (AA-11, #2404): signing in mid-session runs the browser sign-in and
  replaces the session's connection; nothing is logged out or closed, so open models stay open and become savable. The
  new connection is committed only once the user's identity mapping is found; a sign-in that fails leaves the session
  as it was, and the automatic reconnector keeps running. An automatic reconnect for the earlier session never
  overrides a sign-in that lands meanwhile, and the welcome window's lists (Recent Models) are rebuilt on signing in.
- Desktop client, sign-in prompts (#2401, #2404): every refusal for want of a sign-in (Save, Save As, saving a new
  model, running on the VCell servers, results reached over RPC, other server features with no anonymous endpoint) says
  what signing in allows ("Sign in to save models to the VCell database.", "Sign in to run simulations on the VCell
  servers.", "Sign in to view these results.", "Sign in to use this feature of the VCell server.") and offers a **Sign in** button ("Signing in keeps your open models.").
- Desktop client, `429` retry (#2404): every REST client sends a request answered `429` once more after its
  `Retry-After` (1 s without one; a wait over 10 s is not taken), only for replayable requests (no body, or a body held
  in memory) and never on the Swing event thread. A second `429` reads "The server is busy; try again shortly."
- Langevin (SpringSaLaD) estimated duration for local and single runs (#2373): with solver 1.4.18 the progress line
  carries the estimate (`progress:45.1%,estimatedTotalTime:120s`); a local run's progress dialog shows "Estimated
  duration 3 min" under the bar, and single runs on the server now show the estimate in the Duration column, as batch
  runs already did. `LangevinSolver` reads both the old and the new progress line (the old parser would have failed a
  1.4.18 run at its first progress message); an estimate it cannot read is ignored and never fails the run.

### Changed
- Desktop client, a session that is not signed in (anonymous-access steps 3 and 4, #2401, #2403):
  - it connects with no token and no user: no legacy token is requested, every RPC is refused locally
    (`SignInRequiredException`), and no `/api/v0` request is made at all, `/events` and `/swversion` included;
  - its heartbeat is `GET /api/v2/announcement` on the existing poll loop (a `404` is "no announcement"); failed polls
    count toward the automatic reconnect as the v0 poll's do;
  - a request answered `401`, or `302` to the OIDC provider (a site still on the `hybrid` application type), marks that
    operation sign-in-only for the session, so it is refused locally afterwards; the heartbeat and the version check
    are never marked, and every (re)connect clears the marks before connecting;
  - Save, Save As, saving on close, saving a new model and running on the VCell servers are refused before any
    request; View Jobs, Field Data, Manage User and the testing framework are disabled in document windows;
  - the database lists, the Model Explorer and the welcome window show public models only, with no Personal tab, no
    own folders and no Recent Models; preferences stay local (#2390).
- Desktop client, identity (#2401, #2403): whether the desktop is signed in is one value, "connected with a user"
  (`isSignedIn()`), read by every login-only gate, list and menu instead of the guest account's name. The desktop no
  longer names or uses the guest account, and "Login as Guest" is removed.
- Desktop client, "not found" wording (#2404): when not signed in, a model, math model or geometry that cannot be read
  is "not found, or not public. If it was shared with you, sign in to open it."; when signed in, "not found, or not
  shared with you".
- Desktop client, the Duration column of SpringSaLaD applications (#2373): "3 min (estimated)" while running, "4 min
  (actual)" once ended; failed and stopped runs now show their actual duration too, with the tooltips "Failed after"
  and "Stopped after".
- Langevin solver 1.4.17 → **1.4.18** (cam-center/LangevinNoVis01#48), with the sha256 of the three release assets.
  (#2373)
- Sched (`SimulationStateMachine`, #2373): stopping an active simulation records the stop time as its end date, as a
  failure already did; and an ACCEPTED event that arrives while the job is DISPATCHED is applied (it was ignored), so
  the slurm job id it carries is kept. The start date is left unset until the job really starts, so the actual
  duration excludes the slurm queue wait.
- REST client (`CustomObjectMapper`, #2405): the signed-in client ignores JSON fields it does not know (plan D-15), as
  the generated client's own mapper always has; this also covers v1 error bodies and v2 problem bodies, and
  `CopasiOptimizationSolverRemote`'s JSON conversion. A v1 error body with neither `message` nor `exceptionType` shows
  the problem's `detail`, else its `title`, else the raw body.
- `tools/debug-bridge/launch-client.sh` defaults the client version to the target server's own (`/api/v2/version`,
  else `/api/v0/swversion`). (#2402)

### Removed
- Desktop client: "Login as Guest", "Try as Guest" and "Use Offline" (#2403, #2404); the guest sign-up path, which
  ended the guest session and closed every window (#2404); the client code for `/api/v0/swversion` and for requesting
  the guest token (`VCellApiClient.getGuestLegacyToken`) (#2402, #2403). The server keeps both endpoints for 8.1
  desktops.

### Fixed
- Desktop client: a public model could not be opened or its reaction diagram drawn without signing in, because the
  client without credentials read the `text/xml` VCML as JSON. It now reads text answers as text. (#2401)
- Desktop client: selecting a simulation right after a model was loaded threw a `NullPointerException` in the
  simulation summary and left the overrides table empty. (#2373)
- Desktop client: opening a model could throw a `NullPointerException` in the reaction diagram's size before the pane
  was on screen. (#2373)

### Changed (build and CI)
- Tests: `ProblemTypeTest`, `ClientVersionsTest`, `VersionInfoMapperTest`, `ClientVersionGateUnitTest`,
  `VersionResourceTest`, `ClientVersionGateTest`, `ClientVersionCheckTest`, `VersionCheckAtConnectTest` and
  `ClientTooOldWatchTest` (#2402); `SignedInSessionTest`, `SignInGateTest`, `DefaultClientReadsVcmlTest` and new
  `DatabaseModelsPanelTest` and `ModelExplorerTreeTest` cases (#2401); `NoTokenSessionHttpTest`,
  `SignInOnlyOperationsTest`, `AsynchMessageManagerV2PollTest` and `ReconnectAfterSignInOnlyMarkTest` (#2403);
  `WelcomeSignInTest`, `NotFoundWordingTest`, `RetryAfterHttpClientTest`, `SignInCommitTest`, `ReconnectRaceTest`,
  `StaleSignInDroppedOnConnectTest` and a `ProblemMapperTest` case (#2404); `SignedInClientIgnoresUnknownFieldsTest`
  and `ExceptionHandlerTest` cases (#2405); `LangevinSolverTest` and a `SimulationStateMachineTest` case (#2373).
- Docs: `RELEASING.md` gains "The minimum client version" (the three settings, and when to raise the minimum) and
  marks prerequisite 10 built, leaving prod's settings; the migration plan's D-16, the style guide (`426`,
  `client-too-old`) and the anonymous-access design record the version endpoint (#2402). User documentation:
  `Introduction/Login.md` and `Introduction/Account.md` describe the two choices, the sign-in control and the menu
  (#2404); the screenshots `VCellLoginPopup.png` and `AccountMenu.png` still show the old dialog and menu.

### Notes for API consumers
- **New endpoint `GET /api/v2/version`** (#2402): public, the same answer for every caller (a token that is sent but
  invalid still gets `401`), cached for 60 s. Schema `VersionInfo` (`serverVersion`, `minimumClientVersion`,
  `currentClientVersion`, `downloadUrl`) and `ServerApi.getVersion` in the Java, Python and Angular clients.
- **New problem type `client-too-old` (`426`)**: sent only to `VCell-Client: vcell-desktop` requests below the
  site's minimum; pyvcell and other clients are never refused. **Every `/api/v2` operation but `GET /api/v2/version`
  now lists `426` in `tools/openapi.yaml`** (added by an OpenAPI build filter, `ClientTooOldResponsesFilter`), so the
  regenerated clients' docs change for every v2 operation. Additive; no `/api/v1` schema changes.
- **New settings, vcell-rest** (per site in vcell-fluxcd `kustomize/config/<site>/rest.env`; see `docs/RELEASING.md`,
  "The minimum client version"):
  - `VCELL_CLIENT_MINIMUM_VERSION`: the oldest desktop the site accepts. **Unset (the default): no minimum**, nothing
    is refused. Raise it only in the same change as the server rollout and after the installers are published;
  - `VCELL_CLIENT_CURRENT_VERSION`: unset means the server's own version (lockstep); leave it unset;
  - `VCELL_CLIENT_DOWNLOAD_URL`: unset means `https://vcell.org`;
  - a version setting that is not a VCell version is logged at WARN at startup and ignored. Check
    `GET /api/v2/version` after a rollout: it shows the values in force.
- **The desktop refuses an older server**: a desktop from this build does not connect to a server of an older
  release, and **treats a `404` from `/api/v2/version` as an older server**, so it refuses every server before
  8.3.7.08. Publish this build's installers only after its server rollout on that site is verified (decision B).
- **Langevin 1.4.18 needs the matching batch image**: the server-side single-run estimate needs the vcell-batch image
  built from this release. With the current slurm batch template 1.4.18 behaves as before (`postprocess` gets no
  messaging option, and the script's curl calls still report completion); the template change that lets `postprocess`
  report completion comes later, to be deployed only after that image is live. The stop end date has not yet been
  verified on a deployment.
- **Guest token endpoint kept**: the desktop no longer requests a guest token or calls `/api/v0` when not signed in,
  but the server's guest token endpoint and its guest handling are unchanged and stay for 8.1 desktops.
- **Viewing results without signing in** is not available yet: results are RPC-only, so a session that is not signed
  in is told "Sign in to view these results." until the v2 dataset and field reads reach the desktop.
- Desktop error mapping: a v1 or v2 `429` that persists after one retry is shown as "The server is busy; try again
  shortly." (`ExceptionHandler`, `ProblemMapper`).

## [8.3.7.07] - 2026-12-02

**Highlights.** The desktop now uses `/api/v2` for every feature that has a v2 endpoint, with no RPC fallback and
no capability check (plan D-25): a failed v2 call is reported, never repeated over RPC. **A desktop from this release
needs a server from the same release**, so desktops and servers ship in lockstep (`docs/RELEASING.md`). Instead of
the fallback, the desktop recovers over v2: a run whose status cannot be read shows "status unavailable" (never
"running" or "never ran") until v2 answers again, and a lost sign-in disconnects the session and asks the user once
to log in again. A guest's preferences are kept in a local file. The round 9 review fixes follow on: a preferences
read that fails no longer blocks login, a single `401` is confirmed by one token refresh before the sign-in counts
as lost, and simulation data file names no longer depend on the default locale. Concurrent reads of one
simulation's results no longer lose functions or mix up function values. vcell-rest gzips JSON responses when the
client sends `Accept-Encoding: gzip`. For moving prod to the master line, vcell-api gains the site setting
`VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE` (off by default), which turns 8.1 desktop logins away with one short message,
and `tools/release/send-broadcast.sh` sends or clears a broadcast message. vcell-api's v0 event queue is now bounded (20,000 events, 24 hours), with the broadcast kept apart. On the server side,
`/api/v2`'s data store gains its field reads, with memory limits and a field cache; no endpoint uses them yet.

### Added
- Desktop client, "status unavailable" (#2390, #2394): `SimulationStatus.newStatusUnavailable` keeps the last known
  status in its details, marked "may be out of date". A followed simulation whose v2 status reads fail 12 times in a
  row is shown as unavailable and read again every 60 s until v2 answers, for about an hour; a `404` or `403` shows
  it as unavailable and stops following it. A run left to the event feed that has had no job event of its own for
  5 minutes gets one v2 status read, even while other runs' events arrive. A failed read in the document windows,
  the run queue and the testing framework shows "status unavailable" (the run queue as "Status unavailable (last
  known: …)"), not "never ran" or "running"; an unavailable status is never cached and is read again after 30 s.
  Stop on an unavailable status sends the v2 stop. Opening a document while vcell-rest does not answer costs about
  one 15 s timeout, not one per simulation.
- Desktop client, lost sign-in (`SignInWatch`, #2390, #2394): a refused token refresh, or a `401` to a signed-in
  `/api/v2` request that one forced token refresh does not cure, ends the session: polling stops, the desktop
  disconnects without automatic reconnects and asks the user, once per sign-in, to log in again. A `401` to the
  refreshed token counts only 10 s after the refresh, and at most one forced refresh is made every 30 s. A guest's
  `401` is not a lost sign-in. The disconnect is serialized with connects and acts only on the connection the loss
  was reported on, so it never ends a newer login. Every successful connect, Server > Reconnect included, re-arms
  the watch.
- Guest preferences are local (#2390; anonymous-access AA-10): a guest session reads and writes its preferences in
  `local-preferences.properties` in the VCell home directory and makes no preference call to the server. An entry
  that cannot be read is skipped.
- vcell-api (`/api/v0`), site setting `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE` (property
  `vcell.legacy.client.refusal.message`, #2396). Unset or blank (the default) means off. When set, the RPC
  `getPreferences`, which every 8.1 desktop login (guests included) calls right after connecting, answers `500` with
  a serialized `RuntimeException` carrying the message (no stack trace), which an 8.1 desktop shows as "Server
  connection failed:" followed by the message. A request whose `VCell-Client-Version` names 8.3 or later is never
  refused, and every other RPC is unchanged. The text is trimmed, cut to 500 characters and stripped of control
  characters other than line breaks. Each refusal logs one INFO line with a running count, and the call's telemetry
  line gets `error.type=LegacyClientRefused`.
- `tools/release/send-broadcast.sh <namespace> "<text>"|clear` (#2397): sends one broadcast message to every running
  desktop on a site, or clears it, through a STOMP frame sent inside the `activemqint` pod. Rehearsed on dev with an
  8.1.9.03 desktop. Prod needs the lead architect's permission.
- `/api/v2` data store, field reads (#2386; no endpoint yet): `FieldReader` validates a request and checks the size
  limits (`413 too-large`) before any block is read; reads the field from its cache or from storage; and marks
  Chombo's sentinel and the values outside the domain missing. Every read reserves the memory its response will hold
  from a fixed budget without waiting (`ByteReservations`): a full budget is `503` with `Retry-After: 10`, a read that
  could never fit is `413`. A field whose size the mesh gives only after the read (Chombo, moving-boundary non-volume
  kinds) reserves its upper bound first, at most a quarter of the budget, and is resized after the read (#2394).
  Fields are cached (weighed, 20-minute expiry, single flight); a field over a quarter of the cache is not cached.
  Each field has a version built from its files' sizes and modification times, so a live run that saves later times
  keeps earlier fields' versions. New settings and gauges are listed under Notes for API consumers.
### Changed
- Desktop client, no RPC fallback and no capability check for `/api/v2` (plan D-25, #2390):
  - run control, the jobs dialog, simulation status reads, sharing, archive, references, document geometries and
    preferences use v2 only; a transport error, `5xx` or `401` is reported, never repeated over RPC. Start, stop,
    sharing and archive no longer have RPC branches;
  - the desktop no longer reads `GET /api/v2/capabilities` (the endpoint stays on the server; pyvcell keeps its own
    check);
  - RPC stays only for features with no v2 endpoint: job queries that v2's jobs list cannot express (another user's
    jobs, a site, a host, a job or task id, start or end times, a start row other than the first), test-suite
    operations other than the document geometries, and everything already RPC-only (data reads, the dictionary and
    the rest of the RPC inventory). The route is chosen from the query, never after a failure;
  - the event feed reads v2 events for every signed-in session. The v0 `/events` feed keeps running as the heartbeat
    and the carrier of data-job events, legacy export events and broadcasts, but its job events are dropped. The
    desktop no longer reads v1 `/export/status`;
  - a v2 preferences read with no answer or a `5xx` is retried once over v2 after 2 s; a write is never retried.
- Desktop client, preferences (#2394): a failed preferences read no longer blocks login or Server > Reconnect. The
  failure is logged, the defaults are used for this session, the session stays connected, and the user is told
  without the login waiting on the notice. A later preference change then reads the saved preferences first and
  merges the change onto them, so the defaults never overwrite them; while they still cannot be read, nothing is
  saved, the change applies to this session only, and the user is told once. A preferences reset also clears the
  generic preferences, so one user's choices are never saved into the next user's.
- Desktop client, token refresh (`AuthApiClient`, #2390, #2394): the refresh is single-flight, with 10 s connect and
  15 s read timeouts. A refusal is any `4xx` except `429` that carries an OAuth refusal code (Auth0 answers a dead
  refresh token with `403 invalid_grant`), or no refresh token; it is remembered, so later requests fail at once
  without asking the token endpoint again until a new sign-in. Anything else (no answer, a `5xx`, a `429`, an error
  page) is transient: that call fails, and calls in the next 5 s fail with the same failure instead of each trying
  again. A refresh answered without a new refresh token keeps the one held.
- vcell-rest: JSON responses (`application/json`, `application/problem+json`) are added to
  `quarkus.http.compress-media-types`, so every v1 and v2 JSON response is gzipped when the client sends
  `Accept-Encoding: gzip`. Without that header the body is sent as before. On Quarkus 3.5.2 an error response from an
  exception mapper (`application/problem+json`) is still sent uncompressed. (#2395)
- vcell-core, simulation data: `DataSetControllerImpl` gains a `blockCaching` constructor flag (the `/api/v2` data
  store turns it off and caches fields itself); existing callers keep caching blocks. (#2386)
- vcell-api (`/api/v0/events`): the in-memory event queue (`EventStore`, #2399) holds at most 20,000 job, export and
  data events, none older than 24 hours (the v2 event log's retention); the oldest go first. Previously every event
  was kept for the life of the api pod. A WARN, at most once a minute, reports when the cap drops an event less than
  a minute old. The broadcast has its own slot outside both limits, as before: one at a time, replaced by the next,
  removed by `clear` or a pod restart.
### Removed
- Desktop system properties `-Dvcell.api.v2.runControl=v2|rpc` and `-Dvcell.api.v2.documents=v2|rpc`, with the
  capability checks they overrode, and the guest's RPC preferences route. (#2390)

### Fixed
- Concurrent reads of one simulation's results, in the data service and the `/api/v2` data store alike: functions
  could be lost (`no stored function for the function identifier …`), and two functions evaluated at the same time
  that use one variable at different argument positions could return wrong values without an error. Function
  lookups and simplification are now done under the dataset's lock, and each evaluation binds private copies of the
  dataset's identifiers. (#2386)
- Simulation data file names and HDF5 paths (post-processing statistics, Smoldyn output, Chombo and VCell
  simulation files, moving-boundary VTK files) are built with `Locale.ROOT`, so results read correctly under a
  default locale whose digits are not ASCII. (#2394)
- `SimulationStatus.isJob0Completed()` is false for a status with no jobs instead of throwing. (#2390)

### Changed (build and CI)
- CI: the `CI-Test-group-Quarkus` job uploads vcell-rest's surefire XML reports as the artifact
  `surefire-reports-quarkus` (kept 14 days), including on failure, since the job log is too long for GitHub to keep
  in full. (#2395)
- Tests: `CursorTextLocaleTest` is `@Isolated`: it sets the JVM's default locale, which made simulation-fixture
  tests running beside it fail intermittently with `no simResults` (#2392). `SignInWatchTest`, `SignInLostTest`,
  `AuthApiClientRefreshTest`, `LocalPreferencesStoreTest`, `FailedStatusReadTest`, `SimulationRunQueueUnavailableTest`,
  `SimulationStatusUnavailableTest`, `UserPreferencesResetTest` and the rewritten facade, event-session and
  preferences tests, which assert zero RPC calls and no capabilities request (#2390); `PreferencesDoNotGateLoginTest`,
  `PreferencesNotOverwrittenTest`, `SignInLostSerializedTest` and `LocaleIndependentFileNamesTest` (#2394);
  `FieldReaderTest`, `ByteReservationsTest`, `FieldReadSettingsCheckTest`, `FieldRequestsTest`,
  `ConcurrentFunctionEvaluationTest`, `ConcurrentFunctionEvaluationControlsTest` and
  `DataSetControllerImplBlockCachingTest` (#2386); `LegacyClientRefusalTest` and `RpcLegacyClientRefusalTest` (#2396);
  a JSON gzip case in `ArrowStreamResponseTest` (#2395); `EventStoreBoundTest` (#2399).
- Docs: round 9 corrections (#2393) and the round 9 decisions A–J, closing review round 9 (#2398): a single
  master-line prod release replaces the proposed R2 and R3; order and rollback; the version endpoint and forced
  update (plan D-16); vcell-rest availability on prod; "no RPC for guests" is desktop-only; `RELEASING.md`'s
  "Before the first prod release from the master line" (prerequisites 9 to 12). `RELEASING.md` gains "Moving prod to
  the master line: retiring 8.1 desktops" (#2396) and its notice plan (#2397). Field values design step 4 (#2386,
  #2394); run-control design §4.1 (sign-in loss, preferences, export completions) (#2390, #2394). The 8.3.7.06 entry
  and the 8.2 release notes use neutral wording for #2388 (#2398). Plan Phase 0 item 3: the webapp-ng
  `/api/v0/mathmodel/{key}` link is left as it is, since nothing serves a math model to an unauthenticated link yet
  (#2399).

### Notes for API consumers
- **Lockstep: a desktop needs a server of its own release.** The desktop has no RPC fallback and does not check
  capabilities (D-25), so a desktop installed against an older server calls v2 endpoints that server lacks, and
  fails. Publish a release's installers only after its server rollout on that site is verified, and never roll a
  server back past a release whose desktop is published (`docs/RELEASING.md`, decision B).
- **JSON is gzipped on request**: every `/api/v1` and `/api/v2` JSON response carries `Content-Encoding: gzip` when
  the request sends `Accept-Encoding: gzip`.
  `application/problem+json` error responses are not compressed yet on Quarkus 3.5.2; they are listed, so a later
  Quarkus will compress them. No change without the header.
- **Known gap, export completions**: the desktop no longer reads v1 `/export/status`. An export completion reaches it
  as a v2 `export` event or a v0 event; if the export pod's event writer drops one ("export event(s) lost" in its
  log), no download prompt appears for that export. A v2 export-status read (Phase 3) closes this.
- **Guests**: the jobs dialog, references and document geometries answer a guest with v2's `401` (RPC refused these
  too; only the message differs). Guest status reads stay anonymous over v2.
- **New settings, vcell-rest** (#2386): `vcell.api.data.field-max-values` (default 16,777,216 values; a larger field
  is `413 too-large` before it is read), `vcell.api.data.inflight-bytes` (256 MiB), `vcell.api.data.field-cache-bytes`
  (64 MiB), `vcell.api.data.write-timeout` (5 min: a response still holding its reservation is closed) and
  `vcell.api.data.unwritten-timeout` (60 s: a reservation whose response has not started writing is released).
  **vcell-rest refuses to start** unless `unwritten-timeout` ≥ `vcell.api.data.timeout` + 10 s and ≤ `write-timeout`
  (`FieldReadSettingsCheck`); the defaults pass. New gauges `vcell_api_data_inflight_bytes` and
  `vcell_api_data_field_cache_bytes`.
- **New setting, vcell-api** (#2396): `VCELL_LEGACY_CLIENT_REFUSAL_MESSAGE`, off by default. Set it on a site only at
  the cutover to the master line, in the same change (an 8.1 desktop that gets past login against a master-line
  server cannot open a model that has simulations). Recommended text: "This version of VCell is no longer supported.
  Please download the current version from https://vcell.org." See `docs/RELEASING.md`, "Moving prod to the master
  line". A refused call is logged at INFO and marked `error.type=LegacyClientRefused` in vcell-api's RPC telemetry.
- `/api/v0/events` (#2399): a client that polls less often than the queue turns over (20,000 events, or 24 hours)
  can miss events; desktops poll about every 3 s. The broadcast is unaffected.
- CI: the Quarkus job's surefire reports are a workflow artifact, `surefire-reports-quarkus`.
- No `/api/v1` or `/api/v2` schema changes and no new endpoints; `tools/openapi.yaml` is unchanged.

## [8.3.7.06] - 2026-12-02

**Highlights.** A desktop client built from this release, connected to a server that lists the matching feature
groups, uses `/api/v2` for sharing, archiving, the documents that use a geometry or field data, and a model's
geometries. Its permissions dialog applies the whole setting in one request, or nothing, and does not overwrite a
change made elsewhere. **Publish** no longer publishes a model on any server: it explains the curator workflow (make
the version public, archive it, then contact VCell support). DbDriver binds caller-supplied values as parameters in
its user lookup, the rest of the DbDriver family, the model and geometry save path and the legacy `/api/v0` BioModel
query, so names containing an apostrophe now save and match correctly. The local viewer server requires a per-session
token, and the installer ships every module of the viewer page. On the server side, `/api/v2` gains the plumbing for
Arrow IPC streams and the field-value and mesh DTOs; no data endpoint uses them yet. The desktop now resyncs its event
feed at most once a minute. Legacy API (`/api/v0`): authorization hardening for the guest account and admin
endpoints; guest tokens are reused (7-day lifetime) instead of issued per request. Two decisions are
recorded: the guest account is to be retired in favour of anonymous access, and the desktop has no RPC fallback for
`/api/v2` (D-25; the code follows later). **Before deploying**, see Notes for API consumers: vcell-rest now refuses to
start outside the `dev` and `test` profiles without `VCELL_API_CURSOR_KEY`, and the desktop installer carries new jars
and a new JVM option.

### Added
- Desktop client, `/api/v2` document families (`DocumentFamiliesV2Facade`, `DocumentsClient`). Each switch is behind
  its feature group in `GET /api/v2/capabilities`, read once per session; with no answer, no `core` area or no group,
  the desktop uses RPC as before. `-Dvcell.api.v2.documents=v2|rpc` overrides the check. (#2377)
  - **`documents.access`**: the permissions dialog reads the access with its `ETag` when it opens and sends one
    `PUT …/access` with `If-Match`; a v2 `PUT` is never sent without a tag (an untagged setting is read again
    first). `412` is re-read once: a version already as requested is reported as done, otherwise "changed
    elsewhere", nothing changed, and the dialog reopens on a fresh read. `409 document-published`, `503` (busy, try
    again), `400`/`413` (one line per refused name; the dialog reopens) and an unknown outcome (transport failure,
    timeout, other `5xx`: "may or may not have been made") each get their own message. A failed access read is
    reported and the dialog does not open. Nothing changed sends nothing, and a shared version becoming private is
    confirmed first. Users hidden from the owner are kept by a `shared` change, not sent back as members, and not
    compared when checking whether the setting changed (#2384).
  - **`documents.curation`**: Archive is `PUT …/curation-status` `archived`.
  - **`documents.references`**: both reference dialogs (geometry, field data) read every page of
    `listGeometryReferencingDocuments` / `listFieldDataReferencingDocuments` (500 a page) as one flat list, and say
    how many versions the owner cannot open. On older servers RPC's graph is flattened the same way
    (`ReferencingDocuments`).
  - **`documents.geometries`**: `listBioModelGeometries` / `listMathModelGeometries` replace `ModelGeometryOP`.
  - Reads fall back to RPC per call only on a transport failure, `5xx` or `401`; `403` and `404` are final. Sharing
    and archive writes are never repeated over RPC. After a v2 write the v1 summary is read again and replaces the
    cached one; if that read fails, the user is told the change was made and to reconnect. Reads time out after
    15 s, writes after 30 s.
  - `UserMetaDbServer` gains default methods for the whole-setting access and the flat references, so the server's
    `LocalUserMetaDbServer` is unchanged. vcell-rest gains vcell-apiclient as a test-scoped dependency only.
- `/api/v2` Arrow plumbing (#2379): Apache Arrow 19.0.0 (`arrow-vector`, `arrow-memory-unsafe`), declared by
  vcell-api-mapping, which holds the encoder `org.vcell.api.mapping.arrow.ArrowStream` (each record batch flushed as
  written, no Arrow buffer compression, end-of-stream marker only after success). In vcell-rest:
  `ArrowStreamBodyWriter`, `BulkRepresentations` (`Accept` negotiation between JSON and Arrow; JSON over
  `vcell.api.data.json-max-values`, default 100,000, is `413 too-large`) and `ArrowSettings`, which applies the
  off-heap limit `vcell.api.data.arrow-max-bytes` (default 256 MiB) and logs at startup whether Arrow works in the
  JVM. Arrow memory exhausted before anything is written answers `503` with `Retry-After: 10`. The Arrow media type
  is added to `quarkus.http.compress-media-types` (JSON is still not compressed). New problem type `too-large` (413),
  for a result over a limit, distinct from `request-too-large`. Two Spectral rules, `vcell-arrow-also-offers-json`
  and `vcell-arrow-is-binary`. Only a test resource streams Arrow so far.
- `/api/v2` field values and mesh, DTOs and mappers (#2380): records `Mesh`, `MeshSummary`, `MeshKind`,
  `MeshSubdomain`, `VolumeRegion`, `MembraneRegion`, `ElementCenters`, `MeshVolumeElements`, `MeshMembraneElements`,
  `FieldValues`, `FieldValuesQuery`, `FunctionDefinition`, `Particles` and `ParticleSpecies`; mappers `MeshMapper`
  (a Chombo mesh is refused; a moving-boundary mesh maps as its structure), `FieldValuesMapper` (the outside-domain and
  Chombo masks, subdomain selection), `ParticlesMapper` and `DatasetInfoMapper.withMesh`. `DatasetInfo` gains
  `dimension`, `origin`, `extent`, `lengthUnit` and `meshes`, absent for non-spatial results. JSON element tables are
  column-major. In vcell-core: `CartesianMeshFactory` (takes a finite-volume `CartesianMesh` apart and builds it
  back), getters on `SubdomainInfo`, `CartesianMeshMovingBoundary.create` and a `ParticleDataBlock` constructor. No
  endpoint and no data store yet.
- Hosted field viewer, step V1 (#2378): `webapp-viewer/data.js`, the page's one data-access module (data origin,
  credential providers, Arrow and JSON by `Content-Type`, `ETag` caching, RFC 9457 problems as `DataProblem`, one
  retry of `503`/`429` after `Retry-After`, a `legacy` route set for today's loopback routes and a `v2` route set for
  `/api/v2/data/…`). `viewer.js` no longer builds URLs or calls `fetch`. The data origin may now be the page's own
  origin or an `http:` loopback origin (`&api=`, older name `&base=`). `webapp-viewer/grid.js`, a port of
  `CartesianMeshMapping.fromMeshData` that builds today's `/grid` answer from the mesh tables, not yet called at
  run time. Vendored `apache-arrow` 21.2.0 (`esnext` build, Apache-2.0), loaded only when the first Arrow response
  arrives. The viewer keeps using the `legacy` routes.

### Changed
- Desktop client, **Publish**: the menu item (database window and listed-model menus) no longer sends RPC's
  owner-publish (B2 `PUBLISH`), whatever the server. It shows the steps for the selected version: make it public,
  archive it, then contact VCell support (vcell_support@uchc.edu, or Help > Contact VCell Support) with the
  publication's reference and the model's ID. A curator publishes it. The help pages `VCellDatabase.md` and
  `Permissions.md` describe the new behaviour. (#2377)
- Desktop client, permissions dialog on older servers (no `documents.access`): users added and removed are still
  changed one at a time. A permission refusal before anything changed says "Who may read this version was not
  changed." with the server's reason; one after some changes were made says that not all of the changes were made,
  and the cached summary is read again. (#2384)
- Desktop client, messages: a refused curation shows the server's message, without a Java class name. The "Make
  private?" confirmation and the Permissions help page say that others lose access within a minute. (#2384)
- Desktop client, `/api/v2` event feed: a resync (reading every cached simulation status again after `410
  cursor-expired` or `400 invalid-cursor`) happens at most once per 60 s (system property
  `vcell.api.v2.events.minResyncIntervalSeconds`, at most one day). Within the interval the feed still continues from
  the problem's head cursor (or the head) and owes one resync, done at the first poll after the interval; an owed
  resync is carried to a new feed after a reconnect. (#2384)
- Desktop client, paged `/api/v2` lists (referencing documents, `listMyJobs` / `getSimpleJobStatus`): on `400
  invalid-cursor` the list drops the rows read so far and restarts from the first page once; a second refusal fails
  as before. (#2384)
- vcell-rest, sharing: `AccessPolicy.accessChanged`, called after a `PUT …/access` that changed the setting commits,
  forgets this pod's cached decisions about the version and every decision that can reach through another object's
  access (results, geometries, images), so a revoked share takes effect at once on that pod. Other pods can serve the
  old decision for up to 60 s. A decision loaded across such a change is answered but not kept. (#2384)
- vcell-rest: `CursorKeyCheck` (`@Startup`, in the build with `vcell.exporter=false` only) refuses to start without
  `VCELL_API_CURSOR_KEY` outside the `dev` and `test` profiles, with a message naming the variable. The exporter build
  and the `dev` and `test` profiles keep the logged random-key fallback. (#2384)
- DbDriver binds caller-supplied values as parameters (#2382):
  - user lookup (`DbDriver.getUserFromUserid`, used by `groupAddUser` / `groupRemoveUser`): `userid = ?`, the same
    exact, case-sensitive match;
  - `savePublicationRep` (insert and update) and `deletePublicationRep`: text bound as strings, year, endnote id and
    wittid as typed numbers, the date as text into the same `TO_DATE`. A non-numeric endnote id is now refused with
    `DataAccessException`, as a non-numeric wittid already was;
  - `isNameUsed` and `DictionaryDbDriver`'s alias searches and removes, binding the escaped form that is stored;
  - `ModelGeometryOP`: the application name is escaped as stored, and bound;
  - the model and geometry save path's insert value lists (`getSQLValueList(..., bindValues)`, run with
    `DbDriver.updateBoundSQL`): diagram, species context name and SBML name, membrane voltage name, the SpringSaLaD
    strings of a species context spec, surface class, pixel class, stimulus, geometric region name and size unit,
    filament, subvolume, data symbol and its field data variable. These columns store the raw text as before; a
    missing name is still stored as the text `null`. The diagram goes through a `varchar2_CLOB_update` overload that
    takes the bind values;
  - the legacy `/api/v0` BioModel query (`RestDatabaseService`): the owner, the user's own name, the name pattern and
    the saved-date bounds, through a new `getBioModelReps(user, conditions, conditionValues, …)` overload. Dates are
    parsed strictly (the whole text must be a `yyyy/MM/dd` date) and a bad one is a `400`; the BioModel id from the
    request path is parsed into a `KeyValue`.
  Stored values and matches are unchanged for ordinary input.
- The local viewer server (`FieldViewerServer`) requires a per-session token (#2375):
  - each start draws a new 256-bit token (`LoopbackAccess`); the URL the desktop opens carries it in the fragment,
    `#token=…`, and the page sends it as `Authorization: Bearer` on every data request;
  - the data routes (`/health`, `/info`, `/grid`, `/field`, `/timeseries`, `/stats`, `/kymograph`, `/particles`)
    answer `401` without the right token; the page's own files need none;
  - every request must name the server by a loopback `Host`, or gets `403`;
  - `Access-Control-Allow-Origin` echoes only the server's own loopback origins and, when `vcell.fieldViewer.url` is
    set, that viewer's origin (no wildcard; `Vary: Origin`). There is no longer a default developer viewer URL: with
    no page served and no URL set, the results window says the viewer page is missing from the installation;
  - the page stores the token for the API origin it arrived with and sends it only there (#2383);
  - data routes answer only their exact path, so the page's module `/grid.js` is served as a file, not as `/grid`
    (#2383).
- The sampling classes (`FvLineSampler`, `FvMembraneCurve`, `BodyFittedKymograph`, `PointSeries`, `MembraneArc`,
  `FenicsBundleViews`, `FenicsFunctions`, with `KymographLimits` and `SamplingJson`) move from vcell-client's
  `org.vcell.client.viz` to vcell-core's `org.vcell.vis.sampling`, so vcell-rest can run them later. Behaviour is
  unchanged. (#2375)
- Local viewer server: `/field` and `/grid` log the time of each stage (`StageTimer`: source, domain, times, variable,
  mesh, field, encode for `/field`; source, domain, mesh, encode for `/grid`; source and vtu on the VTU paths) at
  debug level, or at warn level above 5 s, as `/kymograph` already does. (#2374)
- Legacy API (`/api/v0`): authorization hardening for the guest account and admin endpoints. Browsing is unchanged
  for the guest and for anonymous callers. (#2388)
- Guest tokens (`POST /api/v1/users/guestBearerToken`, `GuestTokenService`): one shared guest token is reused instead
  of a new 30-day `vc_apiaccesstoken` row per call. New tokens live 7 days and are handed out while more than 3 days
  remain. On a miss, up to 10 stored guest tokens are read, newest expiry first, and the first whose JWT verifies with
  this site's key is reused (`UserDbDriver.getReusableApiAccessTokens`); a new row is written only when none fits, at
  most once a minute per process. The token in hand is checked against its row every minute. Calls that must read the
  database are limited to `vcell.guest-token.max-lookups-per-minute` (default 60; over it, `429` with
  `Retry-After`); calls served from memory are never limited. Existing guest rows are kept; no DDL. (#2388)
- `docker/README.md`'s `/api/v0/admin/jobs` example passes an administrator's token. (#2388)

### Fixed
- Names containing an apostrophe: sharing with a user whose name contains one now resolves the user; an application
  name containing one now finds its geometry (`ModelGeometryOP`, whose lookup compared the raw name with the escaped
  stored one); and model and geometry elements whose names contain one (diagram, SBML name, region, filament,
  stimulus, data symbol and the others listed above) now save. (#2382)
- BioModel listing on PostgreSQL (`getBioModelReps`): a page was bound as `LIMIT startRow+numRows-1 OFFSET startRow`.
  It is now rows `startRow` to `startRow+numRows-1` (1-based, inclusive), as on Oracle. (#2382)
- Local viewer server: a request path containing a NUL character dropped the connection; it is now a `404`. (#2383)

### Changed (build and CI)
- Desktop installer: five new jars on the classpath, `arrow-vector-19.0.0`, `arrow-format-19.0.0`,
  `arrow-memory-core-19.0.0`, `arrow-memory-unsafe-19.0.0` and `flatbuffers-java-25.2.10`, and the JVM option
  `--add-opens java.base/java.nio=ALL-UNNAMED` in the macOS, Windows64, Linux64 and Linux64-sbmltovcml launchers
  (`VCell.install4j`), `vcell.sh`, `vcell.bat` (which also gains the two `--add-exports java.desktop/…` options the
  launchers have) and the debug-bridge launcher. The desktop does not use Arrow yet. (#2379)
- vcell-rest image: `--add-opens=java.base/java.nio=ALL-UNNAMED` in `Dockerfile.jvm`'s `JAVA_DEFAULT_OPTS` (the
  deployments replace `JAVA_OPTS`); also in surefire for vcell-api-mapping and vcell-rest and in `quarkus:dev`.
  Arrow's newer Jackson, commons-codec and slf4j-api are excluded, so `dependencyConvergence` holds. (#2379)
- Installer image: `docker/build/Dockerfile-clientgen-dev` copies the viewer page's modules `data.js` and `grid.js`
  into `/vcellclient/webviewer`; tests, scripts and `package.json` stay out. `webapp-viewer/scripts/check-installer-files.mjs`
  walks the page from `index.html` and fails when the image would leave out a file the page loads, or ship tests or
  Node files. (#2383)
- CI: a new `webapp-viewer` job in `ci.yml` (not a required check) runs the installer check, `npm test` (Node 22) and
  the grid parity test against goldens written by vcell-client's `GridGoldenWriter`, and fails if any test is
  skipped. The browser tests stay a manual step. (#2383)
- Tests: `FieldViewerServerAccessTest` and `test_session_token.py` (#2375, #2383); `GridGoldenWriter`,
  `grid-parity.test.mjs`, `grid.test.mjs`, `data.test.mjs` and `test_data_layer.py` (#2378); `installer-files.test.mjs`
  (#2383); `ArrowStreamTest`, `ArrowStreamResponseTest`, `BulkRepresentationsTest`, `RestImageJvmOptionsTest` and
  `ApiV2ArchitectureTest` rule 7 (vcell-rest does not write Arrow streams itself) (#2379); the mapper, JSON and
  desktop-equivalence tests in vcell-api-mapping and `CartesianMeshFactoryTest` (#2380); `DocumentFamiliesV2FacadeTest`,
  `DocumentFamiliesV2FacadeHttpTest`, `ReplaceAccessTest`, `AccessPermissionsChangeTest`, `PublicationWorkflowTest`,
  `ListedModelActionsTest` and `DocumentFamiliesDesktopClientTest` (PostgreSQL) (#2377); `CallerValueBindingSqlTest`,
  `ModelSaveBindingSqlTest` and `BioModelRepsConditionBindingTest` (`Oracle_IT`, Oracle and PostgreSQL),
  `RestDatabaseServiceDateTest` and a quoted-names round trip in `BioModelApiTest` (#2382); `CursorCodecTest`
  startup cases, `AccessPolicySqlTest.accessChangedForgetsTheDecisionsItCanChange`,
  `DocumentAccessResourceTest.aRevokedShareTakesEffectAtOnceOnThisPod`, and new cases in `V2EventFeedTest`,
  `V2EventsAndJobsHttpTest`, `DocumentFamiliesV2FacadeTest` and `SimulationControllerV2FacadeTest` (#2384);
  the legacy API's guest and admin authorization tests, `GuestTokenServiceTest`, a token-reuse case in
  `UsersApiTest`, and `GuestTokenReuseSqlTest` (`Oracle_IT`, Oracle and PostgreSQL) (#2388).
- Field values and mesh, step 1, characterization (#2374; tests and fixtures only, no endpoint):
  - `FieldAnswers` extends `DataServerAnswers` to D5, D13, D14, D15, D21, D22 and D23, recorded per fixture and job
    under `field-answers/` and compared by `FieldAnswersTest` (Fast; re-record with
    `-Dvcell.dataServerAnswers.record=true`);
  - new fixtures under `cbit/vcell/simdata/fields/`: field data (`fielddata_1004`), a spatial parameter scan
    (`scan_1002`, two jobs) and a 3D finite-volume run with two membranes, 126,025 volume elements and post-processing
    variables (`fv3d_1003`); two existing fixtures are also installed on secondary storage;
  - the payload harness `FieldPayloadHarness` (RPC reply against raw float64, gzip, shuffled gzip and JSON, with
    server and encode times), with `FieldPayloadHarnessTest` (Fast) and `FieldPayloadMeasurementTest` (tag
    `measurement`, selected by no CI group);
  - `DevFieldDataMeasurementTest`, gated like `DevDatabaseCountsTest` (tag `live-database`, selected by no CI group):
    dataset counts by family and element-count distributions on dev, read-only, as `vcell_dev` only. Not yet run
    against dev. `DevDatabaseCountsTest` also refuses proxy accounts and a URL that carries credentials;
  - `FieldViewerServerStageTimingTest`.
- Docs: round 8 corrections: plan status lines, what is on v2 and what is still RPC-only, the database-families
  design's read-fallback rule and Publish row, the RPC inventory's B2, the hosted viewer and 3D renderer status and
  packaging, field values §6.2, the style guide's feature-group list, three manifest rows, and two `RELEASING.md`
  prod items: `VCELL_SWAGGER_UI_AUDIENCE` and the Auth0 callback URLs (#2381). `RELEASING.md` release-cut step 4,
  check prod's cursor key (#2384). The style guide §2.1, §2.5, §4.1 and §9.3 (`too-large` vs `request-too-large`)
  (#2379). `database-design-patterns.md` "Caller-supplied values in SQL" and INSERT conventions (#2382),
  `AccessPolicy`'s cache limits (#2384), and the guest-token lookup and v0's token checks (#2388). The field values
  and mesh design records step 1's findings (#2374).
- Decided design (docs only): `docs/api-v2-anonymous-access-design.md`, retiring the desktop's guest account
  (`vcellguest`) and its server-issued legacy token in favour of anonymous access. A desktop that is not signed in
  sends no token, uses only endpoints that admit anonymous callers, and makes no `/api/v0` calls. The lead architect
  accepted every recommended default (AA-1 to AA-12) on 2026-12-02. The `vcellguest` row and its data are kept; the
  guest token endpoint is to retire with v0's legacy tokens in Phase 8. Plan D-18 is now partly decided. (#2387)
- Decision recorded (docs only), plan **D-25**, 2026-12-02: the desktop has no RPC fallback for `/api/v2`. It never
  retries a failed v2 call over RPC (transport errors, `5xx` or `401`, signed in or not), and it does not read
  `GET /api/v2/capabilities` to choose between v2 and RPC: it uses v2 for every feature that has a v2 endpoint, and
  RPC only for features with no v2 endpoint yet. pyvcell keeps its own capability check, and the capabilities endpoint
  stays on the server. Recorded across the plan, the designs, the style guide §6.3, the RPC inventory and the
  manifest. **The desktop code lands later**: the desktop in this build still checks capabilities and falls back as
  described above. (#2389)

### Notes for API consumers
- **Deployment: the cursor key is now mandatory.** vcell-rest (the build with `vcell.exporter=false`; not the
  exporter) refuses to start without `VCELL_API_CURSOR_KEY` outside the `dev` and `test` profiles. Every site that
  deploys this release on the `prod` profile needs a sealed key in its `rest-secrets`, the same on every replica
  (`openssl rand -base64 32`). **dev has one** (vcell-fluxcd #72). **Stage and prod need one first**: stage's is
  committed but not applied, and prod has none. Prod's rest deployment is `Recreate` with one replica, so a missing
  key is an outage. The `remote-instances` overlays (`prod` profile) have no key either; island runs the `dev`
  profile. See `docs/RELEASING.md`, release-cut step 4.
- **Arrow** (`application/vnd.apache.arrow.stream`): a `/api/v2` bulk-array resource will offer one `200` with both
  `application/json` and `application/vnd.apache.arrow.stream` (`type: string, format: binary`), chosen by `Accept`.
  JSON is the default (no `Accept`, a wildcard, or JSON named first, as the generated clients send it); Arrow only
  when asked for with a higher quality, or named before JSON. Neither acceptable is `406`. The JSON form over
  100,000 values is **`413 too-large`**, whose `detail` names the Arrow media type to ask for instead. `too-large` is
  new in the Problem catalogue: a result or computation over a limit, distinct from `request-too-large` (a request
  body over the limit). The generated clients read the JSON form; read Arrow raw. No endpoint serves Arrow in this
  build. The desktop maps `too-large` to `DataAccessException`.
- **Desktop installer**: five new Arrow jars (above) and `--add-opens java.base/java.nio=ALL-UNNAMED` in every
  launcher. A desktop started by other means (a custom script, an IDE) needs that option once it uses Arrow; the
  vcell-rest image has it in `JAVA_DEFAULT_OPTS`, and logs at startup when Arrow is not available.
- **Desktop sharing and curation over `/api/v2`**: against a server that lists `documents.access`,
  `documents.curation`, `documents.references` or `documents.geometries`, the desktop uses `GET`/`PUT …/access`
  (with `If-Match`), `PUT …/curation-status`, the referencing-documents listings and the document-geometry listings
  instead of RPC; against older servers it behaves as before. **Publish now points to VCell support** on every
  server: the desktop never sends the owner-publish RPC (B2 `PUBLISH`); a curator publishes. Ship this desktop to prod
  only with the server release that carries #2351, #2353, #2357 and #2366.
- **Resync rate limit**: the desktop's event feed resyncs at most once per 60 s
  (`-Dvcell.api.v2.events.minResyncIntervalSeconds`), so a server that keeps answering `410` or `400 invalid-cursor`
  (replicas with different cursor keys, say) no longer makes every poll re-read every cached status.
- Spec: `DatasetInfo` gains the optional `dimension`, `origin`, `extent`, `lengthUnit` and `meshes`, with new schemas
  `MeshSummary` and `MeshKind` (`cartesian`, `moving-boundary`, `chombo`; accept unknown values) in the Java, Python
  and Angular clients. The served `info` does not fill them yet. The Problem catalogue text lists `too-large`. Both
  changes are additive; no `/api/v1/` schema changes, and no new endpoint or feature group.
- Legacy `/api/v0` BioModel query: a saved-date bound that is not a whole `yyyy/MM/dd` date is now a `400`.
- **Legacy API and the guest account** (#2388): legacy API (`/api/v0`): authorization hardening for the guest account
  and admin endpoints. Guest tokens are reused (7-day lifetime) instead of issued per request.
  `POST /api/v1/users/guestBearerToken` can answer `429` with `Retry-After` when calls that must read the database
  exceed `vcell.guest-token.max-lookups-per-minute` (default 60); this response is not in `tools/openapi.yaml`, and
  ordinary use never reaches it. Desktop guests see no change, and older desktops keep working.
- Configuration (#2388): `vcell.guest-token.max-lookups-per-minute` (default 60) and
  `vcell.guest-token.min-seconds-between-new` (default 60), vcell-rest.
- Deployment (#2387, #2389, in `docs/RELEASING.md`): desktops must not be deployed against a server older than their
  own version (D-25), and prod's `rest.env` needs `QUARKUS_OIDC_APPLICATION_TYPE=service` with its first `/api/v2`
  release, so an anonymous request to an authenticated `/api/v2` endpoint gets `401`, not a `302` (dev switched in
  vcell-fluxcd #74).

## [8.3.7.05] - 2026-12-01

**Highlights.** On dev, `/api/v2` adds sharing: who may read a BioModel, MathModel, geometry or image version can
be read and replaced in one request (`GET`/`PUT …/access`, feature group `documents.access`). A desktop client built
from this release, connected to a server that lists `simulations.runs`, now follows job, export and announcement
events through the `/api/v2` event log and fills the jobs dialog from the `/api/v2` job query. It also fixes the
desktop's cache of simulation statuses, which three threads updated without synchronization. Every `/api/v2` paging
cursor is now opaque and integrity-protected, so a cursor held across the upgrade gets one `400` or `410`, after
which the client restarts or resyncs. Swagger UI (`/q/swagger-ui/`) signs in the way the webapp does, with one
OAuth2 authorization-code flow and PKCE. The release also records the decided designs for field values and the
mesh (Arrow IPC for bulk arrays) and for the hosted 3D field viewer. Before deploying, see Notes for API consumers
for `VCELL_SWAGGER_UI_AUDIENCE` and the one Auth0 dashboard step.

### Added
- `/api/v2` sharing: `getBioModelAccess`/`replaceBioModelAccess` (`GET`/`PUT /api/v2/biomodels/{bioModelId}/access`),
  `getMathModelAccess`/`replaceMathModelAccess` (`/api/v2/mathmodels/{mathModelId}/access`),
  `getGeometryAccess`/`replaceGeometryAccess` (`/api/v2/geometries/{geometryId}/access`) and
  `getImageAccess`/`replaceImageAccess` (`/api/v2/images/{imageId}/access`, new tag `Images`), feature group
  `documents.access` (area `core`). They replace the RPC calls `groupAddUser`, `groupRemoveUser`, `groupSetPrivate`
  and `groupSetPublic` with one replace of the whole setting (`private`, `public`, or `shared` with up to 100 users
  by name), in one transaction. The RPC handlers are unchanged.
  - **Read** (sign-in optional): whoever can read the version, through `AccessPolicy`; geometries and images also
    through a document version that uses them. The user list goes to the owner and administrators only; other
    readers get the visibility, with `sharedWith` absent. Anyone else gets `404`.
  - **Replace**: the owner only. Other readers, administrators included, get `403`; a published version gets `409
    document-published`. Every user name is resolved before anything is written, so an unknown name, the owner, a
    duplicate or a mismatched `userId` refuses the whole request (`400`) and nothing changes. The RPC dialog's
    per-name loop applied part of such an edit.
  - **The write**: the version's row is locked (bounded wait) and confirmed to be as read; a `vc_group` group is
    reused only on an exact member match (as RPC since #2356), otherwise a new one is written with RPC's columns and
    hash; the `UPDATE` compares `privacy` with the value read and excludes published versions; the version's cached
    VCML row is deleted in the same transaction. Hidden members of the group read are kept by a `shared` replace
    and dropped by `public` and `private`, as in RPC. A replace that changes nothing writes nothing. No DDL.
  - **Concurrency**: strong `ETag` (for the owner and administrators from key, `privacy` and `versionFlag`; for other
    readers from what they are shown) and `If-Match`. A setting changed since it was read gets `412`; without
    `If-Match` a change found at write time is re-read and retried, at most 3 attempts. (#2366)
- Desktop client, `/api/v2` events (`V2EventFeed`, `V2EventSession`, run from `AsynchMessageManager`'s existing
  poll): it starts at the head of `GET /api/v2/users/me/events`, reads the announcement once, follows `nextCursor`
  (up to 20 pages of 500 per poll while `hasMore`), and maps events to the listeners the v0 feed uses. On `410
  cursor-expired`, or `400 invalid-cursor`, it reads every cached simulation status again, announces only what
  changed in the gap, re-reads the announcement and continues from the problem's cursor, or from the head. In a v2
  session `/api/v1` export status is no longer read; the v0 `/events` poll keeps running as the heartbeat and for
  data-job and legacy export events, and the two feeds are merged: job events from both apply, a broadcast text is
  shown once within 2 minutes, and an export completion is delivered once per export job. While `simulation-job`
  events have arrived in the last 90 s, the facade's polling follows only pending starts. The cursor is kept across
  reconnects that stay on v2. (#2365)
- Desktop client, jobs dialog: `SimulationController.getSimpleJobStatus` reads `GET
  /api/v2/users/me/simulation-jobs` when the session uses v2 and the query can be expressed there (the dialog's own
  queries always can), following `nextCursor` up to the row limit. Other queries go over RPC as before, and a
  transport failure, 5xx or `401` falls back to RPC for that call. Both features sit behind 8a's check on
  `simulations.runs` (#2341); against a server that does not list it the desktop behaves as before. (#2365)

### Changed
- `/api/v2` cursors: the job-query cursors (`/users/me/simulation-jobs`, `/admin/simulation-jobs`) and the event
  cursor (`/users/me/events`) are now sealed with `CursorCodec` (key `vcell.api.cursor.key`), as the reference
  listings' cursors have been since #2357, so every `/api/v2` cursor is opaque and integrity-protected. Each is bound
  to its listing: a job cursor to the endpoint, the owner and every filter (not `limit`); an event cursor to the
  caller. The plain text is fixed width (`j2|…`, `v2|…`, with `Locale.ROOT`), so every job cursor has one length and
  every event cursor another. A job page whose last row has a submit date outside 1970–9999 is returned with
  `nextCursor` null and a WARN, where it used to answer `500`. (#2367)
- Swagger UI signs in like the webapp: OAuth2 authorization code with PKCE, the webapp's public Auth0 SPA client, no
  client secret, scopes `openid profile email`, and the site URL as the Auth0 audience. A new OpenAPI filter,
  `OAuth2AuthorizationCodeSecurityFilter`, replaces the generated `openIdConnect` scheme with an `oauth2`
  `authorizationCode` flow under the same name, `openId`, in `tools/openapi.yaml` at build time and in the served
  `/q/openapi` at start-up. The Authorize dialog now offers that one flow. The unused `oauth2-implicit-*`,
  `oidc-open-id-connect-url` and `oidc-issuer-url` settings and the `%dev` Swagger UI client are removed. All
  `quarkus.swagger-ui.*` settings are fixed at build time, so the client id, PKCE and scopes are set once in
  `application.properties` and only the audience varies per site. (#2368)
- Sharing over RPC: when a curator publishes a version between the sharing call's read and its update, the refusal
  is no longer logged at ERROR with a stack trace (`updatePrivacyUnlessPublished` uses `ROW_UPDATE_IS_POSSIBLE`).
  The other 0-row outcomes of that update are logged at TRACE too; every caller still checks the count and reports
  them as before. (#2367)

### Fixed
- Desktop client: the cache of simulation statuses (`ClientDocumentManager`) was a `HashMap` written by the Swing
  thread, the event poll and the v2 status poll without synchronization. It is now `SimulationStatusCache`, over a
  `ConcurrentHashMap`: a cache miss reads the server outside any lock and keeps an entry another thread cached
  meanwhile, and a job event is applied atomically. (#2365)
- `/api/v2` job queries: the keyset position and the `submittedFrom`/`submittedTo` bounds were bound as
  `java.sql.Timestamp`, which moved a time inside a daylight-saving gap by an hour under the pods' America/New_York
  zone, so paging could repeat a row and a bound could miss one. Dates are now read as `LocalDateTime` and bound by
  `ReferencingDocumentsQuery.bindDate`, and bounds are rounded to the column's precision (seconds on Oracle,
  microseconds on PostgreSQL). (#2367)
- `/api/v2` reference listings: a page that ended at a version saved before 1970 came back with a cursor that the
  next request refused with `400`. The encoder now refuses what the decoder refuses, and such a page is returned
  with `nextCursor` null and a WARN, as the job query does. (#2370)

### Changed (build and CI)
- Tests: `GroupReplaceSqlTest` (`Oracle_IT`, Oracle and PostgreSQL), `DocumentAccessResourceTest` (127 cases),
  `DocumentAccessApiTest`, `DocumentAccessSettingsCheckTest` and `DocumentAccessMapperTest` (#2366);
  `V2EventFeedTest`, `V2EventSessionTest`, `ClientJobManagerResyncTest`, `AsynchMessageManagerV2PollTest`,
  `V2EventsAndJobsHttpTest`, `SimulationStatusCacheTest`, `SimulationStatusRaceTest` and `MyEventsDesktopClientTest`,
  plus 17 cases in `SimulationControllerV2FacadeTest` (#2365); `CursorTextLocaleTest`, a daylight-saving case in
  `SimulationJobQuerySqlTest`, a log-level case in `PublishDirectlySqlTest`, and D19 (`getDataSetMetadata`'s
  `varNames` equal `info`'s non-function variable names after `t`) in `DatasetInfoEquivalenceTest` (#2367);
  `OAuth2AuthorizationCodeSecurityFilterTest` and `SwaggerUiSignInTest` (#2368).
- vcell-rest tests: `ParestDataDirTestResource` gives each test run its own optimization result folder, so result
  files left by earlier local runs no longer make `OptimizationE2ETest` see a new job as already complete. (#2370)
- Docs: round 7 corrections: plan status lines, the manifest, a new `RELEASING.md` section "Before the first prod
  release that serves `/api/v2`", and a "Cross-database SQL patterns" section in `database-design-patterns.md`
  (#2362). Round 7 decisions: feature-group names stay as served (style §6.3), the image-through-geometry access rule
  confirmed, the legacy JMS export path treated as unused by `/api/v2`, the DM-7 sample accepted, and the
  reference-listing page shape accepted (#2363). Run-control design §4.1 "As built in step 8b" (#2365); the job and
  event cursors and the wall-clock date binds in the style guide §1.2, run-control §2.6 and §3.3 (#2367); sharing in
  the database-families design §7.2 and `database-design-patterns.md` (#2366); `docs/swagger-ui-sign-in.md` (#2368).
- Decided designs (no code): `docs/api-v2-field-values-mesh-design.md`, Phase 3 field values and the mesh, decided
  2026-12-01 (FM-1 to FM-17): Arrow IPC stream for bulk arrays (D-6) and a VCell mesh record (D-7) (#2371).
  `docs/api-v2-hosted-viewer-design.md`, the hosted 3D field viewer, decided 2026-12-01 as plan §7 option C, one
  viewer and one protocol served by vcell-rest and the desktop's loopback server (HV-1 to HV-17; it also decides the
  dataset-metadata design's Q-2) (#2372).

### Notes for API consumers
- New `/api/v2` endpoints, in the generated Java, Python and Angular clients (new `ImagesApi`, and new operations in
  `BioModelsApi`, `MathModelsApi` and `GeometriesApi`):
  - feature group `documents.access`: `getBioModelAccess`, `replaceBioModelAccess`, `getMathModelAccess`,
    `replaceMathModelAccess`, `getGeometryAccess`, `replaceGeometryAccess`, `getImageAccess` and `replaceImageAccess`,
    with schemas `DocumentAccess`, `SharedUser` and `AccessVisibility` (`private`, `public`, `shared`). The same body
    is read and written. `sharedWith` is null (absent) for readers other than the owner and administrators.
  - `GET` takes an optional sign-in. Its errors: `400 validation-failed` (`invalid-id`), `401` for an invalid token,
    `403` for a login linked to several accounts, and `404 not-found` for a version the caller cannot read. A login
    with no linked account reads as anonymous.
  - `PUT` requires a linked account and takes an optional `If-Match` with the `ETag` from `GET` (`*` matches; a
    weak tag never does). Its errors: `400 validation-failed` with the new field-error codes `unknown-user`,
    `owner-in-list`, `duplicate-user`, `user-id-mismatch`, `members-not-allowed` and `members-required` (listed in
    `FieldError.code`); `403 forbidden` for a reader who is not the owner; `404`; `409 document-published`; `412
    precondition-failed`; `413 request-too-large` for more than 100 users; and `503 service-unavailable` with
    `Retry-After: 2` when another writer held the version's row past the lock wait (or the database chose this
    request in a deadlock), with nothing changed. Sending the setting the version already has answers `200` and
    writes nothing.
- `GET /api/v2/capabilities` now also lists `documents.access`.
- Cursors: the job-query cursors and the event cursor are now opaque and integrity-protected, like the reference
  listings'. Pass `nextCursor` back exactly as received, and for the job queries with the same filters. A cursor
  held across this upgrade gets one refusal:
  - **job queries** (`listMySimulationJobs`, `listSimulationJobs`): `400 validation-failed` (`invalid-cursor`), also
    for a cursor sent with other filters; restart the listing at the first page.
  - **events** (`listMyEvents`): `410 cursor-expired` with a head cursor in the problem's `cursor`, the same signal
    as for an expired cursor: re-read the resources you follow, then continue from that cursor. `410` now also
    answers a cursor of the right form that this server can no longer read (issued before a server change or under
    another key, or issued to another user). `400 invalid-cursor` remains for input not in a cursor's form, or dated
    in the future.
  - pyvcell and the desktop client treat cursors as opaque strings; the desktop (#2365) handles both answers.
- Security scheme (`api-breaking-change` label; nothing changes on the wire): in `components.securitySchemes`,
  `openId` changes from `openIdConnect` to `oauth2` with one `authorizationCode` flow (Auth0 `/authorize` and
  `/oauth/token`, scopes `openid`, `profile`, `email`). Tokens are sent and validated as before (`Authorization:
  Bearer`), and every operation's security requirement still names `openId`. oasdiff reports
  `api-security-component-type-changed`. In the generated clients: the Java client's sources are unchanged; the
  Python `Configuration.auth_settings()` now sends `Authorization: Bearer <access_token>` when `access_token` is set
  (callers that set the header themselves are unaffected); the Angular `Configuration` registers an `openId`
  credential from `accessToken` and sets the header only when one exists (the webapp sets none, so its Auth0
  interceptor still adds it).
- Configuration:
  - `vcell.swagger-ui.audience` (`VCELL_SWAGGER_UI_AUDIENCE`, vcell-rest, read at start-up): the Auth0 audience,
    normally the site URL, added to the served spec's authorization URL as `?audience=…`. Without it Auth0 issues a
    token the API does not accept. vcell-fluxcd #73 (merged) sets it for dev and stage. **Prod's `rest.env` does not
    have it yet**: add `VCELL_SWAGGER_UI_AUDIENCE=https://vcell.cam.uchc.edu` before a prod release carries #2368.
    vcell-fluxcd #73 also removes the unused `quarkus.swagger-ui.oauth-client-id`/`-secret` keys from `rest-secrets`.
  - **Auth0 dashboard, one manual step per site** before anyone uses Swagger UI's Authorize button: add
    `https://<site>/q/swagger-ui/oauth2-redirect.html` to the SPA client's Allowed Callback URLs
    (`docs/swagger-ui-sign-in.md`).
  - `vcell.api.sharing.lock-timeout-seconds` (`VCELL_API_SHARING_LOCK_TIMEOUT_SECONDS`), default 10: how long a
    replace of a version's access waits for a row lock another writer holds, enforced by the database (`FOR UPDATE
    WAIT n` on Oracle, `FOR NO KEY UPDATE` with `lock_timeout` on PostgreSQL). Past it the answer is `503` with
    `Retry-After`. A value below 1 refuses start-up with a message naming the setting.
- No `/api/v1/` schema changes in this build. The security-scheme change above applies to the whole spec.

## [8.3.7.04] - 2026-12-01

**Highlights.** VCell can now import and run SED-ML archives whose models are VCell's own VCML export. Each such
model is converted to SBML before import, so the desktop import and the command-line runner handle it as SBML, and the
reports keep the archive's ids and VCML units. The same work fixes SBML export of simulation overrides in two cases:
parameters of applications or reactions whose names contain a period, and overrides written with KMOLE. Sharing
reuses an existing group only when its members match exactly. On dev, `/api/v2` gains its first `data` endpoint
(a dataset's metadata), the documents that use a geometry or field data, and the geometries of a BioModel or MathModel.
The scheduler's write of a job-status event now has a 2 s query timeout. Before deploying, note that the paging
cursors need `VCELL_API_CURSOR_KEY` set per site (see Notes for API consumers).

### Added
- SED-ML import of VCML sources: a referenced VCML document with no simulations (VCell's own VCML export payload,
  `*_sedml.vcml`) is converted to SBML before import (`VcmlSourceConversion`, called from `SedMLImporter.initialize`,
  so the desktop import and the CLI both use it). The application named by the model's `#fragment` (or the only one)
  is exported as `SEDMLExporter` exports it. Every VCML target (model changes, `computeChange` and functional-range
  variables, `setValue`s, data generator variables) is rewritten to the SBML target the exporter writes for the same
  entity, including the XPaths of archives written by earlier exporters. Values are converted to SBML units, and data
  generators are converted back, so reports keep the archive's VCML units; all ids are unchanged. A referenced VCML
  document *with* simulations is still read as VCML, as before. VCML MathModel sources, applications that SBML export
  rejects (rule-based, SpringSaLaD, membrane potential), structural XML changes on VCML and unmatched targets fail with
  the model and target named. (#2306)
- `/api/v2` dataset metadata: `GET /api/v2/data/simulations/{simulationId}/jobs/{jobIndex}/info` (`getDatasetInfo`,
  new tag `Simulation data`, feature group `data.dataset-info` in area `data`). It returns one job's saved times,
  variables and stored functions, and which other outputs exist. A never-started child simulation reads its same-owner
  parent's results, and `dataSimulationId` says which one answered. Readers are the owner, administrators, members of a
  group a linking document is shared with, and anyone when a public document links it; anyone else gets `404
  not-found`. A login with no linked account reads as anonymous. `404 no-results` means no job row or no `hasData`,
  and storage is not read. The strong `ETag` is `resultsVersion`, every answer has `Cache-Control: private, no-cache`,
  and a matching `If-None-Match` answers `304` without reading the metadata. It reproduces the legacy data server's
  recorded answers (#2343) for every fixture except the FEniCSx bundle. (#2352)
- `/api/v2` references: `GET /api/v2/geometries/{geometryId}/referencing-documents`
  (`listGeometryReferencingDocuments`, new tag `Geometries`) and `GET
  /api/v2/field-data/{fieldDataId}/referencing-documents` (`listFieldDataReferencingDocuments`, new tag `Field data`),
  feature group `documents.references`. They list the BioModel applications and MathModels that use the object,
  newest first, from one SQL query per page that gives the same rows as the RPC `findReferences` walk. Versions the
  caller cannot read are left out instead of failing the call, and `GET` never deletes anything. Sign-in with a linked
  account is required. A geometry is listed for whoever can read it; field data for its owner and administrators only,
  through a new `AccessPolicy.canReadFieldData`. (#2357)
- `/api/v2` document geometries: `GET /api/v2/biomodels/{bioModelId}/geometries` (`listBioModelGeometries`) and `GET
  /api/v2/mathmodels/{mathModelId}/geometries` (`listMathModelGeometries`), feature group `documents.geometries`,
  sign-in optional. They list the spatial geometry of each application, or the MathModel's geometry, for whoever can
  read the version. (#2357)

### Changed
- Sharing: sharing reuses an existing group only when its members match exactly. When no group matches, a new group
  is created, as before. Applies to the RPC `groupAddUser` and `groupRemoveUser`; `groupSetPublic` and
  `groupSetPrivate` are unchanged. No DDL. (#2356)
- Scheduler: the insert of a job's `simulation-job` event has a query timeout, `vcell.eventlog.insertTimeoutSeconds`
  (`VCELL_EVENTLOG_INSERTTIMEOUTSECONDS`), default 2 s; 0 means none, and a negative or unreadable value falls back to
  2. A timeout is handled like any other event failure: rolled back to the savepoint, counted in the loss log, and the
  status write commits. On Oracle the timeout interrupts a lock wait only when out-of-band breaks reach the database;
  otherwise the insert waits as it did before. Sched's path to the shared database has not been measured. The job-row
  SQL and the state machine are unchanged. (#2358)
- `/api/v2`: a path that matches no endpoint answers `404` with `type: about:blank`, not `not-found`, which is kept
  for missing objects (P5-10). `featureGroups` in `GET /api/v2/capabilities` is now sorted. (#2352)

### Fixed
- SBML export of overrides of application parameters (species, structure mapping and application parameters) and
  kinetics parameters whose application or reaction name contains a period. `BioModel.getIdentifiableObject` split
  the names on `.`, so the lookup failed, and a unit-system change then renamed the override without converting it
  (for example, a membrane density of 270000 molecules/µm² was written as 270000 µmol/dm²). A `VCID` now keeps the
  names that locate its entity apart, by role. The string form saved in documents is unchanged. (#2306)
- SBML export of overrides and parameter-scan values that use KMOLE: they are written as the evaluated number.
  Before, they were written as a `computeChange` over a KMOLE variable, which import dropped. (#2306)
- SED-ML import (SBML too): a `computeChange` sets its own target, not the last variable its math reads; a task on a
  doubly derived model (A ← B ← C) keeps B's changes; model-resolution errors name the model and its source. (#2306)

### Changed (build and CI)
- `SEDMLExporterSBMLTest` compares each override by value, in the round-tripped constant's unit. Before, a renamed
  override fell back to a math comparison that did not compare values. The known faults of `biomodel_83446023` and
  `biomodel_18894555` are removed, since both now pass. New `VcmlSourceConversionTest` and `BioModelVCIDTest`, and an
  opt-in test of the Lee EGFR archive (`-Dvcell.test.leeOmex=...`). `tools/omex-census/` is a census of OMEX archives
  against the convertible SED-ML/SBML subset. Six vcell-core sources (`BioModel`, `ModelUnitConverter`, `VCID`, and
  jlibsedml's `Model`, `UniformRange`, `VectorRange`) changed from CRLF to LF line endings. (#2306)
- Tests: `GroupExactMembersSqlTest` (`Oracle_IT`, Oracle and PostgreSQL) and `SharingGroupReuseTest` (#2356);
  `ReferencingDocumentsSqlTest` (`Oracle_IT`, equivalence with the RPC walk on both engines), `ReferencingDocumentsResourceTest`
  and `CursorCodecTest` (#2357); `DatasetInfoResourceTest`, `DatasetInfoAnonymousOffTest`, `DatasetInfoEquivalenceTest`
  and `NoRouteProblemTest`, plus the count-1 and count-2b breakdowns in `DevDatabaseCountsTest` (#2352); a slow-insert
  check in `SchedEventLogSqlTest` (#2358).
- Docs: the 8.3.7.02 CHANGELOG entry completed (#2341, #2344, #2347, #2348), the 8.2 release notes brought up to
  8.3.7.03, the `VCELL_API_CURSOR_KEY` per-site decision in the manifest, and the Phase 4 dev counts recorded (#2359).
  The curator workflow decided: the owner archives first, then the curator publishes, and the publish rule stays as
  built (#2360). Group reuse in `database-design-patterns.md` and the database-families design (#2356); the event
  insert timeout in the sched event-log proposal (#2358); the dataset-metadata design step 6 and style guide §9.3
  (#2352); the walk-vs-SQL decision and the RPC `findReferences` finding in the database-families design (#2357).

### Notes for API consumers
- New `/api/v2` endpoints, all in the generated Java, Python and Angular clients:
  - feature group `data.dataset-info` (area `data`): `getDatasetInfo`, with schemas `DatasetInfo`, `DatasetVariable`,
    `DatasetOutputs`, `ResultsFormat`, `VariableKind` and `FunctionOrigin`. Its errors: `400 validation-failed`
    (`invalid-id`), `401`, `403` for a login linked to several accounts, `404 not-found` or `no-results`, and `503`
    with `Retry-After: 30`. The generated Java client reports `304` as an `ApiException` with code 304.
  - feature group `documents.references`: `listGeometryReferencingDocuments` and `listFieldDataReferencingDocuments`,
    with schemas `ReferencingDocumentPage`, `ReferencingDocument` and `DocumentKind`. Paged by `limit` (1–500, default
    100) and `cursor`. Cursors are opaque and integrity-protected: pass `nextCursor` back exactly as received, until it
    is null. A cursor not issued for that listing gets `400 validation-failed` (`invalid-cursor`). Each request
    examines a bounded number of rows (4 × max(`limit`, 100)), so a page can hold fewer items than `limit`, or none,
    and still have a `nextCursor`. Anonymous callers get `401`, and a login with no linked account `403
    account-not-linked`.
  - feature group `documents.geometries`: `listBioModelGeometries` and `listMathModelGeometries`, with schemas
    `DocumentGeometries` and `DocumentGeometry`.
- Nullable fields: in `ReferencingDocumentPage`, `nextCursor` is null on the last page, and `hasUnlinkedReferences`
  and `unreadableCount` are given only to the object's owner and administrators and are null for anyone else.
  `unreadableCount` counts the left-out versions on this page. `applicationName` (in `ReferencingDocument` and
  `DocumentGeometry`) is null for a MathModel, and `DatasetVariable.domain` and `error` may be null. As in every
  `/api/v2` DTO, a null field is left out of the JSON.
- `GET /api/v2/capabilities` now also lists `data.dataset-info`, `documents.references` and `documents.geometries`,
  sorted. An unknown `/api/v2` path is `404` `about:blank`; `not-found` now always means a missing object.
- Configuration:
  - `vcell.api.data.anonymous` (`VCELL_API_DATA_ANONYMOUS`), default `true`: anonymous callers may read public
    datasets; private ones stay `404`. When it is `false`, anonymous callers and logins with no linked account get
    `401 not-authenticated` with `WWW-Authenticate: Bearer`, before the path is validated. The value is logged at
    startup. Dev and stage use the default. **Production keeps it off until rate limits exist (D-20): set
    `VCELL_API_DATA_ANONYMOUS=false` in vcell-fluxcd's prod config before any prod release carries this endpoint.**
  - `vcell.api.cursor.key` (`VCELL_API_CURSOR_KEY`): base64 of at least 32 random bytes, the same on every rest
    replica, from a sealed secret per site in `kustomize/config/<site>/rest.env`. Unset, vcell-rest logs an ERROR and
    uses a per-process key, so a cursor works only on the pod that issued it, until it restarts. A value that is not
    base64, or is shorter than 32 bytes, makes the cursor endpoints fail. The key is read when the cursor code is
    first used (an `@ApplicationScoped` bean), so look for the ERROR after the first listing request, not at startup. Dev is set (vcell-fluxcd #72). Stage's key is committed but not
    applied, because stage's Flux kustomization has been failing since 2026-09-27. Prod needs its own key before a
    prod release carries #2357.
  - `vcell.eventlog.insertTimeoutSeconds` (`VCELL_EVENTLOG_INSERTTIMEOUTSECONDS`, sched), default 2 (above).
- No `/api/v1/` schema changes in this build.

## [8.3.7.03] - 2026-12-01

**Highlights.** Curators: publishing a publication's models through the website or `/api/v1` now requires each
model version to be archived and shared with everyone by its owner first. Publishing no longer makes a model public,
and if any selected model is not ready, nothing is published and the message lists what each one lacks. The
`/api/v2` run control is now complete and switched on for dev: the server lists the `simulations.runs` feature group
in `GET /api/v2/capabilities`, and adds a per-user event feed, a site announcement, and export progress in that
feed. On dev this switches pyvcell `main` to the v2 run control, and a desktop client built from 8.3.7.02 on
(which carries the step 8a facade, #2341) starts, stops and follows simulations through `/api/v2` instead of the RPC
calls. Owners can also read and archive their BioModels and MathModels through new `/api/v2` curation endpoints.

### Added
- `/api/v2` events: `GET /api/v2/users/me/events` (`listMyEvents`, tag `Users & accounts`) returns the signed-in
  user's events after a cursor, oldest first: `simulation-job` and `export-job` events for their own simulations and
  exports, and `announcement` events sent to every user, of this site only. Start without `after` to get a cursor at
  the head of the log, then poll with each answer's `nextCursor`; `hasMore` asks for an immediate re-poll. `limit`
  defaults to 500, at most 1000. Events are held back for a 5 s settle window, so a cursor never passes an event
  that may still commit. A cursor older than the retention (about a day) answers `410 cursor-expired` with a head
  cursor in the new `Problem.cursor` member, to re-read and continue from. (#2340)
- `/api/v2` announcement: `GET /api/v2/announcement` (`getAnnouncement`, tag `Server`, anyone, sign-in optional; 404
  when there is none) and `PUT`/`DELETE /api/v2/admin/announcement` (`replaceAnnouncement`, `deleteAnnouncement`, tag
  `Admin`, administrators from the database only). One announcement per site, at most 1,000 characters; every change
  is also an `announcement` event to every user. Stored in the new `vc_announcement` table. (#2340)
- Export event writer: each export event is also written to the event log as an `export-job` event for the user who
  requested the export, with progress limited to one event per job every 10 s. The existing export status channel is
  unchanged, and a failed write never fails the export. (#2340)
- `GET /api/v2/capabilities` lists the `simulations.runs` feature group: run control, run status, job lists, events
  and the announcement, switched to together. Clients that check it, pyvcell `main` (pyvcell #76) and the desktop's
  v2 `SimulationController` facade from 8.3.7.02 (#2341), now use `/api/v2` against dev. (#2340)
- `/api/v2` curation: `GET` and `PUT /api/v2/biomodels/{bioModelId}/curation-status` and
  `/api/v2/mathmodels/{mathModelId}/curation-status` (tags `BioModels`, `MathModels`; feature group
  `documents.curation`). Anyone who can read the version may `GET` its state (`current`, `archived`, `published`;
  sign-in optional). Only the owner may `PUT`: the same state is a `200` no-op, `current` → `archived` archives the
  version, and `published` or any step back is refused with `409 curation-transition`, whose detail points to the
  publication workflow. A reader who is not the owner gets `403`, administrators included; anyone else `404`.
  (#2351)
- vcell-rest: `/api/v2` groundwork with no endpoint yet. The dataset store for the coming data endpoints, with a
  bounded storage worker pool that answers `503` with `Retry-After: 30` when storage stalls (`vcell.api.data.*`), a
  `DatasetInfo` cache, and a `simulation-storage` readiness check of primary storage on pods that serve the `data`
  area (#2345). `AccessPolicy` read rules for geometries and images, reached through a readable BioModel or MathModel
  version as the legacy server does (#2350).

### Changed
- **Curator publish, v1 and v0 (breaking for curators).** `PUT /api/v1/publications/{id}/publish` and the legacy v0
  publication page now publish a model version only if it is linked to the publication, archived (or already
  published) and public. Publishing never makes a version public; private and shared versions are refused and keep
  their access. If any version is refused, nothing is published and the answer is `409` (`exceptionType`
  `PublishRefusedException`) with a message listing every refused version and what it lacks; this also applies when
  a version is made private or un-archived while the publish runs. A caller without `publicationEditors` gets `403`
  and an unknown publication `404`, both previously `500`. The webapp's publication editor no longer says publishing
  makes models public, and keeps a refusal on screen until dismissed. (#2353)
- RPC sharing calls (`groupSetPrivate`, `groupSetPublic`, `groupAddUser`, `groupRemoveUser`) refuse to change the
  access of a version that a curator has just published, instead of changing it after the publish. (#2353)
- `DbDriver.curate`: the archive's update is now conditional on the curation state it read, so a concurrent publish is
  no longer overwritten back to archived; the losing archive fails and changes nothing. This also applies to the RPC
  `curate` call. (#2351)
- vcell-rest v1 error handling: every `409` answer is logged at INFO without a stack trace, as an expected outcome rather than an error. (#2353)
- Database: `vc_announcement` (one row per site) was created on the shared database on 2026-12-01; `SQLCreateAllTables`
  and `init.sql` declare it. The indexes the geometry and image read rules use already existed on prod, so no DDL
  was needed for them. The three of them that were not declared, `vc_bmsimcont_simcontextref`,
  `vc_simcontext_geometryref` and `vc_mathmodel_mathref`, are now declared in `SQLCreateAllTables` and `init.sql`
  under prod's names. Nothing is left to apply when this release is deployed. (#2340, #2350, #2354)

### Changed (build and CI)
- Docs: review round 6 corrections across the API v2 migration plan, Phase 4 and run-control designs, style guide,
  manifest and RPC inventory (#2349); the `vc_announcement` DDL recorded as applied and the geometry/image index check
  as done, with no DDL needed (#2354).

### Notes for API consumers
- **Behaviour change in `/api/v1/publications/{id}/publish`** (`publishBioModels`, label `api-breaking-change`): every
  version must be linked to the publication, archived and public, or the whole request is refused with `409`; it no
  longer changes a version's access. Non-curators get `403` instead of `500`, an unknown publication `404`. Only the
  operation's description and a new `409` response changed in the spec; the generated clients were regenerated.
  (#2353)
- `simulations.runs` is now listed in `GET /api/v2/capabilities` on dev. The run-control endpoints introduced in
  8.3.7.01 (`startSimulationRun`, `stopSimulationRun`, `getSimulationRunRequest`, `getSimulationRun`,
  `getSimulationRunStatus`, the document run-status views and the job lists) are part of it, together with the new
  `listMyEvents`, `getAnnouncement`, `replaceAnnouncement` and `deleteAnnouncement`. A client that switches on the
  group uses all of them.
- New `/api/v2` endpoints in feature group `documents.curation`: `getBioModelCurationStatus`,
  `replaceBioModelCurationStatus`, `getMathModelCurationStatus`, `replaceMathModelCurationStatus`, with schemas
  `CurationStatus` and `CurationState`.
- New schemas: `Event` (a `oneOf` on `type`: `simulation-job`, `export-job`, `announcement`; ignore types you do not
  know), `EventPage`, `SimulationJobEvent`, `ExportJobEvent`, `ExportJobState`, `AnnouncementEvent` and
  `Announcement`. `Problem` gains an optional `cursor` member, set only on `410 cursor-expired`.
- The generated Java, Python and Angular clients include all of the above. No `/api/v1/` schema changes in this
  build other than the `publishBioModels` description and its `409` response.

## [8.3.7.02] - 2026-12-01

**Highlights.** vcell-rest now runs in America/New_York, like every other VCell pod. Before this release the vcell-rest
pods ran in UTC while the scheduler ran in New York time. The database stores dates as wall-clock time with no zone,
so times that the scheduler wrote and vcell-rest read, such as the submit and start times of simulation jobs, were
shown and filtered five hours off. A login linked to more than one VCell account now gets a clear `403` from
`/api/v2` instead of a server error. The event log store for `/api/v2` events is in place. The scheduler now also writes each simulation job's status change into the `/api/v2` event log, in the
same transaction as the job row, and vcell-rest deletes events older than a day; nothing reads them until a later
release adds the events endpoint. The desktop client can now start, stop and follow simulations through
`/api/v2`, but only against a server that lists the `simulations.runs` feature group in `GET /api/v2/capabilities`,
which no server does in this release, so it keeps using the RPC calls. Desktop users should see no change.

### Fixed
- vcell-rest: run in America/New_York (`-Duser.timezone` and `TZ` in the image), so job and run times read from the
  database agree with the scheduler that wrote them. In `/api/v2`, `submittedAt` and the `submittedFrom`/`submittedTo`
  filters were five hours off. (#2335)
- `/api/v2`: a login linked to more than one VCell account gets `403 forbidden` with a message asking to unlink all
  but one, instead of a `500`, on every endpoint including the public status reads. (#2333)
- `/api/v2` stop: a stop that races another caller's stop now finds and stops the newer run it should stop. (#2333)

### Added
- Event log store (`vc_eventlog`) for the `/api/v2` events endpoint: table, store methods and the transaction that
  writes a job-status row and its event together. Nothing writes or reads events yet; the scheduler starts writing
  them in a later release. The table was created on the shared database on 2026-12-01 (`payload VARCHAR2(4000)`).
  (#2334)
- vcell-admin CLI: `showjobs` lists simulation jobs through `/api/v2/admin/simulation-jobs`, with filters, paging and
  `--json`; it takes an admin bearer token from `VCELL_API_TOKEN`. (#2336)
- Scheduler: every simulation-job status write also records a `simulation-job` event in `vc_eventlog`, in the same
  transaction; an event failure is logged and never fails the status write. Progress events are limited to one per
  job every 30 s; transitions are never dropped. `vcell.eventlog.enabled` turns it off. (#2339)
- vcell-rest: a cleanup job deletes this site's events older than 24 h every 15 minutes
  (`vcell.eventlog.cleanup.*`). (#2338)
- Desktop client: a `/api/v2` run-control path behind `SimulationController` (step 8a). It is used only when
  `GET /api/v2/capabilities` serves `core` and lists `simulations.runs`, decided once per connection; otherwise,
  and against older servers, the desktop uses the RPC calls as before. With it on, start records a run request and
  follows it to its run, stop stops the latest run, status reads use the v2 run status (including a child
  simulation's `dataSimulationId`), and opening a BioModel or MathModel reads its simulations' run statuses in one
  call. Updates are polled every 5 s until v2 events reach the desktop. Refusals keep RPC's messages; a start or
  stop that fails without a clear answer is reported and not repeated. `-Dvcell.api.v2.runControl=v2` or `=rpc`
  overrides the check, for developers. (#2341)
- vcell-rest: the API area switch. `vcell.api.areas` (`VCELL_API_AREAS`, default `core,data`) names the `/api/v2`
  areas a pod serves: `data` is `/api/v2/data/...`, `core` every other `/api/v2` path; `/api/v1` and `/api/v0` are
  not gated. A request for an area the pod does not serve gets `404` (`about:blank`), a `WARN` line and the counter
  `vcell_api_area_refused`. Every `/api/v2` response carries a `VCell-Api-Areas` header, for operations. No
  deployment sets the switch yet, so every pod still serves both areas. (#2344)
- vcell-rest health checks: `/q/health/ready` checks the application's database, and `/q/health/live` only the
  process; the built-in data-source and messaging checks are off. (#2344)

### Changed
- `GET /api/v2/capabilities` lists the areas from `vcell.api.areas`, so it now answers `areas: ["core","data"]`
  instead of `["core"]`. (#2344)

### Changed (build and CI)
- API v2 Phase 3 groundwork, not used by any endpoint yet: dataset DTOs and mappers (#2342) and a characterization
  harness for the data service's answers (#2343). Docs: the Phase 4 database-families design decided (#2314).
- API v2 Phase 4 groundwork, not used by any endpoint yet: document DTOs and mappers (access, curation state,
  referencing documents, document geometries) and three problem types, `document-published` (409),
  `curation-transition` (409) and `precondition-failed` (412) (#2348); characterization tests of today's RPC
  document behaviour, a read-only count tool for the dev database that runs only when an operator enables it, and
  the log queries for Phase 4's RPC methods, documented in the design (#2347).
- Docs: the event log DDL recorded as applied; the time-zone requirement recorded as met. (this release)

### Notes for API consumers
- Times in `/api/v2` job and run responses, and in the date filters, are now correct on dev; they were five hours off
  in 8.3.7.01.
- `403 forbidden` can now be returned by the public `/api/v2` status reads, for a login linked to several accounts.
- `GET /api/v2/capabilities` now lists `areas: ["core","data"]`; check for the area you need rather than
  expecting `core` alone. Every `/api/v2` response has a `VCell-Api-Areas` header, which is for operations; clients
  should use `/api/v2/capabilities`. (#2344)
- The `Problem` schema's description lists three new problem types, `document-published`, `curation-transition` and
  `precondition-failed`; no endpoint returns them yet. These descriptions are the only spec changes in this build;
  the generated Java, Python and Angular clients were regenerated. (#2344, #2348)

## [8.3.7.01] - 2026-12-01

**Highlights.** v1 now treats a child simulation the way the desktop does. A child is a simulation saved as
mathematically equivalent to an earlier one (its `parentSimRef`) and never started itself. If the parent has the same
owner, v1 status, stop and export of the child now act on the parent's runs and results. A start always runs under
the simulation's own key, and it is refused with 409 while the run the simulation's status shows is active or a start
is pending. The rest of the release is new `/api/v2` endpoints, built and on dev but not yet listed in
`GET /api/v2/capabilities`: start and stop a run and follow the request; read a run, a simulation's run status and the
run status of a BioModel's or MathModel's simulations; and list your own simulation jobs, or every user's for
administrators. `/api/v0` routes now write one log line per request, and python-restclient identifies itself to the
server. Desktop users should see no change.

### Added
- `/api/v2` run control (tag `Simulations`): `POST /api/v2/simulations/{simulationId}/runs` (`startSimulationRun`)
  records a start request and answers 202 with it; `POST …/runs/{runId}/stop` (`stopSimulationRun`) stops a run,
  answering 202 while it is still active and 200 if it had already ended; `GET …/run-requests/{requestId}`
  (`getSimulationRunRequest`) reads a request until it is `accepted` (with the new run's `runId`), `rejected` (with
  the reason) or `cancelled`. Starts and stops go through the same code as v1 `startSimulation` and `stopSimulation`,
  with the same 409 refusals (`simulation-running`, `too-many-jobs`), and a run on another site is 409 `wrong-site`.
  Only the owner may start; the owner or an administrator may stop or read a request. A caller who can read the
  simulation's results but may not act gets 403, anyone else 404. A run's id is job 0's run, and every job of the run
  carries it. (#2316, #2319, #2324)
- `/api/v2` status reads, which anyone who can read the results may use, signed in or not:
  `GET /api/v2/simulations/{simulationId}/runs/{runId}` (`getSimulationRun`),
  `GET …/run-status` (`getSimulationRunStatus`), and the document views
  `GET /api/v2/biomodels/{bioModelId}/simulation-run-statuses` and `GET /api/v2/mathmodels/{mathModelId}/simulation-run-statuses`
  (one entry per simulation the version links, including those that never ran). A caller who may not read gets 404,
  the same answer as for an id that does not exist. The compute host and batch job id are filled only for the
  simulation's owner and administrators. (#2326)
- `/api/v2` job queries: `GET /api/v2/users/me/simulation-jobs` (`listMySimulationJobs`, tag `Simulations`) lists the
  signed-in user's simulation jobs, and `GET /api/v2/admin/simulation-jobs` (`listSimulationJobs`, tag `Admin`) every
  user's, for administrators. Both are newest first, paged with `limit` (default 100, at most 500) and an opaque
  `cursor`, and filter by simulation, state, submit dates and `hasData`; the admin list also filters by user, site,
  compute host and task id. Each item names the latest document version that links the simulation. (#2317)
- `AccessPolicy` (vcell-server): one shared check, read from the database, of who may read a simulation's results, a
  BioModel or a MathModel, and of who is an administrator. All `/api/v2` endpoints above use it. A simulation's
  results are readable through any document version the caller can read that links it, or links a never-started
  child of it with the same owner; the simulation's owner can always read them. Decisions are cached for 60 seconds.
  (#2315)
- Telemetry: every `/api/v0` request other than the RPC endpoint writes one `http request` log line, with the route
  template and the same fields as vcell-rest. The desktop polls `/api/v0/events` every 3 seconds, so those polls are
  written as one line per user, client, client version and status per window, with a count, the longest duration and
  the total bytes. The window is `vcell.api.v0.events.logWindowSeconds` (default 300; 0 writes one line per poll).
  (#2313)
- python-restclient sends `VCell-Client: python-restclient` and `VCell-Client-Version` (its package version) on every
  request. A client that wraps it, such as pyvcell, can set its own values. `tools/python-fix.sh` adds the hook again
  after each regeneration. (#2313)

### Changed
- v1 `simulationStatus`, `stopSimulation` and export, and field data copied from a simulation, follow a never-started
  child simulation to its parent, as the desktop does. A child is a simulation whose `parentSimRef` names a parent with
  the same owner, and which has no runs or run requests of its own; it shows the parent's runs and reads the
  parent's results, and a stop of it stops the parent's latest run. A cross-owner parent is not followed. Once a
  child has been started it uses its own key. (#2328)
- v1 `startSimulation` and v2 start always record the start on the named simulation's own key, never on its
  parent's, so starting a child makes it independent, as the desktop does. (#2328)
- v1 `startSimulation` and v2 start of a never-started child are refused with 409 `simulation-running` while the
  parent's latest run is active or a start of the parent is pending, as they already were for the simulation's own
  runs. A stop pending on the parent does not refuse. (#2330)
- v1's per-scan administrator exemption uses the same administrator check as `/api/v2`. (#2316)
- Database: the indexes the new code reads were recorded as applied to the shared database on 2026-12-01. Prod
  already had equivalents of all but one, and only `SIMJOB_SUBMIT_ID` on `vc_simulationjob(submitDate, id)`, used by
  the job queries, was created. The index declarations in `SQLCreateAllTables` and `init.sql` use prod's names. No
  schema change ships in this release. (#2315, #2317, #2332)

### Changed (build and CI)
- Spectral: `run-requests` and `run-status` are nouns, not verbs, and the named action `…/runs/{runId}/stop` is
  allowed. (#2316, #2326)
- Docs: review rounds 4 and 5 of the API v2 migration (corrections, decisions and closing records) across the
  migration plan, run-control design, style guide, manifest, RPC inventory and `database-design-patterns.md`,
  including the decisions on `AccessPolicy` as its own step, run identity, cached VCML, immutable saved versions and
  child simulations, and a repaired DDL runbook. (#2312, #2318, #2320, #2322, #2323, #2325, #2327, #2329, #2332)

### Notes for API consumers
- No `/api/v1/` schema changes in this build. v1 behaviour changes for child simulations: status, stop and export of a
  never-started child follow its same-owner parent, starts stay on the simulation's own key, and a start is refused
  with 409 `simulation-running` while the run its status shows is active or a start is pending (#2328, #2330). Only
  the descriptions of the start's 409 changed in the spec.
- New `/api/v2` endpoints: `startSimulationRun`, `stopSimulationRun`, `getSimulationRunRequest`, `getSimulationRun`,
  `getSimulationRunStatus`, `listBioModelSimulationRunStatuses`, `listMathModelSimulationRunStatuses`,
  `listMySimulationJobs` and `listSimulationJobs` (tag `Admin`). They are on dev but **not listed in
  `GET /api/v2/capabilities`** until the run-control work is complete, so they may still change; clients should not
  depend on them yet. The generated Java, Python and Angular clients include them.
- The status reads (`getSimulationRun`, `getSimulationRunStatus` and the two document views) take an optional
  sign-in: the spec declares `security: [{openId: []}, {}]`, so generated clients send a token when they have one.
  An invalid token is still 401.
- `SimulationRun`, `SimulationRunStatus` and `SimulationRunRequest` carry `dataSimulationId` (required), the
  simulation that holds the runs and results. It equals `simulationId` unless the simulation is a never-started child
  that shows its parent's runs. Read results with it.
- New `FieldError` codes on `/api/v2` 400 answers: `invalid-id`, `invalid-value`, `out-of-range` and
  `invalid-cursor`. `FieldError.field` can now also name a path or query parameter.

## [8.3.6.02] - 2026-11-30

**Highlights.** Fixes to the v1 start/stop path introduced in 8.3.6.01. A parameter scan whose jobs had drifted
apart could no longer be started through v1; it now starts normally. When the scheduler rejects a start, v1
`simulationStatus` now reports `FAILED` with the reason instead of showing the previous run's status, so a
client polling for completion no longer takes an old `COMPLETED` as its own result. A simulation that has never
run now reports `NEVER_RAN` instead of an empty body. Desktop users should see no change.

### Fixed
- Sched: a v1 start of a parameter scan is accepted when every job of the scan got a new task, judged job by
  job. The scheduler numbers each job's tasks separately, so after one partial start the jobs of a scan could
  sit at different run numbers, and every later v1 start of that scan was rejected. (#2309)
- Sched: a start request cancelled by a v1 stop after the scheduler read it no longer creates a run: the request
  is read again just before the start is carried out. (#2309)
- Sched: a run found in the database is matched to its start by submit time compared in whole seconds, so a
  complete run is not mistaken for a partial one. (#2309)
- vcell-rest: v1 `simulationStatus` no longer shows the previous run's status after the scheduler rejects a
  start; it reports `FAILED` with the reason. A start that lost a race to another start shows that running
  run's status. (#2309)

### Changed
- vcell-rest: v1 `simulationStatus` for a simulation that has never run answers `NEVER_RAN` instead of an empty
  body. (#2309)

### Changed (build and CI)
- vcell-rest's v1 tests now drive the scheduler's real request processor. (#2309)
- Docs: review round 3 corrections across the API v2 migration plan, design, proposals, style guide (`Server`
  tag), database rules (dev, stage and prod share one database) and `RELEASING.md`. (#2308)

### Notes for API consumers
- v1 `GET /api/v1/Simulation/{simID}/simulationStatus`:
  - answers `FAILED`, with the scheduler's reason in `details`, when the newest start of the simulation was
    rejected and no newer run exists;
  - answers `NEVER_RAN` for a simulation that has never run, where it used to return an empty body.

## [8.3.6.01] - 2026-11-30

**Highlights.** v1 simulation start and stop are now asynchronous. `startSimulation` and `stopSimulation`
record a request that the scheduler (sched) carries out on its next dispatch pass, and both return an empty
list; until then `simulationStatus` reports `START_REQUESTED` or `STOP_REQUESTED`. A second start while one is
running or pending is now 409, a parameter scan over the job limit is 409 instead of a `FAILED` status, and an
unknown simulation is 404 instead of 500. A new public endpoint, `GET /api/v2/capabilities`, reports the
server's version and the `/api/v2` features it serves, and `/api/v2` preference lengths are now counted in
UTF-8 bytes. Sched's stop is more reliable: it no longer fails when a job finishes during the stop, a stopped
job's solver is killed at the ZombieKiller's next pass, and a stop kills only its own site's batch jobs.
Underneath are the Phase 5 foundations: the `vc_simrunrequest` request table, sched's request processor, and
the run-control DTOs and mappers. Desktop users should see no change.

### Added
- `GET /api/v2/capabilities` (`getCapabilities`, tag `Server`, public): the server's VCell version, the API
  areas it serves (`core`) and the feature groups it offers (`users.preferences`). (#2297)
- `GET` and `PUT /api/v2/users/me/preferences`, the first `/api/v2` endpoints: read or replace the signed-in
  user's preferences. Anonymous callers get 401; a login with no linked VCell account gets 403. Every
  `/api/v2` error is an RFC 9457 `application/problem+json` body (`Problem`, with one `FieldError` per invalid
  field). The desktop client reads and saves preferences through these endpoints and falls back to the legacy
  RPC call against a server that does not serve them. (#2275)
- Sched: a request processor (`RunRequestProcessor`) carries out the start and stop requests recorded in
  `vc_simrunrequest` for its site, as the first step of each dispatch pass, at most 50 per pass. A start uses
  sched's existing start code and is accepted only once a complete run exists; a stop does what an RPC stop
  does. Each request ends `ACCEPTED`, or `REJECTED` with a reason (`not-found`, `simulation-running`,
  `too-many-jobs`, `wrong-site`, `internal-error`). If the table cannot be read, sched logs it once an hour and
  dispatches as usual. (#2303)
- Database: the `vc_simrunrequest` table (start and stop requests; every foreign key cascades and is indexed)
  and its database layer. Additive; the DDL has been applied to the shared database. (#2298, #2304)
- vcell-rest: a scheduled job deletes decided (`ACCEPTED`/`REJECTED`) run requests older than
  `vcell.simrunrequest.cleanup.retention` (default `24h`), every `vcell.simrunrequest.cleanup.every` (default
  `1h`; `off` disables it). Pending requests are never deleted. (#2302)
- Run-control and event DTOs in `vcell-api-dto` (simulation jobs, runs, statuses and run requests;
  simulation-job, export-job and announcement events) and their mappers in `vcell-api-mapping`, with the problem
  types `simulation-running`, `too-many-jobs`, `wrong-site` (409) and `cursor-expired` (410). No endpoint
  serves them yet. (#2299)
- New modules `vcell-api-dto` (the `/api/v2` wire records) and `vcell-api-mapping` (domain-to-DTO mappers),
  with build rules on what each may depend on. (#2273)
- Webapp: sends `VCell-Client: vcell-webapp` and `VCell-Client-Version` (the release the image was built for)
  on every request to the VCell API. (#2274)

### Changed
- v1 `startSimulation` and `stopSimulation` record a request in `vc_simrunrequest` and return an empty
  `StatusMessage[]`, instead of starting or stopping the jobs themselves; this site's sched carries the request
  out within seconds. vcell-rest no longer writes simulation job rows, and its own copy of the simulation state
  machine is removed. A stop cancels a pending start and records a stop of the simulation's latest run, whether
  or not that run is still active; for a simulation that has never run it records nothing. Start and stop read
  the simulation from the database, so a deleted simulation is 404. **vcell-rest from this build needs sched
  from this build on every site that shares the database:** without sched's request processor, starts stay
  `START_REQUESTED`. (#2302)
- v1 `simulationStatus` returns `START_REQUESTED` or `STOP_REQUESTED` while a request for the simulation is
  pending (the newest pending request decides which), and the stored status otherwise. It now also validates
  its parameters: the simulation must be one of the given BioModel version's simulations, otherwise 404. (#2302)
- v1 `startSimulation` refuses a non-admin's parameter scan with more jobs than `vcell.server.maxJobsPerScan`
  with 409 `too-many-jobs`. vcell-rest now sets that property to 100, the value sched uses on every site.
  (#2302)
- `/api/v2` preferences: the length limits on keys (128) and values (4000) are counted in UTF-8 bytes as
  stored, not in characters, so a key or value with non-ASCII characters that would not fit the database
  column is refused with 400. (#2292)
- Telemetry: the `rpc call` and `http request` log lines use Elastic Common Schema field names
  (`event.action`, `event.outcome`, `event.duration` in nanoseconds, `http.request.id`,
  `http.request.body.bytes`, `http.response.body.bytes`, `rpc.system`, `rpc.service`, `user.roles`,
  `user_agent.name`, `user_agent.version`, and the new `user_agent.original`), replacing the names introduced
  in 8.3.5.02. Absent values are omitted instead of logged as `none`, and caller-supplied values are cleaned and
  length-capped. The desktop client now also identifies itself on error reports and export downloads. (#2264)

### Removed
- `VCellClientDevMain` and `VCellStandaloneModule`, the desktop launcher that connected directly to the
  database. Developers run `VCellClientMain` against the dev site or a local stack (see README). (#2260)

### Fixed
- Sched: a simulation job that is `COMPLETED`, `STOPPED` or `FAILED` in the database takes no further status
  updates. A v1 stop was overwritten when sched, holding an older cached copy of the job, applied the solver's
  next progress report; sched now drops its cached copy instead. (#2283)
- Sched: when a solver keeps reporting for a job that was stopped outside sched, sched sends the solver a stop
  message (#2285), and the ZombieKiller kills a `STOPPED` job's batch job at its next pass instead of waiting
  for the solver to go quiet. `COMPLETED` and `FAILED` jobs keep their 10-minute grace. (#2296)
- Sched: a stop no longer fails, or skips the simulation's remaining jobs, when a job finishes during the stop;
  a job that is no longer active is skipped. The batch-job kill runs even when recording the stop fails, and a
  refused update of an already finished job is no longer logged as an error. (#2294)
- Sched: a stop kills only its own site's batch jobs of the simulation. (#2295)
- vcell-rest: v1 start and stop read job statuses from the database instead of a private cache, so a restart
  soon after a run completed is no longer refused as "running already". (#2287; this code is replaced by #2302)

### Security
- Server: hardening of several database queries and of an internal administrative operation. Also in 8.1.9.03
  (production). (#2271)

### Changed (build and CI)
- CI: a new `api-contract` job checks `tools/openapi.yaml` with Spectral (new style findings only; legacy
  `/api/v1` findings are in a baseline) and oasdiff (no breaking change unless the PR has the
  `api-breaking-change` label). (#2273)
- CI and CodeQL: a branch or pull request is judged by everything it changes, not by its last push, so a
  docs-only final push no longer skips the tests or the analysis. (#2263)
- Build: Restlet 2.4.3 (used by `vcell-api`, `/api/v0`) is vendored in `lib/maven-repo`, because its only Maven
  repository no longer resolves and cold builds failed. (#2261)
- `tools/release/verify-deploy.sh` reports NOT VERIFIED when it cannot read the cluster, instead of passing on
  an empty list. (#2270)
- Fast tests: the twelve vcell-core classes that set `vcell.installDir` share a resource lock, so parallel runs
  no longer clear it under each other. (#2276)
- Tests: characterization tests of sched's job-status handling, ahead of the run-control work; no production
  change. (#2281)
- Docs: the `/api/v2` run-control design and its review gate (#2277, #2278, #2280); the sched job-status guard
  and stop-robustness proposals (#2282, #2290); the run-request proposal (#2288); migration-plan decisions,
  review rounds and corrections (#2265, #2272, #2289, #2291); the DDL rehearsal rule and the applied-DDL record
  in `docs/database-design-patterns.md` (#2301, #2304).

### Notes for API consumers
- **v1 start and stop are asynchronous** (#2302). Both return an empty list. Poll `simulationStatus`, which
  reads `START_REQUESTED` or `STOP_REQUESTED` until sched acts, usually within seconds; neither value is final.
  New responses: start can return **404** (unknown or deleted simulation) and **409** (`simulation-running` when
  a run is active or a start is already pending; `too-many-jobs` when a non-admin's scan is over the limit,
  previously a 200 with a `FAILED` status). Stop and `simulationStatus` can return **404**; `simulationStatus`
  answers 404 when the simulation is not one of the given BioModel's simulations. The schema is unchanged and
  oasdiff reports no breaking change, but the behaviour change is a deliberate v1 break (the PR carries the
  `api-breaking-change` label). pyvcell already polls the status and treats both pending values as not final.
- New public endpoint `GET /api/v2/capabilities` (`getCapabilities`, tag `Server`): the server's VCell
  version, the API areas it serves (`core`) and the feature groups it offers (`users.preferences`). Read it
  once per session to decide whether to use `/api/v2`; both lists only grow, so ignore identifiers you do not
  know. (#2297)
- New: `GET` and `PUT /api/v2/users/me/preferences` (tag `Users & accounts`), signed-in users only. Errors are
  RFC 9457 `application/problem+json`; branch on `type`. The key and value limits (128 and 4000) are UTF-8
  bytes as stored, where a single quote is stored as 6 characters. (#2275, #2292)
- The `Problem` schema's description lists the new problem types `simulation-running`, `too-many-jobs`,
  `wrong-site` and `cursor-expired`. (#2299)
- The generated Java client maps `/api/v2` schemas onto the `vcell-api-dto` records instead of generating its
  own models; `UsersAccountsApi` returns `org.vcell.api.dto.users.Preferences`. (#2275)
- Telemetry field names changed (see Changed); log queries written against the 8.3.5.02 names need updating.
  (#2264)

## [8.3.5.02] - 2026-11-28

**Highlights.** Usage telemetry for planning the move from the legacy API to REST. The server logs one
structured line per legacy RPC call and one per `/api/v1` request. The desktop client now names itself
and its version on every API request, so that usage can be counted by client version. There are no
changes users can see.

### Added
- Legacy RPC (`/api/v0/rpc`): one `rpc call` log line per call, with structured fields
  `rpc.destination`, `rpc.method`, `rpc.outcome` (and `rpc.errorType`), `rpc.durationMs`,
  `rpc.requestBytes`, `rpc.replyBytes`, `user.class` (anonymous / guest / user), `user.name`,
  `client.name` and `client.version`. (#2254)
- Desktop client: sends `VCell-Client` and `VCell-Client-Version` headers on every `/api/v0` and
  `/api/v1` request. (#2254)
- vcell-rest (`/api/v1`): one `http request` log line per request, with `http.request.method`,
  `http.route` (the path template, e.g. `/api/v1/publications/{id}`), `http.response.status_code`,
  `http.durationMs`, `http.response.bytes`, `user.class` (anonymous / user / admin), `user.id`,
  `client.name`, `client.version` and `request.id`. The request id is taken from `X-Request-Id` when
  that header is a safe token, otherwise generated, and is returned in the response's `X-Request-Id`
  header. (#2255)

### Changed
- Docs: the REST API style guide for `/api/v2` (`docs/api-style-guide.md`), the inventory of v0 RPC
  methods, and the v0 migration and time-series plans, with a Spectral ruleset and three client spikes
  under `tools/`. (#2253)

### Notes for API consumers
No endpoint changes. Responses from `/api/v1` endpoints now carry an `X-Request-Id` header; send your own
(8 to 128 characters from `[A-Za-z0-9._-]`) to correlate requests with server logs. Clients may
identify themselves with the `VCell-Client` and `VCell-Client-Version` headers; both are optional.

## [8.3.5.01] - 2026-11-27

**Highlights.** A security update for the server's legacy RPC interface, plus two server fixes and two
field-viewer improvements for FEniCSx results. The data service no longer stalls on every request when
the archive storage stops responding. A service whose message broker is gone for good now restarts
instead of carrying on with a dead consumer. The field viewer plots moving-mesh FEniCSx results with a
few kilobytes per time point instead of whole rows, and evaluates membrane functions of the
neighbouring compartments' values.

### Security
- The legacy RPC interface (`/api/v0/rpc`) invokes only the methods each service queue lists. See
  advisory GHSA-x4wv-f67j-f8gg. Fixed in 8.3.5.01 and in 8.1.9.02 (production, released 2026-11-27).
  (#2251)

### Added
- Field viewer: kymographs and probes of a **moving (ALE) FEniCSx mesh** are located on the data server,
  which returns only the located cells' vertices and values: about 0.7 MB instead of 37 MB for a
  151-row, 9-segment run. The desktop falls back to whole rows against an older data server.
  `VtuGridParser` moves to vcell-core so both sides run the same code. (#2173)
- Field viewer: FEniCSx **membrane functions of the adjacent volume variables** (`X_INSIDE`,
  `X_OUTSIDE`, or a plain name held by one side), using the membrane-to-volume point maps written by
  vcell-fenics 0.1.2 and newer. Results from older vcell-fenics are refused with a message to re-run.
  (#2174)

### Fixed
- Data service: opening a simulation's results no longer checks the archive (secondary) storage when the
  results are on primary storage. When an archive storage node stopped responding (2026-11-25/26), every
  request that missed the cache, including the health check, waited on it, and all data-service threads
  stalled until it recovered. Results that really are on archive storage still wait on it. (#2247)
- Messaging: a service whose consumer session is lost (the broker went away and failover gave up)
  escalates to the watchdog instead of quietly ending its consumer thread. submit, sched, data and db
  exit so Kubernetes restarts them, rather than staying Ready with nothing consuming. (#2033, closes #2031)

### Removed
- Amplistor, the retired object store: the simulation-data fallback, `AmplistorUtils`, the
  `vcell.amplistor.*` properties, and the database-backup uploads. The desktop client no longer sends
  connection and startup error messages to the old Amplistor log namespace over plain HTTP.
  `SimulationData.AmplistorHelper` is renamed `SimDataFileLocator`. (#2249)

### Changed (build and CI)
- CI: the `should-run` gate and CodeQL's language filter no longer skip the lane, or a language, on
  large diffs. `printf | grep -q` under `pipefail` returned SIGPIPE's 141 and read as "no match". (#2250)

### Notes for API consumers
No `/api/v1` changes. The legacy RPC interface now refuses method names that no VCell client sends.
A new data-server RPC, `getFenicsBundleLocatedSamples`, is used by the desktop field viewer. (#2173)

## [8.3.2.01] - 2026-11-10

_Tagged from `master` at the merge of #2215; deployed to the dev site. Contains everything in 8.3.1.01
(#2189 was merged after more work, listed below) and 8.3.0.03._

**Highlights.** A model's window is reorganized around a new navigation column: the model at the top,
then Mathematics & Units, Biochemistry and Applications, each with a summary page, and the databases are
browsed from the welcome window instead of a panel under the tree. Every "choose a model from the
database" dialog now works the way the welcome window does, a failed save offers to keep the work as a
file, and Save / Save As have keyboard shortcuts. Beyond the desktop client: the SBML importer handles
L3V2 features found by the SBML Test Suite and refuses what it would have imported wrong, older models
that current VCell refused or mis-read (shared membrane voltage names, zero flux stoichiometries) load
and run as they used to, and FEniCSx runs species on a moving membrane.

### Added
- Navigation column: rows drawn as full-width rounded rectangles whose size and weight show their level,
  instead of an indented tree with carets; a section with subsections has a chevron, and clicking an open
  section folds it. Keyboard navigation is unchanged. (#2215)
- Mathematics & Units (formerly "Parameters, Functions, Units, etc."), now first under the model, with a
  Summary page and one node per tab: Model Unit System, Parameters and Functions, Predefined Expressions.
  (#2215)
- Model Unit System: choose the model's units from a named list (VCell Default, SBML Compatible, and unit
  systems the user adds, kept in this computer's Java preferences); choosing one converts the model. Add
  makes a new system from typed units, checked as they are typed; Delete removes a user's own. (#2215)
- Biochemistry node grouping Physiology and Pathway, with a Summary page: counts of structures, species,
  molecules, observables, reactions and rules, and pathway objects, each opening its own tab, plus
  diagram previews. (#2215)
- Database File Info for the open model, shown when its root node is selected; the tab title reads
  "NOT SAVED" while the model has never been saved. (#2215)
- After a database save fails, the error dialog offers to save the model as a VCML file on this computer
  (issue #1451); VCML export skips the checks a save makes, so this works even when the model's own
  errors stopped the save. (#2215)
- Export / Save to File, on a model with changes not in the database, first asks "Save, then Export" or
  "Export Without Saving". (#2215)
- Keyboard shortcuts: Save (Cmd+S on macOS, Ctrl+S elsewhere) and Save As (Cmd/Ctrl+Shift+S); all of
  VCell's shortcuts are now defined in one place. (#2215)
- File → Welcome Window brings the welcome window back, reopening it if it was closed. (#2189)
- SBML import: elements with no math (which L3V2 says have no effect), the `rateOf` csymbol,
  0-dimensional compartments (as volumes of their size, 1 when unset), L3V2 MathML `quotient`, `rem`,
  `implies`, n-ary `xor`/`max`/`min` and nullary `plus`/`times`/`and`/`or`, and models with no ODEs (a
  placeholder state variable lets the solver step time and evaluate rules and events). (#2206)
- FEniCSx (vcell-fenics 0.2.0): diffusing species on a moving membrane (whose math states `Dilution`) and
  in any compartment are offered; non-diffusing species and membrane species without Dilution are
  refused before the run. (#2216)
- Math: a membrane that moves and carries species states `Dilution true` (VCML) / `Dilution="true"` on
  `<MembraneSubDomain>` (XML), so its species are carried by its velocity. Written only for such
  membranes; every other model's math is unchanged. (#2211)

### Changed
- Model window layout: the tree fills the left column. The VCell DB, BioModels.net and Pathway Commons
  tabs that sat under it are gone: databases and BioModels.net are browsed from the welcome window, and
  Pathway Commons search is Pathway → Pathway Lookup. Physiology and Pathway open on their diagrams, so
  the separate Reaction Diagram and Pathway Diagram nodes are gone. (#2215)
- Choosing a model from the database (File → Open, Compare With Another Model, choosing a geometry's
  model, New MathModel from a BioModel application, …) uses one picker with the welcome window's search,
  recent, Community, Personal and Tutorial lists, replacing the database-tree dialogs. (#2215)
- Save As asks for the name in a dialog that suggests the user's existing names as they type, without a
  file browser, and refuses an empty or taken name. (#2215)
- File → Export... is now **Export / Save to File...**, which also replaces **Save As Local...** (VCML is
  preselected). (#2215)
- Help: SpringSaLaD Application and Introduction to SpringSaLaD Modeling pages revised: what the Anchor
  site does and its 2D diffusion, binding reactions may have a zero reverse rate, the 50-job cap on
  concurrent Multiple Runs, new screenshot. (#2198)
- Help: Save As, File menu, navigation and Parameters and Functions pages updated for the above. (#2215)
- Model loading repairs two problems older VCell allowed, so those models' math can be generated again:
  two membranes sharing one voltage name (the later ones get their default `Voltage_<membrane>`; 136
  public documents were refused for this), and flux steps stored with stoichiometry 0 whose stored math
  still transports the species by the flux (restored to 1; 15 of 22 such steps in the public corpus).
  (#2205, #2209)
- SBML import refuses, with a message, documents declaring the `comp`, `multi`, `arrays` or `distrib`
  package (their elements were silently dropped) and models using conversion factors (which were
  ignored). (#2206)
- Moving Boundary: an image geometry, more than one membrane, or other than one compartment with PDEs is
  an error before the run (`MovingBoundary_Geometry_NotSupported`) instead of a run-time failure reported
  as "Can't open input file ..._mb.xml"; the Moving Boundary solver is also kept off a moving membrane
  that carries species. (#2217, #2211)
- Deployment: one `vcell-webapp` image for every site, which reads the site's origin from the page,
  replaces the per-site `vcell-webapp-prod`, `-dev` and `-stage` images. vcell-fluxcd's deploy uses it
  when a release has it. (#2213)
- Developer docs: how to file an issue for the project board (`docs/ISSUES.md`). (#2196)
- Build: `.gitattributes` patterns fixed so its line-ending rules apply (new text files stored LF, shell
  scripts LF); files already committed CRLF are unchanged. (#2208)
- Test suite: `SEDMLExporterSBMLTest` no longer declares spatial stochastic applications as unsupported
  for SBML export, and three `SIMCONTEXT_NOT_FOUND_BY_NAME` known faults from 2023 are gone. The SBML Test
  Suite runs end to end in `SBMLTestSuiteCaseTest` (SBML_IT). (#2188, #2206)

### Fixed
- SBML export of a stochastic application whose species are given as initial counts: the export copy is
  marked as using concentrations once the counts are converted, so the export's validation no longer
  fails with "initialCount not defined for speciesContext". (#2188)
- SED-ML/OMEX import of a document that mixes a spatial stochastic (or hybrid) model with other SBML
  models: all of its SBML models are converted to VCell's default unit system before they are merged, so
  the applications exported from one BioModel come back as one BioModel instead of several. In such a
  document the deterministic applications therefore now import in VCell's units rather than the SBML's.
  (#2188)
- SBML import of a document with no readable model reports the import failure instead of a
  NullPointerException. (#2206)
- macOS installed builds: the dark theme's buttons, text fields and title bar now follow the theme; the
  installer's splash screen started AWT before VCell set its appearance property, so VCell now sets it
  through AppKit (issue #2204, open until an Alpha build confirms it). (#2189)
- Welcome window: the loading indicator is transparent and follows the theme; startup no longer throws
  and catches a MalformedURLException reading `vcellconfig.properties`. (#2189)

## [8.3.1.01] - 2026-11-05

_Tagged from the branch of PR #2189, which was still open when this build was cut; deployed to the dev
site. Contains everything in 8.3.0.03._

**Highlights.** VCell opens to a welcome window instead of an empty BioModel: log in, sign up or work
offline, start a new model, and open recent, personal, community or tutorial models from one place.

### Added
- Welcome window at start-up: Log In / Sign Up, Try as Guest and Use Offline; New BioModel, New
  MathModel (all four kinds) and Import from File...; Recent Models; and the database's Community
  (Published / Curated / Uncurated), Personal and Tutorial models with a search box and filters (field,
  kind, approach, access, date, order), with each model's database info on hover. Closing the last model
  window returns to it rather than quitting; "Keep this window open after opening a model" is remembered.
  (#2189)
- Sign-up from a guest session: ends the guest session, opens Auth0's sign-up screen and logs in with
  the new account. (#2189)

### Changed
- A client/server version mismatch is shown in the welcome window (caution icon with details) instead of
  a warning dialog at every login. (#2189)
- At start-up a saved session is resumed silently; the login dialog no longer appears unprompted. After
  logout the client returns to the welcome window. (#2189)
- macOS: the application's `Info.plist` sets `NSRequiresAquaSystemAppearance=false`, so title bars follow
  the system's dark mode. (#2189)

## [8.3.0.03] - 2026-10-30

_8.3.0.01 and 8.3.0.02 were tagged from the same branch earlier the same day and superseded by this
build (8.3.0.02 was on the dev site briefly). Contains everything in 8.2.2.02._

**Highlights.** The size of VCell's text is now a setting: pick a font size (or a font family) from the
Window menu and the whole client, panels, tables, dividers and windows included, scales with it. Reaction
and pathway diagrams zoom around the pointer and pan with the mouse.

### Added
- Desktop client: a font size (9 to 28 pt) and font family for the whole client, under **Window → Set
  Font Size** and **Window → Font...**, next to **Set VCell Theme**. Both are remembered across sessions
  (`~/.vcell/vcellconfig.properties`). The layout follows the size: sizes set in code, table column widths
  and split-pane dividers are scaled, and open windows resize in place. (#2187)
- Reaction, pathway and rule diagrams: zoom around the pointer with Ctrl/Cmd + scroll wheel, pan with a
  middle-button drag or Space + drag, Ctrl/Cmd +/−/0 keys, and Fit, 1:1 and controls-help toolbar
  buttons. (#2187)
- Web app: `robots.txt` disallows `/api/` and `/n5Data/`. Those paths are machine interfaces, and a
  crawler walking `/api/v0/biomodel/{id}/simulation/{id}` links exhausted the heap of two api pods on
  2026-08-22. The web application itself stays crawlable. (#2030)

### Changed
- Default text is 13 pt on every platform; macOS previously used the system label font minus 2 pt, so
  text there is noticeably larger by default. (#2187)
- **Set VCell Theme** moved from the File menu to the Window menu. (#2187)
- Status bar memory gauge shows a percentage; the MB amounts appear while the pointer is over it. (#2187)
- Launchers (install4j, `vcell.sh`, the debug bridge) pass `--add-exports java.desktop/sun.font=ALL-UNNAMED`,
  needed for font fallback when a custom family is chosen. (#2187)
- Build: HDF5 is read and written through upstream jhdf at commit `f95507c711` (JitPack coordinate
  `com.github.jamesmudd:jhdf`), which now carries VCell's incremental and streaming chunk writing, instead
  of the `virtualcell/vcell-jhdf` fork. No behaviour change; the fork can be archived once a jhdf release
  replaces the commit pin. (#2186)

## [8.2.2.02] - 2026-10-28

**Highlights.** CLI and BioSimulators results of a non-spatial simulation whose output starts at a
nonzero time are no longer shifted by one point. Completes the theming work begun in 8.2.2.01.

### Fixed
- CLI / BioSimulators reports: when a SED-ML output starts at a nonzero time, the values written were
  offset by one point (`NonSpatialSBMLSimResults` started the copied window one element too early).
  (#2185)
- Theme choice is now persisted; the two commits of #2183 that 8.2.2.01 was cut without (persisting the
  theme, visual tweaks). (#2183)

### Changed
- Build: the dependency plugin's `maven-jars/` output directory is scoped to the command-line goal, so
  `analyze-only` no longer silently skips when `maven-jars/` is absent; `failOnWarning` is off. (#2185)

## [8.2.2.01] - 2026-10-23

_Tagged partway through PR #2183's branch; the remaining two commits are in 8.2.2.02._

**Highlights.** VCell follows the operating system's light or dark mode, and a theme menu switches themes
while it runs. On macOS the menus are in the menu bar at the top of the screen; on Linux text is smoothed
and a Flat theme is the default.

### Added
- Dark mode: VCell starts in a dark theme when the operating system is in dark mode (Dark Aqua on
  macOS, Dark Nimbus, Flat Modern Dark), and **File → Set VCell Theme...** switches between the
  installed themes, light and dark, without a restart. (#2183)

### Changed
- macOS: VCell's menus appear in the system menu bar; the window appearance (light or dark title bars)
  matches the theme VCell starts in. (#2183)
- Linux: the Flat theme is the default rather than the system theme, and font smoothing is on unless
  `-Dawt.useSystemAAFontSettings` is given. (#2183)
- Panels that did not suit a dark theme were fixed; `VCellLookAndFeel` moved to `cbit.vcell.client.laf`.
  (#2183)

## [8.2.1.01] - 2026-10-16

**Highlights.** Spatial stochastic models — Smoldyn particle models and PDE/particle hybrids, where some
species are individual molecules and others are concentrations — can be exported to SBML Spatial and
imported back. Until now VCell refused to export them. Copying simulation results into a stochastic
application's initial conditions or Math Overrides also works again: these pastes often found no target
and changed nothing.

### Added
- SBML Spatial: export and import of spatial stochastic applications. Whether each species is a particle
  or a concentration is recorded in VCell's species annotation
  (`<vcell:SpeciesContextSpecSettings vcell:representation="particle"/>`). A species without the
  annotation is a concentration, so plain SBML Spatial models still import as deterministic PDE models.
  On import, a clamped species marked as particles is reported and kept as a concentration, since VCell
  requires clamped species to be continuous. Rule-based and SpringSaLaD applications are still refused,
  and SED-ML export still skips spatial stochastic applications. (#2175)

### Fixed
- SBML import of a spatial stochastic model converts it, geometry included, to VCell's default units
  (µm, µM, s). VCell's spatial stochastic math is only consistent in those units: a hybrid imported in
  VCell's SBML units (dm, µmol, l) gave Smoldyn a world measured in dm while particle creation stayed per
  µm³, so it created about 10⁻¹⁵ of the expected molecules. (#2175)
- Pasting initial conditions between stochastic (molecule count) and deterministic (concentration)
  applications works in both directions, in Specifications → Initial Conditions and in a simulation's
  Math Overrides. The value to replace is now found by following the model's math to the constant that
  sets each variable's starting value, rather than by guessing from its name (`<var>_init_…`), which
  missed particle, count and membrane variables. Each pasted value goes to its own row. (#2180)

### Changed
- Plot2D data panel (the table behind a plot): clearer layout and labels. (#2180)
- Math Overrides keep a fixed order instead of hash order. (#2180)
- Java API, for code built against VCell: in `MathOverrides`, `ScanIndex` is now a record (`.index` →
  `.index()`) and `getOverridesHashKeys()` is now `getOverrideKeys()`. `Compare.nullState` is now
  `Compare.Nullness.determineNullState`, and `MathOverridesPanel.setMathOverrides` is now `setMath`,
  which also takes the `MathSymbolMapping`. New: `cbit.vcell.mapping.MathRelationMappings`, which finds
  the constant that initializes a math variable. (#2180)
- Developer builds: `SlurmProxyTest` passes on Windows (25 of 25; before, 18 failures and 1 skipped).
  Generated Slurm scripts use Unix paths and line endings whatever the developer's OS; nothing changes on
  the Linux servers. (#2182)

## [8.2.0.16] - 2026-10-07

**Highlights.** The field viewer shows VCell functions of a FEniCSx simulation (expressions of its
variables, position and time), not only the variables the solver stores. Functions can be drawn,
probed and plotted as kymographs like any other variable.

### Added
- Field viewer: functions of a FEniCSx run are listed and can be drawn, probed and plotted as
  kymographs. Their definitions come from the open document's simulation, with the job's constants and
  parameter-scan values substituted. Each function is evaluated at the mesh vertices from the stored
  variables there, the vertex position (the row's position on a moving mesh) and the row's time, then
  interpolated, which is what the 3D view draws. A function's variables are read through the data
  server's sampling (#2169) where available. (#2171)
- Refused with a message: functions of normals, region sizes, field data, gradients, region variables or
  other domains' variables; membrane functions of adjacent volume variables; and statistics of a
  function. (#2171)

## [8.2.0.15] - 2026-10-07

**Highlights.** Kymographs and time series of server-run FEniCSx results are read on the data server: it
sends only the values at the points being plotted, not every field at every saved time. A kymograph of a
200-time-point 3D simulation now needs 2 requests and about 0.1 MB instead of 201 requests and 54 MB.
This build also carries 8.2.0.14's batched reads (8.2.0.14 was tagged but not deployed).

### Added
- Data server: `getFenicsBundleSamples` returns the values of several arrays of a FEniCSx results bundle
  at given mesh points and saved times (up to 8 MB, 16 arrays, 64 K points and 1,000 times per call).
  (#2169)

### Changed
- Field viewer: volume and membrane kymographs, probe time series and remeshed runs of server-run FEniCSx
  results are sampled on the data server. Values are bit-identical to reading whole fields. Moving (ALE)
  meshes, local runs and older data servers fall back to batched reads (#2166), then to one request per
  file. (#2169)

## [8.2.0.14] - 2026-10-07

**Highlights.** The field viewer reads a server-run FEniCSx result in a few batched requests instead of
one request per saved time. A kymograph of a 200-time-point 3D simulation now makes 7 requests to the
data server instead of 201.

### Changed
- Data server: new `getFenicsBundleFiles` returns several files of a FEniCSx results bundle in one reply
  (up to 8 MB and 256 files per call). (#2166)
- Field viewer: kymographs, time series, moving-mesh coordinates and statistics of server-run FEniCSx
  results prefetch their rows in batches. A client talking to an older data server falls back to one
  request per file. (#2166)
- The client's FEniCSx bundle cache is bounded: 512 MB by default, set by
  `-Dvcell.fenics.bundleCacheMB`. (#2166)

## [8.2.0.13] - 2026-10-06

**Highlights.** Requests to the server no longer slow to one every 30 seconds after heavy use. Since
8.0.10.01 every reply was rolled back onto a shared reply queue instead of consumed; once about 200 had
piled up, each request waited for the message broker's 30-second expiry sweep. A field-viewer kymograph
of a 200-time-point FEniCSx simulation took 20 minutes; any client making many requests in a row was
affected.

### Fixed
- Server RPC: the reply to each request is committed when received, so it is consumed rather than
  rolled back onto the shared reply queue when the request's session closes. The orphaned replies lived
  for the data server's client timeout (20 minutes) and, once a page of the queue (ActiveMQ
  `maxPageSize`, 200) was full of them, a reply was only reached at the broker's 30 s expiry sweep.
  Regression from 8.0.10.01 (per-RPC JMS sessions). (#2163)

## [8.2.0.12] - 2026-10-05

**Highlights.** The field viewer opens stored Chombo results — 2D and 3D, volume and membrane variables,
with 3D membranes drawn and probed as surfaces — which until now failed on the server. It also draws the
molecules of hybrid PDE/particle simulations over their fields, both for VCell's finite-volume hybrid runs
(with "save particle files" on) and for results bundles that record particles. The finite-volume solver is
updated to vcell-fvsolver 0.10.8, which saves the particle positions at every output time.

### Added
- Field viewer: the molecules of hybrid PDE/particle runs are drawn over the fields, follow the time
  slider, are hidden beyond a cut, and can be toggled. Results bundles that record particles are supported
  (#2160), and so are finite-volume hybrid runs saved with "save particle files", local or on the server
  (#2161).

### Fixed
- Field viewer: Chombo results display. Their volume meshes (voxels and cut cells) and membrane meshes
  (lines in 2D, triangles in 3D) are written in Java on the desktop and the data server alike; the Python
  VTK service they needed is not configured on the data server. A 3D membrane is reported as 3D, so it is
  drawn and probed as a surface rather than flattened. (#2157)
- Chombo results open: the solver's average statistic, named `mean`, was rejected and stopped every Chombo
  result from opening (#1894, fixed in #2157).
- Hybrid runs with a Smoldyn step multiplier greater than 1 wrote particle files at the wrong times; the
  output cadence now counts Smoldyn steps (#2161).

### Changed
- Desktop and batch use vcell-fvsolver v0.10.8 (FiniteVolume_x64, smoldyn_x64): hybrid runs save the
  molecules' positions at every PDE output time when VCell asks for particle files
  (virtualcell/vcell-fvsolver#27).

## [8.2.0.11] - 2026-10-02

**Highlights.** Moving Boundary simulations can now be run locally from the desktop (the blue quick-run
button), and their results open in the field viewer ("View in 3D") — for local runs and, with this
release's data server, for server runs, which until now failed with an HTTP 500. Moving Boundary time
series and kymographs in the field viewer are much faster and no longer fail with "busy".

### Added
- Moving Boundary simulations run locally. The solver was marked server-only in 2018; the desktop has
  shipped `MovingBoundary_x64` from `virtualcell/vcell-mbsolver` for macOS, Linux and Windows since
  8.2.0.08. (#2155)

### Fixed
- The field viewer shows Moving Boundary results. Their mesh files are now written in Java on the desktop
  and the data server alike; the Python VTK service they needed was not configured on the data server,
  and does not ship with the desktop. A local run's data is found without server-only properties. (#2155)
- Moving Boundary results no longer decode the whole result file to read the mesh dimensions on every
  request: about 1.1 s → 23 ms per saved time, so a probe time series over 386 times takes 9 s instead of
  8 minutes. (#2155)
- The field viewer no longer answers "busy" when a probe time series and a kymograph are requested
  together: one extra heavy request waits up to 30 s for the running one, and the viewer retries a busy
  probe series once. (#2155)

## [8.2.0.10] - 2026-10-01

**Highlights.** Saving a model from Windows no longer corrupts non-ASCII text. The Windows client decoded
models from the server in the platform charset, so every open-and-save doubled any non-ASCII annotation
text (μ, superscripts, accented letters); one model's 308-character note had grown to 11.8 MB and could no
longer be saved (HTTP 413). The field viewer's kymographs gain the desktop's two crosshairs and linked
line plots, and draw faster.

### Fixed
- The desktop client decodes models it loads from or saves to the server as UTF-8. On Windows it used the
  platform charset (windows-1252), adding one layer of mojibake to non-ASCII text on every open-and-save.
  `BigString`, `XmlUtil.getXMLString`, `FileUtils.readFileToString` and `ExternalDocInfo.getReader` also use
  UTF-8 now. (#2151)
- All desktop launchers run Java with `-Dfile.encoding=UTF-8`, so the client behaves the same on Windows as
  on macOS and Linux. (#2150)

### Added
- Field-viewer kymographs have a time crosshair and a space crosshair, as in the desktop: below the image,
  the variable along the line at the crosshair's time and over time at its position. Click or drag to move
  them, arrow keys step one sample or one time; both plots export as CSV. (#2148)

### Changed
- Field-viewer kymographs read the mesh and variable list once per dataset and keep the last few results,
  so repeating a line, exporting it or stepping in time no longer recomputes it; slow requests are logged
  with per-stage timings. The pointer is a crosshair in point and line modes, a hand only for rotate/pan.
  (#2148)

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.09] - 2026-10-01

**Highlights.** FEniCSx runs say what they are doing. Instead of sitting at 0% while the mesh is built and
the solver compiles, a FEniCSx simulation shows its phase: loading model, meshing, compiling, solving with
a percentage, then writing results, both in the desktop's run dialog and in the simulation list for runs on
the server.

### Changed
- FEniCSx simulations report their phase (loading model, meshing, compiling, solving N%, writing results)
  in the local run dialog and in the simulation list's status for server runs (single-job simulations;
  parameter scans keep the overall percent). Needs vcell-fenics 0.1.1 or later; an older solver image still
  shows plain progress. (#2147, virtualcell/vcell-fenics#209)
- The desktop's default FEniCSx image is `vcell-fenics:0.1.1`.

### Fixed
- A running simulation's status updates when its solver enters a new phase without its progress changing
  (VCell had ignored such updates). (#2147)

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.08] - 2026-10-01

**Highlights.** VCell's native solvers now come from their own repositories (vcell-fvsolver, vcell-ode,
vcell-stochastic, vcell-nfsim, vcell-mbsolver, vcell-hy3s, vcell-chombo) instead of the old combined
vcell-solvers build. On the desktop, every solver runs natively on Apple-silicon Macs, and the Hybrid
solvers, MovingBoundary and Chombo are available on more platforms. On the cluster, each solver runs from
its own repository's container image.

### Added
- The desktop build downloads each native solver from its own repository's release, for Linux, macOS and
  Windows, and checks each download against its sha256. The macOS solvers are universal, so they run
  natively on Apple silicon instead of under Rosetta.
- More solvers run locally: the three Hybrid solvers (Euler, Milstein, adaptive Milstein) on all three
  platforms, MovingBoundary on Linux and Windows as well as macOS, and Chombo on Linux and macOS.
- SlurmProxy chooses each solver's container image from a table of solver families (fenics, fvsolver, ode,
  stochastic, nfsim, mbsolver, hy3s, chombo, the legacy solvers image, batch), configured per site by
  `VCELL_HTC_VCELL<FAMILY>_APPTAINER_IMAGE` / `_SOLVER_LIST`. Moving a solver to its own image is a
  configuration change. Solver containers get `TMPDIR=/solvertmp`. (#2131)

### Changed
- `localsolvers/<os>/` holds one subdirectory per solver repository, with the libraries that repository
  bundles, so one solver's libraries can no longer replace another's. A Linux run's library path is only its
  solver's directory. Developers: delete the old flat files in `localsolvers/<os>/` once. (#2142)
- Langevin is downloaded like the other solvers, with checksums, for all three platforms on every build OS.
  (#2142)
- The `vcell-batch` image is Java only: a Java 17 runtime on Debian, the VCell jars, `langevin_x64` and the
  pre/post-processor and messaging scripts. It no longer builds on the vcell-solvers image (1.36 GB to
  232 MB), and its entrypoint no longer runs native solvers, which run from their own images. (#2144)
- The submit service no longer requires the legacy `VCELL_HTC_VCELLSOLVERS_*` pair, so a site that has moved
  every solver to its own image can drop it. (#2143)

### Fixed
- HybridMilstein and HybridMilAdaptive ran the Hybrid_EM executable; each now runs its own. (#2142)
- Hybrid solvers on the cluster report their status: the input file names the message broker in the form
  the solver uses (`host:restport`). (#2142)
- A Langevin job on the cluster sends its final progress and COMPLETED messages; the batch image's
  entrypoint had refused the `/bin/bash` command that sends them. (#2144)
- Fixes in the new solver releases, among them:
  - IDA could not parse any input (vcell-ode 0.9.5);
  - events triggered with a delay were reported "missed" and aborted the run when due before an event
    already waiting (vcell-ode 0.9.6; found by the SBML test-suite regression);
  - every MovingBoundary run exited with code 6 after writing its output (vcell-mbsolver 1.0.5);
  - the two Milstein Hybrid solvers crashed on their first stochastic step (vcell-hy3s 1.0.0);
  - FiniteVolume results on arm64 differed from x86_64 by up to 2.5% (vcell-fvsolver 0.10.6).

### Notes for API consumers
- No `/api/` changes in this build.
- Deploy sites: `submit.env` gains optional per-family `VCELL_HTC_VCELL<FAMILY>_APPTAINER_IMAGE` /
  `_SOLVER_LIST` pairs; existing settings keep working unchanged.

## [8.2.0.07] - 2026-09-29

**Highlights.** Clearer Langevin (SpringSaLaD) simulation panels for single and multiple runs. (#2117)

### Changed
- The Langevin panels use one consistent terminology, show an icon that tells a single run from multiple
  runs, and tell the user about concurrent runs.
- Uses the latest Langevin solver.

## [8.2.0.06] - 2026-09-29

**Highlights.** The browser field viewer gains the desktop's time plots and
kymographs. Click several points to plot a time course at each, or draw a line
to see a kymograph: the variable along the line at every saved time. They work
for finite-volume, FEniCSx, Chombo and MovingBoundary results, and along
membranes. On finite-volume runs a kymograph matches the desktop's value for
value.

### Added
- The field viewer plots time courses at several points at once. Click to place a probe, and shift-click
  (or use **＋ Add points**) to add more, up to 12. Each probe gets its own coloured trace in one plot, and a
  marker in the 3D view. The plot has labelled axes and a time cursor that follows the slider. Probes stay in
  place when you switch variable, and export as CSV. This works for finite-volume, FEniCSx and
  MovingBoundary runs.
- The field viewer draws kymographs of finite-volume runs. Press **╱ Line** and click two or more points in the
  view (Enter or a double-click finishes), or type the vertices. The kymograph shows the variable along the
  line (across) at every saved time (down), sampled exactly as the desktop kymograph samples it: one sample per
  voxel crossed, two at each membrane. Voxels outside the variable's compartment are hatched gaps. It has a
  colour bar, a time cursor that follows the slider, and a line profile at the current time. Click it to go
  to that time, shift-click to probe that point. Export the samples or the matrix as CSV, the desktop-style
  resampling as CSV, or the image as PNG.
- Kymographs also work for FEniCSx runs, in 2D and 3D, and for Chombo 2D runs. The line is sampled evenly
  (two samples per mesh cell, on average), and FEniCSx values are interpolated between mesh vertices, so the
  kymograph is smooth. A line through two compartments shows the other one as a gap. On a FEniCSx run whose
  mesh moves, the line stays fixed in place (labelled "fixed line (lab frame)"), so the moving boundary shows
  as the edge of the gaps.
- Kymographs of MovingBoundary runs. The line stays fixed in place while the boundary moves (labelled "fixed
  line (lab frame)"): each point on it reads whichever mesh cell holds it at each time, and is a gap while the
  domain is elsewhere, so the kymograph shows the boundary moving past the line.
- Chombo 3D runs can be probed and can have kymographs: clicks now pick through their voxels and cut cells.
- Kymographs along a membrane, for FEniCSx 2D runs. On a membrane variable, **╱ Line** draws a curve along the
  membrane: click on or beside it, and the curve follows the membrane between your clicks (the shorter way
  round; click on the far side to go the other way). The kymograph has one sample per mesh vertex on the curve,
  at distances measured along the membrane.
- The field viewer shows membrane variables of finite-volume runs, on the membrane itself (a surface in 3D, a curve
  in 2D), and they can be probed, plotted in Stats, and have kymographs along the membrane. A membrane kymograph is
  the desktop's: one sample per membrane element, the same elements, distances and values. In 3D it lies in the
  crop's cut plane, as the desktop's lies in its slice: turn the crop on and click along the membrane at the cut.
- Clicking a 3D FEniCSx membrane places a probe on it.

### Changed
- The field viewer finds the mesh cell under a point much faster on body-fitted runs (FEniCSx, Chombo,
  MovingBoundary), which speeds up probes on large meshes.

### Fixed
- Opening the field viewer on a domain (`?domain=`) without naming a variable now shows one of that domain's
  variables, instead of failing with "/field failed: 400".
- A probe on a 3D FEniCSx membrane no longer reads a horizontal membrane triangle lying above or below the
  clicked point; it moves onto the membrane surface as it does elsewhere.

### Notes for API consumers
- No `/api/` changes in this build. The field viewer's loopback server (in the desktop client) gains
  `/timeseries?points=` and `/kymograph`.

## [8.2.0.05] - 2026-09-29

**Highlights.** The field viewer tells you when your browser can't run it,
and which browsers can, instead of failing with a cryptic error. It needs a
current Safari (26 or later), Chrome or Edge (137 or later), or Firefox.

### Fixed
- The field viewer says when a browser can't run it. That applies to Safari 18 and earlier, Chrome and Edge
  before 137, and older Firefox, which lack WebAssembly JSPI. The message names the browsers that work and
  gives the page address to copy into one. Before, the page failed with "undefined is not a constructor
  (evaluating 'new WebAssembly.Suspending…')".

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.04] - 2026-09-28

**Highlights.** FEniCSx solves models with any number of compartments and
membranes: a nucleus inside a cytosol inside extracellular space, organelles,
or two cells touching. On a nucleus–cytosol–extracellular model with nuclear
transport and a plasma-membrane receptor it matches the finite-volume solver
to 0.1% in the nucleus and 0.05% in the cytosol, converging as the mesh
refines. In a survey of public BioModels, 26% of the saved spatial
applications now run on FEniCSx, up from 8% in the first survey.

### Added
- FEniCSx solves **multi-compartment models**: any number of compartments and
  membranes, species and membrane species on each, and well-mixed species or a
  membrane potential on any of them. (vcell-fenics #206)
- FEniCSx runs geometries whose **subvolumes touch the domain boundary** (a
  half cell on a symmetry plane, a cell cut by the box), in 2D and 3D, and
  analytic geometries where three compartments meet. (vcell-fenics #204, #206)
- FEniCSx runs **membrane species beside a compartment without species** (a
  receptor binding an extracellular ligand, with nothing modeled inside the
  cell). (vcell-fenics #203)

### Changed
- The default FEniCSx image is `sha-7790431`, for the desktop quick run and
  the cluster.
- FEniCSx applies VCell's per-face boundary values to each compartment's own
  share of a box face, and ignores values for faces a compartment does not
  touch. (vcell-fenics #206, #207)

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.03] - 2026-09-27

**Highlights.** FEniCSx runs VCell's electrophysiology models: a membrane
potential with voltage-gated channels, non-diffusing species (buffers, gating
variables), region sizes, and time-dependent stimuli. On a Hodgkin–Huxley
model it reproduces the finite-volume solver's repetitive firing: the same
action potentials, and the membrane potential to 0.1 mV between spikes.

### Added
- FEniCSx solves **non-diffusing species** (VCell's ODE species in a spatial
  application: immobile buffers, ER-bound states, channel gating variables),
  and **region sizes** (`vcRegionVolume`, `vcRegionArea`). (vcell-fenics #201,
  #202)

### Changed
- The default FEniCSx image is `sha-8360060`, for the desktop quick run and
  the cluster.
- FEniCSx follows a **time-dependent stimulus** (expressions using time) in
  two-compartment models. It honors VCell's per-face boundary values when
  every face holds the same value, which is a reservoir on the outer wall.

### Fixed
- FEniCSx no longer returns wrong results for models with a **FastSystem**
  (VCell's rapid-equilibrium reduction, e.g. fast calcium buffering). It
  refuses them with a message saying why; they need one of VCell's
  finite-volume solvers.
- A membrane ODE's kinetics (a channel gating variable) were ignored in
  models with membrane species.

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.02] - 2026-09-27

**Highlights.** FEniCSx and the browser field viewer are **on by default** from
this build. The FEniCSx solver it ships (`sha-b90ea72`) covers much more than
8.2.0.01's:
- two-compartment models with any number of species in each;
- membrane species coupled to both compartments, such as receptor–ligand binding;
- well-mixed species and the membrane potential (VCell's region variables);
- a more robust 3D remesh for moving boundaries.

The field viewer refreshes while a job is running.

### Added
- The field viewer has a refresh button and refreshes itself while the job is
  running, so a running simulation's results fill in without reloading the
  page. (#2108)
- FEniCSx solves **region variables** (well-mixed species, and the membrane
  potential), one value per region, in two-compartment models with or without
  membrane species. (vcell-fenics #197, #198, #200)

### Changed
- FEniCSx and the browser field viewer are **on by default**:
  `vcell.fenics.enabled` and `vcell.fieldViewer.enabled` now default to true,
  and the installer's `vmoptions.txt` lists both (as `true`), so either can be
  turned off there with `=false`. (#2110)
- The default FEniCSx image is `sha-b90ea72`, for the desktop quick run and the
  cluster (`htc_vcellfenics_apptainer_image`). It passes through:
  - `sha-479d653`: the 3D remesh fallback (#2109);
  - `sha-ca4604f`: several species per compartment and membrane species coupled
    to both compartments (#2111);
  - `sha-b90ea72`: region variables, and an exact interface-flux Jacobian that
    tightens mass conservation in two-compartment models.

### Fixed
- A 3D moving-boundary run on FEniCSx could fail at a remesh on Linux ("Netgen
  could not tetrahedralize the surface", then "boundary mesh is overlapping")
  when Netgen returned a partial volume mesh. The remesh now falls back
  through coarser surfaces and rejects incomplete fills. (vcell-fenics #180,
  through #2109)

### Notes for API consumers
- No `/api/` changes in this build.

## [8.2.0.01] - 2026-09-25

**Highlights.** The first build of the 8.2 line, which brings FEniCSx, a
finite-element solver, into VCell. Rather than a Cartesian grid, it solves on a
mesh that follows the cell's shape. It covers fixed geometries, moving
boundaries in 2D and 3D, and segmented image geometries, and its results open
in a browser field viewer. **All of it is off by default in this build:** the
solver needs `vcell.fenics.enabled=true` and the viewer
`vcell.fieldViewer.enabled=true`. Without them this build behaves like
8.1.8.04, whose server fixes it includes: BioNetGen on the server, and a 404
instead of a 500 for a BNGL download of a BioModel with no applications.

### Added
- FEniCSx solver, gated off by default (`vcell.fenics.enabled`). It is
  registered as a VCell solver and takes the SimulationTask VCell hands its
  solvers. It runs spatial deterministic models on body-fitted
  finite-element meshes and writes a results bundle (VTU meshes and zarr
  fields). (#2084, #2085)
- Desktop quick run of FEniCSx in Docker, with progress reporting. (#2086)
- FEniCSx on the cluster: SlurmProxy routes FEniCSx jobs to their own
  Apptainer image, selected by an optional solver list, and a site without that
  configuration refuses the job. Single rank for now. Sim-data cleanup removes
  FEniCSx result bundles, which are directories. (#2089)
- Browser field viewer for FEniCSx results, which are point data on
  body-fitted meshes, gated by `vcell.fieldViewer.enabled`. Includes a results
  bundle reader and remote viewing of cluster runs through the data server.
  (#2087, #2088, #2090)
- Moving boundaries on FEniCSx:
  - It is offered for moving-boundary applications, and the viewer follows
    the moving mesh. (#2093)
  - In 3D, `MembraneSubDomain` carries a Z velocity (VCML, XML `<Velocity><Z>`,
    math comparison), math generation produces it on 3D geometries, and the
    kinematics table shows the Z components. (#2097)
- Image-based (segmented) geometries on FEniCSx, realized as smoothed,
  body-fitted meshes. (#2094)
- Field viewer:
  - a Mesh selector (surface, surface + edges, wireframe; the `m` key cycles
    it) (#2096);
  - a whole-cells slice mode that shows the mesh's own elements (#2098);
  - point pick with a time course on 3D body-fitted meshes (#2099);
  - pan in 3D with shift-, right- or middle-drag, with rotation staying centred
    on the scene after a pan (#2100).

### Changed
- The native Moving Boundary solver is refused for 3D geometries with an error
  issue. It writes a 2D input only, and previously ran anyway. (#2097)
- FEniCSx refuses unsupported geometries before the run, and shows the
  solver's own error line when a run fails. (#2091)
- Rule-based help pages describe molecule, observable and species-pattern
  depictions with the current colors, and there is a new SpringSaLaD
  definition. (#2101)

### Fixed
- The server image includes BioNetGen and full Perl. Rule-based requests on the
  server failed with `Can't open perl script ".../bionetgen/BNG2.pl"`: network
  generation during math generation, and the BNGL download. (#2102)
- `/api/v0/biomodel/{id}/biomodel.bngl` returns 404 for a BioModel with no
  applications instead of a 500 ("Index 0 out of bounds for length 0"), and
  unexpected export failures are logged with their stack trace. (#2104)
- A FEniCSx segfault meshing 3D image geometries on Linux, through the default
  image `sha-cf08ec2`. (#2095)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.
- `/api/v0/biomodel/{id}/biomodel.bngl` now answers 404, not 500, for a BioModel
  with no applications.

## [8.1.8.06] - 2026-10-06

**Highlights.** Requests to the server no longer slow to one every 30 seconds after heavy use. Built from
the `vc8.1-prod` release branch; the only change from 8.1.8.05.

### Fixed
- Server RPC: the reply to each request is committed when received, so it is consumed rather than
  rolled back onto the shared reply queue when the request's session closes. Once about 200 unconsumed
  replies had piled up, every request waited for the message broker's 30 s expiry sweep, for up to
  20 minutes. Regression from 8.0.10.01. (#2163, cherry-picked in #2164)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.8.05] - 2026-10-01

**Highlights.** Saving a model from Windows no longer corrupts non-ASCII text in
annotations (μ, superscripts, accented letters). Built from the `vc8.1-prod`
release branch.

### Fixed
- The desktop client decodes models it loads from or saves to the server as
  UTF-8. On Windows it used the platform charset (windows-1252), so every
  open-and-save doubled non-ASCII annotation text, until a model could no
  longer be saved (HTTP 413). `BigString`, `XmlUtil.getXMLString`,
  `FileUtils.readFileToString` and `ExternalDocInfo.getReader` also use UTF-8.
  (#2151, cherry-picked in #2153)
- All desktop launchers run Java with `-Dfile.encoding=UTF-8`. (#2150, backported
  in #2153)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.8.04] - 2026-09-25

**Highlights.** Downloading BNGL for a BioModel with no applications returns a
clear 404 instead of a server error. Built from the `vc8.1-prod` release
branch.

### Fixed
- `/api/v0/biomodel/{id}/biomodel.bngl` returns 404 ("BioModel … has no
  applications; BNGL is exported per application") instead of a 500 ("Index 0
  out of bounds for length 0"), and unexpected failures are logged with their
  stack trace. (#2104, cherry-picked in #2105)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.8.03] - 2026-09-25

**Highlights.** Rule-based models work on the server again: math generation
and BNGL download no longer fail looking for BioNetGen. Built from the
`vc8.1-prod` release branch.

### Fixed
- The server image includes BioNetGen and full Perl. No server image had carried
  BioNetGen, so network generation during math generation and the BNGL download
  failed with `Can't open perl script ".../bionetgen/BNG2.pl"`. (#2102,
  cherry-picked in #2103)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.8.02] - 2026-09-25

**Highlights.** Updated help for rule-based modeling. Built from the
`vc8.1-prod` release branch (8.1.8.01 plus the help updates).

### Changed
- The rule-based help pages describe molecule, observable and species-pattern
  depictions with the current colors. The Species Properties Pane page states
  that composite species need explicit states and bonds, and there is a new
  SpringSaLaD definition. (#2101)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.8.01] - 2026-09-21

**Highlights.** More room for multi-run simulations: up to 50 concurrent runs.
The Simulation Properties Panel shows the run limits and quotas that apply.

### Changed
- The maximum number of concurrent runs is raised to 50 (51 including the
  watchdog), and it is no longer user-editable. (#2080)
- The Simulation Properties Panel shows multi-run information: the number of
  concurrent runs and the nodes used. (#2080)

### Fixed
- A regression in single-run log management. (#2080)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.7.01] - 2026-09-16

**Highlights.** Smart copy and paste reaches the Initial Conditions panel and
works for parameter scans in Math Overrides, with a clearer confirmation
dialog.

### Added
- Smart copy/paste by keybinding in the Initial Conditions panel. (#2042)

### Changed
- In Math Overrides, parameter scans copy and paste correctly, and the smart
  copy/paste confirmation dialog is clearer. (#2042)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.1.6.02] - 2026-09-07

**Highlights.** The same release as 8.1.6.01, rebuilt on a supported base
image. **Use this build rather than 8.1.6.01**, whose server images cannot be
built at all.

### Fixed
- Internal: the `admin` and `clientgen` images build again. Both were based on
  Debian 11 (bullseye), whose LTS ended on 2026-08-31; its final security index
  expired at 21:13 UTC on 2026-09-07, part-way through the 8.1.6.01 release, and
  `apt` refuses an expired index rather than quietly using a stale one. Both
  images now build on Debian 12 (bookworm), whose security suite is current.
  Disabling the expiry check was the alternative and was not taken: it would
  keep building against a suite that will never receive another update.
  `clientgen` produces the desktop installers, so without this the next release
  would have stalled the same way with no warning. (#2075)

### Notes for API consumers
No changes from 8.1.6.01.

## [8.1.6.01] - 2026-09-07

**Highlights.** SpringSaLaD has user documentation for the first time. VCell
has been able to build and run SpringSaLaD models for over a year — a
particle-based application, the Langevin solver, a molecular structure editor
and a 3D trajectory viewer — with nothing in the help explaining any of it.
Six help pages now cover it, including two errors that are hard to get past
without knowing what they mean. Alongside that, three fixes to things that
told you the wrong story: a progress bar that never moved, an error that named
the wrong cause, and a species name VCell accepted and then could not read.

### Added
- SpringSaLaD user documentation — six pages in the help, reachable from
  Rule-Based Features and from Specifications. They cover the modelling
  framework, creating a SpringSaLaD application and the geometry it builds for
  you, laying out a molecule's sites and the springs between them, the five
  reaction subtypes, reading results and the 3D trajectory viewer, and `.ssld`
  import and export. Two explanations are worth knowing about in advance,
  because both are errors you meet before you meet the concept: what *"the
  forward rate Kf is too large"* means and what to do about it, and the fact
  that a transition condition changes name between SpringSaLaD and VCell —
  SpringSaLaD's "None" is VCell's **Any**, and its "Free" is VCell's
  **Unbound**. (#2073, #2060)

### Fixed
- The progress dialog now advances while a time course is retrieved from a
  spatial simulation. The server was computing the progress and sending it, and
  the client was dropping it: the listener that receives those events was
  registered after the call that waits for them, not before. The dialog had sat
  at zero ever since that call became a blocking one. (#2066)
- A failure retrieving time-series data now reports what actually went wrong.
  The failure was recorded and the task chain carried on, so the next step ran
  against a result that was never produced and the error you saw was an
  unrelated `NullPointerException` in a plotting step — with the real cause
  gone. Cancelling the retrieval did the same thing. (#2065, #2063)
- A SpringSaLaD site's Y or Z position can be set to a value equal to its X.
  All three coordinate fields compared against X, so an edit to Y or Z was
  silently discarded whenever the two happened to match — no error, no change,
  the old value still in the cell. Sites are routinely laid out along an axis
  with x = 0, which made "put this site at z = 0" impossible. (#2073)

### Changed
- A species name must be one the expression parser can read. Name checking
  accepted any Unicode letter while the parser accepts only `a-z`, `A-Z` and
  `_`, so a name such as `PROTEÍNA_A` was accepted and saved, and the
  application then failed to generate math with an error naming an expression
  and nothing pointing at the species. The check now uses one definition of a
  legal identifier, shared with the grammar, and suggests a replacement name.
  **Models already saved with such a name still open** — refusing them would
  take away the only way to rename the species — and report the offending name
  as a problem instead. (#2064, #2062)
- Internal: all ten outdated tutorial documents on vcell.org, and the
  standalone SpringSaLaD guide, are now reproduced as scripts that drive a real
  client, so it is visible when a documented workflow stops working. Six
  documentation findings were filed from them. (#2067, #2073, #2069)
- Internal: UI interactions can be recorded as replayable scripts, for demos
  and for scaffolding help pages. (#2059)
- Internal: CI decides whether to run the test lanes by looking at everything a
  branch changed, rather than only its most recent commit — which had let a
  branch skip lanes its earlier commits needed. (#2061)

### Notes for API consumers
No API changes. One behaviour change worth noting for anything that creates
model symbols programmatically: a name containing non-ASCII letters is now
rejected at creation with a `ModelPropertyVetoException` naming a legal
replacement, where it was previously accepted and failed later during math
generation. Reading such a name back from VCML or the database still succeeds.

## [8.1.5.01] - 2026-09-03

**Highlights.** Saving a model no longer fails because the connection to the
server was recycled underneath it. A user reported being unable to save a
biomodel at all, with an error mentioning "GOAWAY received"; nothing was wrong
on the server, and nothing was wrong with her model.

### Fixed
- Saving a biomodel no longer fails with `IOException: … GOAWAY received`. Web
  servers routinely close a connection after it has served enough requests,
  expecting the client to open a new one — but saving used a connection mode in
  which the client would not retry, so a save that happened to land on one of
  those closures failed outright. Every save and delete the desktop client
  performs was affected, not just biomodels. If you saw this, check whether the
  model was in fact saved before saving again: the server may have completed the
  save and only the reply was lost. (#2052, #2051)

### Changed
- Internal: the build no longer asks for two artifacts that exist in no
  repository. They are declared by a transaction library we depend on, have
  never been fetchable, and worked only because every repository reported them
  missing in the same way. On 2026-08-27 one reported them differently and no
  module could build. (#2054, #2041)
- Internal: `vcell-restclient`'s tests now run in CI. The fast lane lists its
  modules explicitly and that one was in none of them, so its tests reported as
  passing without executing. (#2052)

### Notes for API consumers
No API changes. The desktop client now speaks HTTP/1.1 to `/api/v1/` rather than
HTTP/2, and retries a request interrupted by a connection closure. This is a
temporary measure: Java 24 and later retry such requests correctly on their own,
and the workaround is removed when VCell ships on that runtime.

## [8.1.4.01] - 2026-09-02

**Highlights.** SpringSaLaD runs get the processors they were asked for. The
background process that watches a run was quietly taking one of the simulation
slots, and the whole batch was pinned to a single machine, which capped it at
about 20 simulations at once however many were requested.

### Fixed
- A SpringSaLaD batch no longer loses one simulation slot to its own watchdog.
  The number of parallel tasks requested from the cluster counted only the
  simulations, but the watchdog runs as a task too — so a run asking for four
  parallel simulations got three. The request now accounts for it, and the batch
  script derives the simulation count from what was actually allocated. (#2049)
- A SpringSaLaD run can use more than one machine. The batch requested exactly
  one node regardless of size, so concurrency was capped at roughly 20
  simulations no matter what was asked for; the number of nodes is now computed
  from the concurrency requested. (#2049)
- Runs asking for fewer simulations than the concurrency limit no longer request
  resources they cannot use — concurrency is clamped to the number of
  simulations in the run. (#2049)
- A test-site prefix (`V_TEST2_`) was hard-coded into the generated batch script
  when clearing a run's log, so on any other site it truncated a path that did
  not correspond to the running job. The prefix now comes from the job. (#2049)

### Changed
- New optional setting `vcell.slurm.langevin.maxNumConcurrentTasks` caps parallel
  tasks for a SpringSaLaD batch, counting the watchdog. Defaults to 31 — 30
  simulations plus the watchdog, which is two nodes — and is unset in every
  deployment, so behaviour is the default unless someone tunes it. (#2049)

### Notes for API consumers
No API changes.

## [8.1.3.01] - 2026-09-02

**Highlights.** Two things that made VCell unusable for the people who hit them.
A user with a large model could not list their models at all — not one row
missing, the whole listing failed — and a reaction parameter could vanish from
the math overrides table with no error and no way to tell why, purely because of
what it was named. Alongside those, simulation results windows can now be
detached, so they can be minimized and moved out of the way on a small screen.

### Added
- Simulation results windows can be detached from their document window. A
  detached window gets a taskbar or dock entry, minimizes, and can be stacked
  freely, at the cost of no longer being kept in front of the model it belongs
  to; "Reattach" puts it back. Attached remains the default. Results windows are
  held in front of their document window by the operating system, which is what
  keeps them from hiding behind it — but it also means they cannot be minimized
  at all, and on a small screen there is nowhere to move them to. (#2045)

### Fixed
- Listing biomodels no longer fails because one model has many simulations. The
  listing gathered each model's simulation keys into a single string inside the
  database, which Oracle caps at 4000 bytes; roughly 400 simulations on one model
  exceeded it and returned a 500 for the entire request, so an affected user could
  not see any of their models. The keys are now collected without that limit.
  (#2048, #2036)
- A reaction's local parameter no longer disappears from a simulation's math
  overrides because of its name. Parameters were matched against the list of
  reserved physical constants by substring, so a parameter called `kon_R_R_in`
  was discarded as if it were `_R_`, the gas constant. Any name containing `_R_`,
  `_T_`, `_F_` or `_PI_` was affected. (#2043)
- A detached or reattached window stays where you put it, instead of jumping back
  onto the document window. (#2045)

### Changed
- Internal: the build declares UTF-8 source encoding. Without it the compiler used
  the platform default, so on Windows five files failed to compile and 109 more
  compiled to the wrong characters — including text VCell displays — with no
  warning. Released builds were never affected, since they are built on Linux.
  (#2047, #2046)
- Internal: the `scijava` Maven repository is no longer used. It served exactly one
  artifact, now vendored in the tree. While it was returning 503s for the metadata
  files Maven generates, builds failed on artifacts it had nothing to do with.
  (#2037)

### Notes for API consumers
No API changes. `GET /api/v0/biomodel` and `GET /api/v1/bioModel` return the same
shape as before; they simply no longer fail when a model has many simulations.

## [8.1.2.01] - 2026-08-28

**Highlights.** A large geometry image no longer costs far more memory than it
should. A 62-megapixel image had taken two production API pods down, and the cause
was the same inflated pixel array being held twice over and never released; it is
now held once, and softly, so the collector can reclaim it.

### Fixed
- A geometry no longer pins a second copy of its image's pixels in memory.
  `GeometrySpec` cached the same inflated array the image already caches, so the
  pixels stayed reachable for as long as the geometry did — 62 MB per geometry at
  the size that took down two production API pods. (#2026, #2021)

### Changed
- Inflated image pixels are now held softly, so the heap can reclaim them and
  re-inflate on demand. Geometry images compress 50–100× (median 73.6× measured
  across the VCML corpus), so keeping the inflated form resident cost far more than
  rebuilding it. Under the shape of the incident — 11 images reachable at once in a
  256 MB heap — this is the difference between running out of memory at the ninth
  image and completing all eleven. (#2027, #2021)
- SpringSaLaD simulations run on the Langevin 1.4.13 solver. (#2002)
- Security: dependency updates closing 4 Maven advisories (jsoup, jose4j, and the
  removal of an unused htmlunit) and 166 Python advisories, by dropping Jupyter as a
  runtime dependency of three packages. (#2018, #2019)

### Added
- Geometry surface generation is pinned by golden tests, including fixtures taken
  from real corpus models, so a change in generated surfaces has to be deliberate.
  (#2028, #2029)

### Notes for API consumers
No API changes.

## [8.1.1.01] - 2026-08-21

**Highlights.** When VCell hits an error and you agree to send a report, that
report is now worth reading at the other end — and you can say what you were
doing when it happened. The reports had been arriving as a single unbroken line
of tens of thousands of characters, with the same log copied into it twice, and
with no indication of who sent them.

### Added
- The error dialog has a "What were you doing?" field. It is optional and one
  line; leaving it empty sends exactly what it sent before. A log records what
  VCell did, but only you can say what you were trying to do, which is often
  what makes a problem reproducible. (#2014, #835)

### Fixed
- Error reports identify who sent them. VCell noted the account only once, at
  startup, from the command line — where it is normally absent, because people
  sign in through the dialog — so every report reached support anonymous and
  could not be followed up. (#2014, #835)
- An error dialog can no longer open without an owning window. When it had
  none, the window system quietly stopped treating it as a dialog belonging to
  VCell: it neither blocked the window that raised it nor stayed in front of
  it, which is one way an error message ends up hidden behind the main window.
  (#2014)
- Reports no longer carry the same client log twice. VCell attached the log to
  the error before sending, which duplicated it and pushed the part naming the
  fault far enough down that it fell outside what a mail reader shows. On a
  real report the duplicate was 94% of the message. (#2014)

### Changed
- Reports are sent with the error as it occurred, rather than wrapped inside a
  second one. The wrapping meant every report described where VCell noticed the
  problem instead of where it happened. (#2014)
- Internal: reports carry a version, and the parts — the log, the model, the
  recorded actions — travel in separate fields rather than concatenated into
  one. The server reads both the old and the new form, so nothing depends on
  client and server being updated together. (#2014)

### Notes for API consumers
No API changes. The report posted to `/api/v0/contactus` gains optional fields
(`reportVersion`, `modelInfo`, `clientLog`, `userEvents`); reports without them
are read exactly as before.

## [8.1.0.01] - 2026-08-21

**Highlights.** The build number now matches the release name. This work has
been called VCell 8.1 in the release notes since it began, while its builds
continued the `8.0.x` sequence; from this build the two agree. This is the
first release candidate for VCell 8.1. VCell also checks properly now whether
your client matches the server it is talking to, including when the server is
updated part-way through a session — a mismatch it has been unable to detect
since 2022.

### Added
- When the server is updated during a session, VCell now says so. The client
  reconnects on its own after a deployment, and that reconnect now reports the
  change and asks the user to save, exit and restart to install the matching
  version. Previously the automatic reconnect was silent, so a user could work
  on against a server their client no longer matched. (#2012)

### Fixed
- VCell could not detect a client/server version mismatch that lay in the
  PATCH number. `VCellSoftwareVersion` read PATCH from the MINOR position, so
  the check that compares client against server was comparing MINOR twice and
  ignoring PATCH entirely. Since a VCell patch release can carry a breaking
  API change, this is the case that most needed catching. The line dates from
  2018 but was dead until a 2022 fix to the same statement made it live.
  (#2011)

### Changed
- Version numbering realigned with the release narrative: builds are numbered
  `8.1.x` from here, rather than continuing `8.0.x`. Published numbers up to
  8.0.28.01 are unchanged. (#2010)
- The client/server version warning now appears whenever MAJOR, MINOR **or**
  PATCH differ — which is what it was always meant to do, and could not.
  Expect to see it more often than before: it was effectively dormant across
  the whole 8.0 line, and a patch difference alone is now enough to raise it.
  The warning is advisory and does not prevent use. Only the BUILD number is
  ignored. (#2012)

### Notes for API consumers
No API changes. Clients that parse the version string should note that
`MAJOR.MINOR` moves from `8.0` to `8.1`; the four-part
`MAJOR.MINOR.PATCH.BUILD` shape is unchanged.

## [8.0.28.01] - 2026-08-20

**Highlights.** Dragging in the SpringSaLaD trajectory viewer turned the scene the wrong way —
it rotated as though you had taken hold of the far side of the ball rather than the near one.
That is fixed. Separately, writing HDF5 exports no longer needs a native library: that work
moved to pure Java, which removes 24 MB of platform binaries from every installer and every
service image, and means **spatial exports now work on Apple Silicon**, where they previously
could not run at all for want of an arm64 build of the native library.

### Fixed
- The SpringSaLaD trajectory viewer rotated backwards on both axes. The viewer draws with +z
  toward the camera while the trackball assumed the opposite, so each drag grabbed the far face
  of the virtual ball. The geometry and PDE surface viewers are unaffected — they use the
  opposite convention on purpose, to agree with how the slice viewer displays data. (#2007)
- Spatial (PDE) exports in HDF5 format could not be produced on macOS on Apple Silicon. The
  export needed a native HDF5 library that has no arm64 build, so it was skipped there and the
  export failed. It is now written in pure Java and runs everywhere. (#2001)

### Changed
- HDF5 exports are written through the pure-Java `jhdf` rather than a native binding. The
  datasets, their names, shapes and values are unchanged. Two differences exist and are
  invisible to anything reading the file properly: text is stored as variable-length rather than
  padded to a fixed width, and one annotation no longer carries a trailing NUL that terminated a
  C string. (#2001)
- Installers and service images are 24 MB smaller: the native HDF5 and HDF4 libraries they
  carried for five platforms are gone, along with the Windows runtime DLLs those needed. VCell
  keeps the machinery to ship a native library if it ever needs one again. (#2004)

### Added
- Internal: the HDF5 export's behaviour is pinned by tests for the first time — the dataset
  names, shapes and value placement for all three spatial layouts and the five smaller datasets
  written alongside them. The export had no tests at all. (#1998)
- Internal: incremental and streaming chunk writing were contributed upstream to jhdf
  ([jhdf#865](https://github.com/jamesmudd/jhdf/pull/865), against
  [jhdf#654](https://github.com/jamesmudd/jhdf/issues/654)). Until that is released, VCell builds
  against a tagged fork under the org, as it already does for JSBML. (#2001)
- Internal: a backlog triage of all 272 open issues, and a weekly lint that checks the backlog
  and project board for mechanical inconsistencies. (#1996, #1997)

### Notes for API consumers
No API changes.

## [8.0.27.01] - 2026-08-18

**Highlights.** The desktop's BioModels Database tab stops steering people away from models
VCell can actually open: 55 of the 1057 entries were marked "not compatible with vCell" when
they import perfectly well, a list last curated by hand in May 2025 and further out of date
after the import fixes in 8.0.26.01. It is now derived from the nightly run over the real
collection, and a test fails if the two ever disagree. Separately, saving a model can no
longer be broken by the server's own housekeeping: a cleanup sweep that runs every fifteen
minutes could delete a row a save was still in the middle of writing, failing the save with a
database integrity error.

### Fixed
- The BioModels Database tab marks 55 more models supported — they always imported, the list
  said otherwise. Three that it claimed were supported and that VCell cannot open are now
  marked accordingly. Supported goes from 928 to 983 of 1057. (#1990)
- Saving a model no longer fails with `ORA-02291: integrity constraint violated - parent key
  not found`. Saving a BioModel writes its parts in several transactions and links them in a
  later one, so for a fraction of a second a freshly written part belongs to nothing yet — and
  the housekeeping sweep that removes parts belonging to nothing would collect it, breaking the
  save. Rows are now left alone for an hour before they can be collected. Production hit this
  twice in the two weeks before the fix. (#1993, issue #1992)
- The same race aborted the housekeeping sweep itself from the other side, with `ORA-02292:
  child record found`, a few times a day. (#1993, issue #1961)

### Added
- Internal: the BioModels Database supported-model list is regenerated from the nightly results
  rather than hand-maintained, and `BioModelsNetInfoTest` fails when the checked-in list and the
  nightly disagree, so it cannot silently rot as the importer improves. (#1990)
- Internal: the cleanup sweep is now covered in both SQL dialects — against PostgreSQL on every
  push, and against a real Oracle in a new `Oracle_IT` regression group gated by the merge queue
  and the nightly. Its SQL is assembled by string concatenation and had no test at all, in
  either dialect. (#1993)

### Notes for API consumers
No API changes.

## [8.0.26.01] - 2026-08-18

**Highlights.** More published models import. A parameter in an SBML model may depend on a
species' starting amount or a compartment's size; VCell keeps those with the application rather
than with the biology, so it had no way to express the dependency and abandoned the import.
Thirty-one models in the curated BioModels collection failed for that reason, some since 2023.
The relationship is now preserved rather than discarded, and eighteen of those models both
import and run. Where a model uses something VCell genuinely cannot represent, the message now
says which construct and where, instead of naming an internal placeholder.

### Fixed
- A parameter whose value depends on a species' initial concentration no longer fails to import
  with `'UNRESOLVED.initConc' is either not found in your model`. The starting amount becomes a
  model-wide parameter that both the species and the dependent parameter refer to, so the
  relationship survives and changing it still moves both together. Nothing is frozen or
  discarded. (#1985, issue #803)
- The same failure for compartment sizes (`'UNRESOLVED.Size'`) is fixed a different way: a
  compartment size already had a model-level representation, and expressions outside the
  application now use it. (#1985, issue #803)
- An SBML expression that refers to a reaction — which SBML defines as that reaction's rate, and
  VCell has no equivalent for — now reports exactly that, naming the reaction. It previously
  surfaced as `'re15' is either not found in your model`, which reads like a typo and mentions
  neither rates nor the construct that is unsupported. Eight models in the nightly collection
  were failing this way. (#1983)

### Changed
- The database service no longer writes a stack trace beside every cleanup SQL statement. The
  stack was identical every time and identified nothing the message did not, while accounting
  for about a quarter of that service's log. (#1988, issue #1987)

### Added
- Internal: the SBML import regression suite runs its full set of models again. A debug filter
  committed in April 2025 had pinned it to a single model, so the other twenty-six had not been
  exercised in sixteen months. Two stale entries in its fault table were corrected and one that
  had been silently commented out was restored. (#1983)
- Internal: the recorded results for the nightly BioModels collection were updated for the import
  fixes above — eighteen archives moved from failing to passing. (#1982, #1986)
- Internal: the release script no longer reports a deliberately skipped deploy job as a failure.
  (#1977)

### Notes for API consumers
No API changes.

## [8.0.25.01] - 2026-08-17

**Highlights.** SBML models exported by COPASI import again. Where one annotation element is
nested inside another — which COPASI produces, and which a number of published BioModels contain
— the import used to fail outright. Also in this build: asking the legacy API for the results of
a simulation that never produced any now answers "not found" instead of reporting a server error.

### Fixed
- SBML documents produced by COPASI no longer fail to import with
  `ClassCastException: class org.sbml.jsbml.xml.XMLNode cannot be cast to class
  org.sbml.jsbml.Annotation`. Closing an annotation, JSBML's reader assumed the element on its
  stack was always an `Annotation` and cast it without checking. For an annotation nested inside
  another annotation it is an `XMLNode`, and the import died. The SBML validator considers these
  documents well formed, so the assumption was the bug, not the file. Nothing is dropped from the
  model: the cast fed the RDF annotation post-processing for the nested element — work that could
  not have run anyway, since the object it needed is what was missing — and enclosing annotations
  are processed exactly as before. In the test model the nested elements are empty, sitting inside
  a layout annotation. Twelve archives in the nightly BioModels suite fail on exactly this.
  A guard for it was written in March 2025 and merged to our JSBML fork, but to a branch the
  published artifacts were never built from, so no VCell release ever contained it — this is the
  first one that does. (#1974, issue #1461)
- Asking the legacy API (`/api/v0/`) for the dataset metadata of a simulation that has no results
  returns 404 rather than 500. Nothing was broken, but a routine question — does this simulation
  have data? — was answered as a server fault, which put a stack trace in the api log every time
  anyone asked about a simulation that had never run. (#1968, issue #1967)
- Internal: JSBML's parser registry could not be initialized from two threads at once. Its
  `ServiceLoader` iterators are static and single-use, and `getManager()` was not synchronized, so
  two callers could drain the same iterator and one would fail. It broke CI twice on one commit, in
  two unrelated-looking tests; a server importing two documents at once could have hit the same
  thing. Fixed in our JSBML fork. (#1972, #1973, issue #1971)

### Changed
- The `api` service no longer logs `Couldn't find any helper support the HTTP_Bearer challenge
  scheme.` once per authenticated request — 563 of the 592 warnings in a half-hour sample of the
  production log. Restlet emits it because the helper for that scheme ships in an extension we do
  not depend on and do not need; authentication reads the token directly and works. Filtered by
  message rather than level, because Restlet logs it through the same logger name VCell's own
  application messages use. (#1970, issue #1969)

### Notes for API consumers
`GET /api/v0/simdata/{user}/{simId}` now returns **404** where it previously returned **500** for a
simulation with no results. Clients that treated 500 as "no data" should treat 404 that way
instead; a 500 from this endpoint now means a genuine fault.

## [8.0.24.01] - 2026-08-15

**Highlights.** Nothing changes for anyone using VCell. One deployment per database now owns the
periodic database cleanup instead of all of them running it at once, and the five server images
that no site deploys any more are no longer built.

### Changed
- The periodic database cleanup is now opt-in, via `vcell.db.cleanup.enabled`, and exactly one site
  per database should enable it. dev, stage and prod all connect to the same Oracle instance, and
  each `db` service started a cleanup thread unconditionally — so all three ran the same cleanup
  every 15 minutes over the same rows. None of that work is site-scoped: it removes simulations,
  math descriptions, geometries, simulation contexts and models that no document anywhere
  references, so the second and third site clean nothing extra and only add contention to a delete
  that already fails a few times a day with `ORA-02292`. Both outcomes are logged at startup, so a
  site that is not cleaning says so rather than saying nothing. (#1962, issue #1961)

### Removed
- The five per-service server images — `vcell-api`, `vcell-data`, `vcell-db`, `vcell-sched` and
  `vcell-submit` — are no longer built, and their Dockerfiles are deleted. The consolidated
  `vcell-service` image was published alongside them so the deployment could move one service at a
  time; stage moved at 8.0.15.01, dev and prod since, so every release had been building five
  images for nobody. The per-service log4j configurations stay, because the consolidated image
  reads all five and selects by name. (#1959)

### Added
- The announcement text for the 8.0.23 production deployment, under
  `release-notes/announcements/`. A changelog records what changed; this records what users were
  told. (#1960)
- Internal: the release merge gate accepts a fast lane that ci.yml deliberately skipped. A
  documentation-only release PR reports its build and test jobs as skipped, which the gate had
  treated as missing and waited out. It now requires two independent signals — the gate itself
  decided, and the change really is documentation-only — before accepting them. (#1957)

### Notes for API consumers
No API changes.

## [8.0.23.01] - 2026-08-14

**Highlights.** Starting a SpringSaLaD simulation no longer sets every other simulation already
running in the same application to "never ran". Because SpringSaLaD runs take days, this was a
reliable way to lose track of work in progress. Rule-based applications were affected the same way.
Separately, the desktop client's log file now contains the errors the client logs — until now they
went somewhere no user could reach, which is why a log sent with a problem report so often showed
nothing.

### Fixed
- Starting a SpringSaLaD simulation set every other running simulation in the same application to
  "never ran", and stranded the job already on the cluster. Running a simulation saves the document;
  saving re-saves the math if it differs from the stored copy; and a new math re-keys every
  simulation in the application, each of which keeps its results only if it can be tied back to the
  edition that produced them. Generated particle math never compared equal to its own saved form, so
  that happened on every save, with no edit of any kind. Three values were being generated but never
  written — the operand of a create or destroy action, a bond length on reactions that do not have
  one, and initial-condition coordinates beyond the dimensions the geometry has — so the difference
  was invisible in the saved file and visible only to the comparison. Rule-based applications shared
  the same code and the same fault. (#1952)
- A simulation that was still running lost its results when the math was edited, because the check
  that decides whether an edition can be tied to its predecessor required results to already exist,
  which a run in progress does not have. A simulation still on the cluster now keeps that link.
  (#1952)
- Two maths differing only in which particles a reaction acts on compared as identical, so such an
  edit was silently not saved. (#1952)
- The desktop client's log file contained no errors. The client redirects its console into
  `<vcellHome>/logs/vcellrun_<site>.log`, but the logging framework wrote to the console as it was
  before the redirect — for an installed application, nowhere — so only directly printed lines
  reached the file and every stack trace was lost. Compounding it, the client had been running under
  a logging configuration shipped inside a third-party library rather than one of its own. Both are
  fixed, and the file is now written as it is produced rather than only at exit, so a log sent
  mid-session or after a crash is complete. (#1955)

### Notes for API consumers
No API changes.

## [8.0.22.01] - 2026-08-14

**Highlights.** Nothing changes for anyone using VCell. The sim-data service can run its Python
again — it had been calling Poetry in a container where Poetry cannot read its own configuration —
and a good deal of Python that no service reaches has been removed. Builds are faster and the
images are smaller.

### Fixed
- The sim-data service could not run its Python helpers. Every call site invoked `poetry run
  python`, but the deployed container runs as an unprivileged user while Poetry's configuration
  file is readable only by root, so Poetry exited with a permission error before reaching Python.
  Which interpreter to use now comes from `vcell.python.executable`, a setting that already existed
  and was already being supplied to that service but which nothing read. Where it is not set the
  behaviour is unchanged. (#1946)
- The Linux solver bundle was extracted with a `tar` option that BSD `tar` rejects, so on macOS the
  build printed an error, carried on green, and left the bundle unextracted. It is now unpacked the
  same way the macOS and Windows bundles already were. (#1948)

### Removed
- An unreachable Python bridge and the plotting code it fed. `CLIPythonManager` maintained an
  interactive Python session that nothing called, and the four plotting entry points behind it were
  reachable only through it or through a command-line dispatcher that nothing invokes. The one live
  path — validating an OMEX archive during SED-ML export — is unaffected and still covered by its
  tests. (#1947)
- Dependencies declared twice. The Python package now leaves `biosimulators_utils` to declare the
  libraries it owns, rather than pinning them again; one of those pins had been holding a library a
  release behind for no recorded reason. (#1949)
- Development-only Python packages from the runtime images, along with a download cache that the
  running services never read. Test and type-checking tools were being installed into production
  containers, in one case at two different versions. (#1950)

### Changed
- Dependency resolution during the build no longer asks five repositories that do not have an
  artifact before asking the one that does, and the dependency cache now updates instead of being
  written once and never refreshed. Measured across the build and test jobs, roughly half the time.
  (#1945)

### Notes for API consumers
No API changes.

## [8.0.21.01] - 2026-08-14

**Highlights.** MovingBoundary simulation results can be read at every saved time again, rather
than only the earliest few. Separately, the REST service finds the message broker again, which
restores parameter estimation and export status on any site that has completed the configuration
rename.

### Fixed
- MovingBoundary results were unreadable at almost every time point. The requested time comes from
  the `.log` file, which the solver writes with six significant digits, while the times stored in
  the `.h5` file are full doubles — so a request for `0.122269` had to find `0.1222685102809653`.
  The reader required them to agree within `1e-8`, which almost none of them do: on a 386-timepoint
  simulation, 20 times were readable and 366 failed with "No time group found", a message that reads
  like missing data rather than a rounding difference. The nearest saved time is now used, with a
  bound that scales with the magnitude of the time. Verified by reading every time in a real
  simulation's `.log` from its `.h5`: 20 of 386 before, 386 of 386 after. (#1941)
- The REST service could not reach the message broker on sites that had completed the configuration
  rename, and retried `localhost:5672` indefinitely while the broker sat elsewhere. It derived the
  address from two names the deployment no longer supplies, and the defaults made the failure quiet.
  This affected parameter estimation and the export request and status flow, not only the log.
  (#1942, #1943)

### Notes for API consumers
No API changes.

## [8.0.20.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell. The consolidated service image no longer
ships placeholder values for settings the deployment is expected to supply, so a setting that is
missing is reported as missing when the service starts, instead of starting normally and failing
later at the point of use.

### Removed
- 53 placeholder environment defaults from the consolidated `vcell-service` image —
  `db-url-not-set`, `/path/to/external/simdata/` and the like. The five per-service images could
  carry these safely, because each declared only the settings its own service used. One image
  serving all five means every service inherits every other service's placeholders: measured
  against the running deployments, `api` picked up 40 and `db` 44, almost all for properties
  those services never read. A placeholder is also worse than an absent value in two ways — it
  beats the default the code would otherwise supply, and it satisfies the "is it set?" half of
  startup validation, so a genuinely missing setting fails later complaining about a malformed
  value rather than a missing one. Every service's required properties were resolved against the
  running containers first, confirming that none of them depended on a placeholder. (#1939)
- `VCELL_JMS_REST_PSWDFILE` from the submit image, left behind in 8.0.17.01 when the property
  itself was removed. (#1939)

### Fixed
- `vcell.primarySimdatadir.external` is required by the sim-data service but was set in no
  deployment overlay, satisfied only by the image placeholder — a path that would have been
  wrong had anything used it. Its readers are all in the submit service, which supplies the real
  value. The sim-data service is now given the same one. (#1939)

### Notes for API consumers
No API changes. A deployment that supplies every setting sees identical behaviour; one that has
been relying on a placeholder now fails at startup with the name of the setting it is missing.

## [8.0.19.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell. Server configuration now has one name
per setting instead of two. The compatibility layer that let the services keep reading the
historical short names — `dburl`, `serverid`, `jmshost_int_internal` — is removed, along with
the 154 such names the images still declared.

### Removed
- The legacy environment-name fallback. `EnvironmentConfigProvider` carried a table of 80
  historical names consulted after the standard forms, so that services could keep reading the
  configuration the deployment had always supplied while the deployment migrated at its own
  pace. Every one of those names now has a modern equivalent in the ConfigMaps, the deployment
  manifests and the images, verified resolving in running containers before the table was
  deleted. (#1937)
- 154 legacy environment names across the six service images. A name nothing resolves is worse
  than no name at all. (#1937)

### Notes for API consumers
No API changes. Configuration is supplied under the same names the services have been reading
since 8.0.15.01; only the older aliases are gone.

## [8.0.18.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell. The consolidated service image now
supplies configuration under the same modern names as everything else, which was the last piece
missing before the legacy name fallback can be retired.

### Fixed
- The consolidated `vcell-service` image defined its configuration only under the historical
  short names, while the ConfigMaps, the deployment manifests and the five per-service images
  had all gained modern equivalents. It is the image the services actually run, so a setting
  reachable only by its old name was still relying on the compatibility fallback. 75 modern
  names added, each with the same value as the name beside it. (#1935)

### Notes for API consumers
No API changes. Deployment configuration is unchanged; both names are set and resolve to the
same value.

## [8.0.17.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell. Configuration is now supplied under one
set of names end to end, a missing or wrong secret path is reported at startup instead of
surfacing later as an unreadable password, and the HTTPS support in the legacy API — dead since
the ingress began terminating TLS — is removed along with the keys it needed. CI stops
re-analysing code it has already analysed.

### Added
- Every legacy environment variable the images define now has an `UPPER_SNAKE` twin carrying the
  same value, matching the names the deployment supplies. This is the last of three layers, and
  it means no service setting is reachable only by a legacy name. (#1931)
- A `FILE` property type. `PropertyLoader` already checked directories and executables at
  startup but had no way to say "this file must exist and be readable", so every secret path was
  unchecked. Five now use it: the database and JMS password files, the HPC ssh key, and the two
  JWT signing keys. (#1932)

### Removed
- HTTPS support in the legacy API, and the keystore configuration it required. It ran only when
  the service was asked for `https`; every deployment asks for `http` because the ingress
  terminates TLS, and the keystore file is not mounted in any container. A JKS keystore whose
  password was itself encrypted with the database password goes with it. (#1932)
- `vcell.jms.rest.pswdfile`, which appeared in one service's required-property list and was read
  by nothing. (#1932)

### CI
- CodeQL analyses a language only when the change touches a file of that language, and skips a
  merge whose tree was already analysed on the branch. The Java analysis compiles the whole
  project and takes 8–10 minutes; three of the five preceding merges touched no Java. The weekly
  full scan is unaffected — it re-analyses everything against current queries, which no
  per-change filter should be able to suppress. (#1933)

### Notes for API consumers
No API changes. The legacy API has never served HTTPS in any deployment; TLS is terminated by
the ingress, as before.

## [8.0.16.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell. This release finishes what 8.0.15.01
started: the five server services no longer receive their configuration as a wall of `-D` flags,
because they read it from their environment directly. 157 flags and 59 placeholder defaults are
gone, and a service that is missing a required setting now says so at startup instead of booting
on a value like `db-url-not-set` and failing later. CI also stops re-running the test suite on
merges that changed nothing it had not already tested.

### Changed
- The five service Dockerfiles no longer pass 157 `-D` flags whose only purpose was renaming
  container environment variables into system properties. What remains is the handful that are
  not renames — values fixed by the image layout rather than the deployment. Both the individual
  images and the consolidated `vcell-service` image now pass identical flags per service. (#1927)
- `sched` now honours `vcell.slurm.cmd.*`. Its Dockerfile never passed those flags, so it
  silently used built-in defaults while the deployment's `slurm_cmd_sacct` and friends were
  ignored — which mattered once job-status reconciliation moved into `sched`. Reading the
  environment directly closes it. (#1927)

### Fixed
- A missing required setting now fails at startup naming the property, rather than starting the
  service on a placeholder. `ENV dburl="db-url-not-set"` satisfied the startup check, so a
  service with no database URL configured would boot and then fail trying to connect to a URL
  literally called `db-url-not-set`. 59 such placeholders are removed, for exactly the settings
  each service declares as required. (#1927)

### CI
- The fast lane is skipped when it has nothing to test: a merge whose tree is identical to the
  branch that already passed it, or a change touching only documentation. It fails open, and
  still runs whenever master has moved — the case where post-merge testing can actually catch
  something. (#1925)

### Notes for API consumers
No API changes. Deployment configuration is unchanged: services still read the same environment
variable names they always have.

## [8.0.15.01] - 2026-08-13

**Highlights.** Nothing changes for anyone using VCell; this release is entirely about how the
server services are configured and packaged. Each service used to receive its configuration as
a wall of `-D` flags whose only job was renaming environment variables the container already
had — 98 of them across five services, and the reason five nearly identical Dockerfiles had
drifted into 804 lines. Services can now read that configuration directly from their
environment, and the five images are consolidated into one that selects a service by argument.
A misspelled setting, which used to be silently ignored, is now reported.

### Added
- `EnvironmentConfigProvider`: standalone services resolve configuration from their environment
  using the same naming rules MicroProfile applies, so the legacy services and vcell-rest answer
  to the same variable names instead of each needing its own. Existing `-D` flags still take
  precedence, so services can migrate one at a time. (#1920)
- A single `vcell-service` image serving api, data, db, sched and submit, choosing one by its
  first argument. Published alongside the five images it will replace; no deployment refers to
  it yet. (#1920)
- Unrecognised `VCELL_*` environment variables are reported at startup with the nearest matching
  property — `VCELL_SERVER_DBCONNECTUR` now says "did you mean vcell.server.dbConnectURL". A
  misspelling previously resolved to nothing and the property quietly took its default, so a
  service ran on configuration nobody intended while the deployment file read as though it were
  set. Advisory by default; `-Dvcell.config.strictEnvironmentNames=true` makes it fatal. (#1920)

### Fixed
- Startup validation resolves each declared property rather than enumerating configuration
  names. An environment variable cannot be reversed into a property name, so the old check would
  have reported environment-supplied configuration as missing and failed startup on settings that
  were in fact present. (#1920)
- `sched` and `submit` no longer disagree about the sim broker's internal port; both use 61616,
  which is what `activemqsim` listens on and what every deployment sets. (#1920)

### Changed
- `CI-full` no longer opens an interactive tmate session when a job fails. Both were left over
  from earlier debugging and held a runner until it timed out — including in `tag-and-push`, the
  job that creates the image tags every deploy pulls. (#1920)

### Notes for API consumers
No API changes. The `vcell-service` image is additive and unreferenced; the five existing service
images are unchanged and still published.

## [8.0.14.01] - 2026-08-13

**Highlights.** When a simulation is killed on the cluster, VCell now says why. A job the
scheduler ends — out of time, out of memory, node lost, preempted — never gets to report
back, so previously it sat "running" until a ten-minute silence timer failed it with
"solver stopped unexpectedly". VCell now asks slurm directly and reports the actual reason
within a minute, and a job cancelled on purpose is recorded as stopped rather than as a
failure, so a deliberate stop no longer looks like something went wrong with the model.

### Fixed
- A simulation ended by the cluster is reported with its real cause — `TIMEOUT`,
  `OUT_OF_MEMORY`, `NODE_FAIL`, `PREEMPTED` — instead of `failed: timed out` ten minutes
  later. For a SpringSaLaD run that reached its per-task time limit, this is the difference
  between knowing what happened and looking for a fault in the model. (#1917)
- A job cancelled on the cluster is recorded as **stopped**, not failed. Cancelling is
  deliberate, and reporting it as an error told the person who asked for it that something
  had gone wrong. A user's own stop was never affected. (#1914)
- Job states the scheduler reports were being misclassified: only the state literally named
  `FAILED` counted as a failure, so a job ended by `TIMEOUT` or `OUT_OF_MEMORY` read as
  though it were still running, and `OUT_OF_MEMORY` was not recognised at all. (#1915)
- Tracking of running cluster jobs no longer survives on a text file that could be
  corrupted or truncated. It is rebuilt from the database, so a restart recovers correctly
  on its own. The file had a defect that silently dropped every job listed after a damaged
  line, which is fixed and then removed entirely. (#1909, #1917)
- Job status is read once through a single shared query rather than a second hand-written
  one, so a multi-task SpringSaLaD run no longer trips a parsing fault, and a recycled
  cluster job id cannot be mistaken for the job that previously held it. (#1915)
- Hundreds of spurious `PROPERTY: … not marked required` errors per hour. The message was
  accurate — those services were fetching properties they had never declared — so the
  declarations were completed rather than the message silenced. A missing value now fails
  at startup, naming itself, instead of at first use. (#1918)

### Changed
- Cluster job status is read as structured output (`--json`) rather than parsed from
  columns, so the steps of a multi-task job arrive nested inside it rather than as rows to
  be filtered, and a slurm upgrade that moves a field is detected instead of misread. Job
  liveness is still read from the compact text form, which is far smaller for the one
  question it answers. (#1916)
- If slurm's accounting service is unavailable, VCell falls back to asking the scheduler
  directly for what it still holds in memory, and says so. Previously that outage silently
  produced no failures at all — indistinguishable from every job being healthy. (#1916)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the generated Java,
  Python and TypeScript clients are unaffected.
- A simulation cancelled on the cluster now reports `SchedulerStatus.STOPPED` where it
  previously reported `FAILED`. Anything treating "not completed" as "failed" should treat
  stopped as a third outcome.

## [8.0.13.01] - 2026-08-12

**Highlights.** Simulation results stored in HDF5 — Chombo and MovingBoundary — can now be
read on an Apple-silicon Mac. Both readers used a JNI binding with no arm64 build, so every
such read threw `UnsatisfiedLinkError` and the only way through was a `linux/amd64`
container; the read paths are now pure Java. Chombo meshes are also correct and far smaller:
a whole voxel meeting a cut cell no longer leaves an unshared face, so surface extraction
stops reporting interior walls as though they were the domain surface. On the server side,
a JVM sizing mistake that had been masked for six months by an hourly restart is fixed, and
the Java debug agent is no longer switched on by default in every service.

### Fixed
- Chombo and MovingBoundary results read through the pure-java `io.jhdf` library rather than
  the native `ncsa.hdf` binding, which has no arm64 build. Reading a stored result no longer
  requires a machine with that library built, and the explicit "skip on macos arm64" guards
  are gone. (#1903, #1906)
- Chombo cut cells are written as polyhedra, so a face shared with a neighbouring whole voxel
  is genuinely shared rather than appearing once as a quad and once as two triangles. Interior
  walls are no longer extracted as domain surface, the non-manifold edges along them are gone,
  and the mesh is roughly an order of magnitude smaller. Completes #1896. (#1900)
- Server JVMs no longer size their heap larger than their container can hold. With
  `MaxRAMPercentage=80` on a 2000Mi limit the heap alone could reach 1600Mi against ~700Mi of
  non-heap, so the kernel killed the container while the Java heap was ~95% free — which also
  meant `HeapDumpOnOutOfMemoryError` could never fire, and the cause stayed invisible. Heap is
  now 50%, an idle JVM returns memory rather than accumulating garbage, and native memory
  tracking is on so the remaining footprint can be accounted for. (#1899)
- The BMDB nightly reports its result. It ended in an unconditional `return 0`, and its only
  alarm compared against `"$(cat report.md)"` — the file's contents used as a filename — so it
  passed whatever it found. (#1901)

### Changed
- The Java debug agent (JDWP) is opt-in rather than always-on. A JDWP listener authenticates
  nobody: whoever reaches the port can invoke methods, read and write fields and load classes.
  Set `VCELL_DEBUG_OPTS` and restart the service to enable it for a session. Note it cannot be
  attached to a running JVM — `libjdwp` provides only `Agent_OnLoad` — so a heap dump, JFR
  recording or thread dump via `jcmd` remains the way to inspect a process without restarting
  it. (#1904)
- HDF5 table exports are written with the pure-java writer. `ASCIIExporter` keeps the native
  writer deliberately: it streams a dataset one time slice at a time, and `io.jhdf` can only
  write a dataset whole. (#1907)
- `io.jhdf` 0.8.4 to 0.13.0, required for slice reads of chunked datasets, which MovingBoundary
  needs and 0.8.4 refuses. Adds one transitive dependency, `com.ning:compress-lzf`. (#1906)

### Added
- `tools/release/` — the scripts the release procedure depends on, checked in next to the
  deploy skill rather than living in a scratch directory. They gate on every required check
  being present and green, on regression passing for the exact commit being tagged, and on
  CI-full's `tag-and-push` having produced the image tags a deploy pulls. (#1898)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the generated Java,
  Python and TypeScript clients are unaffected.
- The HDF5 files VCell writes are unchanged in structure. What changed is the library used to
  read and write them, so anything reading VCell's HDF5 output needs no adjustment.
- Anything that relied on a debug port being open on a VCell service will no longer find one.

## [8.0.12.01] - 2026-08-11

**Highlights.** API access tokens are no longer written to the server logs. VCell builds
its SQL by string concatenation, so a token passed as a value ended up in the statement
text, and the database layer logged whole statements — 40 live tokens reached the alpha
site's logs over seven days before this was found. Separately, server-side VTU generation
through the Python VTK service has been silently broken since July 2023: every mesh was
"written" to a directory path instead of a file, so Chombo, smoothed finite-volume and
comsol meshes never appeared. Both are fixed.

### Fixed
- API access tokens are no longer logged. Per-statement SQL logging moved from DEBUG to
  TRACE, so it is off unless an operator opts in; the statements that remain at ERROR or
  INFO — where an unexpected row count is a genuine anomaly worth reporting — keep their
  level and have their values masked. This was not limited to debug builds: the ERROR
  path fires regardless of log level. (#1892)
- The Python VTK service writes each mesh to the requested file rather than to its parent
  directory. Broken since the thrift-to-CLI refactor in July 2023, which made the write a
  silent no-op and left the caller failing with "No such file or directory". Affects
  Chombo volume and membrane, smoothed finite-volume, and comsol meshes; MovingBoundary
  was unaffected because its VTU writer is pure Java. (#1893)
- Chombo cut cells are tetrahedralized from their own faces, so a cut cell's tetrahedra
  cover exactly the cell's own volume and the mesh stays watertight. (#1896)

### Added
- Field viewer (flag-off): Chombo solutions render through the VTU seam, including static
  embedded-boundary meshes with mixed cell types. (#1890)
- Field viewer (flag-off): lab-frame point plots and moving-domain statistics for
  MovingBoundary runs. (#1891)

### Changed
- Field viewer (flag-off): a MovingBoundary run no longer boots with its geometry and
  field data drawn from different time points. (#1889)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the generated Java,
  Python and TypeScript clients are unaffected.
- Operational note, not an API change: tokens already captured in existing log storage
  remain valid until they expire. This release stops new ones being written; it does not
  invalidate what was already recorded.

## [8.0.11.01] - 2026-08-10

**Highlights.** SpringSaLaD simulation results open again. Since 8.0.6.01, viewing
the results of any SpringSaLaD run whose solver output lacked a `SiteIDs.csv` failed
outright with `DataAccessException-f != cbit.vcell.parser.Expression`, taking the
whole results viewer down rather than just the legend. Separately, a long-running
simulation stopped by its configured time limit now says so: the message used to
read "solver stopped unexpectedly, solver exited (code=124)", which describes a
crash, when in fact the run was healthy and had simply exhausted the time it was
allotted — a distinction that cost a user four days of waiting to discover. On the
server side, the data service no longer opens a JMS connection per data event, and
the messaging framework gained an Artemis implementation.

### Added
- `VCMessagingServiceArtemis`, an Artemis implementation of the `VCMessagingService`
  framework, alongside the existing ActiveMQ Classic one. The optimization bridge in
  `OptimizationBatchServer` — the one caller that had been using hand-rolled JMS —
  now goes through it, and so gains the bounded failover and `JmsFailoverWatchdog`
  supervision every other messaging path already had. The wire contract is
  unchanged: JSON text on `opt-request` and `opt-status`. (#1872)
- Field viewer (flag-off, #1883): MovingBoundary runs render as body-fitted,
  time-varying 2D geometry, with the solver's own mesh shown as computed. Picking,
  time series and statistics are gated off for this mode, because per-cell ordinals
  are not stable across time on a moving mesh.

### Changed
- A solver stopped by its per-task time limit now reports the limit and says the
  simulation did not fail, instead of "solver stopped unexpectedly". Exit code 124
  is what `timeout` returns when it kills the process it wraps, and every Langevin
  task runs inside one. The limit itself is unchanged and remains a deployment
  setting. (#1881)
- The VTK.wasm bundle is built and released by
  [virtualcell/vcell-vtk-wasm](https://github.com/virtualcell/vcell-vtk-wasm); this
  repository consumes the published release, and its golden test now validates the
  artifact VCell actually ships rather than a locally built one. (#1824)

### Fixed
- SpringSaLaD simulation results open again. The site radius is an `Expression` in
  the math description and a `double` on the trajectory side, and the legend passed
  the `Expression` straight to a `%.5f` format — an `IllegalFormatConversionException`
  that propagated out of the results viewer's constructor. Affected any run without a
  `SiteIDs.csv`, which is where the model-side naming path runs. A radius that cannot
  be evaluated now leaves the site unnamed rather than aborting the legend. (#1882)
- The data service no longer opens a JMS connection for every data event. Each
  event built its own producer session, which connects eagerly — measured at 209
  connections in a single minute for one user browsing simulation data. Sends now
  take a JMS session of their own from the shared connection, which also removes the
  concurrent `createProducer`/`send`/`commit` race on a session shared across the
  pooled consumers' worker threads. (#1880)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the generated
  Java, Python and TypeScript clients are unaffected.
- `SimulationMessage.WorkerExited(int)` returns different text for exit code 124.
  Anything matching on the literal string "solver exited (code=124)" should instead
  use `SimulationMessage.describesTimeLimit(String)`.

## [8.0.10.01] - 2026-08-10

**Highlights.** Editing a SpringSaLaD model now behaves correctly when the model
is saved. Comparison of two SpringSaLaD math descriptions was never implemented —
three of its methods returned a hard-coded "not equal" — so VCell could neither
tell that a molecule, site or bond had changed nor tell that it had not. Changes
to site radius, diffusion rate, colour, internal links, the 2D flag, and reaction
subtype/condition are now compared properly, and each of the three outcomes has
the consequence it should: an identical math is recognised as identical, an
equivalent one keeps existing simulation results attached, and a genuinely
different one hides results that no longer correspond to the math. A comparison
that fails now also reports *which* object and attribute differ, rather than only
that something did. Separately, an ActiveMQ client setting that could silently
drop RPC replies — leaving the caller to wait out its full timeout — is fixed.

### Added
- SpringSaLaD math descriptions report their differences: `MathCompareResults`
  carries a list of (path, attribute, old, new) entries, so a non-equivalent
  result names the molecular type, site or jump process that changed. (#1873)
- `docs/architecture-layers.md` — the responsibilities of, and permitted
  dependencies between, the biological, mathematical and solver layers, with each
  rule marked as stated or inferred so the inferred ones can be corrected. (#1873)
- Field viewer (flag-off, #1868): 2D simulation results, using the same
  deformation convention as 3D via `boundarySmoothingOn`, with orthogonal pan and
  zoom; 1D results explain themselves in a dialog rather than failing.
- `docs/MESSAGING.md` — the three brokers, the three client stacks, and why
  Artemis is the intended destination for all of them. (#1864, #1870)

### Changed
- Field viewer (flag-off, #1866): default boundary smoothing is now 16
  iterations, and the enable flag is discoverable in the installed
  `.vmoptions` file instead of having to be known in advance.
- `cbit.vcell.math` no longer imports anything from the biological or solver
  layers — 18 violations to zero, enforced by a test that also fails when an
  accepted exception goes stale. SpringSaLaD scalars in the math layer are now
  `Expression`s rather than raw doubles, and `.lngv` solver-input writing moved
  out of the math classes into `LangevinLngvWriter`, which fails loudly when a
  value does not resolve to a number. (#1873)

### Fixed
- The ActiveMQ client no longer decides for itself whether a temporary queue
  still exists. It answered from its own advisory-populated state rather than
  from the broker, so a connection that had not yet heard about someone else's
  reply queue refused to publish to it while it was alive — measured at 3.4 ms
  after creation, with the genuine removal advisory arriving 60 s later. Because
  a connection is opened per message, RPC replies could be dropped and the caller
  would wait out its entire timeout. (#1871, issue #1863)
- `is2D` on a SpringSaLaD molecular type now survives a save and reload. It was
  read back with `Boolean.getBoolean`, which reads a system property rather than
  the stored token, and it had no XML path at all despite its tag being
  declared — so it always came back false. (#1873)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the
  generated Java, Python and TypeScript clients are unaffected.
- `RuleAnalysis` and `RuleAnalysisReport` moved from `org.vcell.model.rbm` to
  `cbit.vcell.math`, and the BNGL writing methods that take math types moved from
  `RbmUtils` to a new `ParticleBnglStringWriter`. These are internal Java types,
  not part of the REST surface, but they are a source-breaking change for anything
  compiling against `vcell-core`.
- `RulebasedTransformer.compareOutputs`, which cross-checked VCell's generated
  NFSim XML against BioNetGen's, has been removed. It was unreachable, and its
  loss is noted in `docs/nfsim-abstractions.md` as worth resurrecting as a
  maintained tool.

## [8.0.9.01] - 2026-08-08

**Highlights.** Experimental 3D field viewer feature release — everything in it
is behind `-Dvcell.fieldViewer.enabled=true` and invisible in normal use. The
browser-based viewer for finite-volume results now renders VCell's display
convention faithfully: the volume mesh's boundary vertices are smoothed, so
boundary cells are distorted hexahedra reaching the smoothed surface, and the
shell, the cut plane and the on-screen statistics all derive from that one
mesh. The viewer gains run labeling, a color bar, tick-labeled axes, an
orthogonal cut plane, value-under-mouse picking with click-to-plot time
courses, and two documented statistics families.

### Added
- Field viewer (flag-off, #1860): each viewer window is labeled with its
  simulation's `model::app::sim` name and `SimID`, in the page and the browser
  tab; the canvas now shrinks with the window so several viewers tile on one
  screen.
- Field viewer (flag-off, #1861): color bar and camera-tracking tick-labeled
  axes, both with toggles; an axis-aligned cut plane implemented as a clip of
  the deformed display mesh — the cut face is flat and sharp and its rim lies
  on the smoothed surface at every smoothing setting; value under the mouse
  (plain-JS lattice ray walk, crop-aware) with click-to-plot of a picked
  point's full time course; a Stats button plotting per-variable spatial
  min/mean/max over time; and a live cropped-region readout
  (min / volume-weighted mean / max / volume of the smoothed mesh).
- Field server (loopback, flag-off): `/timeseries` and `/stats` endpoints
  reduce time-course and spatial-statistics queries server-side through the
  same `VCDataManager.getTimeSeriesValues` path as the desktop's own plots;
  `/info` now carries the simulation's display name and job index. (#1861)
- Custom VTK.wasm bundle v1.2.0 (vcell-vtk-wasm): marshals the volumetric clip
  filters and the statistics operators, and adds `vtkVCellDeformGridToSurface`,
  the write-back filter that produces the deformed display mesh. (#1861)

### Notes for API consumers
- No `/api/v1/` schema changes; `tools/openapi.yaml` is unchanged and the
  generated clients are unaffected. The new endpoints exist only on the desktop
  client's loopback field-viewer server, which is off by default.

## [8.0.8.01] - 2026-08-07

**Highlights.** Backend stability release. A review of a day's production error
logs found a single export whose reported progress came out `Infinity`; JSON
cannot represent that, so the event was undeliverable, was redelivered forever,
and produced roughly 4,900 error lines a minute until the pods were rolled.
Fixing it exposed a chain of messaging problems behind it: a JMS connection and
temporary queue were opened for every message even when the consumer never used
them, every RPC opened another connection, and all RPCs shared one JMS session
that is not thread safe. The SED-ML export id collisions that had been failing
the nightly suite are fixed, and the Langevin solver is updated to 1.4.12.

### Added
- Internal: `-Dtest.only` to narrow the long sharded test suites when chasing a
  single case. (#1841)
- Internal: the 3D field viewer's web content is now packaged into the
  installers. The viewer itself remains a **flag-off proof of concept** and is
  not reachable in normal use. (#1829, #1854)

### Changed
- Langevin solver updated to 1.4.12. Logging configuration is now compiled into
  the native image and cannot be redirected at runtime; the 1.4.11 binary shipped
  without GraalVM logging metadata, which left its logging unreliable. (#1857)

### Fixed
- An export reporting non-finite progress no longer wedges event delivery. The
  progress value is clamped rather than dropped, and the divisions that produced
  `Infinity` are guarded — a geometry selection with no curves and no points made
  the denominator zero. (#1837, #1838)
- A JMS producer session now opens its connection on first use instead of in its
  constructor. Five of the seven consumers never send anything through the
  session handed to them, so they were opening a connection, session and
  temporary queue per message and using none of it. (#1842)
- RPC requests no longer open a second JMS connection just to build the request
  message. (#1844)
- Concurrent RPCs no longer corrupt each other. All request threads shared one
  `javax.jms.Session`, which is not thread safe, so one caller's commit could
  commit another caller's in-flight send. Each call now gets its own session.
  (#1845)
- Removing a message consumer now closes it. It was only asked to stop, leaving
  the broker dispatching to a consumer nobody read, where prefetched messages sat
  undelivered until the connection died. (#1847)
- Publishing to a topic no longer leaks a `MessageProducer` per message on
  sessions that live as long as the server. (#1850)
- `transportResumed` is logged at INFO only after a genuine interruption. It also
  fires on a first connect, which with a connection per message meant thousands
  of lines a minute against zero interruptions. (#1839)
- SED-ML export no longer produces documents with duplicate ids: every id is
  minted from one document-wide allocator, applications get unique ids when their
  names collide, and an `initialAssignment` is targeted when a species has no
  `initialConcentration`. (#1840, #1843, #1846)
- OMEX validation errors now appear in the exception message instead of being
  discarded. (#1827)
- Internal: JMS test classes no longer interfere with each other through
  ActiveMQ's JVM-global broker registry, and the simulated-outage test no longer
  poisons the service the other tests share. (#1853, #1856, #1835)

### Notes for API consumers
- No `/api/v1/` schema changes in this build; `tools/openapi.yaml` is unchanged
  since 8.0.5.01, and the generated Java, Python and TypeScript clients are
  unaffected.

## [8.0.7.01] - 2026-08-06

**Highlights.** Maintenance release. The desktop update alert no longer opens
behind the main window, and a cancelled or failed update check can no longer
stop VCell from starting.

### Added
- Internal: a `swing-debug` skill and supporting tooling for driving the desktop
  client during development. (#1834)

### Changed
- Internal: slurm submission gained the variables needed for the upcoming script
  refactoring, with the Langevin fixture and its tests updated to match. (#1794)
- Internal: the Dockerfile refreshes the apt index in the same layer as the
  install, so a cached layer cannot pair a stale index with a new install.
  (#1832)

### Fixed
- The update alert now stays on top: the update check runs before the GUI is
  built and is waited for, and a check that is cancelled or fails no longer
  prevents VCell from starting. (#1833)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [8.0.6.01] - 2026-08-05

**Highlights.** Desktop UI bug-fix release. Five reported client bugs are
fixed: the geometry viewer opening behind the main window and appearing
blank, a crash while sizing species-pattern text, PathwayCommons links
landing on the wrong site, Constructed Solid Geometry being offered for
2D geometries, and a failed import crashing instead of explaining itself.
The SpringSaLaD 3D viewer gains a species selector and MP4 export, login
no longer fails when a second client is already running, and a
third-party outage can no longer block CI.

### Added
- SpringSaLaD 3D viewer: per-species visibility selector and MP4 export of
  trajectory animations, plus a color correction. (#1814)
- Swing debug bridge — a developer tool for inspecting and driving the
  desktop client, **off unless `-Dvcell.debugBridge=true`** and bound to
  loopback only. Semantic `name=`/type selectors, deterministic waits,
  popup-free menu activation, JTree/JTable row interaction, component
  property inspection, and committed launch/CLI/scenario tooling under
  `tools/debug-bridge/`. (#1817, #1823, #1830)
- Internal: CI build of a custom VTK.wasm and a golden-file test for
  client-side WindowedSinc smoothing, feeding the upcoming web field
  visualization; not shipped in any release artifact. (#1812, #1822)
- Internal: test coverage for MathModel references on publications, which
  previously had none — every publication test passed an empty list. (#1828)

### Fixed
- Opening a geometry from the Database window's Geometries tab no longer
  puts the viewer behind the main window, and it now shows the geometry
  immediately. The window was never raised (only BioModel/MathModel windows
  were, via a path a geometry has no equivalent for), and its editor toggle
  started selected while no viewer had been opened, so the first click
  merely deselected it. (#1818, issue #1737)
- Client no longer crashes with a `NullPointerException` while sizing
  species-pattern text before the drawing canvas is displayable. The same
  fault existed at 17 call sites across the shape classes and was fixed at
  all of them. (#1820, issue #1749)
- PathwayCommons "Open Web Link" now opens the pathway's Reactome page
  instead of the PathwayCommons site root. (#1820, issue #1744)
- Constructed Solid Geometry is no longer offered for 1D/2D geometries,
  where it produced meaningless results; it is 3D-only. (#1820, issue #1739)
- A document import that produces nothing now reports what went wrong —
  naming the file, or noting that a remote fetch returned no usable
  content — instead of failing with a `NullPointerException`. (#1821,
  issue #1748)
- Login no longer fails when another VCell client is already running; the
  authentication callback server now binds its port up front rather than
  probing for a free one. (#1815)
- Pathway Commons searches in the model editor now time out instead of
  hanging when the service is slow or unreachable. (#1826)
- Internal: `SimulationDispatcherTest` flakiness (#1816), and
  `PathwaySearchTest` now skips when PathwayCommons, Reactome or NCBI is
  unreachable or failing, instead of failing the required CI check — a
  multi-hour third-party outage had been blocking every merge. (#1819, #1825)

### Notes for API consumers
- No `/api/v1/` schema changes in this build; `tools/openapi.yaml` is
  unchanged since 8.0.5.01, and the generated Java, Python and
  TypeScript clients are unaffected.

## [8.0.5.01] - 2026-07-31

**Highlights.** Hardens publications against the null publication-date bug
that broke every desktop-client login on production 8.0.0.03, and fixes
SpringSaLaD bond rendering so bonds stop at sphere surfaces.

### Added
- Internal: CI scaffolding for a custom VTK.wasm (WebGL2) build feeding the
  upcoming web field visualization; not shipped in any release artifact.
  (#1805, #1806, #1807, #1808, #1809)

### Fixed
- Publication date is now required end-to-end. A curator could clear the Date
  field in the webapp publication editor and save; the resulting `NULL`
  `vc_publication.pubdate` crashed every desktop client at login
  (`SimpleDateFormat.format(null)` NPE while sorting the published-models
  tree). The webapp form now requires the field, the REST API rejects a null
  date with 400, the declared schema is `NOT NULL`, and the client tolerates
  null dates from legacy rows (sorts last, renders `?` with a warning icon).
  (#1810)
- SpringSaLaD 3D viewer: bond edges are truncated by ball radius in world
  space, so bonds stop at sphere surfaces instead of being drawn into the
  balls. (#1802)

### Notes for API consumers
- `createPublication` and `updatePublication` now return **400** when `date`
  is null — an additive `400` response in the OpenAPI spec (Java/Python
  clients regenerated, TypeScript client unchanged). No other `/api/v1/`
  schema changes in this build. A `NOT NULL` constraint on
  `vc_publication.pubdate` accompanies this in the production database.

## [8.0.4.01] - 2026-07-29

**Highlights.** The 3D Trajectory tab now appears for simulations run on the
cluster, not only for those run locally. The simulation box is also drawn with
hidden-line removal, so the edges behind the membrane or behind molecules no
longer show through them.

### Fixed
- The "3D Trajectory" tab never appeared for a SpringSaLaD simulation run
  remotely. The client's remote data controller had no delegation for the
  trajectory request, so the call fell through to a default that returned
  nothing and no request was ever sent to the server. Locally-run simulations
  reach the data through a different, correctly wired path, which is why they
  were unaffected. (#1798)
- The simulation box was drawn as a flat overlay on top of the scene rather
  than as part of it, so edges lying behind the opaque membrane or behind
  molecules were painted over them — misleading under parallel projection,
  where there is no perspective to say which way is farther. Box edges now take
  part in the same depth ordering as everything else and dim with distance.
  (#1798)

### Notes for API consumers
No API changes.

## [8.0.3.02] - 2026-07-29

**Highlights.** SpringSaLaD results gain a **3D Trajectory** tab: a movie
player that shows individual molecules moving over the course of a run, rather
than only the aggregate counts plotted elsewhere. It has play/pause, a frame
scrubber, adjustable speed, and rotate/zoom/pan, and it draws the simulation
box and the membrane for context. The viewer is drawn with ordinary Java 2D
graphics and needs no native 3D library, so it works everywhere VCell runs.

### Added
- A "3D Trajectory" tab in the SpringSaLaD results viewer: playback with
  play/pause, a frame scrubber, speed from 2 to 30 frames per second, a links
  toggle and a reset-view button, and a time and scene readout. Drag rotates,
  the wheel zooms, shift-drag or right-drag pans. Molecule colour can change
  from frame to frame, which is how a site's state is shown. (#1796)
- The per-particle trajectory the Langevin solver writes — the position of
  every site and the links between them, at each output frame of the first run
  — is now retrieved from the server. Until now it was written by the solver
  and never read; only the aggregate `.ida` and `.csv` results were served.
  (#1795)
- The simulation box and the membrane are drawn around the molecules, with
  toolbar toggles for each alongside the existing one for links. The framing
  is computed once from all frames together, so the scene does not jitter as
  it plays. (#1797)

### Fixed
- The trajectory was offered only for batch runs on the cluster, because the
  tab was tied to the presence of batch results. It is now offered whenever a
  trajectory exists, including single runs. (#1797)
- A simulation run locally could not find its own trajectory file. The desktop
  solver runs only the solver's simulate step and never its post-processing
  step, so the file is never renamed to the canonical name the server serves;
  the client now also looks in the solver's own output folder. (#1797)

### Notes for API consumers
No `/api/v1/` changes. Internally the data server gained a
`getLangevinTrajectory` call; it is declared with a default that returns
nothing, so other implementations of that interface are unaffected.

## [8.0.3.01] - 2026-07-29

**Highlights.** The dialog for sharing a model with other users was reworked.
It now shows which step to take, tells you when you have unsaved changes, and
revoking someone's access actually clears them from the list. Separately,
geometry sizes in the simulation summary no longer show floating-point noise
such as `0.10000000007 microns`.

### Fixed
- Revoking a user's access in the sharing dialog did not appear to take
  effect. Removing the last remaining name switched the dialog to "private"
  rather than leaving an access list with nobody on it, so the change did not
  read as a removal. (#1745)
- Geometry sizes in the simulation summary were printed with the full
  floating-point expansion — `0.10000000007 microns` where `0.1` was meant.
  They are now shown to six decimal places. A size smaller than that displays
  as `0`; no geometry in practice is that small. (#1784)

### Changed
- The sharing dialog's buttons are now "Confirm Changes" and "Cancel", and
  Confirm stays disabled until something has actually changed, so it is
  visible whether there is anything to save. The button that drops a user
  reads "Revoke Access", and the name field shows placeholder text saying what
  belongs in it. (#1745)

### Added
- Internal: the five desktop installers are built in parallel, one platform
  per machine, with the macOS notarization overlapping the Windows and Linux
  builds instead of following them. The installer stage of a release goes from
  roughly 50 minutes to about 8. (#1787)
- Internal: the regression suite is now a merge-queue gate only. It had been
  declared on pull requests through a trigger that fires only when a draft is
  marked ready, so a pull request opened as ready was expected to produce a
  check that could never run, and was blocked from merging with no way to
  satisfy it. (#1788)
- Internal: CodeQL analysis of the Java code builds without running tests,
  cutting about 17% from the scan. (#1789, #1790, #1791)

### Notes for API consumers
No API changes.

## [8.0.2.07] - 2026-07-27

**Highlights.** Sixth hotfix on the 8.0.2 line, and a **server-only** deploy.
Fixes an HTTP 500 (`ORA-01489`) that broke `GET /api/v1/vcInfoContainer`
entirely for users whose visible models include one with many simulations.

### Fixed
- `getVCInfoContainer` no longer 500s with `ORA-01489: result of string
  concatenation is too long`. The issue #1746 `simKeys` aggregation used an
  Oracle `LISTAGG` subquery whose `VARCHAR2` result (4000-byte cap) overflowed
  for a model with ~450+ simulations. `simKeys` are now fetched as raw
  `(modelRef, simRef)` rows and grouped in Java — no length limit, and one
  grouped query per ~1000 models instead of a per-row subquery. Oracle-only;
  Postgres `string_agg` (dev/test) was never affected. (#1782)

### Notes for API consumers
- No `/api/v1/` schema change and no wire-format change (`simKeys` values are
  identical, only the DB aggregation changed). Server-only fix; existing clients
  are unaffected.

## [8.0.2.06] - 2026-07-27

**Highlights.** Fifth hotfix on the 8.0.2 line. Fixes a desktop-client
`NullPointerException` in **model search** that affected a large fraction of a
real user's models against the 8.0.2 API. Reconstructing a BioModel's child
summary from the wire DTO left the per-simulation-context arrays null when the
DTO omitted an (empty) one; the search serialization indexes those arrays by
the sim-context count, so it crashed.

### Fixed
- Client-side reconstruction (`DtoModelTransforms.dtoToBioModelChildSummary`) now
  rebuilds the per-sim-context parallel arrays (`scAnnots`, `geoNames`, `geoDims`,
  `simNames`, `simAnnots`) as empty-but-correctly-sized arrays instead of null,
  matching the native database invariant so `toDatabaseSerialization()` (desktop
  search) and other consumers don't NPE. Also hardens the MathModel child-summary
  transform against null simulation-name/annotation lists. (#1780)

### Notes for API consumers
- No `/api/v1/` schema change. Client-side (generated Java client consumer) fix;
  the desktop client and server should run matching builds.

## [8.0.2.05] - 2026-07-27

**Highlights.** Fourth hotfix on the 8.0.2 line. Fixes a desktop-client
`NullPointerException` that aborted loading the model list
(`GET /api/v1/vcInfoContainer`) for real accounts: reconstructing native objects
from the summary DTOs crashed on models whose optional fields the database
legitimately leaves null. Found by round-tripping the full production data set
through the client transforms — 1481 of 6073 models failed before the fix.

### Fixed
- Client-side reconstruction (`DtoModelTransforms`) now null-guards three cases
  that occur in real data: a Geometry with no image reference (analytic geometry),
  a BioModel with no child summary, and a MathModel with no model-info summary.
  Each rebuilds the native object with the same null the database path produces
  instead of throwing. (#1778)

### Notes for API consumers
- No `/api/v1/` schema change. Client-side (generated Java client consumer) fix;
  the desktop client and server should run matching builds.

## [8.0.2.04] - 2026-07-27

**Highlights.** Third hotfix on the 8.0.2 line, replacing the
`GET /api/v1/vcInfoContainer` summary serialization with dedicated DTOs. The
8.0.2.02/03 fixes patched individual symptoms of serializing core domain objects
directly; this build eliminates the whole class of bug by introducing flat DTO
records whose fields, getters, and OpenAPI schema all agree. It also fixes a
remaining desktop-client `NullPointerException` on shared models — the client's
`hiddenMembers` came back null because the wire carried
`normalGroupMembers`/`hiddenGroupMembers` while the schema declared
`groupMembers`/`hiddenMembers`.

### Changed
- `GET /api/v1/vcInfoContainer` and the per-type summary endpoints
  (BioModel/MathModel/Geometry/VCImage `summary`/`summaries`) now serialize
  dedicated DTOs (`VersionRep`, `UserRep`, `GroupAccessRep` + `GroupMemberRep`,
  `PublicationInfoRep`, `PreviewRep`) instead of core domain objects. `GroupAccess`
  is a single record discriminated by a `type` string (`all`/`none`/`some`); user
  keys, version keys, and dates are plain strings / epoch-millis; the preview
  thumbnail is base64. (#1775)

### Fixed
- Shared-model summaries no longer crash the desktop client with a
  `NullPointerException`: the polymorphic `GroupAccessSome`/`hiddenMembers` path,
  whose serialized shape diverged from its own schema, is removed. (#1775)
- CD-sites deploy workflow: the `server_only` deploy no longer fails downloading an
  installer artifact it never built, and the `tmate`-on-failure steps that masked
  real errors were removed. (#1775)

### Notes for API consumers
- **Breaking `/api/v1/` schema change** on the summary endpoints. All three
  generated clients (Java / Python / TypeScript-Angular) were regenerated; the
  desktop client and server must run matching builds.

## [8.0.2.03] - 2026-07-27

**Highlights.** Second hotfix on the 8.0.2 line, completing the
`GET /api/v1/vcInfoContainer` stabilization. A VCImage whose preview thumbnail
could not be decoded caused a serialization NullPointerException that aborted the
whole (streamed) response mid-way, so the desktop client received truncated JSON.

### Fixed
- `GIFImage.getSize()` no longer throws when a preview gif cannot be decoded
  (`ImageIO.read()` returns null); it returns a null size so the `vcInfoContainer`
  response serializes completely. Also corrects a latent bug where image width was
  computed from the height. (#1773)

### Notes for API consumers
- No `/api/v1/` schema changes in this build. Server-side serialization fix only;
  no client regeneration required.

## [8.0.2.02] - 2026-07-27

**Highlights.** Hotfix on the 8.0.2 line. Restores `GET /api/v1/vcInfoContainer`
for clients whose visible model list includes a **shared** BioModel — the
`GroupAccess` polymorphic discriminator (`type`) was being omitted for shared-access
records, causing the desktop client to fail deserialization.

### Fixed
- `GroupAccessSome` (shared-model access) now serializes its `type` discriminator,
  matching `GroupAccessAll`/`GroupAccessNone`. Its field was `private` (no getter),
  so a shared BioModel's `version.groupAccess` serialized without `type` and the
  generated REST client threw `InvalidTypeIdException` on `/api/v1/vcInfoContainer`.
  (#1771)

### Notes for API consumers
- No `/api/v1/` schema changes in this build. Server-side serialization fix only;
  no client regeneration required.

## [8.0.2.01] - 2026-07-27

**Highlights.** A stability and desktop-UX release on the 8.0 line. Fixes a
crash (and incorrect metadata) in the ODE/PDE results viewers when a model was
edited while results were open (issue #1746), and overhauls desktop window
management so dialogs and child windows are OS-owned by their parent — they no
longer hide behind the main window on recent macOS and Windows. Internally,
`getVCInfoContainer` moved from legacy RPC to REST, and CI was re-architected
into a faster two-tier pipeline.

### Added
- Dev-only Swing debug bridge for live UI introspection during development
  (off by default). (#1750, #1757)

### Changed
- Desktop windows: child windows and dialogs are now natively owned by their
  logical parent, so they stay in front of it (and minimize/travel with it)
  instead of relying on `toFront()`, which modern macOS/Windows no longer honor
  for a background app. All dialogs are standardized on the DialogUtils path.
  (#1763, #1765, #1766, #1767, #1768, #1769)
- Migrated `getVCInfoContainer` from legacy RPC to REST
  `GET /api/v1/vcInfoContainer`. (#1759, #1761)
- Re-architected CI into a two-tier pipeline (fast lane + deferred, sharded
  regression). (#1752, #1753, #1754, #1755)

### Removed
- Legacy RPC `getVCInfoContainer` endpoint (replaced by the REST endpoint). (#1759)

### Fixed
- ODE/PDE results viewers: fixed a crash (NullPointerException) and wrong
  metadata when the model was edited or re-saved while results were open;
  viewer metadata now resolves against the submit-time model. (#1758, #1761)
- Structure rename: the name field now reverts to the real name when a rename
  is vetoed (e.g. a duplicate name) instead of keeping the rejected value. (#1756)

### Notes for API consumers
- `getVCInfoContainer` is now `GET /api/v1/vcInfoContainer`; the legacy RPC
  endpoint is removed. `BioModelChildSummary` and `MathModelChildSummary` gained
  a `simKeys` field. Java/Python/TypeScript clients were regenerated. (#1759, #1761)

## [8.0.0.03] - 2026-05-21

**Highlights.** Patch release on the 8.0.0 line accompanying the
SpringSaLaD GA public release event. BioNetGen BNGL imports now
preprocess tilde-prefixed bare digits into the `~s<digit>` form,
resolving a parser ambiguity with state labels.

### Changed
- BioNetGen BNGL import: rewrite tilde-prefixed bare digits to the
  `~s<digit>` form during parser preprocessing, e.g. `~0` → `~s0`.
  Adjusts how state labels in BNGL input are read into the
  rule-based model. (#1698)

## [8.0.0.02] - 2026-05-19

**Highlights.** A small follow-on on the 8.0.0 line. Tightens Langevin
(SpringSaLaD) simulation-options limits — lower defaults (total jobs
100 → 20) and new hard caps (max concurrent 20, max total 200) — to
reduce inadvertent cluster-resource consumption. Quick Run now refuses
multi-job Langevin configurations with a clear error rather than
failing later. Internal model code gains defensive null-checks and
extended `StructuralSite` support in link handling.

### Changed
- Langevin simulation-options limits and defaults:
  `DefaultTotalNumberOfJobs` lowered from 100 to 20; new caps
  `MaxNumberOfConcurrentJobs = 20` and `MaxTotalNumberOfJobs = 200`.
  The options panel now enforces the invariant `concurrentJobs ≤
  totalJobs` and clamps values above the new caps. Users who had
  previously set values above these caps will see them adjusted
  on next edit. (#1695)
- Quick Run blocks Langevin simulations configured with more than one
  concurrent or total job, with an explicit error dialog
  ("Concurrent Jobs not supported for Quick Run."). Previously the
  job would launch and fail later. (#1695)
- `initializeForSpringSaLaD` and the link-update logic in
  `SpeciesContextSpec` extended to handle `StructuralSite` as a
  `LinkNode` in addition to `MolecularComponentPattern`. Internal;
  builds on the Structural Sites work that shipped in 7.7.0.78. (#1695)

### Fixed
- Model issue-gathering now warns on links with null
  `SiteAttributesSpec`, null `LinkNode`, or null link endpoints,
  surfacing malformed-link errors at validation time instead of
  failing deep in SQL generation. (#1695)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.
- No database schema changes. (The `SpeciesContextSpecTable.java`
  diff is internal Java refactoring — `SpeciesContextSpec.internalLinkSet`
  was made `private` and call sites migrated to `getInternalLinkSet()`.)

## [8.0.0.01] - 2026-05-14

**Highlights.** First build of the 8.0.0 line. SpringSaLaD is now
enabled by default — particle-based reaction-diffusion modeling
transitions from an opt-in property to a first-class VCell modality.
This release also introduces a new Plot Options dialog and adds an
`admincli report` subcommand kit for period-bounded NIH-RPPR-style
usage reports. The MAJOR bump from 7.7 → 8.0 marks the SpringSaLaD GA
public release event; the underlying Structural Sites work that preceded
this build shipped in 7.7.0.78.

### Added
- New Plot Options dialog (`PlotOptionsPanel`) for configuring plot
  appearance across visualization panels. (#1691)
- `admincli report` subcommand kit for period-bounded usage reports
  over arbitrary `[start, end]` windows, with four single-purpose
  commands (`count-new-users`, `count-sim-jobs-in-db`, `count-asof`,
  `list-active-users`). Designed to be extended for next year's
  reporting request without requiring new command classes for new
  as-of metrics. Driver script `tools/report/rppr-2026.sh` runs the
  suite end-to-end. (#1690)

### Changed
- SpringSaLaD is now enabled by default. The previously required
  opt-in property in `PropertyLoader` is no longer needed for users
  to access SpringSaLaD modeling. (#1693)

### Notes for API consumers
- No `/api/v1/` schema changes in this build.

## [7.7] - 2024-09-27 to 2026-05-11

_Consolidated backfill section covering builds 7.7.0.0 through 7.7.0.78
(78 tagged builds across ~20 months). This is a curated summary of
notable changes since 7.6, not an exhaustive enumeration. See the
GitHub releases page for the per-build PR list._

**Public-release epoch breakdown** (see `release-notes/major/` for the
user-facing accordion entries):

| Epoch | Prod-rolled | Approx. build range |
|---|---|---|
| VCell 7.7 — Initial Release | 2024-09-27 → 2025-02-17 | 7.7.0.0 / .9 / .15 in prod |
| VCell 7.7 — Feature Update | 2026-02-04 | 7.7.0.47 in prod (consolidates 7.7.0.16-7.7.0.47 dev) |
| VCell 7.7 — Stability Update | 2026-04-20 → 2026-05-07 | 7.7.0.73 / .77 in prod (7.7.0.78 tagged but not prod-rolled) |

**Highlights.** The 7.7 line laid the foundation for the SpringSaLaD GA
public release event that follows in 8.0.0. Major themes:
(a) substantial SpringSaLaD evolution — UI redesign, multi-run support
with random seed and SLURM array submission, batch results
visualization, Structural Sites, integration with the upgraded
Langevin solver;
(b) migration of the REST API from legacy Restlet to Quarkus, with
new `/api/v1/` endpoints for BioModel, MathModel, Geometry, Image,
Field Data, and publications, plus database-backed parameter
estimation;
(c) infrastructure modernization — Apptainer/Singularity solver
images, new SLURM cluster, native `vcell-nativelib` compilation
pipeline for pyvcell;
(d) a continuous stream of stability fixes, capped by the
JmsFailoverWatchdog and OOM exit handler that closed out a wedge
incident near the end of the line.

### Added

_SpringSaLaD (Langevin) modeling._
- Structural Sites: anchor points within a molecule with positions in
  space, distinct from molecular components. Implemented in
  `SpeciesContextSpec` and `MolecularInternalLinkSpec` with UI for
  defining and linking sites, plus database persistence in
  `SpeciesContextSpecTable`. Closes #1687 (MVP system for Structural
  Sites). Shipped in the final 7.7.0.78 build and is the anchor
  feature of the SpringSaLaD GA story in 8.0.0. (#1685)
- Redesigned SpringSaLaD-specific user interface: large shape view
  for site attributes, molecular-structure properties panel, new
  tables/table-models for site attributes and links. (#1387)
- Editable links in the molecular-structure tables. (#1391)
- Improvements to the SpringSaLaD-specific properties panel and shape
  representation. (#1401)
- Multi-run support: `numTrials` and `randomSeed` for Langevin
  simulations, with SLURM array submission for concurrent runs
  and post-processing of multi-run results. (#1403, #1413, #1424,
  #1439, #1525, #1611)
- Transfer of Langevin batch simulation results from server to
  client. (#1623)
- Batch run results visualization: plots and tables for general
  statistics (average, min/max, standard deviation) and cluster
  analysis (ACS, SD, ACO). (#1661)
- Filter for SpringSaLaD simulation results: presents linear
  combinations of each molecule's site bond/state pairs and
  highlights trivial result sets where data does not change. (#1397)
- Physical-limits checking for site size, diffusion rate, and
  partition size. (#1478)
- Particle-displacement calculation: given diffusion rate, time step,
  and probability, computes the max distance a particle can travel —
  used to refine binding-event detection across partition boundaries.
  (#1492)
- SpringSaLaD graphic-editor fixes and UI bug fixes / enhancements.
  (#1638, #1642)
- Stricter integrator filtering: integrator choices in the solver
  panel are now filtered by required features per application type,
  removing unsuitable options for SpringSaLaD. (#1418, #1420)

_Quarkus REST API (new `/api/v1/` endpoints, replacing legacy Restlet)._
- Save BioModel endpoint with delete companion; Java GUI client
  switched to the REST endpoint for save and delete. (#1500)
- BioModelInfo retrieval endpoint with JSON serialization for
  `Version`, `GroupAccess`, `PublicationInfo`; client now uses
  the REST endpoint for biomodel summaries. (#1514)
- MathModel endpoints: info retrieval, save, delete, get; GUI
  client end-to-end. (#1526)
- Geometry endpoints for VCML geometry retrieval and modification.
  (#1533)
- Image (VCImage) resource. (#1544)
- Field Data endpoints: get IDs, get shape, analyze file, create
  from analyzed file, delete by ID; "simple" upload-and-create
  endpoint; derive Field Data from simulation results; copy Field
  Data from BioModel. (#1406, #1457, #1463, #1466, #1490, #1499)
- `PUT /api/v1/publications/{id}/publish` endpoint plus webapp UI
  for publishing BioModels and MathModels linked to a publication.
  On publish, two changes are made atomically per model:
  `GroupAccess` is set to `GroupAccessAll` (public read access) and
  `VersionFlag` is set to `Published` (curation status). Selective
  publishing of specific model keys is supported via
  `PublishModelsRequest`. (#1651)
- Centralized error-handling architecture for the new API: standard
  `VCellHTTPError` response object, per-endpoint declared error
  types, factory-based error generation, and inclusion in the
  generated OpenAPI spec. Closes #1502. (#1506)
- API endpoint to generate FVSolver input from VCML. (#1445)
- Server-side field-data analysis: the algorithm that analyzes
  uploaded field-data files and writes per-channel pixel data
  moved from client-side to server-side execution, with memory-
  management improvements that fixed large-file failures.
  Closes #1448. (#1477)
- `vcell-cli` connection reuse for parameter estimation: a single
  authenticated connection is reused across estimation requests
  instead of re-authenticating per request. Closes #1353
  (Parameter Estimation Results in Login Request). (#1498)
- Parameter estimation migrated to Quarkus REST with database-backed
  job tracking. (#1659)
- User-authentication middleware overhaul: the new API servers no
  longer thread an anonymous "VCell guest" user object through
  every endpoint. Specific endpoints can still permit anonymous
  access where appropriate (e.g. public-publication reads). (#1419)
- Login-prompt parameter in URLs to force the OIDC login flow. (#1520)
- VCell Support role added to the auth model. (#1536)
- Quarkus filter to sort HTTP response codes in the OpenAPI spec
  for stable client generation. (#1426)

_Tooling and CLI._
- Plotting in Java for VCell CLI; the Python live-shell is removed
  and the Python plotting bridge is deprecated. (#1427)
- `users-query` admin CLI command lists users who ran simulations
  since a start date. (#1415)
- `scan-xml-control-chars` admin CLI for detecting malformed XML
  in stored documents. (#1678)
- Server-side biosim log written directly from Java, including a
  fast in-memory variant. (#1396, #1400)
- Field Data writing in `FiniteVolumeFileWriter` is overridable for
  alternative storage layouts. (#1466)
- Python expression syntax support in VCell expressions — step 1
  toward PyVCell supporting infix notation in Python. (#1645, #1649)
- `/loki-query` slash command for VCell log access across
  prod/stage/dev namespaces, with direct-kubectl fallback. (#1680,
  #1682)
- Support-email parsing and triage tooling for processing user
  error reports. (#1670)
- VCell Alert blinking-icon now shows the alert title next to the
  icon, pulled from `https://vcell.org/webstart/VCell_alert/VCell_Alert.html`.
  The message fades when the icon stops blinking (about a minute
  after client open). Closes #1619. (#1618)

_Infrastructure._
- Native compilation of `vcell-nativelib` for the pyvcell Python
  client; nativelib deployed via the separate `libvcell` repo.
  (#1452, #1455)
- VCell on the new SLURM cluster: SSH command options configurable
  from K8s ConfigMaps; SLURM node read from property; default
  Singularity binary on batch-run node. (#1467, #1621, #1625)
- Langevin solver upgraded across the 7.7 line (1.4.0 → 1.4.2 →
  1.4.4). (#1532, #1558, #1588)
- Pure-Java `io.jhdf` library replaces the legacy native HDF5
  library for nonspatial HDF5 writes during OMEX execution. (#1371,
  #1374, #1383)
- BSTS (BioSimulations) container compatibility maintained across
  the line. (#1378, #1444, #1496)
- Restored simplified server-side Kubernetes logging across the
  prod/stage/dev deployments, closing a gap in observability that
  had hampered confident release pushes. Resolved via deploy-side
  changes (no closing PR in this repo). Closes #1583.

### Changed
- BioModel opening: any biomodel can be opened unless it is a
  duplicated leaf. (#1435)
- Spatial results export selection changed to checkbox-based.
  (#1667)
- Annotations: legacy "Annotations" synchronized with formal
  annotations in simulations. (#1414)
- External links rendered in parentheses in annotation displays.
  (#1566)
- KiSAO ontology refreshed; new KiSAO_694 parsing added. (#1393)
- Simulation `JobIndex` redefined in terms of `ScanIndex` and
  `TrialIndex` to support multi-trial Langevin runs. (#1398)
- DB classes renamed to Services as part of the Quarkus REST
  refactor. (#1512)
- Trivial `numTrials` value (1) no longer saved to XML/VCML.
  (#1421)
- Geometry viewer cropping logic. (#1437)
- Mac installer packaging: duplicate-installer copy/send flow.
  (#1615)
- VCell client can now be installed **without administrator
  privileges**. Removes a long-standing pain point for users on
  locked-down corporate machines who previously had to escalate to
  IT for every VCell update. Closes #805. (#1602)
- Pathway Commons annotation lookup upgraded to the new Pathway
  Commons URLs and feature set: recovers the list of pathways and
  loads most entity types. Reaction loading remains incompatible
  with the VCell internal model. Closes #1563. (#1574)
- The `enableSpringSaLaD` default was hard-coded toggled during the
  7.7 line to coordinate release-site state — enabled in #1446
  (2025-02-28), reverted in #1584 (2025-08-27) so a release could
  ship with SpringSaLaD opt-in. Subsequent work made the
  SpringSaLaD-default a site-aware setting (configurable per
  deployment), removing the need for source-level toggling. The
  setting is enabled across all deployments in 8.0.0.01 (#1693).
  (#1446, #1584)

### Deprecated
- Python live-shell in vcell-cli (functionality replaced by
  Java-based plotting). (#1427)

### Removed
- Field Data Specs (replaced by the new Field Data REST endpoints).
  (#1484)
- Python live-shell plotting bridge in vcell-cli. (#1427)
- Various dead functions cleaned up during the Quarkus migration.
  (#1530)

### Fixed

_Stability and concurrency._
- `InternalUnitDefinition.round` made thread-safe by serializing
  `DecimalFormat` access. Concurrent simulation generation could
  produce inconsistent unit strings. (#1669)
- `MathSymbolMapping` `TreeMap` concurrent-modification NPE. (#1465)
- NPE in `ParticleMathMapping` for non-mass-action kinetics. (#1671)
- NPE in `StochMathMapping` for symbol-less rate expressions. (#1672)
- NPE when inserting a compartment. (#1541)
- NPE-class issues when renaming entities in the document tree.
  (#1665)
- JMS failover wedge after broker reconnect: `JmsFailoverWatchdog`
  bounds reconnect attempts and triggers process exit on persistent
  failure. (#1681)
- Server JVMs now exit on `OutOfMemoryError` and dump heap so the
  pod is restarted instead of remaining wedged. (#1683)
- Desktop client no longer caches failed DNS lookups, allowing
  recovery after transient DNS outages. (#1684)
- Linux (Ubuntu) FiniteVolume Solver buffer overflow on certain
  SBML/OMEX simulations through the SASCO model and published
  models VCDB_101962320 / VCDB_101981216. Closes #1101.
  _[needs verification: confirm closing PR for #1101 was within the
  7.7 line; issue closed 2026-04-15, near end of line.]_
- Observable-generation performance: rewrote
  `NetworkTransformer` and supporting `Model` paths so the
  generate-observables step during rule-based-model save / network
  flatten no longer takes disproportionately long. Closes #1336.
  (#1380)

_XML / charset / format handling._
- Oracle CLOB reads now use a charset-aware character stream
  (previously assumed default platform charset, which corrupted
  non-ASCII content). (#1679)
- UTF-8 used explicitly when reading SBML / SED-ML XML. (#1676)
- XML chars validated in `name` and `sbmlName` setters to prevent
  control-character injection from imported documents. (#1677)
- SBML reserved-character reaction names mangled (e.g. `x` →
  `RESERVED_x`). (#1369)
- SBML structure names accommodated on import; passes BIOMD0001-0071.
  (#1368)
- Infinity and NaN supported in SBML values and MathML. (#1381)
- Different jump processes correctly reported in math description.
  (#1379)
- OMEX manifest separator fixed on Windows. (#1372)
- OMEX execution failure for repeated tasks of size 1. (#1392)
- Plots reported as Reports for BioSimulations compatibility. (#1444)

_Client and desktop._
- VCell client requests focus after OIDC login/logout flow. (#1395)
- HTML help: generation fix and dead-link repair pass over
  `vcell-client/UserDocumentation/`. Closes #1279 (dead links in
  VCell HTML help). (#1411, #1412)
- Geometry tab: "Constructed solid geometry" UI label corrected to
  "Constructive solid geometry". Closes #1560. (#1561)
- BioModel save: KeyValue serialization changed from object to
  string form, fixing a save bug surfaced after the move to the
  Quarkus save endpoint. Closes #1501, #1517. (#1523)
- Math Model Export error. (#1594)
- `OutputFunctions` ignored bug. (#1595)
- Membrane Langevin jump processes not loading from VCML. (#1362)
- Membrane reactions placed at correct location. (#1616)
- Export service held old state across runs. (#1364)
- Inability to export locally loaded simulation results. (#1367)
- PubMed links disappeared from Annotations tabs. (#1576)
- VCell connection failure on transient errors. (#1471)
- Export-test failure on local runs (Quarkus CDI context).
  _[needs verification: see project_export_test_bug.md]_ (#1620)
- Langevin input file particle-location name. (#1454)

### Notes for API consumers
- The 7.7 line is the primary REST-API transition window. New
  `/api/v1/` endpoints (Quarkus) coexist with legacy `/api/v0/`
  (Restlet); new client code should target `/api/v1/`. See
  `tools/openapi.yaml` for the current schema.
- BioModel save/delete, BioModel info, MathModel CRUD, Geometry
  modification, VCImage retrieval, Field Data lifecycle, parameter
  estimation, and the new `PUT .../publish` resource all live on
  `/api/v1/`.
- OIDC authentication via Auth0 is required for `/api/v1/`; the
  new auth middleware (#1419) removed anonymous "VCell guest" from
  the new API servers.
- OpenAPI spec is now generated by Quarkus SmallRye OpenAPI and
  stored in `tools/openapi.yaml`; Java, Python, and TypeScript
  clients are auto-generated. CI verifies the spec is stable
  via `Openapi spec ci test`. (#1521)

## [7.6-patches] - 2024-07-13 to 2024-09-26

_Consolidated backfill section covering bug-fix and incremental
patches to the 7.6 line that were rolled to prod after the
"VCell 7.6" public release (2024-07-12, build 7.6.0.19) and
before the 7.7 line opened in prod (2024-09-27, build 7.7.0.0).
This is a curated summary, not a per-build enumeration; see the
GitHub releases page for the 7.6.0.20 through 7.6.0.50 detail._

**Highlights.** Patch releases on the 7.6 line after its July 2024
public release. Notable themes:
(a) significant progress on SpringSaLaD imports / partitions /
bound-transitions / help content (laying groundwork for the 7.7
line and ultimately 8.0.0 GA);
(b) generalized stochastic simulation of non-mass-action reactions;
(c) N5 file-format polish for export;
(d) expanded SED-ML compatibility (URI/Path refs, MathML xor,
multiple master SED-ML);
(e) security cleanup (passwords removed from the desktop client)
and early Quarkus REST groundwork (structured logging in Elastic
Common Schema format).

### Added
- Generalized Stochastic simulation of reactions that are not
  Mass-Action — broadens the set of models that can be run with
  the Gillespie stochastic solver. (#1355)
- N5 file-format export polish: PDE Export GUI can export
  post-processing variables for N5; mask is now the last channel;
  pixel length and unit data plus extra domain metadata included.
  (#1329, #1357)
- SED-ML compatibility: URI or Path references supported in SedML;
  MathML `xor` support added; SED-ML files with more than one
  master-marked SedML can run. (#1345, #1347)
- SpringSaLaD (pre-7.7) groundwork:
  - Importing from standalone SpringSalad (`.ssld`) format with
    accompanying UI / export / data-representation adjustments.
    (#1349)
  - Partitions concept implemented in VCell (UI, in-memory
    representation, persistence) with round-tripping against the
    standalone SpringSalad app. (#1354)
  - Refactored conditional bound-transition reaction so the
    implicit bond end is the transitioning site; automatic
    reaction-type recognition, export/import, and issue generation
    updated. (#1360)
  - SpringSaLaD in-app help content with screenshots. (#1323)
- Structured logging in the Quarkus vcell-rest service, emitted in
  Elastic Common Schema format. (#1312)
- Unit tests baselining current SlurmProxy behavior. (#1337)

### Changed
- Publication edit form properly handles BioModel and MathModel
  reference IDs. (#1281)
- All passwords removed from the VCell desktop client (security
  cleanup; see #1315). (#1317)
- `sim-health` status mapping refined for BetterStack monitor
  alerting: `OK` → `UP`, `Warning` → `UP WARNING`, `Unknown` →
  `WARNING`, `Critical` → `DOWN`. (#1322)
- Help-menu separator cleanup; duplicate "Rule-Based Features"
  entry removed. (#1313, #1314, #1326)
- Dimension info now passed to the `Spec` in a human-readable
  form. (#1358)

### Deprecated
- Legacy `/api/v0/biomodel/<id>/biomodel.omex` now returns
  `HTTP 501 Not Implemented`. (#1328)

### Removed
- Field Data geometry editor temporarily disabled, pending a fix
  for its Swing-thread issues (later tracked separately as #1318).
  (#1319)

### Fixed
- `vmoptions.txt` `--add-export` syntax required a trailing
  newline. (#1325)
- Bio-Formats library fix. (#1321)
- NFSim remote-execution failure (fixes #1187). (#1333)
- Deprecated GitHub Actions in CI updated. (#1351)

### Notes for API consumers
- The legacy Restlet `/api/v0/biomodel/<id>/biomodel.omex` endpoint
  is no longer implemented; it returns `HTTP 501`. (#1328)
- The Quarkus vcell-rest service began emitting structured logs
  in Elastic Common Schema format during this window, simplifying
  log aggregation in centralized log stores. (#1312)
