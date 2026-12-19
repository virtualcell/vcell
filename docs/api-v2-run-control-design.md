# API v2 Phase 5: run control, status and jobs, events (design)

Status: **decided 2026-11-28**; server steps 1-7 and 9, and desktop 8a and 8b (#2341, #2365), built; step 10 on pyvcell
`main`, unreleased. Built so far, in detail: step 1 (#2281); sched fixes A, B1, C
and D–G (#2283–#2287, #2294–#2296; [`sched-status-guard-proposal.md`](sched-status-guard-proposal.md),
[`sched-stop-robustness-proposal.md`](sched-stop-robustness-proposal.md)); step 2 (2a #2298, 2b #2303, 2c #2302;
DDL applied 2026-11-30; [`sched-run-request-proposal.md`](sched-run-request-proposal.md)); step 4 (#2299; §2.2
"As built in step 4"); step 5a (#2316), run control #1, #3, #12 (§2.7), with §2.4's 403 for callers who can reach the simulation (#2319); step 5b (#2326), status reads #2, #4–#6 (§2.8); step 6 (#2317; §2.6 "As built in step 6"); D-16's capabilities endpoint (#2297); child simulations resolved on the server (§2.9, #2328); step 3a (#2334); step 7, events and announcements (§3.8); step 8a, the desktop facade (§4.1 "As built in step 8a"), active once a server lists step 7's `simulations.runs`; step 8b, the desktop's v2 events and jobs dialog (§4.1 "As built in step 8b"). Step 3 is decided in #2300 (2026-12-01). It designs plan Phase 5
([`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md) §5) under the rules of
[`api-style-guide.md`](api-style-guide.md), and follows the pilot's patterns (`GET`/`PUT
/api/v2/users/me/preferences`, PR #2275: `org.vcell.restq.v2`, `vcell-api-dto`, `vcell-api-mapping`, the
fallback in `LocalUserMetaDbServerMessaging`).

It covers the plan's three §4 groups: **Simulation run control** (RPC S1, S2), **Simulation status and
jobs** (S3, S4; v0 `/simstatus`, `/simtask`, `/admin/jobs`) and **Events** (v0 `/events`; D-13 is
decided). §6 lists every decision with a recommended default, and the two questions the lead architect decided
(2026-11-28: starts and stops go through a request table read by sched). §6.1 defaults are in force unless the lead
architect overturns them.

Line numbers are from `master` at `8f8a7d1a57`, the pilot branch at `bd72c0f43d` and pyvcell's `main`. Where
a behaviour was read from code and not run, the text says so.

---

## 1. Today's behaviour

### 1.1 Three paths to start, stop and status

| | RPC (desktop) | v0 REST (no in-repo caller) | v1 (pyvcell) |
|---|---|---|---|
| **Start** | `RpcSimServerProxy.startSimulation(user, vcSimID, numJobs)` (`vcell-core/.../bootstrap/client/RpcSimServerProxy.java:67-69`) → JMS → sched `SimulationServiceImpl.startSimulation` (`vcell-server/.../dispatcher/SimulationDispatcher.java:138-166`) | `RestDatabaseService.startSimulation` (`vcell-api/.../server/RestDatabaseService.java:196-226`), forwards to the same sched method over RPC | `POST /api/v1/Simulation/{simID}/startSimulation` (`vcell-rest/.../handlers/SimulationResource.java:42-58`) → `SimulationRestService.startSimulation` (`.../services/SimulationRestService.java:93-103`) → **vcell-rest's own copy of the state machine**, in-process |
| **Stop** | `stopSimulation(user, vcSimID)` (`RpcSimServerProxy.java:81-83`) → sched (`SimulationDispatcher.java:112-136`) | `RestDatabaseService.java:228-257`, forwards to sched over RPC | `POST .../stopSimulation` (`SimulationResource.java:60-75`) → `SimulationRestService.java:105-110` → the copy |
| **Status** | `getSimulationStatus(user, KeyValue[])` and `(user, KeyValue)` (`RpcSimServerProxy.java:92-105`), **answered inside the api pod** from the database (`vcell-api/.../rpc/RpcRestlet.java:230-235` → `RestDatabaseService.java:124-130`); never reaches sched | `/simstatus` (`RestDatabaseService.java:817-880`) | `GET .../simulationStatus?bioModelID=` (`SimulationResource.java:77-93`) → `SimulationRestService.java:112-120`; needs a BioModel id, ignores `mathModelID` |
| **Job list** | `getSimpleJobStatus(user, SimpleJobStatusQuerySpec)` (`RpcSimServerProxy.java:113-115`) → sched (`SimulationDispatcher.java:202-218`) | `/simtask` (`RestDatabaseService.java:757-815`), `/admin/jobs` (`vcell-api/.../admin/AdminJobsRestlet.java`) | none |

### 1.2 What each path actually does

**Start.**

- **Job count = scan count.** A run has one job per parameter-scan point; the job index is part of the
  dataset identifier. Multi-trial runs are **not** separate jobs: trials run inside the solver (nonspatial
  stochastic, `StochSimOptions`) or inside the Slurm batch job (SpringSaLaD), and are summarized within the job;
  they are not individually stored or retrievable through the API. v0 REST and v1 take the count from the
  database, `SimulationRep.getScanCount()` (`vcell-server/.../modeldb/SimulationRep.java:58-66`). RPC takes it
  from the client; the desktop sends `sim.getJobCount()` (`vcell-client/.../task/RunSims.java:264`), which is
  `getScanCount() * getNumTrials()` (`vcell-core/.../solver/Simulation.java:560-562`). That
  `SolverTaskDescription.numTrials` (added 2025-01, `f02258b7da`) is set only by the VCML/XML readers, never by
  the UI, so it is 1 in practice and every path starts `scanCount` jobs. That job-level field and `TrialIndex`
  (which would have made trials identifiable as jobs) are left from an intermediate version that was never used,
  and can be removed later. The number of trials as a **technical solver parameter** is separate and stays: it
  lives in the solver options inside `SolverTaskDescription` (`NonspatialStochSimOptions`,
  `LangevinSimulationOptions`, `NFsimSimulationOptions`), and v2 carries it with the other solver settings.
  Individual trials are never identifiable through the API.
- **Per-scan limit.** All paths share the check: a non-admin with more jobs than `maxJobsPerScan` gets one
  `FAILED` job status, not an error (sched `SimulationDispatcherEngine.java:101-110`, copy
  `vcell-rest/.../Simulations/SimulationDispatcherEngine.java:85-91`). Admin comes from the database's special
  users (sched `:74-75`, copy `:62-63`).
- **Already running.** `saveSimulationStartRequest` throws a `RuntimeException` when the latest task of a
  job is not done (sched `SimulationStateMachine.java:428-433`). Two concurrent starts compute the same new
  task id, and the database's `sim_job_task_unique UNIQUE(simref,jobindex,taskid)`
  (`vcell-server/.../messaging/db/SimulationJobTable.java:39-45`) refuses the second insert. Over v1 neither
  exception is mapped, so a second start is a `500`.
- **Wake-up.** RPC wakes sched's dispatch thread at once (`SimulationDispatcher.java:150-159`); v1 does not,
  so a v1 start waits for the next pass, at most 5 s (`:389-393`).
- **Client messages.** Sched publishes each new job status on the client status topic
  (`StatusMessage.sendToClient`, `SimulationStateMachine.java:415`); v1 passes a `null` session and publishes
  nothing (`SimulationRestService.java:98-99`). Later transitions come from sched either way.

**Stop.**

- **RPC** (`SimulationDispatcher.java:112-136`): the state machine writes `STOPPED`, sends a
  `StopSimulation` message on the service-control topic, which running solvers listen to
  (`SimulationStateMachine.java:575-584`; consumer `SimulationControllerImpl.java:323`,
  `JavaSimulationExecutable.java:114-122`), and then **kills the batch jobs** by name
  (`htcProxy.killJobs("_" + simKey + "_")`, `SimulationDispatcher.java:128-133`).
- **v1**: writes `STOPPED` to the database only. The service-control message is commented out
  (copy `SimulationStateMachine.java:535-544`) and nothing is killed.
- **Does sched kill it later?** Its `ZombieKiller` runs every minute (`SimulationDispatcher.java:421`) and
  kills a batch job whose database status is done only when no worker event has arrived for
  `INTERVAL_HTCJOBKILL_DONE_TIMEOUT_MS` = 10 minutes (`:530-547`, `MessageConstants.java:64`). Every worker
  event resets that clock, even ones it then ignores (`SimulationStateMachine.java:341`), and solvers send
  progress every 5 s (`MessageConstants.java:67`, `JavaSimulationExecutable.java:267`). So a solver that keeps
  reporting is not killed. (Read from code.)
- **Worse: sched can undo a v1 stop.** Sched's `SimulationDatabaseDirect` caches job statuses for 30 minutes
  after last access (`SimulationDatabaseDirect.java:116-139`). It reads the latest status cache-first
  (`:153-179`; "assume cache is more recent", `:366`) and refreshes the cache on every update it writes
  (`:217-224`). After v1 writes `STOPPED`, sched's next progress event for that job still finds `RUNNING`
  in its cache, accepts the event and writes `RUNNING` back (`SimulationStateMachine.java:350-376`). The
  update has no check on the previous state (`SimulationJobDbDriver.java:973-990`). **A v1 stop of a
  reporting job is overwritten within seconds and the job runs to completion.** (Reproduced 2026-11-29 by
  `V1StopVersusSchedCacheCharacterizationTest` in vcell-rest: with sched's cache on the job ends `RUNNING`; the
  control, cache off, ends `STOPPED`.)
- vcell-rest builds its own `SimulationDatabaseDirect` with that cache enabled
  (`SimulationRestService.java:38`). It is the only process besides sched that does; every other caller
  passes `false`. Its cache goes stale the same way: a v1 start caches the new task as `WAITING`, and a
  restart of the same simulation on the same pod within 30 minutes may find that stale `WAITING` and refuse
  with "running already". (Read from code.)

**Return types.**

- RPC start, stop and status return a domain `SimulationStatus` (Java-serialized): the aggregate over a
  simulation's jobs.
- v1 start and stop return `ArrayList<StatusMessage>`, one per job; stop adds a `null` entry for a job that
  is no longer active when its turn comes (copy `SimulationDispatcherEngine.java:115-124`,
  `SimulationStateMachine.java:557`). `StatusMessage` wraps
  `SimulationJobStatusRecord`, whose fields are domain types (`VCSimulationIdentifier`, `SimulationMessage`):
  the v1 schemas `StatusMessage`, `SimulationJobStatusRecord`, `SchedulerStatus`, `DetailedState` in
  `tools/openapi.yaml`.
- v1 status returns `SimulationStatusPersistentRecord {status, details, hasData}`
  (`vcell-rest/.../Simulations/SimulationStatusPersistentRecord.java`), whose enum copies the twelve aggregate
  values of `SimulationStatus` (`vcell-core/.../server/SimulationStatus.java:26-38`), including the
  client-only `NOT_SAVED`, `START_REQUESTED`, `STOP_REQUESTED`.

**Aggregation rule** (`SimulationStatus.java:296-344`), which the v2 aggregate must reproduce for the
equivalence test:

- the status is the highest of the job states in the order DISPATCHED < WAITING < QUEUED < RUNNING <
  COMPLETED < FAILED < STOPPED (the numeric order of `SimulationStatus`'s constants, where DISPATCHED is 3
  and WAITING 4);
- but if that highest state is COMPLETED, FAILED or STOPPED while any job is still active, it is RUNNING
  (an active highest state stays itself: QUEUED and WAITING jobs give QUEUED);
- the details come from the first job that reached the highest state, also when the status became RUNNING.

(Corrected 2026-11-30 by build step 4. The first version listed WAITING < QUEUED < DISPATCHED and said "if
any job is still active, it is RUNNING"; the equivalence test over every combination of up to three jobs,
`SimulationStatusMapperTest`, showed both differ from the code.)

### 1.3 The duplicate state machine, measured

- `vcell-rest/.../Simulations/` holds copies of sched's `SimulationStateMachine` (623 vs 624 lines) and
  `SimulationDispatcherEngine` (150 vs 169), made on 2024-06-19 (`d7a0619c70` "Copied Simulation Controll
  Classes").
- `diff` reports **365 differing lines** in the state machine. Sched was refactored later (`62f1176fca`,
  2024-09: the `CurrentState` helper, `isWorkerEventOkay`, `produceStateFromWorkerEvent`); the copy keeps
  the earlier form.
- Of sched's last four changes, three were hand-copied into vcell-rest (`dc180febf3`, `44cc2b12c3`,
  `0ea1c570e2`), and one was not (`25a7d7bf6e`, estimated time).
- The copy's engine keeps its per-job state machines in a plain `HashMap` inside an `@ApplicationScoped`
  bean (copy `SimulationDispatcherEngine.java:30`), with no synchronization across requests.
- Its per-object `synchronized` does nothing across vcell-rest replicas, or between vcell-rest and sched.
- Only the start and stop transitions of the copy are reachable from v1. Its worker-event, dispatch and
  abort code is dead.

### 1.4 Who calls what

| Caller | Start / stop | Status | Jobs | Events |
|---|---|---|---|---|
| **Desktop** | RPC S1/S2 through `ClientJobManager` (`vcell-apiclient/.../server/ClientJobManager.java:173-210`, which retries once on a transport failure) and `ViewJobsPanel.java:328`; facade `LocalSimulationControllerMessaging` (in **vcell-core**, `.../bootstrap/client/LocalSimulationControllerMessaging.java:46-79`), built in `LocalVCellConnectionMessaging.java:64-70` | RPC S3: batch on model open (`vcell-core/.../clientdb/ClientDocumentManager.java:655-666` BioModel, `:1000-1010` MathModel, `:1679-1712`), single on a cache miss (`:1148-1166`). Afterwards the cache is kept current from events only (`:2646-2648`); there is no periodic status poll | RPC S4 from the "Simulation jobs" dialog (`ViewJobsPanel.java:348-384`; columns `SimulationJobsTableModel.java:41-43`) | v0 `/events` every 3 s (`vcell-apiclient/.../server/AsynchMessageManager.java:62,144`), plus v1 `/export/status` in the same poll (`:148-152`) |
| **pyvcell** | v1 start only (`pyvcell/vcml/vcml_remote.py:203`), ignores the reply; never stops | v1 status with `bio_model_id` every 5 s, no timeout by default; terminal = `COMPLETED`/`FAILED`/`STOPPED`, `hasData` unused (`vcml_remote.py:29,239-256`; `session.py:59-62`) | none | none (polls v1 `/export/status` for exports, `vcml_remote.py:118-149`) |
| **webapp-ng** | none (the generated `simulation-resource.service.ts` is unused) | none | none | none |
| **vcell-admin CLI** | none (its `killjobs` goes through the broker) | none | `/admin/jobs` (`docker/swarm/vcell-admin/vcell_admin/cli.py:189`) | none |
| **Old AngularJS pages** (`vcell-api/webapp`) | none | `/simstatus` (`sims/sims-controllers.js:13`) | | |
| **Tests** | `vcell-rest/.../apiclient/SimulationApiTest.java:142-155` (v1 start, status, stop) | | | |

The desktop's status details dialog shows compute host and batch job id for each job
(`SimulationStatusDetailsTableModel.java:31,149,176-179`).

### 1.5 Events today

**v0 `/events`** (`EventsRestlet.java:37-44`, `RestEventService.java`):

- **Collection.** The api pod subscribes to the client status topic on ActiveMQ Classic
  (`ClientTopicMessageCollector`) and appends events to a **static, unbounded, in-memory deque**
  (`RestEventService.java:89-90,103-108`).
- **Event kinds.** Sim-job status (from sched), export and data-job events (from the data service,
  `SimDataServer.java:131-146`), and broadcasts. Broadcasts have no sender in the repository: they arrive
  as ActiveMQ text messages (`ClientTopicMessageCollector.java:140-148`).
- **Cursor.** Each pod stamps events with **its own wall clock** (`:105`). The client's cursor is the
  largest timestamp it has seen, kept in a static `AtomicLong` that starts at 0
  (`RemoteProxyVCellConnectionFactory.java:77,109-121`). Two replicas, a restart or clock skew lose or
  repeat events.
- **Filtering.** By user name, or a null user for broadcasts (`RestEventService.java:199-211`). Events
  that sched addresses to the user `All` (system aborts, `SimulationStateMachine.java:617`) match no one,
  so **a job failed by sched never reaches the desktop as an event**; only a later status read shows it.
  (Reproduced 2026-11-29: `SimulationStateMachineTest.systemAbortIsAddressedToAllWhileWorkerEventsAreAddressedToTheOwner`
  and `RestEventServiceAddressingTest`.)
- **Broadcasts.** A new broadcast replaces the previous one, and "clear" removes it (`:151-169`). Because
  the deque keeps it, a client that connects later still sees the current broadcast.

**v1 export events** (`ExportResource.java:76-84`): the export pod alone (`ExportStatusListener.java:22`,
`@IfBuildProperty vcell.exporter`) collects export events from the AMQP `client-status` address into
another unbounded in-memory map, stamped with server time (`ExportEventQueue.java:16-24`). The desktop's
cursor for it is the **client's** clock, in whole seconds (`AsynchMessageManager.java:148-152`).

---

## 2. Proposed v2 resources

All paths are in the **core** area (`/api/v2/...`, plan D-22): status and run control are small
database-bound requests; results stay in the `data` area. All bodies are `vcell-api-dto` records in a new
sub-package `org.vcell.api.dto.simulations` (runs, status, jobs) and `org.vcell.api.dto.events`; mappers in
`org.vcell.api.mapping.simulations` and `...events`. Tag: **Simulations** (events: **Users & accounts**;
admin operations: **Admin**).

### 2.1 Endpoints

| # | Method and path | operationId | Success | Replaces |
|---|---|---|---|---|
| 1 | `POST /api/v2/simulations/{simulationId}/runs` | `startSimulationRun` | `202` `SimulationRunRequest` (start requested), `Location: …/run-requests/{requestId}` | S1, v1 `startSimulation` |
| 2 | `GET /api/v2/simulations/{simulationId}/runs/{runId}` | `getSimulationRun` | `200` `SimulationRun` | |
| 3 | `POST /api/v2/simulations/{simulationId}/runs/{runId}/stop` | `stopSimulationRun` | `202` `SimulationRun` (stop requested); `200` if the run had already ended | S2, v1 `stopSimulation` |
| 4 | `GET /api/v2/simulations/{simulationId}/run-status` | `getSimulationRunStatus` | `200` `SimulationRunStatus` | S3 single, v1 `getSimulationStatus` |
| 5 | `GET /api/v2/biomodels/{bioModelId}/simulation-run-statuses` | `listBioModelSimulationRunStatuses` | `200` `SimulationRunStatuses` | S3 batch (model open) |
| 6 | `GET /api/v2/mathmodels/{mathModelId}/simulation-run-statuses` | `listMathModelSimulationRunStatuses` | `200` `SimulationRunStatuses` | S3 batch |
| 7 | `GET /api/v2/users/me/simulation-jobs` | `listMySimulationJobs` | `200` `SimulationJobPage` | S4, v0 `/simtask`, `/simstatus` |
| 8 | `GET /api/v2/admin/simulation-jobs` | `listSimulationJobs` | `200` `SimulationJobPage` | v0 `/admin/jobs` |
| 9 | `GET /api/v2/users/me/events` | `listMyEvents` | `200` `EventPage` | v0 `/events`, v1 `/export/status` |
| 10 | `GET /api/v2/announcement` | `getAnnouncement` | `200` `Announcement`, `404` if none | the broadcast part of v0 `/events` |
| 11 | `PUT` / `DELETE /api/v2/admin/announcement` | `replaceAnnouncement`, `deleteAnnouncement` | `200` `Announcement` / `204` | the out-of-repo broadcast sender |
| 12 | `GET /api/v2/simulations/{simulationId}/run-requests/{requestId}` | `getSimulationRunRequest` | `200` `SimulationRunRequest`: `pending`, `accepted` (with `runId`) or `rejected` (with a problem) | |

Notes:

- **A run** is one start of a simulation: the set of job rows (one per job index) created by one start
  request. `runId` is the task id's user counter, `taskId >> 4` (`SimulationStatus.java:68-70`: bits 4-31
  count user submits, bits 0-3 count retries), so it already exists in `vc_simulationjob` and needs no new
  table. It is unique within its simulation.
- **#3 is a named action**, and so needs a listing in style §1.1. Reason: stopping keeps the run, its
  partial results and its history; `DELETE …/runs/{runId}` would promise to remove them. See §6, P5-3.
- **#5 and #6 are aggregate views** (style §1.3), built for a measured need: the desktop reads the status
  of every simulation of a document when it opens one (§1.4). Each sits beside #4. Access is decided once,
  on the document (§2.4).
- **Run history** (`GET …/runs`) is left out: no client needs it. Add it later, paginated.
- **No `wait` or long-poll flag** on #4 (style §1.3). pyvcell polls #4 or reads #9.

### 2.2 Records (all names checked against `tools/openapi.yaml`; none is a v1 schema name)

```java
// org.vcell.api.dto.simulations
enum JobState { WAITING, QUEUED, DISPATCHED, RUNNING, COMPLETED, STOPPED, FAILED, UNKNOWN }
        // one job; wire values lowercase; UNKNOWN for tolerance (style §2.2 rule 1), never sent
enum SimulationState { NEVER_RAN, WAITING, QUEUED, DISPATCHED, RUNNING, COMPLETED, STOPPED, FAILED, UNKNOWN }
        // aggregate over a run's jobs, by the §1.2 rule; NEVER_RAN when no run exists

record SimulationJob(String simulationId, String runId, int jobIndex, String taskId, JobState state,
        String message,          // the job's status message (SimulationMessage display text)
        Double progress,         // 0..1, from the stored progress message; null when not running
        OffsetDateTime submittedAt, OffsetDateTime startedAt, OffsetDateTime updatedAt, OffsetDateTime endedAt,
        boolean hasData, String site,
        String computeHost,      // owner and admin only; null for other readers
        String batchJobId)       // owner and admin only
record SimulationRun(String simulationId, String runId, String ownerId, String ownerName,
        SimulationState state, int jobCount, boolean stopRequested,
        OffsetDateTime submittedAt, boolean hasData, List<SimulationJob> jobs)
record SimulationRunStatus(String simulationId, SimulationState state, String detail, boolean hasData,
        SimulationRun latestRun) // null when NEVER_RAN
record SimulationRunStatuses(List<SimulationRunStatus> statuses)   // one per simulation the document links
record SimulationJobSummary(String simulationId, String simulationName, String runId, int jobIndex,
        String taskId, JobState state, String message, String solver, OffsetDateTime submittedAt,
        boolean hasData, String site, DocumentLink document,
        String ownerName)        // admin query only
record DocumentLink(String bioModelId, String bioModelName, String applicationName,
        String mathModelId, String mathModelName)  // exactly one of the two kinds is set
record SimulationJobPage(List<SimulationJobSummary> items, String nextCursor)  // nextCursor null on the last page

// org.vcell.api.dto.events
sealed interface Event permits SimulationJobEvent, ExportJobEvent, AnnouncementEvent   // discriminator "type"
record SimulationJobEvent(String type /*"simulation-job"*/, String eventId, OffsetDateTime occurredAt,
        SimulationJob job)
record ExportJobEvent(String type /*"export-job"*/, String eventId, OffsetDateTime occurredAt,
        String exportJobId, String simulationId, ExportJobState state, Double progress, String format,
        String location)
record AnnouncementEvent(String type /*"announcement"*/, String eventId, OffsetDateTime occurredAt,
        String message)          // null message = cleared
record EventPage(List<Event> items, String nextCursor, boolean hasMore)
record Announcement(String message, OffsetDateTime updatedAt)
enum ExportJobState { STARTED, ASSEMBLING, PROGRESS, COMPLETED, FAILED, UNKNOWN }
```

- **Ids are strings** (style §2.1 rule 2). `runId` and `taskId` are strings too, so the encoding can change
  later.
- **`DataJobEvent`** (background time series, D16) is added with the Phase 3 port that makes background
  time series a job. The `Event` union is open to additions (style §6.1).
- **The desktop needs `ownerId` and `site`** to rebuild domain `SimulationJobStatus` objects in the mapper
  (§4.1); public readers see the owner's name anyway, on the model.

**As built in step 4** (`org.vcell.api.dto.simulations`, `org.vcell.api.dto.events`; mappers in
`org.vcell.api.mapping.simulations` and `.events`). Changes to the records above, each the smallest that lets
the desktop's mapper rebuild what it shows today:

- `SimulationJob` gains **`phase`** (the phase a solver names, "meshing", "solving"; null otherwise) and
  **`estimatedDurationSeconds`** (the Langevin watchdog's estimate, from worker events). The domain message's
  detailed state is not on the wire; without `phase` the desktop's running-phase display
  (`SimulationStatus.runningPhaseDisplay`) and without the estimate its ETA column would be lost.
- `SimulationJob` has no owner. The mapper takes it as a parameter: from `SimulationRun.ownerId`/`ownerName`,
  or the caller for its own events (events go to the owner only, §3.3).
- `ExportJobEvent` gains **`dataId`** (the exported dataset's VCell name, `ExportEvent.getDataIdString()`),
  which the desktop uses to name the downloaded file and in its local export history. Open for step 7: the
  history also reads `ExportEvent.getHumanReadableData()` (model, application and simulation names, slices),
  which no record carries.
- **`SimulationRunRequest`** (#1, #12), not listed above: `requestId`, `simulationId`, `kind` (`start`,
  `stop`), `state` (`pending`, `accepted`, `rejected`, **`cancelled`**), `runId`, `problem` (for `rejected`),
  `requestedAt`, `processedAt`. `cancelled` is a start that a stop overtook while it was pending
  ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.8, stored there as `REJECTED cancelled`):
  it never ran and is not an error, so it is a state with no problem rather than a rejection.
- **`dataSimulationId`** on `SimulationRun`, `SimulationRunStatus` and `SimulationRunRequest`: the key that holds the
  runs and results of a child simulation (§2.9).
- **`UnknownEvent`** (client side only, hidden from the spec): what an old client reads for an event `type`
  it does not know; the mapper returns null for it and the desktop drops it.
- Enum wire values are lowercase and kebab-case (`never-ran`); every DTO enum has `UNKNOWN` (style §2.2
  rule 1).
- `SimulationRunStatus.detail` is informational: the desktop's mapper rebuilds `SimulationStatus` from the
  jobs, which gives the same details.
- Not yet carried: the head cursor that `410 cursor-expired` returns as an extension member `cursor` (§3.3)
  needs a field on `Problem`; it is added with the events endpoint (step 7). Added in step 7: `Problem.cursor` (§3.8).

### 2.3 Status codes and problem types

New catalogue entries (`org.vcell.api.dto.problem.ProblemType`; additive, style §9.3):

| Slug | Status | When |
|---|---|---|
| `simulation-running` | 409 | `POST …/runs` while the latest run has an active job (for a never-started child, the run its status shows, §2.9). The `detail` names the run; the client reads #4 |
| `too-many-jobs` | 409 | the simulation's job count (its scan count) exceeds the per-scan limit for a non-admin |
| `cursor-expired` | 410 | `after` is older than the retention window (§3.4). `410` was added to style §9.2's table by step 4 (P5-9) |
| `wrong-site` | 409 | a stop of a run whose jobs belong to another site ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.2); added to the catalogue by step 4 |

Existing types used:

- `validation-failed` 400: malformed `after` or `cursor` (code `invalid-cursor`); bad `state`; `limit`
  out of range.
- `not-authenticated` 401.
- `account-not-linked` 403.
- `forbidden` 403: can see, may not change.
- `not-found` 404: no such simulation or run, or not visible.
- `internal-error` 500.

`503 service-unavailable` is not used until a failure can be told to be transient (the pilot's rule).

### 2.4 Access matrix

Resolution of the caller is `@Authenticated` + `Callers.requireLinkedUser` (style §10.7), except on the
endpoints that admit anonymous callers, which resolve an optional user. "Reach" is style §10.4: the
caller can read at least one document version that links the simulation. The owner always comes from the
database, never from the request.

| Endpoint | Anonymous | Unlinked login | Owner | Group member (via a linking document) | Other user, simulation reachable (public) | Other user, not reachable | Admin (not owner) |
|---|---|---|---|---|---|---|---|
| 1 start, 12 request | 401 | 403 `account-not-linked` | **202 / 200** | 403 | 403 | 404 | 403 |
| 2 get run | 200 if public | 200 if public | **200** | 200 | 200 | 404 | 200 |
| 3 stop | 401 | 403 | **202 / 200** | 403 | 403 | 404 | **202 / 200** |
| 4 run-status | 200 if public | 200 if public | **200** | 200 | 200 | 404 | 200 |
| 5, 6 document view | 200 if the document is public | as anonymous | **200** | 200 | 200 | 404 | 200 |
| 7 my jobs | 401 | 403 | own jobs only (no user parameter) | — | — | — | own jobs only |
| 8 admin jobs | 401 | 403 | 403 `forbidden` | 403 | 403 | 403 | **200** |
| 9 my events | 401 | 403 | own events + announcements | — | — | — | own events only |
| 10 get announcement | 200 | 200 | 200 | 200 | 200 | 200 | 200 |
| 11 change announcement | 401 | 403 | 403 | 403 | 403 | 403 | **200 / 204** |

- **Admin is not a run owner.** An admin may stop any run (operations, today done with the broker CLI) but
  not start one: a start runs as the owner, against their quota and storage. P5-6.
- **Owner-only fields.** `computeHost` and `batchJobId` are internal host and scheduler details, filled
  only for the owner and admins; other readers get `null`. The same `SimulationRunStatus` type is used
  for everyone.
- **Anonymous reads of status follow results.** Style §10.3 makes results reachable, including for
  anonymous callers; status is metadata of those results. Anonymous reads get the strictest rate tier
  (style §8.3).
- **#5/#6 check the document, not each simulation.** Reading the document version grants reach to every
  simulation it links, which is exactly the §10.4 rule, in one check.
- **Admin role.** Decided from the database's `admins` special users, never from a token claim. All `/api/v2`
  admin checks go through `AccessPolicy.isAdmin` (#2315); `Callers.isAdmin` delegates to it. Admin status is
  cached for 60 s, so granting or revoking admin takes effect within a minute (accepted by the lead architect
  2026-11-30). Sched's per-scan exemption (`RunRequestProcessor.isAdmin`) and v1's usage summary
  (`AdminRestService`) keep their own checks until changed under the sched review gate or retired with v1.
  _Decided 2026-12-05 (lead architect): sched's admin check caches users until sched restarts, and that stays as it is; admin changes are rare and a sched restart is acceptable. Closed._

### 2.5 Idempotency and retries

- **Start** creates at most one run of a simulation's key (not across a child and its parent, §2.9). While a run is active or a start is pending, `POST …/runs` answers
  `409 simulation-running`. If two starts are both recorded before either is processed, sched makes one
  run and both requests end `accepted` with it
  ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.4). A client retrying after a lost response reads #4: a run submitted after its
  first attempt is its own. `Idempotency-Key` (style §8.4) is not implemented in Phase 5: it needs a key
  store, which is better built once for every job resource (D-12). P5-8.
- **Stop** is repeatable:
  - stopping an active run records a stop request and answers `202`;
  - repeating it while the request is pending answers `202` again;
  - stopping an ended run changes nothing and answers `200` with the run.
- **Desktop fallback (§4.1):** never retries a start or stop over RPC after an ambiguous failure (timeout,
  5xx). Only an unambiguous "this server has no v2 run control" switches it to RPC. _Superseded 2026-12-02 (plan
  D-25): the desktop has no RPC fallback and no capability check; it never retries any call over RPC._

### 2.6 Job queries and pagination (D-11)

- **Parameters** for #7 and #8:
  - `state` (repeated: `waiting`, `queued`, `dispatched`, `running`, `completed`, `stopped`, `failed`;
    default all);
  - `submittedFrom`, `submittedTo` (RFC 3339);
  - `simulationId`; `hasData`;
  - `limit` (default **100**, max **500**); `cursor`.
- **Admin only:** `userId`, `site`, `computeHost`, `taskId`.
- **Order:** newest first by `(submitDate, id)`.
- **Cursor style: keyset, opaque.** The cursor encodes the last row's `(submitDate, id)`. Rows change
  state while a user pages but never move in this order, so keyset paging neither skips nor repeats rows,
  where `startRow` offsets (v0) do. It is the same cursor style as events (§3). The default size covers the
  desktop dialog's "past day" view in one page.
- **Proposed general D-11 rule:** collections page with `limit` and an opaque `cursor`, and answer
  `{items, nextCursor}`.

**As built in step 6** (`MySimulationJobsResource`, `AdminSimulationJobsResource` in vcell-rest; SQL in
`SimulationJobQueryDbDriver`; parameters, cursor and page mapping in `SimulationJobQueryMapper`). Where it says more
than the list above:

- **SQL.** A new driver with bound parameters, not an extension of `SimulationJobDbDriver.getSimpleJobStatus`: that
  one builds its SQL as text, pages by offset and joins the document links into the job query, which returns one row
  per linking document version, so a job can repeat. The new one reads the page's job rows (one per job, so the order
  is strict) and then, in a second statement, the documents that link the page's simulations. It reuses
  `SimulationJobTable`'s row parser. The RPC query and `SimpleJobStatusQuerySpec` are unchanged (the spec is
  serialized over RPC without a `serialVersionUID`, so a new field would break older clients).
- **`document`** is the latest document version that links the simulation: the highest BioModel key (with the
  application whose math the simulation uses), else the highest MathModel key; null when none does.
- **`userId`** (admin only) is the user's key, like `ownerId` elsewhere. Items carry `ownerName` but no owner key,
  so an administrator who sees a name finds the key elsewhere; an `ownerName` filter would be an addition.
- **`state`** values are matched without case: the generated Java client writes an enum query parameter as the
  constant's name (`RUNNING`). An unknown value, including `unknown`, is `invalid-value`.
- **Validation codes** (`FieldError.code`, field = the parameter's name): `invalid-value` (a state, a date without an
  offset, a non-numeric id, `hasData` other than true/false, an empty `site` or `computeHost`), `out-of-range`
  (`limit` outside 1–500; a date whose UTC or database-local time, rounded up to a whole second, falls outside the
  years 1970–9999), `too-long` (`site` or `computeHost` over 100 characters), `invalid-cursor` (a cursor this
  endpoint did not issue for these filters; checked once the other parameters are valid). The caller is resolved first, so an anonymous request with bad parameters is
  `401`, and a non-administrator's is `403`.
- **Unreadable rows.** A job row the shared row parser cannot read (an unknown `schedulerStatus`, a NULL `queueID`
  or `serverID` on old data) is left out of the page, logged at WARN at most once a minute, and paged past: the
  cursor is the last row *read*, not the last row returned. A page can therefore hold fewer than `limit` items, or
  none, with a non-null `nextCursor`; clients page until `nextCursor` is null. (A row can't be sent as `unknown`: the
  server never sends `UNKNOWN`.)
- **The cursor** holds a versioned `(submitDate, id)` as fixed-width text,
  `j2|uuuu-MM-dd'T'HH:mm:ss.SSSSSS|<19 digits>`, so every cursor has the same sealed length; the date is the
  database's local wall-clock time. The text is sealed by `CursorCodec` (AES-GCM under the per-site key
  `vcell.api.cursor.key`, style §1.2) and bound to the listing: the endpoint (own jobs or every user's), the owner and
  every filter, but not `limit` (`SimulationJobQueryMapper.cursorContext`). A forged or altered cursor, another user's,
  the other endpoint's or one sent with other filters is `400 invalid-cursor`. A cursor is still a position, not a
  permission: the owner filter comes from the caller. (Round 7, 2026-12-01; until then the cursor was plain
  base64url. Clients treat it as an opaque string, so only a cursor held across that upgrade is refused, and the
  client restarts the listing.)
- **Date binds.** The keyset position and the `submittedFrom`/`submittedTo` bounds are read as `LocalDateTime` and
  bound as wall-clock values (`ReferencingDocumentsQuery.bindDate`: `setObject` with `CAST(? AS DATE)` on Oracle, the
  text with `CAST(? AS TIMESTAMP)` on PostgreSQL), never through `java.sql.Timestamp`, whose conversion through the
  JVM's zone moves a time in a daylight-saving gap by an hour (round 7; `SimulationJobQuerySqlTest` covers the gap
  under America/New_York).
- **A last row no cursor can hold.** A page whose last row has a stored submit date outside 1970–9999 (old data, or
  PostgreSQL's `±infinity`) is returned with `nextCursor` null and a WARN naming the job, not a `500`; older rows are
  not reachable by paging (review default after round 7).
- **Dates.** `submittedFrom`/`submittedTo` are converted to the database's local time. On Oracle (`DATE`, whole
  seconds) a bound with a fraction of a second is rounded inward, which matches comparing exactly. Until #2409
  PostgreSQL stored sched's submit dates at midnight, so the tests use whole days and rely on the key for order within
  a day; `vc_simulationjob` keeps the time of day since #2409 (the other five tables still lose it, #2310).
- **Indexes.** Without `simjob_submit_id` and an index on `vc_simulation(ownerRef)`, each page costs what the RPC
  query costs today (a scan and a top-N sort). Applied 2026-12-01 ([`database-design-patterns.md`](database-design-patterns.md),
  "Shared-database DDL log"): `simjob_submit_id` was created; `sim_ownerref` already existed on prod as
  `vc_simulation_ownerref`; the document lookup uses prod's `vc_biomodelsim_simref` and `vc_mathmodelsim_simref`.
- **Admin check.** `Callers.requireAdmin` resolves the linked user and asks `Callers.isAdmin`, which delegates to
  `AccessPolicy.isAdmin` (#2315), the single admin check: the database's `admins`, never a token claim, cached per
  user for 60 s. Granting or revoking admin therefore takes effect within a minute, not on the next request.
- **`runId` is job 0's run** (P5-1a). Each page also reads every stored task of job 0 of the page's simulations
  (`Page.job0Tasks`, one statement on `sim_job_task_unique`), and `RunTasks.runOfTask` (#2316) gives each listed task
  the run of the job-0 start submitted at or before it, in whole seconds (the rule of `membersOfRun`, highest run on a
  tie; the job's own run if no job-0 task precedes it). `SimulationJobSummaryMapper.toDto` takes the run as an
  argument instead of deriving it from the job's own task id. `taskId` still shows the job's own task.
- **Null fields.** `SimulationJobSummary` and `DocumentLink` omit null fields (style §2.2 rule 2), because their
  generated schemas are not nullable and the response validator refuses an explicit `null`; `nextCursor` is
  declared nullable and sent as `null`. Step 4's other records will need the same choice when their endpoints are
  built.
- **Capabilities.** Not listed in `GET /api/v2/capabilities` yet: Phase 5's feature group is added with step 7 (§7).

### 2.7 As built in step 5a (run control: #1, #3, #12; #2316)

`org.vcell.restq.v2.simulations` (`SimulationRunsResource`, `SimulationRunsService`, `RunTasks`); mappers
`RunRequestMapper` and `SimulationIds` in `vcell-api-mapping`. Starts and stops are recorded through v1's writer
(`SimulationRestService.recordStartRequest`, `cancelPendingStarts`, `recordStopRequest`), so v1 and v2 share one write
path and its checks. _Since plan §5.1.2 (D-26):_ the checks and inserts live in `vcell-server`
(`cbit.vcell.modeldb.SimRunRequestWriter`), which `SimulationRestService` delegates to unchanged, and which vcell-api's
`/health` canary uses to start and stop its simulation. Where it differs from §2.1–§2.5, or settles what they leave open:

- **Callers who may not act: `403` if they can reach the simulation, else `404`**, as §2.4 says. 5a first answered
  `404` to both, until `AccessPolicy.canReadResults` (style §10.4, #2315) existed; #2319 tells them apart. Order on
  #1, #3 and #12: no such simulation (on #12, no such request of it) → `404`; owner or admin → proceed (an admin's
  start is still `403`); the caller can read the simulation's results (a group member of a linking document, anyone
  for a public one) → `403 forbidden`; otherwise `404 not-found`, so a simulation the caller cannot see is not
  revealed. Reachability is asked only of a caller who may not act. The access-matrix test covers each row.
- **Admin.** Every `/api/v2` admin check goes through `AccessPolicy.isAdmin` (#2315): listed in the database's
  `admins` special users (lead architect, 2026-11-30: no elevation for now). v2 reaches it through `Callers.isAdmin`,
  and v1's per-scan exemption through the same bean. Admin checks outside `/api/v2` (sched's per-scan exemption, v1's
  usage summary, and others listed in #2321) keep their own until changed under the sched review gate or retired
  with v1 (§2.4). An admin who is not the owner gets `403 forbidden` on a start,
  may stop any run, and **may read any run request** (row 12 of §2.4 said `403`; the lead architect's instruction
  for 5a allows it).
- **Stop of the latest run**, in v1's order: first the simulation's pending starts are cancelled (a cancelled start
  reads `cancelled` on #12), **then** the runs are read and the stop decided. If sched accepted a pending start
  before it could be cancelled, that start made a newer run, and **that run is stopped**, as a v1 stop would (it
  targets the latest run read after the cancel). The start is found among all the simulation's requests (an ACCEPTED
  START whose run is the newer run), not as the newest one, which a request recorded meanwhile, such as another
  caller's stop, would hide (#2321); the answer is the named run, ended, `200`. A newer run made with no
  request (an RPC start) leaves the named run an older one. Otherwise a stop of the named run is recorded, unless one
  of it is already pending **for this site**. A stop is recorded **even when the run has ended**, so sched clears
  stray solver processes as RPC and v1 stops do ([`sched-run-request-proposal.md`](sched-run-request-proposal.md)
  §3.2); the answer is then `200`, with `stopRequested` true while that stop is pending. (Order and site filter: review
  of #2316, findings 1 and 2.)
- **Stop of an older run** answers `200` with that run and records nothing. Its members are found by P5-1a's rule:
  job 0's task of the run, and for each other job its latest task submitted in the same second as job 0's or later
  and before job 0's next start (`RunTasks`; the processor's rule, with its limits). The rule is tested by the Fast
  `RunTasksTest`, written when PostgreSQL dropped the time of day from these dates; `vc_simulationjob` keeps it since
  #2409 (the other five tables still lose it, #2310).
- **Another site's latest run** is `409 wrong-site` at request time, whether or not it has ended, and no stop is
  recorded; the simulation's pending starts are still cancelled first (review of #2316, finding 3).
- **A never-ran simulation's pending start cannot be cancelled through v2**: there is no run id to name. v1 stop
  still cancels it.
- **Malformed ids** (`simulationId`, `requestId` not a key; `runId` not a non-negative `int`) are
  `400 validation-failed` with `errors[]` code `invalid-id` (new `FieldError` code).
- Every record of `org.vcell.api.dto.simulations` and `org.vcell.api.dto.events` omits null members
  (`@JsonInclude(NON_NULL)`, as `Problem`): absent means null (style §2.2 rule 2). Not `UnknownEvent`, which is
  client side only and never serialized. `SimulationRun.ownerId` and `ownerName` stay required: the server fills them
  from the database's owner, and the mapper refuses a run without them.
- **A stored request of a kind or state this server does not know** (a newer writer's row) reads `unknown` on #12
  instead of failing (style §2.2 rule 1). `unknown` is therefore listed in the `RunRequestKind` and
  `RunRequestState` schemas: the server sends it, unlike the other enums' client-only `UNKNOWN`. _Decided 2026-12-10
  (lead architect, CD-85): kept, as a documented exception in style §2.2: a new stored value fails soft._
- **The per-scan admin exemption is asked only for a scan over the limit** (`SimulationRestService.AdminCheck`), as
  before the shared writer, so an ordinary start makes no admin query.
- `SimulationStatusMapper.toRunDto` takes the run id from job 0 (P5-1a), not from the highest task, and gives it to
  every job of the run: `SimulationJobMapper.toDto` takes the run as an argument instead of deriving it from the job's
  own task id, whose `taskId` stays visible (review round 4). `EventMapper.toDto` takes it too: an event carries one
  job's status, so its writer (step 7) decides job 0's run.
- A stop whose simulation is deleted, or whose run's rows disappear, between the first read and the re-read after the
  cancel answers `404 not-found` (review round 4).
- `Location` on #1 is a path (`/api/v2/simulations/{id}/run-requests/{requestId}`).
- Phase 5's feature group is **not** in `GET /api/v2/capabilities`: it is added by the PR that completes step 7
  (§4.1).

### 2.8 As built in step 5b (status reads: #2, #4, #5, #6; #2326)

`SimulationRunStatusService` in `org.vcell.restq.v2.simulations`; #2 and #4 in `SimulationRunsResource`, #5 and #6 in
`BioModelSimulationRunStatusesResource` and `MathModelSimulationRunStatusesResource`; the document's links are read by
`DocumentSimulationsDbDriver` (vcell-server). Runs and their members come from `RunTasks` (P5-1a), rows through the
same store as 5a (`SimulationRestService`). Where it settles what §2.1–§2.4 leave open (defaults taken; the lead
architect may overturn any):

- **Access.** #2 and #4 ask `AccessPolicy.canReadResults`, #5 and #6 `canReadBioModel` / `canReadMathModel` once for
  the document and then list every simulation it links without asking per simulation (§2.4). No new access SQL. A
  caller who may not read gets `404 not-found`, the same answer as for an id that does not exist; there is no `403` for
  access on these reads, because every caller who can see the object may read its status (the §2.4 rows have none).
  Their one `403` is not about access: a login linked to more than one VCell user is `403 forbidden` on every v2
  endpoint, these reads included (`Callers`; #2321). It is not read as anonymous, which would silently hide the
  caller's own private objects, and not a `500`, because the caller can unlink an account (v1 lets an already
  linked login register a second user). Admins read
  every existing simulation and document (`AccessPolicy`'s admin branch). The access-matrix test
  (`SimulationRunStatusResourceTest`) covers anonymous and unlinked callers on public and private models, the owner, a
  group member, another user on public and private models, and an admin who is not the owner, for each endpoint.
- **Anonymous and unlinked callers.** The four reads are `@PermitAll`; the caller is resolved with
  `Callers.optionalLinkedUser`, which gives null both for an anonymous caller and for a login with no linked VCell
  account, so an unlinked login is anonymous (§2.4, "as anonymous"). A token that is sent but invalid is still `401`
  (proactive authentication). The spec declares the sign-in **optional**, `security: [{openId: []}, {}]`
  (`@SecurityRequirementsSet` with `openId`, and an empty one), so generated clients send a token when they have one:
  without it the Python and Angular clients sent none, and an owner reading their own private simulation got `404`
  (review of #2326, finding 1; `RunStatusOptionalSecurityTest` checks the spec and the Python client). Each method of `SimulationRunsResource` now declares its own access (`@Authenticated` on
  #1, #3, #12), not the class: SmallRye documents a `@PermitAll` method of an `@Authenticated` class as secured, with a
  `403` and a security requirement it does not have.
- **Validation comes first:** a malformed id is `400 validation-failed`, code `invalid-id` (field `simulationId`,
  `runId`, `bioModelId` or `mathModelId`), for anonymous callers too; it reveals nothing.
- **Owner-only fields.** `computeHost` and `batchJobId` are filled for the simulation's owner (`vc_simulation.ownerRef`,
  read from the database) and admins. In #5/#6 this is decided per simulation by that simulation's owner, not the
  document's.
- **Pending requests in a status.** `stopRequested` (on #2, and on #4–#6's `latestRun`) is true while a `PENDING` stop
  names that run, **on any site**, as v1's status reads pending requests from every site (2c's default). (5a's check
  "a stop of it is already pending" stays filtered to this site; that decides whether to record one, not what to
  show.) **A pending start is not shown**: the records of §2.2 have no field for it and it has no run yet, so the
  status stays the latest run's, or `never-ran`, and is never a made-up state. A v2 client follows its start request
  (#12) to the run id and then waits for that run (§4.2), which is what protects it from an earlier run's
  `completed`; v1's `START_REQUESTED` exists because v1 clients have no run id. An additive `startRequested` on
  `SimulationRunStatus` would show it if the desktop needs it (step 8). Pending requests are read **before** the job
  rows, as v1's status does, so a stop carried out between the two reads shows as ended with `stopRequested`, never as
  active without it.
- **P5-1a.** #4–#6 report job 0's latest run with the members `RunTasks.membersOfRun` gives; #2 reads the named run the
  same way, so an older run of a scan whose task counters diverged has job 0 alone when another job's task of that
  start was never inserted. Every job carries the run's id; its `taskId` stays its own. A run job 0 never had is
  `404`.
- **#5/#6 order and contents.** One entry per simulation the version links, ascending by simulation key, including
  those that never ran; an empty list when it links none. A BioModel id given to #6 (or the reverse) is `404`. A
  document deleted after its "readable" decision was cached (60 s) is `404`: its existence is checked again where #2
  and #4 re-read the simulation (review of #2326, finding 3). A simulation whose stored rows this software cannot read
  (an unknown state, old data) is left out of the view and logged at WARN, so it does not fail the other simulations'
  statuses; #4 for it still answers `500`. A database failure still fails the request.
- **Queries.** #2 and #4 make, after the access decision: the simulation (`getSimulationRep`), its pending requests,
  and every job row of it (`getSimulationJobStatusArray`), the reads 5a's stop makes. #5/#6 read the document's
  existence and then, in **one** statement, its simulations with their owners (`DocumentSimulationsDbDriver`: the link
  table joined to `vc_simulation` and `vc_userinfo`, by `biomodelRef` / `mathmodelRef`, bind parameters, the same SQL
  on Oracle and PostgreSQL; no stored simulation text is read or parsed, review of #2326, finding 2), then two queries
  per simulation (pending requests, job rows). No index is proposed: the link lookup is the one
  `BioModelTable.attachChildKeys` already makes for the desktop's model listing; to measure on dev before the desktop
  switches (step 8).
- `Cache-Control: no-cache` on all four: a status changes.
- **Spectral.** `run-status` joins `run-requests` in the verb rule's list of compound nouns (`vcell-path-no-verbs`):
  "run" is its first word, not a verb.
- **Equivalence with RPC** (§5.3): #4 and #5 give RPC's aggregate state, details and `hasData` for a scan with mixed
  job states (`SimulationRunStatusResourceTest`).
- As in 5a, the endpoints are not in `GET /api/v2/capabilities` until step 7, and D-20's anonymous rate tier does not
  exist yet. No dev release carries them before `AccessPolicy`'s indexes are applied (plan, "AccessPolicy").

### 2.9 Child simulations (`parentSimRef`)

_Decided by the lead architect, 2026-11-30 (review of #2326): child simulations are resolved on the server. Corrected the
same day (review of #2328): a start is never resolved._

A simulation saved as mathematically equivalent to an earlier one has a `parentSimRef` (`vc_simulation`): it reuses the
parent's results, and its status is the parent's. The desktop resolves this on the client
(`SimulationInfo.getAuthoritativeVCSimulationIdentifier()`, used by `ClientRequestManager` for status). Before this
section nothing on the server did, so the v2 status reads showed such a simulation as never-ran, and v1 export of it found
no data.

- **Running a child makes it independent; a start is never resolved.** Before running a child, the desktop clears its
  version (`ClientRequestManager`, the loop over the simulations to run that calls `clearVersion()` on any with a
  `parentSimRef`) and saves the document with those simulations in `independentSims`, for which
  `ServerDocumentManager.saveBioModel` skips the equivalence test. The run is therefore a new edition with no parent,
  under its own key; the desktop never runs anything under a parent's key. pyvcell does the same: `save_and_start` saves
  the simulation to run as independent (pyvcell #74), and clears the version of a simulation with a parent link before
  saving (an open pyvcell PR). The server cannot make a new edition, so v1
  and v2 starts record the START on **the named simulation's own key**, as before this section, and never write into the
  parent's key. From then on, the child's own request and then its job rows make it independent (next point).
- **A start is refused while the run its status shows is active (default taken; the lead architect may overturn).** The
  start's checks are made on the named key, as before (a START pending there, or an active run), **and**, when the
  simulation's data simulation is another key (a never-started child), on that key too, with the same two checks:
  `409 simulation-running` while its latest run is active or a START is pending on it. Nothing is recorded on either key
  then. The START, when accepted, is still recorded on the named key. Reason: the status of the child shows the parent's
  run as running, so accepting the start contradicted the start's own documented `409` and started a second run of the
  same math beside the parent's. A STOP pending on the parent does **not** refuse, as on the own key: once the child's
  START is recorded the child is independent, and the STOP only stops the parent's run; refusing would make a v1 stop
  then start of a child (v1 records a stop even of an ended run) answer `409` until sched decides the stop, and forever
  if the stop waits on another site. A cross-owner parent is not the data simulation, so it never refuses. The problem
  type is the existing one (§2.3); the check costs the one `dataSimulationKey` statement, plus the parent's pending
  requests and job rows only for a never-started child. A child with runs or requests of its own is its own data
  simulation and is judged by its own key only.

  **Accepted limit of this default: the refusal is one-way.** The child waits for the parent, but a parent's start does
  not check its children, and a child's start and its parent's start that both pass their checks before either is
  recorded are not serialized. §2.5's "at most one run" holds per key only (sched gives concurrent starts of one key one
  run). So two runs of the same math can result, one under each key: a duplicate run, costing compute, not corrupted
  data, since each run's results are under its own key.
- **Rule (the data simulation).** For stop, status, run requests and result reads, the **data simulation** of S is S's
  `parentSimRef` when all of these hold, otherwise S itself:
  1. the parent row exists (the foreign key requires it; old data could lack it);
  2. the parent has the **same owner** (`ownerRef`) as S. A cross-owner parent is not followed: results are stored
     under the owner, so the child's owner has nothing there to stop or read (the same condition as `AccessPolicy`'s
     child rule, style §10.4);
  3. **S was never started:** no `vc_simulationjob` row and no `vc_simrunrequest` row (any kind, any state) has S's key.
     A child counts as independent once it has requests or runs of its own. A start recorded moments ago, still pending,
     already counts, so status right after a start shows the child's own pending start (v1 `START_REQUESTED`, v2
     `never-ran` with `dataSimulationId` the child), never the parent's last run. This gives the desktop's behaviour
     without editing any row.
- **Transition (default taken; the lead architect may overturn).** Rule 3 also covers children that v1 (pyvcell)
  started before this section, whose runs and data are under their own keys, some possibly still running (SpringSaLaD
  runs last up to 20 days): their own job rows keep them on their own key for status, stop and export, a second start is
  refused while their run is active, and a START still pending on their own key is found and cancelled by a stop.
  One corner: the request cleanup deletes decided requests after its retention, so a child whose only own requests
  were rejected or cancelled (it never got a job row) falls back to its parent once they are deleted. It never ran,
  so it again shows the results it had before its start.
- **One hop; parents do not chain.** The save path (`SimulationDbDriver.insertVersionableInit` and
  `updateVersionableInit`) points a new edition at the old one's `parentSimRef` when it has one, else at the old one
  ("prior link is transitive"), and simulation rows are never updated, so a parent never has a parent of its own. A
  chain could only come from a row written another way; it is resolved one hop, as the desktop and `AccessPolicy` do. No
  depth cap is needed.
- **One rule, one SQL expression.** `DataSimulationDbDriver` (vcell-server) holds the rule as one select-list expression
  over a `LEFT JOIN` to the parent row: the join is by primary key with the owner condition, and rule 3 is two bounded
  `NOT EXISTS` probes, on `vc_simulationjob.simRef` (the leading column of `sim_job_task_unique (simRef, jobIndex, taskID)`)
  and `vc_simrunrequest.simRef` (`simrunreq_simref`). Both indexes are in the repository's DDL
  (`SimulationJobTable`, `SimRunRequestTable.getCreateIndexSQL`, `init.sql`), and the PostgreSQL plan uses them
  (`DataSimulationDbDriverSqlTest`). Keys are bound as numbers, no stored text (CLOB) is read, and the SQL is the same on
  Oracle and PostgreSQL. Two users of the expression:
  - `DataSimulationDbDriver.dataSimulationKey`, one statement for one simulation, which vcell-rest calls through
    `SimulationRestService.dataSimulationKey`;
  - `DocumentSimulationsDbDriver`, the one statement of #5/#6, which returns each linked simulation's data key with its
    owner, so the document views make no lookup per simulation and check out no extra connection.

  Not cached: the answer changes when a child is started. One extra query on #2, #3, #4, #12 (only for a request recorded
  on another key), #1 and v1 start (whose check reads the data simulation), v1 stop, status and export, and field data
  from a simulation; none on #5/#6.
- **Where it applies.** Access is decided on the simulation the caller **names**, exactly as before: the owner check
  for a start or stop, `canReadResults` for #2, #4 and for telling `403` from `404` on #1, #3 and #12, the document
  for #5/#6. Then:
  - #1 start and v1 start: recorded on **the named key**, always (above), and refused while the data simulation's run
    is active or a START is pending on it (above);
  - #3 stop and v1 stop read the data simulation's runs, cancel its pending starts and record the STOP on it, so a stop
    of a never-started child stops the parent's run it shows, and a stop of a started child reaches its own run;
  - #2 run, #4 run status, each linked simulation of #5/#6, and v1 status read the data simulation's runs and pending
    requests;
  - #12 run request: a request of the named simulation is one recorded on the named key **or** on its data simulation
    (a stop made through a never-started child is recorded on the parent and read back through the child). The answer
    is unchanged otherwise: the owner and admins read it; another caller is `403` if they can read the **named**
    simulation's results, else `404`. A caller who may read a child may read its parent's results (style §10.4,
    DM-3), so showing the parent's requests reveals nothing new. Request ids are the table's own;
  - **result reads:** v1 export (`ExportService.createExportJobFromRequest`, pyvcell's `export_n5` after its start and
    status) and field data from a simulation (`FieldDataService.saveFieldDataFromSimulation`) read the data simulation's
    results, with the named simulation's owner, which the rule makes the parent's too.

  Access is never decided on the parent: a caller who can read the parent (say, through a public version) but not the
  child gets `404` on every endpoint of the child (`ChildSimulationResolutionTest.aReaderOfOnlyTheParentCannotReachTheChild`).
- **Responses: `dataSimulationId`.** `SimulationRunStatus`, `SimulationRun` and `SimulationRunRequest` carry
  `dataSimulationId`, the key that holds the runs and results, next to `simulationId`, which is now always the
  simulation as named (or, in #5/#6, as the document links it). Each job keeps its own `simulationId`, the key it ran
  under, so in a never-started child's status the jobs name the parent. **Always present** (required in the schema), equal
  to `simulationId` when no parent is followed. Reasons: a client never needs a fallback rule ("absent means the same"),
  which generated clients would not encode; the name and the always-present form match the dataset-metadata design's
  `DatasetInfo.dataSimulationId` (#2279), so one id names the results in every area; and a caller who sees the status may
  read those results anyway (style §10.4). Additive: no field changed type or was removed; the endpoints are not released
  (§2.7, §2.8: not in capabilities, no dev release). A start's `dataSimulationId` is always its `simulationId`.
- **v1.** v1 stop, status and export check the caller against the simulation named (owner; the BioModel and its link;
  export as before), then act on and read the data simulation. v1 start records on the named key. v1's response shapes are
  unchanged: no field was added.
- **Not resolved, and why.**
  - v0 (`vcell-api`, `RestDatabaseService`: start, stop, status, `/simdata`) builds `VCSimulationIdentifier` from the
    requested key. It is retiring (plan Phase 8), its start and stop go to sched over RPC (outside this change), and neither
    the desktop nor pyvcell uses it for these.
  - The export pipeline after the request (`ExportRequestListenerMQ`, `ServerExportEventController`) carries the
    identifier the request built, already resolved.
  - v2 job lists (#7, #8) list job rows, which already carry the key they ran under.
- **Sched is unchanged.** The request row already carries the key sched acts on. No DDL.
- **Differences from the desktop**, all decided:
  - the desktop follows a cross-owner parent and a missing parent row, pairing the parent's key with the child's owner;
    the server follows neither;
  - the desktop runs a child as a new, independent edition; the server runs it under its own key (it cannot make an
    edition), and rule 3 then treats it as independent. Neither ever runs under the parent's key.

  For the status path (a simulation with no parent, a never-started same-owner child, a one-hop chain) the two agree, and
  for the run path both run under a key with no followed parent
  (`ChildSimulationResolutionTest.theDataSimulationIsTheDesktopsStatusKeyExceptWhereDecided`,
  `aRunIsNeverUnderTheParentsKeyOnTheDesktopOrTheServer`).
- **For the lead architect: how many children already have runs of their own.** Read-only, as SYSDBA; it counts
  same-owner children with job rows under their own key (rule 3 keeps them there), and how many of those have a job not
  yet ended (`schedulerStatus` 0–3: waiting, queued, dispatched, running; an upper bound, since an old row of a retried
  task counts too):

  ```sql
  SELECT COUNT(DISTINCT c.id) AS children_with_own_runs,
         COUNT(DISTINCT CASE WHEN j.schedulerStatus IN (0, 1, 2, 3) THEN c.id END) AS of_which_active,
         COUNT(DISTINCT c.ownerRef) AS owners
  FROM VCELL.vc_simulation c
  JOIN VCELL.vc_simulation p ON p.id = c.parentSimRef AND p.ownerRef = c.ownerRef
  JOIN VCELL.vc_simulationjob j ON j.simRef = c.id;
  ```
- **Tests.** `ChildSimulationResolutionTest` (vcell-rest, 24): v2 and v1 start of a child record on the child with the
  parent's rows and requests untouched, and status right after shows the child's pending start; v2 and v1 starts of a
  never-started child are refused, with nothing recorded, while the parent's run is active or a START is pending on the
  parent, and accepted on the child (the parent untouched) once the parent's run has ended, while a STOP is pending on
  the parent, or when the parent is another owner's; a child with runs of its own is judged by its own key only; a
  never-started child
  follows the parent for #2, #4, #5, #6, #12, v1 status, v1 export, v2 and v1 stop; after a start (and for a child with
  its own job rows, or a pending START of its own) status, export and stop use the child, and a stop cancels that START;
  a cross-owner parent; a missing parent row; a reader through the child's document only; a reader of the parent only;
  an unrelated user; the desktop's status path and run path. `DataSimulationDbDriverSqlTest` (Oracle_IT): the rule and
  the document query on Oracle and PostgreSQL, including a chain, own job rows, own pending and decided requests, and the
  PostgreSQL plans. Negative controls are recorded in #2328 and, for the start refusal, in its own PR.

---

## 3. The event log

D-13 is decided: cursor polling over a persisted log; sequence ids; one envelope with a `type`; about 24 h
retention; `?after=<cursor>`; SSE later on the same envelope. This section designs it.

**Principle: events are notifications; resources are the truth.**

- A client that misses events (expired cursor, fresh start) re-reads the resources (run status, export
  jobs) and continues from a new cursor.
- No consumer needs a replay of history, so a fresh client starts at the head.

### 3.1 Table

A new operational table (`docs/database-design-patterns.md`, "Summary: Creating a New Operational Table"),
class `cbit.vcell.modeldb.EventLogTable`, registered in `SQLCreateAllTables.getVCellTables()` after
`UserTable`.

```java
public final Field ownerRef   = new Field("ownerRef",   SQLDataType.integer,       UserTable.REF_TYPE); // NULL = every user
public final Field serverID   = new Field("serverID",   SQLDataType.varchar2_20,   "NOT NULL");        // site, as vc_simulationjob
public final Field eventType  = new Field("eventType",  SQLDataType.varchar2_64,   "NOT NULL");
public final Field subject    = new Field("subject",    SQLDataType.varchar2_255,  "NOT NULL");        // "simulations/123/jobs/0"
public final Field payload    = new Field("payload",    SQLDataType.varchar_4000,  "NOT NULL");        // the event body as JSON, <= 4,000 bytes
public final Field insertDate = new Field("insertDate", SQLDataType.date,          "NOT NULL");        // database clock
```

Generated DDL (via `AdminCli db-create-script`; Oracle by hand for production):

```sql
-- PostgreSQL (init.sql, generated section)
CREATE TABLE vc_eventlog(id bigint PRIMARY KEY, ownerRef bigint REFERENCES vc_userinfo(id) ON DELETE CASCADE,
    serverID varchar(20) NOT NULL, eventType varchar(64) NOT NULL, subject varchar(255) NOT NULL,
    payload varchar(4000) NOT NULL, insertDate timestamp NOT NULL);
CREATE INDEX eventlog_owner_id ON vc_eventlog(ownerRef, id);
CREATE INDEX eventlog_insertdate ON vc_eventlog(insertDate);

-- Oracle (production migration)
CREATE TABLE vc_eventlog(id NUMBER PRIMARY KEY, ownerRef NUMBER REFERENCES vc_userinfo(id) ON DELETE CASCADE,
    serverID VARCHAR2(20) NOT NULL, eventType VARCHAR2(64) NOT NULL, subject VARCHAR2(255) NOT NULL,
    payload VARCHAR2(4000) NOT NULL, insertDate DATE NOT NULL);
CREATE INDEX eventlog_owner_id ON vc_eventlog(ownerRef, id);
CREATE INDEX eventlog_insertdate ON vc_eventlog(insertDate);
```

- **Shared database.** Dev and prod share this table's database, so it follows
  `docs/database-design-patterns.md`, "Shared database". `ownerRef` cascades, so deleting a user is never
  blocked by their events. The `(ownerRef, id)` index also covers the foreign key. The DDL runs with the
  lead architect's OK.
- **Ids** come from `newSeq`, like every key (`docs/database-design-patterns.md`, "Key Generation").
  They grow in order of allocation; gaps are normal (the sequence is shared), and nothing relies on
  their absence.
- **Composite index.** `SQLCreateAllTables.createIndex` (`:51-80`) takes one column; it gets a
  multi-column overload. Oracle indexes rows with a `NULL` `ownerRef` in `(ownerRef, id)` because `id` is
  never null, so announcements (`ownerRef IS NULL`) are found through the same index.
- **Payload.** JSON, written with the DTO module's own Jackson mapper. **`VARCHAR2(4000)`, bounded by the writer**
  (lead architect, 2026-12-01, #2334; not a CLOB): the store refuses a payload over 4,000 bytes of UTF-8 as a lost
  event, and sched (3b) truncates the event's message (about 2,000 characters, then a final byte-length check) so the
  serialized event fits. The job row keeps its own 4,000-character `statusMsg`.
- **`serverID`** keeps sites apart, as the site-scoped JMS topics do today.
- **No foreign key to `vc_simulation`.** `subject` is text, so deleting a simulation never waits on, or
  cascades into, the log; a row lives at most a day.

Decided in #2300 ([`sched-event-log-proposal.md`](sched-event-log-proposal.md) §9): the second index is `(serverID, insertDate)`, not `(insertDate)`, because the cleanup deletes only its own
site's rows (§3.4); the payload is the event body (for `simulation-job`, the `SimulationJob` record), and the
envelope is built from the row; `EventLogTable` declares its indexes in `getCreateIndexSQL()` as
`SimRunRequestTable` does, so `createIndex` gets no multi-column overload; the Oracle DDL runs through the
SYSDBA route after a rehearsal on the Oracle test container (`database-design-patterns.md`, rule 4).

### 3.2 Writers

| Event type | Written by | When | Notes |
|---|---|---|---|
| `simulation-job` | **sched**, inside `SimulationDatabaseDirect`'s two job-row write methods (insert and update), which every job-row write passes through; `SimulationStateMachine` does not change (#2300 Q1) | every state change; progress at most once per **30 s** per job | Written **in the same transaction as the `vc_simulationjob` write** (an `AdminDBTopLevel` method that does both on one connection). An event-insert failure is rolled back to a savepoint and logged; the status write still commits (#2300 Q2, §3.7). The owner comes from the database (`vc_simulation.ownerRef`), so v2 events, system aborts included, reach the owner. The v0 JMS publish is unchanged, so v0 system aborts stay addressed to `All` (#2300 Q3) |
| `simulation-job` (start) | the same writer: each job's `waiting` event commits with that job's row insert | on insert | settled by #2300 (Q1) |
| `export-job` | the **export pod** (`ServerExportEventController`, where it publishes to AMQP `client-status` today, `:67-68,112`) | start, progress (at most every 10 s), completion, failure | The legacy JMS export path in the data service (`SimDataServer.java:143-146`, `ExportRequestListenerMQ`) gets no writer: decided 2026-12-01, it is treated as unused by `/api/v2`, to be confirmed from telemetry before v0 retires (plan §3.5) |
| `announcement` | `PUT`/`DELETE /api/v2/admin/announcement` | on change | `ownerRef` NULL. The current text is also kept as a single row in a small `vc_announcement` table, so a client starting later reads it from #10 instead of the 24 h log |
| `data-job` | the data service, with the Phase 3 port of background time series (D16) | | not in Phase 5. _Amended 2026-12-09 (time-series design TS-5):_ no job and no `data-job` events; a request over the caps is `413`; the desktop splits long jobs into synchronous windows; the `Event` union stays open. |

- **Progress is coalesced; transitions never are.** Solvers report every 5 s per job (§1.2), and a large
  parameter scan has hundreds of jobs. The 30 s interval is a starting value to tune on dev against
  measured rows per minute (§5.4). _2026-12-10 (lead architect, contract defaults CD-78): the 5 s settle window,
  the 23 h 59 min readable retention and export progress at most every 10 s are confirmed; this per-job progress
  interval stays open until the dev event-volume measurement (`RELEASING.md` item 4), before the release
  candidate._ The latest progress is also in `vc_simulationjob.statusMsg` (stored as
  `WORKEREVENT_PROGRESS|<value>`, `SimulationMessage.java:197-199,378-380`), which is where #4 reads it.
- **Ordering per job.** Each job's row write and its event commit in one transaction, under that job's state
  machine lock, so for one job, id order is transition order. No order is promised across the jobs of a run
  (#2300 Q8: none is needed).

_Decided in #2300 (2026-12-01); the table above states the result._

### 3.3 Reading and the cursor

`GET /api/v2/users/me/events?after=<cursor>&limit=<n>` (limit default 500, max 1000).

**The query** runs two index range scans, combined:

```sql
SELECT … FROM vc_eventlog
 WHERE (ownerRef = :caller OR ownerRef IS NULL) AND serverID = :site
   AND id > :afterId AND insertDate <= :dbNow - :settle
 ORDER BY id FETCH FIRST :limit + 1 ROWS ONLY
```

**The cursor is opaque** to clients: the fixed-width text `v2|<lastId, 19 digits>|<issuedAtMillis, 19 digits>`,
sealed by `CursorCodec` (AES-GCM under the per-site key `vcell.api.cursor.key`, style §1.2) and bound to the
caller's user key. (Round 7, 2026-12-01; until then it was base64url of `v1.<lastId>.<issuedAtMillis>`.)

- **Malformed input** (not 1–400 characters of canonical base64url, `CursorCodec.wellFormed`) is
  `400 invalid-cursor`, as is a cursor dated more than a minute in the future.
- **A cursor of the right form that does not open** is `410 cursor-expired` with a head cursor for the caller, as an
  expired one is (below): one sealed under an earlier key (the site's key changed, or a pod ran without it), one held
  across the round-7 upgrade, another user's, altered or forged. A genuine one must not make the client restart at the
  head on a `400` and silently lose the events in between; the `410` tells it to re-read what it follows. This is safe:
  whoever sends a forged cursor receives only their own head. (Review default after round 7. The job and reference
  listings keep `400`: restarting them loses nothing.)

- `lastId` is the highest id returned, or the starting id if nothing was returned.
- `issuedAt` is the database time of the response.
- Every response returns a fresh `nextCursor`, even when it has no events. So a client that keeps polling
  never holds an old cursor.
- **Without `after`:** the response has no events and a cursor at the head (`MAX(id)`, now). That is how a
  client starts.
- **`hasMore`** is true when more than `limit` rows matched; the client asks again at once instead of
  waiting for the next poll.

**The settle window** (default **5 s**) covers late commits. Ids are assigned at insert, but transactions
commit in their own order. A reader that saw id 101 committed while id 100 was still uncommitted would set
its cursor past 100 and never see it. Reading only rows older than the window makes that impossible unless
a transaction stays open longer than the window after its insert. The event insert is the last statement
before commit, so a transaction is open for milliseconds after it. The cost is that events arrive up to
5 s late, comparable to the desktop's 3 s poll. Database-specific snapshot tricks (PostgreSQL `xmin`,
Oracle `ORA_ROWSCN`) were rejected: they differ between the test and production databases.

**Expiry.** A cursor whose `issuedAt` is older than the retention window minus the settle window answers
`410 cursor-expired`. Its problem carries a head cursor in an extension member `cursor`. The client then:

- re-reads the status of the documents it has open (#5/#6) and its export jobs;
- continues from that cursor.

Expiry is judged on the cursor's age, not on whether its id is still in the table: ids have gaps, so the
table cannot tell a deleted row from one that never existed.

**Authorization.** The only filter is the caller's own `ownerRef` (plus announcements) and the serving
site. There is no parameter that names another user, so there is nothing for object-level authorization to
check beyond the caller's identity. Events go to the **owner** of the simulation or export only. A reader
of a public model sees its runs' status through #4-#6, not through events.

### 3.4 Retention and cleanup

- A Quarkus `@Scheduled` job in vcell-rest (core area) runs every 15 minutes, with
  `concurrentExecution = SKIP`. It deletes `WHERE insertDate < :dbNow - 24 h` in batches of 10,000 rows
  until none remain.
- Several replicas running it at once is harmless: the deletes are idempotent.

- The job deletes only its own site's rows, `WHERE serverID = :site AND insertDate < :dbNow - 24 h`, so one
  site's settings never delete another site's events on the shared database.
- Retention (24 h), settle (5 s), progress interval (30 s) and batch size are runtime settings.

### 3.5 Multiple replicas and restarts

- Every reader replica queries the same table on the database clock. Any replica can serve any cursor,
  and a restart loses nothing.
- Writers need no coordination with readers. The plan's D-22 area split (separate core and data
  deployments) changes nothing here: the data area writes, the core area reads.

### 3.6 How the v0 consumers map onto it

| v0 (`EventWrapper.eventType`) | v2 `type` | Notes |
|---|---|---|
| `SimJob` (`SimulationJobStatusEventRepresentation`) | `simulation-job` (`SimulationJobEvent.job` is the same `SimulationJob` record as in #2/#4) | the desktop's mapper rebuilds `SimulationJobStatusEvent` and feeds `ClientDocumentManager.updateServerSimulationStatusFromJobEvent` unchanged. Stale events are already discarded by task id (`SimulationStatus.java:598-606`) |
| `ExportEvent` (and v1 `/export/status`) | `export-job` | one source instead of two |
| `DataJob` | `data-job` | Phase 3. _Amended 2026-12-09 (time-series design TS-5):_ no job and no `data-job` events; a request over the caps is `413`; the desktop splits long jobs into synchronous windows; the `Event` union stays open. |
| `Broadcast` | `announcement`, plus #10 for the current text | v0's "replace" and "clear" become `PUT` and `DELETE` |
| `timestamp` cursor | opaque `nextCursor` | no client clock, no per-pod clock |

**v0 `/events` keeps working** for released desktops until telemetry retires it (plan Phases 7-8):

- sched keeps publishing on the JMS topic;
- the api pod keeps collecting it;
- the new log is added beside the topic, not in place of it.

### 3.7 Later: SSE

A `text/event-stream` representation of #9 (same envelope; `id:` = cursor, so `Last-Event-ID` resumes),
fed by polling the same table on the server. It is not part of Phase 5.

### 3.9 The sched insert timeout on dev's Oracle path (RELEASING item 5)

Read from dev's sched logs, 2026-11-22 to 2026-12-06: no event-insert timeout, no lost event and no WARN or ERROR line
from the event writer, over about 4.5 days with the 2 s timeout in place. Dev's route to the database only: prod's nodes
reach it from a different network zone, and the out-of-band cancel was never exercised. Counts by day, what is not
logged (slow inserts, successful inserts) and the caveats are in
[`sched-event-log-proposal.md`](sched-event-log-proposal.md) §3.7.

### 3.8 As built in step 7 (#9, #10, #11, the export writer, `vc_announcement`)

`MyEventsResource` and `EventsService` (#9), `AnnouncementResource` (#10), `AdminAnnouncementResource` (#11) and
`AnnouncementService` in vcell-rest (`org.vcell.restq.v2.events`, `.admin`); the export writer `ExportEventLogWriter`
beside `ServerExportEventController`; `AdminDBTopLevel.pollEvents`, `replaceAnnouncement`, `deleteAnnouncement`,
`EventLogDbDriver`'s new poll, `AnnouncementTable` and `AnnouncementDbDriver` in vcell-server; `EventCursor`,
`EventLogPayloads`, `EventPollMapper` and `AnnouncementMapper` in `vcell-api-mapping`. Where it settles what §3.1–§3.6
leave open (defaults taken; the lead architect may overturn any):

- **The poll is two index ranges, not one `OR`.** §3.3's `(ownerRef = :caller OR ownerRef IS NULL)` got a primary-key
  range on `id > :afterId` with owner and site as filters in 3a's rehearsal, which reads every user's events after
  the cursor. The poll is now a `UNION ALL` of `ownerRef = ? AND id > ?` and `ownerRef IS NULL AND id > ?`, each
  `ORDER BY id FETCH FIRST n`, merged and cut to `n`. Same SQL on Oracle and PostgreSQL. Oracle Free 23, 50,500 rows,
  500 users, 20 every-user rows, cursor at the oldest event: both branches are `INDEX RANGE SCAN` of
  `EVENTLOG_OWNER_ID` (`access("OWNERREF"=:1 AND "ID">:2)`, `access("OWNERREF" IS NULL AND "ID">:5)`); PostgreSQL 15:
  `Bitmap Index Scan on eventlog_owner_id` for both (`EventLogSqlTest.pollPlanUsesTheOwnerIndex`). With one user owning
  40% of the rows, the `OR` form read 10,201 rows (503 buffers) for a page of 101, the two-range form 111 (29 buffers).
  The owner is bound as a `long`: a `BigDecimal` made PostgreSQL compare `ownerref::numeric`, which uses no index.
- **The settle window cuts, it does not filter.** The poll reads up to `limit + 1` rows with no date condition and
  returns them up to (not including) the first one inserted less than `vcell.eventlog.settle` (5 s) ago by the database
  clock. A row-by-row date filter could return a higher id with an earlier `insertDate` (two inserts around a second's
  boundary, stored as whole seconds) and move the cursor past the lower one. `hasMore` is true when more than `limit`
  settled rows were read.
- **The head** (no `after`) is the highest id, of any owner and site, inserted at least the settle window ago; 0 for an
  empty log.
- **The cursor's issue time.** A new cursor is issued at the database clock now, except while a client is catching up
  (`hasMore`): then it keeps the old cursor's issue time, because the unread events after it are as old as that and the
  cleanup deletes them on their own age. A cursor dated more than a minute after the database clock was not made here:
  `400 invalid-cursor`. An expired cursor (older than `vcell.eventlog.retention` (23 h 59 min) minus the settle window) is
  `410 cursor-expired`; the head cursor is the problem's new **`cursor`** member (`Problem.cursor`, additive, null on every
  other problem; the open item of §2.2's "As built in step 4"). **`vcell.eventlog.retention` must stay at least a
  minute under the cleanup's retention (3c, 24 h)**, or a valid cursor could point past deleted events; vcell-rest
  refuses to start otherwise (below).
- **The every-user branch** also requires `eventType = 'announcement'` (below).
- **Rows the reader cannot use.** A row of an `eventType` this server does not know (a newer writer's) or with a payload
  it cannot read is left out (the latter logged at WARN at most once a minute); the cursor still moves past it.
- **Time.** The clock is the database's `current_timestamp`, read in the JVM's zone, as `insertDate` is written and read;
  writer, reader and cleaner must run in one zone, America/New_York (#2335; `database-design-patterns.md`, "Event
  log"). `EventLogSqlTest.settleNeedsWriterAndReaderInOneTimeZone` shows the window bypassed for a UTC reader of a New
  York writer.
- **Audience.** The caller's key from the database and `ownerRef IS NULL`, this site only. An administrator receives
  only their own events here (§2.4 row 9). Tag: **Users & accounts**.
- **Payloads are bodies** (proposal §3.4): `export-job` stores `ExportJobEvent`'s members after `occurredAt`,
  `announcement` stores `{"message": ...}` (`{}` when cleared); `EventLogPayloads` writes and reads them with `WireJson`
  (moved from test to main in `vcell-api-mapping`, which now has Jackson at compile scope, as proposal Q7 planned for 3b).
- **Export writer** (§3.2's `export-job` row). `ServerExportEventController.fireExportEvent`, the one method every
  export event passes, also calls `ExportEventLogWriter.write` after the AMQP `client-status` send, which is unchanged.
  Owner: the export's **requester** (`ExportEvent.getUser()`, the caller resolved when the request was accepted), never
  the simulation's owner; an event with no requester key is never written (it would go to every user). Site: the pod's.
  Start, assembling, completion and failure always; progress at most once per 10 s per export job (in memory per pod).
  4,000 bytes: `location` is the free text (a URL when completed, the error message when failed), so it gives way: cut
  to 1,000 characters (never splitting a surrogate pair), then left out, then `dataId` too. Each event is its own
  transaction; a failure is logged at ERROR at most once a minute and never reaches the export. The legacy JMS export
  path (`SimDataServer`) gets no writer: it is treated as unused by `/api/v2` (decided 2026-12-01; §3.2). `humanReadableData`, open since step 4, is still not carried.
- **`vc_announcement`** (§3.2's `announcement` row): `id`, `serverID` (unique index `announcement_site`: one row per
  site, so dev's announcement never shows on prod), `message VARCHAR2(4000)`, `updateDate`; no foreign key, no author
  column (the request log records who). DDL: `database-design-patterns.md`, "Shared-database DDL log", **applied
  2026-12-01**.
- **Announcement text:** required, not blank, at most **1,000 characters**, no control characters except tab, line
  feed and carriage return, no unpaired surrogate (`400 validation-failed`: `required`, `too-long`, `invalid-value` on
  `message`). Each character is then at most 3 bytes of UTF-8, also JSON-escaped, so the text always fits its column and
  its event (`EventLogPayloadsTest.theLongestAllowedAnnouncementFitsItsEvent`).
- **#11 writes the row and its event in one transaction, strictly:** unlike a job status (§3.2), an announcement is
  never changed without its event; a failure is `500` and nothing changes. `PUT` takes the record `GET` returns
  (style §1.3) and ignores `updatedAt`; `DELETE` answers `204` also when there is none, and then writes no event.
  Administrators only, through `Callers.requireAdmin` (`AccessPolicy.isAdmin`, 60 s cache). Tag: **Admin**.
- **#10** is `@PermitAll` with sign-in declared optional, and resolves the caller with `Callers.optionalLinkedUser`
  only so that a login linked to several users is `403` as everywhere in v2; the answer does not depend on the caller.
  `404 not-found` when there is none. Tag: **Server**.
- **Capabilities.** Phase 5's feature group is **`simulations.runs`** (`Capabilities.FEATURE_SIMULATIONS_RUNS`; the
  name pyvcell #76 checks), listed in `GET /api/v2/capabilities` from this PR on (§4.1). The desktop's step 8a facade
  turns itself on when it sees the group (`Capabilities.FEATURE_SIMULATIONS_RUNS`). `simulation-job` events come from
  sched (3b); `vc_eventlog` and `vc_announcement` are both applied (2026-12-01), so an image with this step may reach
  dev.
- **Review of #2340 (pre-merge), changes.** No path to another user's or another site's events was found. Changed:
  - **One clock and a retention margin.** The cleanup (3c, `EventLogCleanup`) takes its cutoff from the database clock
    (`AdminDBTopLevel.databaseNow()`, what the reader uses), not the JVM's. vcell-rest refuses to start unless
    `vcell.eventlog.retention` ≤ `vcell.eventlog.cleanup.retention` − 1 min (`EventLogSettingsCheck`); defaults: read
    retention **23 h 59 min**, cleanup **24 h**. Otherwise a cursor the reader still accepts could point past deleted
    events, and the client would miss them without a `410`.
  - **The export writer is off the controller's lock.** `ServerExportEventController.fireExportEvent` hands the event to
    one writer thread (a bounded queue, order kept per job and overall; a full queue drops the event as lost, never
    blocks the export) and returns. Its failures are logged only by its own once-a-minute loss log
    (`AdminDBTopLevel.insertEvent(..., logFailure = false)`); other callers of `insertEvent` still log each failure.
  - **Every-user events must be announcements.** The poll's `ownerRef IS NULL` branch also requires
    `eventType = 'announcement'`, so a future writer that inserts a null owner by mistake cannot broadcast its event.
  - **The head query's plan** is checked like the poll's (`EventLogSqlTest.headPlanIsADescendingPrimaryKeyScan`).
- **Daylight-saving fall-back.** `insertDate` is New York wall-clock time with no zone. In the hour after the clocks go
  back (first Sunday of November), the wall-clock hour 01:00–02:00 happens twice and both passes store the same times.
  Java reads such a repeated time as the *second* pass (standard time: `Timestamp.valueOf("2026-11-01 01:30:00")` in
  New York is 06:30Z, checked on JDK 17), so events written in the first pass look up to an hour in the future. The
  settle cut holds the page at the first of them until the database clock passes it, so **delivery can stall for up to
  an hour once a year**. Nothing is lost: the events are delivered, in order, once the clock passes them. (In spring the clocks skip an hour; events only look an hour older, which shortens
  their remaining retention by that hour.) The full fix is storing `insertDate` in UTC, a later decision for the lead
  architect, since sched's job rows use the same convention.
- **What the settle window assumes.** A writer commits within the settle window (5 s) after it takes its event's id,
  because the id (and, with it, `insertDate`) is assigned at the insert and the reader passes ids older than the window.
  True for every writer: sched (3b) inserts the event as the last statement of a short status transaction; the
  announcement endpoints insert it just before their commit; the export writer commits each event alone. A writer that
  held a transaction open longer after its insert could have its event skipped. **PostgreSQL caveat:** there
  `current_timestamp` is the *transaction's* start time, not the statement's, so a transaction that ran a while before
  inserting its event writes an `insertDate` that much older and eats into the window; on Oracle it is the statement's
  time. The writers above open their transaction right before their few statements, so the difference is milliseconds.
- **`simulations.runs` must not reach a site before 3b and the DDL.** The feature group tells a client to use v2 for
  run control, status, jobs and events together. An image that lists it must not be deployed to a site until sched there
  writes `simulation-job` events (3b, merged) and `vc_announcement` is applied (`vc_eventlog` already is); otherwise a
  switched client, now including the desktop's step 8a facade, would see no job events, or `500` from the announcement
  endpoints. Both DDL entries are applied (2026-12-01), so step 7 may reach dev; prod still waits for the master-line
  release (plan §5.1) and the lead architect's permission.
- **Tests:** `EventLogSqlTest` (Oracle_IT, Oracle and PostgreSQL: late commit and the settle window, a lower id with a
  later date, head/limit/`hasMore`, the time zone, the announcement's transaction, a null-owner event that is not an announcement, the poll's and the head's plans),
  `EventLogPayloadsTest`,
  `EventPollMapperTest` (Fast), `MyEventsResourceTest`, `AnnouncementResourceTest`, `ExportEventLogWriterTest`,
  `EventLogSettingsCheckTest`, `EventLogCleanupTest.theCutoffIsTheDatabaseClockMinusTheRetention` (`@QuarkusTest`). Negative controls are recorded in the PR.

---

## 4. Migration

### 4.1 Desktop (D-24)

> **Superseded in part, 2026-12-02 (plan D-25, the lead architect): the desktop has no RPC fallback.** The desktop
> never retries a failed v2 call over RPC (not on transport errors, `5xx` or `401`, in any session, signed in or
> not), and it no longer reads `GET /api/v2/capabilities` to choose between v2 and RPC: it uses v2 for every feature
> that has a v2 endpoint. RPC stays only for what has no v2 endpoint yet, as its only path (here: the jobs queries
> #7 cannot say, and v0 `/events` for what v2 events do not carry). Desktop installers ship in lockstep with the
> server version, so a desktop never meets a server without these endpoints. Below, the rules marked
> _superseded_ (the capability check, the per-call fallbacks and the compatibility paragraph) record what was designed and built in 8a and 8b; #2390
> removes them. As built there: every signed-in session reads v2 events; v1 `/export/status` is no longer read; v0
> `/events` keeps running for the heartbeat, data-job events, legacy JMS export events and the old broadcasts, and its
> job events are dropped (v2's carry them; where sched writes none, the facade polls v2); a guest, who has no
> `/users/me`, reads v0 `/events` alone, as before. pyvcell keeps its own capability check (§4.2).
>
> **Without the safety net, wrong states are not shown silently** (pre-merge review of #2390); every recovery is a v2
> read, never RPC:
> - a followed simulation whose polls keep failing (12 in a row: a vcell-rest outage, say) is shown as **status
>   unavailable** (`SimulationStatus.newStatusUnavailable`; its last known state in the details, marked as possibly out
>   of date), never left as "running", and is still asked every 60 s until v2 answers; then its real status replaces
>   "unavailable" and it is polled as before. A `404` or `403` while following shows it unavailable and stops;
> - freshness is per simulation: a run left to events that has had no job event of its own for 5 minutes (its
>   terminal event lost while other runs' events keep the feed fresh) gets one v2 status read;
> - a status read that fails shows "status unavailable" (never "never ran"), and the simulation is followed until v2
>   answers. The preload's per-key reads go on past a key the server refuses (`4xx`); after a key it does not answer
>   for (no answer, a timeout, a `5xx`) the rest are not asked but marked unavailable, so a document opened while
>   vcell-rest hangs costs one timeout, not one per simulation. A key read after no answer is followed at the 60 s
>   back-off, not every 5 s. Stop on an unavailable status sends the v2 stop (the server knows the state) and reports
>   its failure; it is never a silent no-op. The run queue shows such a run as "Status unavailable (last known: ...)",
>   not as running;
> - an unavailable status is never cached (`ClientDocumentManager`): the desktop answers it for 30 s without asking
>   the server again (the windows' look right after the preload), then reads it again, so a simulation that was gone
>   (`404`/`403`) is not shown unavailable until the next reconnect. A job event for such a simulation within the
>   30 s is skipped, not read for on the shared event-poll thread (a hung status endpoint would stall every event);
>   the controller's follow of the simulation reads it over v2 at its back-off;
> - a token refresh the token endpoint refuses (a `4xx` other than `429` with an OAuth refusal code: Auth0 answers an
>   expired, revoked or reused refresh token with `403 invalid_grant`; or no refresh token) means the sign-in is
>   lost: the desktop disconnects without automatic reconnects and asks once to log in again (`SignInWatch`,
>   `ClientServerManager.signInLost`). The refusal is remembered (`AuthApiClient`): later requests fail with it
>   without sending the refresh token again, until a new sign-in replaces the client. A `401` to a signed-in v2
>   request is not taken as a lost sign-in on its own (round 9; vcell-rest may briefly fail to verify tokens while it
>   fetches the provider's keys): it forces one token refresh, and the sign-in is lost only if that refresh is refused
>   or a request with the refreshed token is answered `401` too at least 10 s after the refresh (requests queued behind
>   the first `401` go out with the new token at once, during the same outage; review of #2394). Only the client of
>   the current sign-in is heard: a task still running on an earlier sign-in's client reports nothing. The `401`s of the same burst force no further
>   refresh (at most one forced refresh per 30 s), and the request that got the `401` is not retried; it fails as
>   before. The disconnect runs on a thread of its own, serialized with connects and reconnects, and only for the
>   connection the loss was seen on, so it neither undoes a connect half-way nor ends a newer login.
>   Anything else that fails the refresh (no answer, a timeout, a `5xx`, a `429`, a proxy's error page) is transient
>   and fails only that call. Every successful connect, Server > Reconnect included, re-arms the watch. The token
>   refresh is single-flight, has a 10 s connect and 15 s read timeout, and after a transient failure the requests
>   waiting behind it fail with it for 5 s instead of each trying again; a request that fails this way before it is
>   answered is treated as no answer (status unavailable, the 60 s back-off);
> - reading the user's saved preferences never gates the connection (round 9): a v2 preferences `5xx`, `4xx` or an
>   answer that cannot be read is logged, the defaults are kept for the session, the session stays connected, and the
>   user is told without the login waiting on it. A later change never replaces the saved preferences with the
>   defaults plus that change: the save reads the saved preferences first and merges the changed keys onto them (which
>   are then held); while they still cannot be read, nothing is saved, the change applies to the session, and the
>   user is told once (`UserPreferences.resetToDefaultsAfterFailedLoad`). The re-read is outside the preferences' lock,
>   so a change made meanwhile neither waits on the network nor is lost; a reset returns every choice to its default,
>   so a previous user's choices are never saved into the next user's preferences. A guest's preferences stay local (AA-10);
> - a simulation still not readable after about an hour of retries (`MAX_RETRYING_FAILURES`; a status this client can
>   never map, say) is no longer followed; it stays shown as unavailable, which is not cached, so the next look at it
>   reads it again;
> - **known limitation: run changes made elsewhere when sched's event log is off.** The desktop drops v0 job events
>   (v2 events carry them). If sched's event log is switched off (`vcell.eventlog.enabled=false`), no v2 job events
>   are written, so a run started or stopped from another client (another desktop, pyvcell, the web) is not seen
>   until something reads that simulation's status again (opening it, a reconnect, or the facade's own follow of a
>   run this client started);
> - **known gap: export completions.** The desktop no longer reads v1 `/export/status`; export completions reach it
>   only as v2 `export` events (the export pod's `ExportEventLogWriter`) or v0 events (the legacy JMS path). The
>   writer can drop an event (it logs and goes on when the event log cannot be written), and then no download prompt
>   appears for that export. Phase 3 (bulk results) closes this with a v2 export-status read.

**A new facade in vcell-apiclient.** `LocalSimulationControllerMessaging` lives in vcell-core, which has no
REST client. A v2-aware `SimulationController` goes in vcell-apiclient next to `LocalUserMetaDbServerMessaging`,
built by `LocalVCellConnectionMessaging.getSimulationController()` (`:64-70`) with the `VCellApiClient`. It
keeps the RPC proxy as fallback (removed in Phase 6; _superseded 2026-12-02, D-25: no fallback_). The same mappers (`vcell-api-mapping`) turn DTOs back
into domain `SimulationStatus` / `SimulationJobStatus` / `SimpleJobStatus`, so callers do not change.

**How the desktop decides v2 or RPC.** The pilot's rule cannot be reused as is.

- The pilot stays on RPC for the session after a `404`, `405` or `501` from the v2 call.
- On a server that has `/api/v2` but not these routes, an unknown v2 path answers `404 not-found`
  (`ProblemMapper.forStatus`, pilot `vcell-api-mapping/.../ProblemMapper.java:37-52`). That is the same
  problem as "no such simulation". For preferences (no id in the path) the two cannot be confused; for run
  control they can.

So:

1. _Superseded 2026-12-02 (D-25): no capability check; v2 always._ **Once per session, a capability check** decides v2 or RPC for run control, status, jobs and events
   together. The desktop reads `GET /api/v2/capabilities` (D-16, #2297). Phase 5 adds its feature group,
   **`simulations.runs`**, there in the PR that completes step 7 (done: §3.8), because Phase 5's endpoints ship in one
   server release (§7). A
   server that lacks the endpoint, or lists it without Phase 5's group, means RPC and v0 `/events` for the
   session.
2. **Start and stop never fall back per call.** A timeout or `5xx` may have taken effect, and repeating it
   over RPC could start a second run or confuse the result. The error is reported. Problems map back to
   the exceptions the desktop already handles (`simulation-running`, `too-many-jobs` →
   `DataAccessException` with the problem's `detail`, as RPC's `RuntimeException` text reaches users today).
   Start answers `202`: the facade returns a "start requested" `SimulationStatus` to `RunSims` at once (the
   desktop already shows a waiting state), and the run's real status follows through events; a `rejected`
   request (#12) is reported like an RPC start failure.
3. _Superseded 2026-12-02 (D-25): no per-call fallback; the failure is reported._ **Status reads may fall back per call** on a transport failure (they are safe and repeatable). `400`
   and `413` are reported, never retried over RPC (the pilot's rule).
4. **Events.** The session uses v2 events **or** v0 `/events` plus v1 `/export/status`, never both, so
   nothing is delivered twice. On `410 cursor-expired` the desktop clears `ClientDocumentManager`'s status
   cache (its `clear()`, `:1287-1294`, already empties it), reloads statuses through #5/#6 for open documents,
   refreshes the export list, and continues from the returned cursor.
5. **The batch status call moves to the document views.** `ClientDocumentManager` has the BioModel or
   MathModel in hand at both preload sites (`:655-666`, `:1000-1010`), so it calls #5/#6 instead of passing a
   key array; the single-key cache miss (`:1148-1166`) calls #4.
6. **Run ids.** Stop needs a run id. `ClientRequestManager` reads the server status before stopping
   (`:4570-4579`), and the jobs dialog has each row's task id (`ViewJobsPanel.java:320-328`), so both have it.

**As built in step 8a** (`SimulationControllerV2Facade`, `SimulationRunsClient`, `PolledSimulationStatusListener` in
vcell-apiclient's `org.vcell.api.messaging`; built by `LocalVCellConnectionMessaging.getSimulationController()` around
the RPC `LocalSimulationControllerMessaging`). Rows #1–#6 and #12; jobs (#7) stay on RPC, and events (8b) wait for step 7.

- _Superseded 2026-12-02 (D-25): no capability check._ **The capability check** is made on the facade's first call and holds for the connection: v2 only if
  `GET /api/v2/capabilities` serves `core` and lists the Phase 5 feature group **`simulations.runs`** (named by the lead
  architect, 2026-12-01; step 7 adds it as `Capabilities.FEATURE_SIMULATIONS_RUNS`, and pyvcell #76 checks the same
  string). A `404` (no endpoint), a list without the group, or no answer at all means RPC for the session. Until step 7
  the server never lists the group, so the desktop behaves exactly as before. **Developer override:**
  `-Dvcell.api.v2.runControl=v2` forces v2 without asking the server; `=rpc` forces RPC.
- **Start** records the request (#1) on the key the desktop names, which is already the saved, independent key
  (`clearVersion` / `independentSims` are unchanged), and answers "start requested" at once. The server counts the jobs
  (P5-2); the desktop's job count is used only for the statuses it shows. `409 simulation-running` is an exception
  with RPC's text ("Can't start, simulation[..] is running already"); `409 too-many-jobs`, `404` and a request sched
  rejects become a failed status with RPC's text, also announced as a failure, as RPC's failed status event was. A
  transport failure or 5xx is reported ("Start simulation '..' failed") and never repeated, over v2 or RPC.
  `SimulationController.startSimulation`/`stopSimulation` now declare `DataAccessException`, so these reach the user as
  RPC's `RuntimeException` text did, and `ClientJobManager`'s retry (on `RemoteProxyException` only) never repeats them.
- **Stop** reads #4 for the latest run id and stops that run (#3). While sched has not yet carried it out the desktop
  shows "stopping..."; `403` is RPC's "You are not authorized to stop this simulation!", `404` "Can't stop, simulation
  [..] doesn't exist", an ambiguous failure is reported and never repeated.
- **Status** asks #4 with the key the caller gives and returns the server's answer, whose jobs carry the data simulation
  (`dataSimulationId`); the facade does not resolve a parent itself. Never ran and not visible (`404`) are null, as RPC
  answers for a simulation with no jobs. A transport failure, 5xx or `401` falls back to RPC for that call; other
  problems are reported. _Superseded 2026-12-02 (D-25): no per-call fallback; every failure is reported._
- **Problems without an RFC 9457 body** (a proxy's page, an empty answer) name the HTTP status in the user's message
  ("HTTP 502"); no answer at all names what went wrong ("no answer from the server (HttpTimeoutException ...)").
- **Document-scoped preload** (§4.1 point 5): `ClientDocumentManager.getBioModel`/`getMathModel` read #5/#6 once per
  document through two new default methods on `SimulationController` (null on RPC, which keeps the key batch exactly as
  before). Each entry carries the key the server answered for (`dataSimulationId`, `DocumentSimulationStatus`), and the
  status is cached under that key and no other, so a child's own status never overwrites its parent's. Where the
  server's key and the desktop's authoritative key agree (always, except in §2.9's "Differences from the desktop") the
  desktop finds the status there. Where they disagree, the desktop's key is read by key (#4 on the parent's key), as RPC
  reads it; only keys the view did not answer for are read again.
- **Polling in place of events** (§4.2's loop for a client without events). The facade follows every simulation it
  starts or stops and every active status it reads, every **5 s** (the design gives no desktop interval; this is
  pyvcell's run-status interval, §1.4, and sched's dispatch pass): a pending start through #12 to its `runId`, then #4
  until that run ends, never showing an earlier run's end as the new start's. Each change goes to `ClientJobManager`,
  which replaces `ClientDocumentManager`'s cached status and fires the same `SimStatusEvent` a status event fires. v0
  `/events` still runs unchanged in 8a; both update the same cache.
  - **Its own thread.** The poll runs on a single daemon thread of its own (`vcell-v2-run-status-poll`), started on the
    first followed simulation, not on the shared `VCellExecutorService`, so a slow poll cannot delay v0 event polling or
    the reconnect countdown. Nothing escapes a poll, not even an `Error`.
  - **Its lifetime.** `ClientServerManager.setVcellConnection` (reconnect, logout, another user's login) closes the old
    connection's facade: its poll is cancelled, its thread ends and its followed simulations are forgotten.
  - **Giving up.** A followed simulation is dropped at once on `404` or `403`, and after 12 failed polls in a row (one
    minute), logged once. A status with a job state this client does not know (`unknown`) is not terminal: a read
    answers null for it (no exception), and the poll keeps following it, counting each unreadable read as a failure.
  - **Timeouts.** The facade's calls have a read timeout of their own: 15 s for every read (capabilities, run status,
    run requests, document views), 30 s for start and stop. `VCellApiClient.getSimulationsApi(Duration)` and
    `getServerApi(Duration)` build the generated API over a delegating `ApiClient` that answers the shared client's HTTP
    client, mapper, base URI and interceptors (so the same sign-in headers) with its own read timeout; the shared
    client and every other caller are unchanged. The capability check holds the decision lock for at most that 15 s.
    A timed-out start or stop is an ambiguous failure: reported, never repeated.
  - **One failure, one popup.** sched still sends v0 events for runs v2 started, including its v0 refusal of a start
    (`SimulationDispatcherEngine.onStartRequest`) and every job failure, so a failure can arrive both as a v0 event and as
    a polled status. `ClientJobManager` announces each failure once, whichever path brings it first: a job's failure by
    simulation, job and task; a refused start (sched's job index -1, or a refused or rejected v2 start) by simulation,
    once within two minutes. This also drops a repeated v0 event for the same failed task on the RPC path, which showed
    a second popup before.
- **Differences from the RPC path:** start shows "submitted..." until the first poll (RPC returned the waiting jobs);
  stop shows "stopping..." for up to one sched pass (RPC wrote `STOPPED` before answering); a refused stop or start for
  access is a popup (RPC's non-owner stop sent a failed status event); status of a simulation the caller cannot see is
  never-ran (RPC answered from the database for any key); for a child the server resolves differently from the desktop
  (§2.9 "Differences from the desktop") the view's status goes under the server's key and the desktop's own key is read
  by key, as over RPC; polling announces one change per simulation per poll, not one per job event.
- **Accepted (review of #2341):**
  - **Stop during a pending start.** A stop pressed while the start of a never-run simulation is still pending finds no
    run to name, so it stops nothing, and the start goes ahead (§2.7: such a start cannot be cancelled through v2). Once
    sched accepts it, the run can be stopped.
  - **A stale decision after a rest-only rollback.** The decision is made once per connection. If vcell-rest is rolled
    back to a build without the endpoints while the desktop is connected, the desktop keeps calling them (and gets errors)
    until it reconnects.
  - **Stop briefly shows the older run's end.** The status a stop reads to find its run is the latest run sched has
    made. While a newer start is pending, or was accepted after that read, it is an earlier, ended run; the stop answers
    that run's end, and the desktop shows it until the next poll shows the newer run.
- **Tests:** `SimulationControllerV2FacadeTest` (40, fake v2 client and fake RPC), `SimulationControllerV2FacadeHttpTest`
  (5, the generated client against a stub server, including a read that times out),
  `ClientJobManagerFailureAnnouncementTest` (5), `DocumentSimulationStatusPreloadTest` (10, vcell-core). Negative
  controls: dropping the feature-group check fails 2 tests; dropping the `simulation-running` mapping fails 2; removing
  the failure dedupe fails 3; a `close()` that does nothing fails 1; not dropping a `404`/`403` watch fails 1; keying the
  preload by the linked key instead of the server's fails 1.

**As built in step 8b** (`V2EventFeed` in vcell-apiclient's `org.vcell.api.messaging`, `V2EventSession` in
`org.vcell.api.server`, called from `AsynchMessageManager`'s existing 3 s poll; the jobs query in
`SimulationControllerV2Facade.getSimpleJobStatus`). Events (#9, #10) and jobs (#7), behind the same capability decision
as 8a. Against a server without `simulations.runs` the desktop does exactly what it did before: v0 `/events`, v1
`/export/status`, RPC jobs. _Superseded 2026-12-02 (D-25): no capability decision; every session uses v2 events and
#7._ Defaults taken (the lead architect may overturn any):

- **Where events are read.** In the event poll the desktop already has (`AsynchMessageManager`, every 3 s, its failure
  count deciding reconnects), not on a thread of its own, so one loop keeps the connection's heartbeat and the order of
  delivery. A v2 session is one whose facade chose v2 (`V2EventSession.sourceOf`); guests keep the v0 path.
- **Both feeds, merged without repeats** (point 4; changed by the review of #2365, risks 2 and 5). In a v2 session the
  v2 log replaces v1 `/export/status`, which is no longer read, and the **v0 poll keeps running and all its events
  apply**: it is the connection's heartbeat, the only carrier of data-job events (v2 with Phase 3) and of export events
  from the legacy JMS export path (no v2 writer, §3.2), and a second source of job events and broadcasts.
  _Amended 2026-12-09 (time-series design TS-5):_ no job and no `data-job` events; a request over the caps is `413`;
  the desktop splits long jobs into synchronous windows; the `Event` union stays open.
  `V2EventSession.merge` delivers v0's events, then v2's:
  - **job events from both feeds are applied.** A v2 session would otherwise depend wholly on sched writing events
    (3b; its kill switch `vcell.eventlog.enabled`, or a sched without the writer), and its running simulations would
    freeze. Applying one change twice is harmless: `SimulationStatus.updateFromJobEvent` ignores an older or superseded
    event, and `ClientJobManager` announces each failure once;
  - **v0 broadcasts are still shown** while operators may send them the old way, except a text shown in the last 2
    minutes (of the last 10 shown, from either feed), so an announcement sent both ways pops up once. A deliberate
    repeat after the window shows, and so does a text set again after the announcement was cleared (an
    `announcement` event with no message, or #10 answering `404`). **Retiring the old broadcast sender is a
    prerequisite for dropping v0 broadcasts** in v2 sessions;
  - **an export's completion is delivered once per export job** (one download prompt), whichever feed brings it and
    however often (the last 1,000 export jobs are remembered), also across a switch between v2 and RPC sessions: an RPC
    session records the completions v1 `/export/status` delivered, so v2 does not deliver them again, and drops only
    the completions a v2 session delivered, so an RPC session that never used v2 is unchanged. A v2 session leaves the
    v1 export-status cursor 10 s back (the settle window plus clock margin), so a switch back to RPC re-reads the
    events v2 had not delivered yet instead of skipping them;
  - **the windows are told of a job event only if it changed the cached status** (or carries new data at a time
    point, or is a failure not yet announced), so one change brought by both feeds refreshes them once.
- **Head start, cursor, settle.** The first poll asks #9 without `after` and keeps its `nextCursor`; it then reads #10 and
  shows the current announcement, since the log holds only changes (P5-19). Every later poll continues from the last
  `nextCursor`, empty pages included; the desktop never builds or edits a cursor and does not filter events by time,
  so the server's settle window (§3.8) is the only one: the head does not pass events written just before it. While
  `hasMore` is true the poll asks again at once, up to 20 pages of 500, and then schedules the next poll at once
  instead of after 3 s.
- **`410 cursor-expired`.** The feed re-reads #10 (an announcement missed in the gap is shown, the one already shown is
  not shown again), continues from the problem's `cursor` (without one, it starts at the head **in the same poll**, so
  nothing after it is skipped; if that start fails, the next successful start at the head resyncs once more, since the
  events between the resync and that head were not read), and the poll then, before delivering the events after that cursor, has
  `ClientJobManager.resyncSimulationStatuses` read every simulation status the desktop has cached again (#4 per key,
  through the facade with its per-call RPC fallback, _superseded 2026-12-02 by D-25_), cache it and announce it as a polled status. **Only what changed
  in the gap is news** (review of #2365, bug 1, and its second pass): the failure announced is the first failed job
  that the cached status did not already show failed with that task (a simulation that failed before the gap pops up
  nothing; a scan whose job 0 failed before and job 3 in the gap announces job 3), and new data is announced when the
  status has data and its jobs changed (state, task, progress, end date or message), so a run with data that
  progressed or finished in the gap refreshes open result windows, and an unchanged one does not. Point 4 names #5/#6 per open document; the cache's keys are what the desktop follows and need no
  list of open documents, at one read per cached simulation once per expiry (an expiry needs a day without polling). A
  key that cannot be read is dropped from the cache and read again when next shown. **Exports are not re-read**: the
  desktop keeps no export list to refresh and v2 has no export-jobs read before Phase 3, so an export that ended during
  the gap shows no completion. A second `410` in one poll is an error, not a loop.
- **A cursor refused as invalid** (`400` whose `errors[]` holds `invalid-cursor`: the database clock stepped back past
  the cursor's date, or a cursor format the server no longer reads) is treated as expired: resync, then the head, in the
  same poll; asking again would fail forever (review of #2365, risk 3). Any other problem from #9 is logged, the cursor
  is kept, and v0's job events and the facade's polling carry the runs meanwhile. With #2367's sealed cursors, a cursor
  of the right form that does not open (issued before a server change, or not to this caller) is `410 cursor-expired`
  with a head cursor, so the desktop takes the expiry path above (resync, then that cursor); `400 invalid-cursor` stays
  for a cursor not in a cursor's form or dated in the future, and takes this path.
- **Resyncs are rate-limited** (review round 8, fix 1): at most one per 60 s (system property
  `vcell.api.v2.events.minResyncIntervalSeconds`). A server that answers `410` or `invalid-cursor` on every poll (replicas
  with different cursor keys, say) would otherwise have the desktop re-read every cached status on every poll. Within
  the interval the feed still continues from the problem's head cursor (or the head) but does not resync; it owes one,
  done at the first poll after the interval, so a status changed in the gap is still read again.
- **One cursor per user, only while the session uses v2.** `V2EventSession` keeps the feed for the signed-in user; a
  reconnect that stays on v2 continues from its cursor (good on any replica and after a restart). Another user's
  sign-in, or any poll of a session that does not use v2 (RPC, or a guest), drops the feed, so a session that goes v2,
  RPC, v2 starts at the head again and replays nothing (review of #2365, risk 4).
- **Polling steps back only while job events arrive** (review of #2365, risk 2, and its second pass). The facade
  counts on events while a `simulation-job` event came from #9 in the last 90 s by the monotonic clock
  (`System.nanoTime`; `jobEventsReceived`, three times sched's 30 s progress interval); a poll that succeeds with no
  job events proves nothing (sched may not be writing them). Then 8a's polling follows only a start's request (#12,
  which has no job rows while pending and none if sched rejects it) until its run is visible and shows that status
  once; every other active run it would follow, or followed before, is **left to events**: kept aside, not polled.
  When no job event has come for 90 s (noticed at the next poll), or #9 fails (`eventsStopped`, at once), the runs
  left to events are followed by polling again; one that ended meanwhile is shown and dropped at its first read. A #9
  failure never drops the connection (the v0 heartbeat decides that).
- **Mapping.** `EventMapper.toDomain` (step 4) with the signed-in user as owner; the domain events go to the listeners v0
  fed (`ClientJobManager.simulationJobStatusChanged` → `ClientDocumentManager.updateServerSimulationStatusFromJobEvent`,
  export listeners, `VCellMessageEvent` broadcast). Unknown types, unknown job or export states and cleared
  announcements are dropped; an event the mapper cannot read is logged once and skipped, and the cursor moves past it.
- **The jobs dialog** (`ViewJobsPanel`, unchanged: it calls `SimulationController.getSimpleJobStatus`). The facade reads
  #7 when the session uses v2, the signed-in user is known, and the query can be said there: no other user, site,
  compute host, job or task id, start or end time, and the first row. The dialog's own queries always can; anything
  else stays on RPC. States map to `state` (all or none checked means no filter, as RPC adds no condition then), the
  past day/month/year to `submittedFrom`/`submittedTo`, `maxRows` (200) to pages of at most 500 followed by
  `nextCursor`. A transport failure, 5xx or `401` falls back to RPC for that call; other problems are reported
  (_superseded 2026-12-02, D-25: no per-call fallback; queries #7 cannot say stay on RPC as their only path_). A row
  in a state this client does not know is left out. The generated client sends `state` as the enum's name
  (`WAITING`); the server reads it in any case (`SimulationJobQueryMapper.stateOf`, `SimulationJobsApiTest`).
- **Status cache (review round 7).** `ClientDocumentManager.simulationStatusHash` was a `HashMap` written by the
  v2 poll thread, the event poll and the Swing thread. It is now `SimulationStatusCache` (a `ConcurrentHashMap` of
  entries, so "never ran" stays apart from "not cached"): a job event is applied with `compute`; a cache miss reads the
  server outside any lock and then `putIfAbsent`. The read is usually the newer status (events reach the desktop after
  the settle window), but what another thread cached meanwhile rests on its own server read (a status event reads the
  server first on a miss, then applies the event), so replacing it would only drop that event. Preloads replace keys
  cached before their read and fill the others only if still empty.
- **Tests:** `V2EventFeedTest` (15), `V2EventSessionTest` (13), `ClientJobManagerResyncTest` (9),
  `AsynchMessageManagerV2PollTest` (3: the resync runs before delivery, v0 job events are delivered in a v2 session,
  `hasMore` schedules the next poll at once, the v1 export-status cursor is left before the settle window),
  `V2EventsAndJobsHttpTest` (2, the generated client against a stub server), 17 new cases in
  `SimulationControllerV2FacadeTest`, `SimulationStatusCacheTest` (4) and `SimulationStatusRaceTest` (2: a cache miss
  racing a status event, and job events of one simulation from eight threads, through `ClientDocumentManager`) in
  vcell-core, and `MyEventsDesktopClientTest` (2, vcell-rest `@QuarkusTest`). Negative controls are recorded in the PR.

**Compatibility with prod.**

- A new desktop against an older server (prod lags master) fails the capability check and uses RPC and
  v0 as today. _Superseded 2026-12-02 (D-25): a desktop is never deployed against a server older than its own
  version (lockstep, `RELEASING.md`); there is no capability check._
- An old desktop against a new server keeps using RPC and v0, which keep working (plan §6).
- The RPC handlers for S1-S4 stay until telemetry by client version shows no calls (D-24, plan Phase 7).
- The RPC start and stop handlers in sched use the same shared code as v2 (§4.3), so they get the event
  writes too.

### 4.2 pyvcell

**Release cadence (lead architect, 2026-11-30):** pyvcell changes land on pyvcell's `main` as each vcell step needs them, but pyvcell releases do not track the intermediate steps of the refactor. Those steps stay on dev (the database they share with prod follows the rule in [`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.5), and released pyvcell talks to prod, so pyvcell is released once the migration settles, not per step. Until that release, pyvcell's `main` defaults to the dev site.

pyvcell is generated from its own trimmed spec (`scripts/openapi.yaml`, generator 7.20.0), not from
`tools/openapi.yaml`. Changes, in pyvcell's repository:

1. Add the v2 operations it uses (#1, #3, #4, optionally #9) to its spec and regenerate.
2. `vcml_remote.py` starts with #1, polls the returned request (#12) until it has a `runId`, and waits for **that** run and not
   for an earlier one. It polls #4 by simulation id alone (no BioModel id), finishes on `completed`,
   `failed`, `stopped` and requires `hasData` for success.
3. Expose stop (`SimulationJob.stop()`), which pyvcell has never had.
4. Version fallback, like the desktop's: read `GET /api/v2/capabilities` once (D-16); against a server without Phase 5, use the v1 calls
   it uses today. ~~v1 keeps working unchanged (frozen, style §6.2; decided 2026-11-28).~~ Revised 2026-11-30:
   v1 may change during the dev-only transition (P5-21); v1 start and stop move onto the request table
   ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.8).

### 4.3 Server: one state machine

> **Review gate (lead architect, 2026-11-28).** Sched's state machine and dispatch logic are sound and
> must not change without the lead architect agreeing to the specific change first. Everything in this
> section that touches sched (request processing in the dispatch pass, shared start/stop code, cache
> changes, state transitions) is a proposal: before building it, bring the concrete change (code, behaviour
> that changes, behaviour that stays) for review. Findings about sched read from code are hypotheses to
> confirm, not defects to fix.

This is what removes the duplicate:

**Sched is the only writer of job rows, for starts and stops alike** (decided 2026-11-28, O-1 and O-2).
For v2 and v1 alike (item 4, revised 2026-11-30), vcell-rest never writes `vc_simulationjob`; it records a
request, and sched carries it out. Built in step 2 (2c #2302 moved v1 and deleted vcell-rest's copy).

1. **A run-request table, `vc_simrunrequest`** (Oracle and PostgreSQL DDL per
   `docs/database-design-patterns.md`): request id (from the key sequence), simulation key, kind
   (`START` / `STOP`), the requesting user (from the database, never the request), the run id for a stop,
   state (`PENDING`, `ACCEPTED`, `REJECTED`), the problem slug of a rejection, the run id an accepted start
   created, and created/processed times. Rows are kept about as long as the event log (§3.4), then cleaned.
2. **vcell-rest records the request** after authorizing the caller (§2.4). It answers obvious conflicts at
   once (`409 simulation-running` when a run is active or a start is already pending), and otherwise
   `202` with the request; the client polls #12 (or reads the `simulation-job` events) for the outcome.
3. **Sched processes requests in its dispatch pass** (at most 5 s), one at a time, in request-id order:
   - **start** → a request processor in sched that checks the request and then calls the **existing**
     `SimulationDispatcherEngine.onStartRequest`, unchanged. No second implementation of the start rules
     (`SimulationRunControl` was dropped). Job count is the stored simulation's scan count; the per-scan
     limit uses admin from the database; a conflict or the limit marks the request `REJECTED` with the
     problem slug; otherwise it is `ACCEPTED` with its run id. Details, including a start that is carried
     out at most once across a sched restart: [`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.2–§3.4.
   - **stop** → its existing `onStopRequest` plus `killJobs`, exactly as the RPC path does today: `STOPPED`
     status, service-control message, batch-job kill, event; request `ACCEPTED`. A stop of an ended run is a
     no-op, `ACCEPTED`.
   Sched's RPC start and stop keep calling the same code directly (sched already is the writer).
4. **Revised 2026-11-30:** v1 start and stop also go through the request table, and vcell-rest's copy of the state machine is deleted ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.8). The original decision, kept for the record: **v1 start and stop stay exactly as they are** (decided 2026-11-28). v1 keeps writing job rows through
   vcell-rest's copy of the state machine, as today, so a v1 start never depends on sched being up and never
   waits for its pass. An earlier draft routed v1 through the request table with a ~15 s wait and `503`; that
   was rejected because it made v1 starts fail whenever sched is slow or down, and could report failure for
   a start that later runs. vcell-rest's copy (`SimulationStateMachine.java`, `SimulationDispatcherEngine.java`)
   therefore stays until v1 retires. Whether v1 stop of a running job is overwritten by sched's cache
   (§1.2) is a hypothesis for the sched review, not a change made here.

---

## 5. Test plan (style §3)

### 5.1 Every endpoint (§3.1)

- **Generated-client test** of the normal path for #1-#11.
- **Access-matrix test** per endpoint, parameterized by the §2.4 table's rows. Fixtures:
  - an owner's private BioModel;
  - the same model shared with a group member;
  - a public version linking a simulation that a later private version also links;
  - a simulation linked by no document;
  - users with and without the `admins` special claim, set in the test database (style §10.7);
  - an unlinked login.

  Each row is checked once against a deliberately broken implementation (the pilot's practice).
- **Error cases.** Each endpoint's 400 (`invalid-cursor`, bad `state`, `limit` out of range), 404 (unknown
  simulation, unknown run, unknown document), 409 (`simulation-running`, `too-many-jobs`) and 410
  (`cursor-expired`). Tests assert the status and the problem type, never the message.
- **Response validation** against `tools/openapi.yaml` with the RestAssured filter (style §3.1.4).
- **Mapper round trips**, DB-free in `vcell-api-mapping`:
  - `SimulationJob` ↔ `SimulationJobStatus`;
  - `SimulationRunStatus` → `SimulationStatus` → back;
  - `SimulationJobSummary` ↔ `SimpleJobStatus`;
  - each `Event` record ↔ its JSON payload, including an unknown `type` arriving at an old client
    (`UNKNOWN`, ignored).

### 5.2 Behaviour that today's code gets wrong (written first, build step 1)

- **v1 stop is overwritten.** With sched's `SimulationDatabaseDirect` (cache on) and a second instance
  playing vcell-rest: write `STOPPED` from the second, deliver a progress worker event to the first, and
  assert the stored status. Expected to fail on master; must pass after §4.3.
- **System aborts reach the owner's events**, not the user `All`.

### 5.3 Run control and state machine

- **Two concurrent `POST …/runs`:** one set of task rows is created. The other request gets `409
  simulation-running` at request time, or, if both were recorded, ends `accepted` with the same run
  (PostgreSQL testcontainer, two threads).
- **Start through sched:** a start request leads, within one dispatch pass, to the task rows, the
  `simulation-job` events and the request marked `accepted` with its `runId`; a request over the per-scan
  limit ends `rejected` with `too-many-jobs`.
- **Stop through sched** (`SimulationDispatcherTest`, mocked HTC proxy and message session): a stop request
  leads to `STOPPED`, a service-control message, `killJobs("_<simKey>_")` and one event, within one
  dispatch pass. A repeated stop is a no-op.
- **Equivalence with RPC** (style §3.2.6): for a fixture of simulations in every state, including a scan
  with mixed job states, #4/#5 and RPC `getSimulationStatus` give the same aggregate state, details and
  `hasData` after mapping.

### 5.4 Event log

- **Late commits.** Two connections: insert id *n* and hold the transaction; insert and commit *n*+1; poll
  inside the settle window (no rows), commit *n*, poll after the window (both, in order).
- **Expiry and restart.** A cursor older than the retention answers `410` with a usable head cursor. A
  cursor survives a vcell-rest restart (a new `@QuarkusTest` instance on the same database).
- **Isolation.** Alice never receives Bob's events; both receive announcements; another site's rows are
  invisible.
- **Cleanup** deletes only rows past retention, in batches.
- **Oracle.** The DDL and the poll and cleanup queries run against Oracle in the existing `Oracle_IT`
  group, so `DATE` precision, the 4,000-byte payload limit and the `NULL`-in-composite-index plan are tested where
  production runs. `db-compare-schema` passes on dev.
- **Volume measurement** before the release: on dev, rows per minute of `simulation-job` events under a
  real parameter scan, at progress intervals of 5 s and 30 s. Recorded in this document; it decides the
  default.
  _Status 2026-12-17 (dev 8.3.15.01): not measured yet._ It needs three things the dev soak of that day did not
  take on: a signed-in session to start the scan, a sched setting change for the 5 s run
  (`vcell.eventlog.progressIntervalSeconds`, through dev's sched configuration, then a sched restart), and a count
  of `vc_eventlog` rows. Steps: (1) as a linked user, start a 100-job ODE parameter scan on dev that runs at least
  15 minutes, at the default 30 s; (2) count, read-only, as `vcell_dev` (never `vcell`), for the scan's window:
  `SELECT eventType, TO_CHAR(insertDate,'YYYY-MM-DD HH24:MI') AS minute, COUNT(*) AS n, COUNT(DISTINCT subject) AS jobs
  FROM vc_eventlog WHERE serverID = 'ALPHA' AND insertDate BETWEEN :t0 AND :t1 GROUP BY eventType,
  TO_CHAR(insertDate,'YYYY-MM-DD HH24:MI') ORDER BY 2, 1` (rows per minute by type, and per running job as `n / jobs`);
  (3) repeat at 5 s. Without database access the same counts come from the scan owner's own feed (`GET
  /api/v2/users/me/events`, `listMyEvents`, from a cursor taken before the scan, every event of the scan is the owner's), counted per minute
  by `type` and `subject`. Prod's *N* (running jobs) comes from a week of prod's running-job counts, read-only
  ([`sched-event-log-proposal.md`](sched-event-log-proposal.md) §6).
  _Run 2026-12-18 on Alpha_Version_8.3.15_build_01 (8.3.15.01), default interval only (no site config change):_
  sim **332752295** (`soak-2026-12-event-volume-MichaelisMenten`, owner schaff; Kf_reaction1 scanned 0.5-1.5 over
  100 values, CVODE, end time 200,000 s, max step 0.001). The scan was submitted at **06:40:34Z**, all 100 jobs were
  running by 06:41Z, the user stopped it at **07:04:16Z**, and every job was `STOPPED` by 07:05:55Z. So it ran about
  23.7 minutes with 100 jobs running at about 3 % progress each. In sched's log for the window: 934 status updates
  for the scan. That is 300 dispatch (accepted, dispatched, running), 100 starting, 372 progress, 62 data and 100
  stopped, about 434 progress and data updates over ~23 min, roughly 19 per minute for 100 running jobs. These are
  sched's updates, not `vc_eventlog` rows. The desktop shows no event count, and the row count needs the query below
  (read-only, as `vcell_dev`). `insertDate` is the database clock (`current_timestamp`), so the bounds are given in
  US Eastern; use the UTC bounds 06:40-07:07 if that clock is UTC:
  `SELECT eventType, TO_CHAR(insertDate,'YYYY-MM-DD HH24:MI') AS minute, COUNT(*) AS n, COUNT(DISTINCT subject) AS jobs
  FROM vc_eventlog WHERE serverID = 'ALPHA' AND insertDate BETWEEN TO_DATE('2026-12-18 01:40:00','YYYY-MM-DD HH24:MI:SS')
  AND TO_DATE('2026-12-18 02:07:00','YYYY-MM-DD HH24:MI:SS') GROUP BY eventType, TO_CHAR(insertDate,'YYYY-MM-DD HH24:MI')
  ORDER BY 2, 1`. A scan whose jobs advance faster sends more progress events per job. This one is a floor at the
  default interval. The 5 s run (step 3) is not done: it needs the sched setting change.

### 5.5 Downstream

- Java, Python and TypeScript clients regenerated; `mvn compile test-compile -pl vcell-rest -am`; webapp-ng
  builds.
- (_The capability and fallback cases are superseded 2026-12-02 by plan D-25._) The desktop facade's tests mirror `LocalUserMetaDbServerMessagingPreferencesTest`: v2 path, fallback when
  `GET /api/v2/capabilities` is missing or lacks Phase 5's feature group (D-16), no per-call fallback for
  start/stop.
- pyvcell's `make check` with the regenerated client.
- An old-client check (plan §8): a released 8.1 desktop against the new server starts, stops and receives
  v0 events.

---

## 6. Decisions

### 6.1 Recommended defaults

_Confirmed 2026-12-10 by the lead architect (contract defaults CD-82): P5-1 to P5-23 below are decided, as built. The
events contract (CD-75 to CD-77) is confirmed with them: the event poll's `limit` (default 500, max 1000), the
envelope `{type, eventId, occurredAt}` with the types `simulation-job`, `export-job` and `announcement` (no
`data-job`), the page `{items, nextCursor, hasMore}`, and `410 cursor-expired` with a head `cursor` for an expired or
unopenable event cursor, while job and reference listings keep `400 invalid-cursor`. The run enums' values (CD-85)
are confirmed too, the server-sent `unknown` included (§2.6, style §2.2's exception)._

| # | Decision | Default | Why |
|---|---|---|---|
| P5-1 | Resource model | a **run** per start (`/simulations/{id}/runs/{runId}`), `runId` = task-id user counter | style §1.1 already names it; the counter exists in every job row, so no table |
| P5-1a | Run identity across a scan's jobs (**decided 2026-11-30**, lead architect) | `runId` is **job 0's** run (`taskID >> 4` of job 0's task). The run's members are the tasks each job got from that start; each job's own `taskId` stays visible in `SimulationJob`. | the scheduler numbers each job's tasks separately, so after a partial start a scan's jobs can sit at different run numbers (round 3, #2309); job 0 is always inserted first |
| P5-2 | Where the job count comes from | the server: the scan count of the stored simulation; never the client | one rule for every path; trials are inside a job, not jobs (§1.2) |
| P5-3 | Stop | named action `POST …/runs/{runId}/stop`, listed in style §1.1 | stopping keeps the run and its partial data; `DELETE` would promise removal; a `PATCH` of a desired state hides that a kill follows |
| P5-4 | Start/stop responses | start `202` + `SimulationRunRequest` (poll #12 for the `runId`); stop `202` + run (`200` if already ended) | both are carried out by sched in its next pass (O-1, O-2 decided) |
| P5-5 | Batch status | document-scoped views (#5/#6) beside the single read (#4) | matches the desktop's only batch use; authorization is one document check (§10.4) instead of one per id |
| P5-6 | Who may stop | owner and admin; start: owner only | admins already stop runaway jobs (CLI); a start acts as the owner |
| P5-7 | Status visibility | reachability, anonymous included; host and batch id for owner/admin only | status is metadata of results, which style §10.3 makes reachable |
| P5-8 | `Idempotency-Key` | deferred to the generic job store (D-12); start is guarded by `409` + unique constraint | the guard already exists; a key store for one endpoint would be rebuilt later |
| P5-9 | `410 Gone` for an expired cursor | add `410` to style §9.2 and `cursor-expired` to the catalogue | distinct from a malformed cursor (400); tells the client to resynchronize |
| P5-10 | No-route 404 under `/api/v2` | answer `about:blank` 404 (no catalogue type) for a path no resource matches; keep `not-found` for missing objects. **Built with Phase 3 step 6**, the first data endpoint ([`api-v2-dataset-metadata-design.md`](api-v2-dataset-metadata-design.md) §8): a `404` for a request that matched no resource method (RESTEasy Reactive's own `NotFoundException`, no target) is `about:blank` in `ProblemResponses`; a `404` an endpoint answers stays a catalogue type (`NoRouteProblemTest`) | makes "endpoint absent" distinguishable from "object absent" for every future client; the desktop's capability check does not depend on it: it reads `GET /api/v2/capabilities` (D-16, #2297; §4.1) |
| P5-11 | Job-query pagination (D-11) | keyset, opaque `cursor`, `limit` 100 (max 500), `{items, nextCursor}` | rows change state while paging; offsets skip and repeat; same style as events |
| P5-12 | Event table and keys | `vc_eventlog`, ids from `newSeq`, DB clock, `serverID` column | follows the database patterns; DB clock removes per-pod clocks |
| P5-13 | Event write | same transaction as the status change, inside `SimulationDatabaseDirect`; an event-insert failure loses the event, never the status (#2300 Q1, Q2) | no lost or phantom events, no second broker |
| P5-14 | Late-commit safety | 5 s settle window on reads | portable across Oracle and PostgreSQL; cost is ≤ 5 s latency |
| P5-15 | Cursor expiry | judged by the cursor's issue time; `410` with a head cursor | ids have gaps, so the table cannot tell a deleted row from one that never existed |
| P5-16 | Progress events | at most one per job per 30 s (tuned by measurement); transitions always | solver progress is every 5 s per job; scans have hundreds of jobs |
| P5-17 | Event audience | owner only, plus announcements; site-scoped | today's behaviour; other readers use status reads |
| P5-18 | Event scope in Phase 5 | `simulation-job`, `export-job`, `announcement`; `data-job` with Phase 3 | exports already have a v2-shaped producer; background time series becomes a job in Phase 3. _Amended 2026-12-09 (time-series design TS-5):_ no job and no `data-job` events; a request over the caps is `413`; the desktop splits long jobs into synchronous windows; the `Event` union stays open. |
| P5-19 | Broadcasts | an `Announcement` singleton (#10/#11) plus an event on change | a client starting after 24 h still sees the current message, as v0 does today |
| P5-20 | Cleanup | Quarkus `@Scheduled` in vcell-rest, 15 min, batched deletes | idempotent, so multiple replicas need no lock |
| P5-21 | v1 start/stop | ~~decided 2026-11-28: unchanged~~ **revised 2026-11-30: v1 may change; v1 start/stop go through the request table and the copied state machine is deleted** ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.8) | the transition is fast and dev-only, so compatibility matters less; pyvcell needs no change because v1 status shows `START_REQUESTED` while a request is pending |
| P5-22 | Desktop fallback | one capability decision per session for all Phase 5 calls; start/stop never fall back per call. _Superseded 2026-12-02 by plan D-25: no capability decision and no RPC fallback for any call_ | a 404 is ambiguous for id paths (§4.1); a repeated start or stop is not harmless |
| P5-23 | v0 `/events` during transition | sched keeps publishing on JMS; the api pod keeps collecting | released desktops keep working until telemetry retires v0 |

### 6.2 Questions decided by the lead architect

**Decided 2026-11-28: option A for both. Stops and starts go through a request table (`vc_simrunrequest`)
that sched reads on each dispatch pass; sched is the only writer of job rows (§4.3).** The analysis is kept
below for the record.

**O-1. How vcell-rest hands a stop to sched.** Sched has to stay the only writer of an existing job row
(§1.2), so a v2 stop must reach it. The options:

| Option | For | Against |
|---|---|---|
| **A. A stop-request table** (`vc_simrunrequest`), read by sched on each dispatch pass | uses the database both sides already share; transactional; testable on PostgreSQL; no broker work | a second new table; stop takes up to 5 s; polling |
| **B. A command message to sched over Artemis** | the messaging direction in `docs/MESSAGING.md`; immediate | sched consumes from ActiveMQ Classic today (`SimReqQueue`), so this needs a sched consumer on Artemis first; delivery and failure handling to design |
| **C. vcell-rest writes `STOPPED` itself; sched stops caching active jobs** | no new channel | gives up the cache sched uses for every 5 s pass over all active jobs, unmeasured; the kill still needs sched; two writers per row stay |

My lean is **A**: it adds no dependency on the Artemis move and matches D-13's database-centred choice.
But the choice sets the pattern for how vcell-rest drives the backend services (D-22), and it depends on
the timing of the sched move to Artemis, which only the architect knows.

**O-2. Whether the start path should also go through sched.** §4.3 inserts start rows from vcell-rest
(safe for sched's cache, and what v1 does today), so a start needs no channel. If O-1 is answered B, it may
be cleaner to send starts the same way and keep **all** job-row writes in sched. That costs a wait for
sched in the request, or a `202` instead of `201`. Decide together with O-1.

---

## 7. Build order

Each step is one PR, reviewable alone, in this order. Sizes are rough, hand-written lines excluding
generated clients. **Steps that touch sched (2, and the sched writer in 3) wait for the §4.3 review gate.**

| # | PR | Contents | Size | Status |
|---|---|---|---|---|
| 1 | Characterize today | the two §5.2 tests (v1 stop overwritten, `All`-addressed aborts), marked expected-to-fail where they fail | ~300 | built (#2281) |
| 2 | Sched carries out requests | `vc_simrunrequest` (start and stop) + Oracle DDL; a request processor in sched's dispatch pass that calls the existing engine; v1 start/stop moved onto requests and vcell-rest's state-machine copy deleted (revised 2026-11-30). **Behind the §4.3 review gate:** proposal in [`sched-run-request-proposal.md`](sched-run-request-proposal.md) | ~750 added, ~800 deleted, ~800 test, in three PRs | built (2a #2298, 2b #2303, 2c #2302; DDL applied 2026-11-30) |
| 3 | Event log store | `EventLogTable`, DbDriver/TopLevel methods (insert with the status update; poll; cleanup), multi-column index helper, `init.sql` regenerated, Oracle DDL, sched writes `simulation-job` events (with JMS unchanged), cleanup job; §5.4 store tests. **Decided in [`sched-event-log-proposal.md`](sched-event-log-proposal.md) (#2300, 2026-12-01).** | ~700 | decided (#2300); 3a built (#2334): `vc_eventlog` store, driver and `AdminDBTopLevel` row-and-event methods, nothing calls them yet; Oracle DDL applied 2026-12-01 (database-design-patterns.md DDL log); 3b built (#2339): sched writes a `simulation-job` event in each job-row write's transaction, inside `SimulationDatabaseDirect` (`JobEventWriter`: payload from `SimulationJobMapper.toDto` with job 0's run, message cut to fit 4,000 bytes, progress coalesced to one per 30 s, kill switch `vcell.eventlog.enabled`); `SimulationStateMachine`, the engine and the JMS messages unchanged; `vcell-server` → `vcell-api-mapping`; 3c built (#2338): vcell-rest `EventLogCleanup`, this site's rows older than 24 h every 15 min, batches of 10,000, `off` disables it; the Oracle batch is `DELETE ... AND ROWNUM <= n` (index only, no full scan). 3b and 3c reach dev together |
| 4 | DTOs and mappers | `org.vcell.api.dto.simulations`/`events` records, catalogue entries, mappers and round-trip tests; style guide amendments (§1.1 stop action, §9.2 `410`, D-11 rule) | ~700 | built (#2299) |
| 5 | Run control and status endpoints | #1-#6 with access-matrix, error and equivalence tests; regenerated spec and clients. **Depends on:** #2 and #4–#6 need the reachability check of style §10.4 (`AccessPolicy.canReadResults`), which is built in its own step ahead of Phase 3 (plan §5, "AccessPolicy"; decided 2026-11-30). #1, #3 and #12 (start, stop, request) need only owner/admin checks and can be built before it | ~1,000 | 5a built (#2316): #1, #3, #12 (§2.7), their `403` for reachable callers added in #2319; 5b built (#2326): #2, #4–#6 on `AccessPolicy` (§2.8); §2.9 (#2328) |
| 6 | Job queries | #7, #8 with keyset paging and admin check; tests | ~500 | built (#2317); indexes applied 2026-12-01 (only `simjob_submit_id` created; database-design-patterns.md DDL log) |
| 7 | Events endpoint | #9 (cursor, settle, expiry), export pod writer, announcement #10/#11 and `vc_announcement`; tests | ~800 | built (§3.8): #9 with the poll rewritten onto `eventlog_owner_id`, #10, #11, the export writer, `simulations.runs` in capabilities; `vc_announcement` DDL applied 2026-12-01, as `vc_eventlog` (database-design-patterns.md DDL log), so step 7 may reach dev |
| 8 | Desktop | v2 `SimulationController` facade in vcell-apiclient, capability check, document-scoped preload, v2 events with v0 fallback, `410` resync; facade tests. In two PRs: **8a**, the facade over run control and status (#1–#6, #12) with the capability check and preload; **8b**, events plus the jobs dialog (`ViewJobsPanel` → #7) | ~800 | 8a built (#2341; §4.1 "As built in step 8a"): the facade over #1–#6 and #12, the capability check on `simulations.runs` with a developer override, document-scoped preload, polling in place of events; inactive until step 7 lists the group. 8b built (§4.1 "As built in step 8b"): v2 events in the existing event poll from the head with `hasMore` and the `410`/invalid-cursor resync of the cached statuses, merged with v0 `/events` (job events from both applied, v0 broadcasts kept and de-duplicated, one export completion per job), v1 export status replaced, polling reduced to pending starts while job events arrive, the jobs dialog on #7 with RPC for what #7 cannot say; the status cache made safe for concurrent access (review round 7). Since #2390 (D-25): v0 job events are dropped; v1 export status is not read |
| 9 | vcell-admin CLI | `showjobs` on #8 | ~100 | built (#2336): the Python CLI in `docker/swarm/vcell-admin` (`vcell_admin/showjobs.py`), replacing its v0 `/admin/jobs` call; follows `nextCursor` to `--limit`, table or `--json`; bearer token from `VCELL_API_TOKEN` (the variable `LiveVCInfoContainerRoundTripTest` uses), no login flow; the slurm merge and `--jobId` filter of the v0 command are dropped (`slurmjobs` remains) |
| 10 | pyvcell (its own repo) | spec additions, regeneration, run-id waits, stop, fallback | ~300 | built (pyvcell #76, on pyvcell `main`; not released, §4.2) |

- **Steps 2 and 3 can ship before any v2 endpoint.** They fix v1 for pyvcell and make sched write the log.
- **Built out of order:** steps 5a and 6 were built ahead of 3 and 5b (5b waited for `AccessPolicy`, #2315); 5b
  (#2326) is built ahead of 3; step 9 (#2336) ahead of 7 and 8; 8a (#2341) ahead of 7, inactive until 7 listed
  `simulations.runs`.
- **Steps 5–7 reach a server release together, and step 7 adds Phase 5's feature group to
  `/api/v2/capabilities`.** "A server release" here means the prod release: the master-line release (plan §5.1,
  decision A of 2026-12-03, which replaced the proposed R3). Dev releases may carry
  built steps before then, hidden because the feature group is not yet in `/capabilities` (default taken 2026-11-30;
  the lead architect may overturn). _Since 2026-12-02 (plan D-25) the desktop does not read `/capabilities`, so the
  group hides endpoints only from clients that check it (pyvcell)._
- **Step 8 ships to prod only with that server release** (plan §5.1, rule 3).
- **Retiring v0 `/events` and the S1-S4 handlers** follows plan Phases 7-8, on telemetry.
