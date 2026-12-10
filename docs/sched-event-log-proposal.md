# Proposal: sched writes `simulation-job` events with the job status (API v2 Phase 5, build step 3)

**Status: decided 2026-12-01 (lead architect: Q1–Q8 decided; Q1–Q7 at the recommended defaults).** Build: 3a, 3b, 3c (§7). The §3.1 DDL is approved in design; it runs only after the lead architect's go on 3a's rehearsed script. This is the §4.3 review gate of
[`api-v2-run-control-design.md`](api-v2-run-control-design.md) for build step 3 (§7): the event log store
(§3). Per that gate, the proposal states which sched code changes, which behaviour changes, and which stays.
§8 lists the questions. The Oracle DDL in §3.1 needs the lead architect's explicit OK before it runs
([`database-design-patterns.md`](database-design-patterns.md), "Shared database", rule 4).

Line numbers are from `master` at `3f51c29ac9` (after D, E, F, G of
[`sched-stop-robustness-proposal.md`](sched-stop-robustness-proposal.md), step 2 (2a #2298, 2b #2303, 2c #2302)
and step 4, #2299). Where a behaviour was read from code and not run, the text says so.

**`SimulationStateMachine` does not change in the recommended design.** Every event is written inside
`SimulationDatabaseDirect`, in the same `AdminDBTopLevel` transaction as the job row. The `SimulationDatabase`
interface does not change either, so `MockSimulationDB` and every existing sched test stay as they are. Two
optional changes would touch the state machine: Q3 (v0 addressing of system aborts, one line) and Q4 (the
Langevin time estimate, two lines). Neither is recommended for this step.

## 1. What step 3 has to do

From design §3 and §7 row 3:

- a new table `vc_eventlog`, with its driver and `AdminDBTopLevel` methods (insert with the status change,
  poll, cleanup);
- sched writes a `simulation-job` event **in the same transaction** as each job-status change (transactional
  outbox, P5-13), including the start, when the job rows are inserted;
- progress events are coalesced to at most one per job per 30 s; transitions never are (P5-16);
- system aborts reach the owner, not the user `All` (design §1.5);
- the JMS publish to v0 clients continues unchanged (P5-23);
- a cleanup job deletes rows older than about 24 h (P5-20).

The read endpoint (`GET /api/v2/users/me/events`), the export writer and announcements are step 7. This step
builds the store they use, so the store's insert also takes an explicit owner (exports go to the requester,
who is not always the simulation's owner, `ServerExportEventController.java:87-127`).

## 2. Today's behaviour

### 2.1 Every job-row write goes through two methods

The state machine writes job rows only through the `SimulationDatabase` interface, and sched's implementation
is `SimulationDatabaseDirect` (constructed with the cache on at `SimulationDispatcher.java:769`):

| State machine call | Line | Database method | Then sends to client |
|---|---|---|---|
| worker event, status changed or progress/data | `:369` | `updateSimulationJobStatus(status, runningStateInfo)` | `:373` |
| worker event, status unchanged | `:376` | `updateSimulationJobStatus(status)` | `:378` |
| worker event, no new status, progress/data | `:388` | `updateSimulationJobStatus(old, runningStateInfo)` | `:392` |
| start (`saveSimulationStartRequest`) | `:464` | `insertSimulationJobStatus(status)` | `:415` |
| dispatch refused for memory | `:514` | `updateSimulationJobStatus(status)` | `:517` |
| dispatch | `:534` | `updateSimulationJobStatus(status)` | `:537` |
| stop | `:586` | `updateSimulationJobStatus(status)` | `:588` |
| system abort | `:615` | `updateSimulationJobStatus(status)` | `:620`, addressed to `All` (`:618`) |

Two more `sendToClient` calls write nothing: the "not authorized" replies to a start (`:410`) and a stop
(`:555`) by a non-owner. They report a `FAILED` status that is never stored.

`SimulationDatabaseDirect.insertSimulationJobStatus` (`:197-202`) and `updateSimulationJobStatus`
(`:227-241`) each call one `AdminDBTopLevel` method, which opens a connection, runs one statement and commits
(`AdminDBTopLevel.java:1070-1102` insert, `:1145-1192` update). The update is guarded (A, #2283): a done row
changes nothing, and the method throws `UpdateSynchronizationException` (`:1183-1190`). On a bad connection
the update is retried once on a new one (`:1166-1169`).

**So these two methods are the single choke point** for every job-row write sched makes, and each already
is one transaction. Since 2c (#2302) vcell-rest writes no job rows: v1 start and stop are requests that sched
carries out ([`sched-run-request-proposal.md`](sched-run-request-proposal.md) §3.8). Sched's request
processor (`RunRequestProcessor`, 2b) calls the engine through `InsertCountingSimulationDatabase`, a counting
wrapper whose write methods delegate to `SimulationDatabaseDirect` (`InsertCountingSimulationDatabase.java:47-48`,
`:73-79`), so its writes pass the same choke point.

### 2.2 What the database layer knows at that point

- **The job status** (`SimulationJobStatus`): state, task id, message, dates, host, batch job id, site.
- **Progress**, when the state machine has it: `RunningStateInfo(progress, timepoint)` is passed to the
  update for progress and data events (`SimulationStateMachine.java:363-369`, `:382-388`). Otherwise the
  step 4 mapper reads it from a stored progress message (`SimulationJobMapper.progressOf`).
- **The owner**, as the `User` in the status's `VCSimulationIdentifier`. For worker events that user is
  resolved from the message's user name (`WorkerEventMessage.java:97-106`); for rows read from the database it
  is joined from `vc_userinfo`. Either way the database itself knows the owner: `vc_simulation.ownerRef`.
- **Not the Langevin time estimate.** `workerEvent.getEstimatedTime()` goes only into the `StatusMessage`
  (`:371`, `:390`), never to the database layer. See Q4.
  _Superseded 2026-12-04 (lead architect, #2451):_ the state machine passes `getEstimatedTime()` into `RunningStateInfo`; an event is emitted when the estimate first appears or moves >5%.

### 2.3 Rates (read from code)

- **Every worker event that yields a status writes the row.** At `:361-380` both branches update; a progress
  event for a running job always yields a new status (`produceStateFromWorkerEvent`, `:244-270`).
- Java solvers send progress at most every 5 s (`MessageConstants.INTERVAL_PROGRESS_MESSAGE_MS`, `:67`;
  throttled in `JavaSimulationExecutable`). So a running job costs sched **up to 12 `UPDATE` + 12 commits per
  minute** today. I have not measured the native solvers' rate; design §1.2 assumes the same 5 s.
- **Concurrency limits** (`vcell-fluxcd` `kustomize/config/{dev,prod}/sched.env`): `MAXJOBSPERSCAN=100`
  (non-admins), `MAXODEJOBSPERUSER=100`, `MAXPDEJOBSPERUSER=40`, counted across sites
  (`BatchScheduler.UserQuotaInfo`). So one user has at most about 140 jobs running at once. I don't know the
  site-wide number of running jobs; §6 says how it is measured.

## 3. Proposed design

### 3.1 The table (DDL needs the lead architect's OK)

As design §3.1, built like `vc_simrunrequest` in 2a (#2298): `cbit.vcell.modeldb.EventLogTable`, registered in
`SQLCreateAllTables.getVCellTables()` after `UserTable`, declaring its own indexes in `getCreateIndexSQL()`
(2a's pattern) rather than a multi-column overload of `SQLCreateAllTables.createIndex`.

| Field | Type | Meaning |
|---|---|---|
| `id` | key (`newSeq`) | event id; cursor order |
| `ownerRef` | → `vc_userinfo` `ON DELETE CASCADE`, nullable | who receives it; `NULL` = every user (announcements, step 7) |
| `serverID` | `varchar2(20) NOT NULL` | the job's site, as `vc_simulationjob.serverID` |
| `eventType` | `varchar2(64) NOT NULL` | `simulation-job` (later `export-job`, `announcement`) |
| `subject` | `varchar2(255) NOT NULL` | `simulations/<simKey>/jobs/<jobIndex>` |
| `payload` | `varchar_4000 NOT NULL` | the event body as JSON (§3.4), at most 4,000 bytes of UTF-8, bounded by the writer. **Amended 2026-12-01 (lead architect, in #2334):** `VARCHAR2(4000)`, not a CLOB |
| `insertDate` | `date NOT NULL` | database clock, `current_timestamp` (as 2a) |

```sql
-- Oracle, on the shared database. APPLIED 2026-12-01 (database-design-patterns.md DDL log). Shown unqualified for
-- reading; the apply script uses the SYSDBA route (VCELL.-qualified names, PDB as an argument).
CREATE TABLE vc_eventlog(
    id         integer        PRIMARY KEY,
    ownerRef   integer        REFERENCES vc_userinfo(id) ON DELETE CASCADE,
    serverID   varchar2(20)   NOT NULL,
    eventType  varchar2(64)   NOT NULL,
    subject    varchar2(255)  NOT NULL,
    payload    VARCHAR2(4000) NOT NULL,   -- amended 2026-12-01: not CLOB (#2334)
    insertDate date           NOT NULL
);
CREATE INDEX eventlog_owner_id        ON vc_eventlog(ownerRef, id);
CREATE INDEX eventlog_site_insertdate ON vc_eventlog(serverID, insertDate);
GRANT SELECT, INSERT, UPDATE, DELETE ON vc_eventlog TO vcell_role;
-- undo, before any image that writes it reaches a site: DROP TABLE vc_eventlog;
```

PostgreSQL gets the generated equivalent in `init.sql` (`AdminCli db-create-script`).

**How the DDL is run** ([`database-design-patterns.md`](database-design-patterns.md), "Shared database",
rule 4, as for `vc_simrunrequest`): 3a's PR carries the exact apply script, written for the SYSDBA route
(`sqlplus / as sysdba` inside the `oracle-database` container, `VCELL.`-qualified names, the PDB as an
argument, `WHENEVER SQLERROR EXIT FAILURE ROLLBACK`, `DBA_*` post-checks). It is rehearsed on the Oracle test
container first (rule 4's steps 1–5, including the `vcell_service` stand-in with only `vcell_role` that
inserts events and then deletes their user, and the undo), and the rehearsal's output goes with the request
for the OK. The statement is recorded in the "Shared-database DDL log" and marked applied with its date.

How it meets "Shared database":

- **Rule 1, additive.** A new table. Prod's 8.1 release never reads or writes it, and `db-compare-schema`
  doesn't report extra tables.
- **Rule 2, prod-readable values.** No existing table gets a new value. The job rows are written exactly as
  today (§4).
- **Rule 3, never block prod.** The one foreign key cascades, and `(ownerRef, id)` indexes it, so deleting a
  user never scans or locks this table. There is deliberately no foreign key to `vc_simulation` (design §3.1).
- **Rule 5, the cleanup race.** The insert reads the owner from `vc_simulation` in the same statement (§3.3),
  so a simulation deleted by prod's sweep just means no event row, never an `ORA-02291`.
- **Volume on the shared database.** Only dev's sched writes until a prod release includes this step; §6
  estimates what prod would add.

**Two departures from design §3.1, for review:**

- `(serverID, insertDate)` replaces the `insertDate` index, because the cleanup deletes **only its own
  site's rows** (§3.6). Otherwise dev's cleanup, with dev's settings, would delete prod's rows once prod writes.
- The payload holds the event **body** (for `simulation-job`, the `SimulationJob` record), not the whole
  envelope. `eventId`, `occurredAt` and `type` are the row's `id`, `insertDate` and `eventType`; storing them
  twice invites disagreement, and the writer doesn't know the database clock without another round trip.

### 3.2 Where sched writes the event: inside `SimulationDatabaseDirect` (recommended, option A)

`SimulationDatabaseDirect.insertSimulationJobStatus` and `updateSimulationJobStatus` (both overloads) decide
whether this write gets an event (§3.5), build its payload (§3.4) **before** opening the transaction, and call
new `AdminDBTopLevel` methods that write the row and the event on one connection:

```java
// AdminDBTopLevel (new; the existing methods stay for every other caller)
public void updateSimulationJobStatus(SimulationJobStatusPersistent status, JobEvent eventOrNull, boolean bEnableRetry)
public void insertSimulationJobStatus(SimulationJobStatusPersistent status, JobEvent eventOrNull, boolean bEnableRetry)
// JobEvent: serverID, subject, payload JSON; the owner is read from vc_simulation (§3.3)
```

Inside, in this order:

1. the job-row `UPDATE` (guarded, unchanged) or `INSERT`. A refused update throws
   `UpdateSynchronizationException` and rolls back as today: **a refused write has no event**;
2. if there is an event: `setSavepoint()`, then the event insert, the last statement before commit (design
   §3.3's settle window relies on this);
3. if the event insert throws: roll back to the savepoint, log, and continue (§3.7);
4. `commit()`. The retry on a bad connection repeats the whole unit, row and event, on a new connection.
   The first attempt was rolled back, so it never writes two events.

After the commit, `SimulationDatabaseDirect` updates its cache exactly as now, and records the event in its
coalescing map (§3.5). The state machine then sends its JMS message exactly as now.

**What this gives, per job:**

- **Transitions and their events commit together.** No event exists for a status that wasn't committed, and a
  committed transition has its event unless the event insert itself failed (§3.7).
- **Order.** Sched runs each job's transitions inside that job's `synchronized` state-machine method, and the
  event insert is inside that call. So for one job, event id order is transition order (design §3.2).
- **Starts** (RPC, and 2b's request processor, which calls the same engine) insert one row per job index, each
  in its own transaction, so each job's `waiting` event commits with that job's row. A run's jobs appear as
  separate events, just as its rows are separate inserts today.
- **The request processor's wrapper changes nothing here.** In `RunRequestProcessor` (`:281` on current master) the
  engine sees `InsertCountingSimulationDatabase`, the wrapper of §2.1, which #2309 extended to keep the rows it
  inserted, not just count them. Its write methods still only delegate to `SimulationDatabaseDirect`'s
  (`InsertCountingSimulationDatabase.java:55-58`, `:81-88` on current master), so the event is written there, once,
  in the row's transaction, and the wrapper needs no change. A wrapper that wrote job rows itself instead of
  delegating would bypass the event; a test of 3b runs a start through the processor and counts its events.
- **Every writer is covered**, whichever path called the state machine: RPC, the request processor (which
  carries out v1 starts and stops since 2c, and v2's once step 5 exists), the dispatch pass, worker events and
  system aborts.

**Option B (not recommended): write at each `sendToClient` call site** (design §3.2's first wording). That
edits the state machine in six places, and the event still has to reach the same transaction as the row, so
`SimulationDatabase`'s two methods would have to take it anyway. It adds state-machine changes and buys
nothing.

**Option C (not recommended): a database trigger on `vc_simulationjob`.** No Java change in sched at all, and
prod's 8.1 sched would write events too. But it is DDL on prod's busiest existing table; a trigger failure
fails prod's own status writes (against rule 3's intent); the payload would be built twice, in PL/SQL and
PL/pgSQL; the trigger can't see progress (`RunningStateInfo`) or coalesce.

**Option D (not recommended): derive events from `vc_simulationjob`** (`latestUpdateDate > cursor`). No new
table, but it contradicts D-13 (a persisted log with sequence ids): `latestUpdateDate` is sched's JVM clock,
intermediate states are lost, and the column has no index (DDL on an existing table).

### 3.3 The owner comes from the database (fixes §1.5 for v2)

The event insert is one statement that reads the owner from the simulation row:

```sql
INSERT INTO vc_eventlog (id, ownerRef, serverID, eventType, subject, payload, insertDate)
SELECT <newSeq next value>, s.ownerRef, ?, 'simulation-job', ?, ?, current_timestamp
  FROM vc_simulation s WHERE s.id = ?
```

- `<newSeq next value>` is `KeyFactory.nextSEQ()` (`newSeq.NEXTVAL` / `nextval('newSeq')`), so the key costs
  no extra round trip. Every other value is a bind parameter.
- **System aborts reach the owner.** `onSystemAbort` still sends its JMS message to `All` (`:618`), but the
  event's `ownerRef` comes from `vc_simulation`, never from the message's user name. That fixes design §1.5
  for v2 **without touching the state machine**. Whether v0 should be fixed as well is Q3.
- A simulation deleted in between inserts no row and raises no error. Its job rows are cascaded away too, so
  the guarded update would already have changed nothing.
- Exports (step 7) use a second insert with an explicit `ownerRef` (the requester) and `serverID`.

### 3.4 The payload

- The `SimulationJob` record built by `SimulationJobMapper.toDto(jobStatus, run, progress, null, true)` (#2324),
  with `run` the run of job 0's start (P5-1a): the same record as `GET …/runs/{runId}`.
- **`runId` is job 0's run (P5-1a, decided 2026-11-30), not the job's own counter.** The scheduler numbers each
  job's tasks separately, so after a partial start a scan's jobs can sit at different runs; the event's `runId`
  must be the run of job 0's start, as in every other v2 response, while `taskId` stays the job's own task.
  **The event writer must pass job 0's run**: for a start,
  the run of job 0's task from the same start; otherwise the run of the job-0 start submitted at or before the
  job's task (the rule of `RunTasks.runOfTask`, #2316). That rule is package-private in vcell-rest today, so sched
  needs it in a module both use (with Q7's `vcell-api-mapping` dependency, the natural place), and finding job 0's
  tasks costs sched one indexed read (`sim_job_task_unique`) per event unless it is cached per simulation and run;
  §6's figures do not include that read yet.
  `includeInternalDetails` is true because events go only to the owner (P5-17). Progress comes from the
  `RunningStateInfo` when the state machine passed one, else from the stored progress message (the mapper
  already does this).
- **Serialized in sched** with one Jackson mapper defined in `vcell-api-mapping` (ISO-8601 dates, unknown
  fields ignored; today's test-only `WireJson` moved to main). Building it before the transaction means a
  serialization failure can't affect the transaction: the status is written without an event, and the failure is logged.
- **The reader (step 7) parses the stored JSON back into `SimulationJob`** and builds the `SimulationJobEvent`
  envelope from the row, so the wire format is always produced by vcell-rest. The stored form is internal,
  and a field added later is simply absent from older rows.
- **Size.** About 450 bytes for a running job (17 fields, ISO dates, host and batch id). **Amended 2026-12-01 (lead architect, in #2334):** the
  payload is `VARCHAR2(4000)`, not a CLOB (CLOBs are expensive when not needed), and it is **bounded by the writer**.
  The store (3a) refuses a payload over 4,000 bytes of UTF-8 before it reaches the database, as a lost event (§3.7).
  So **3b truncates the event's message** so the serialized event fits: about 2,000 characters for the message,
  then a final check of the serialized payload's byte length (truncating further, or dropping the message, if a
  multi-byte message still overflows). The job row is unaffected: it keeps its own 4,000-character `statusMsg`.
- **New dependency:** `vcell-server` → `vcell-api-mapping` (→ `vcell-api-dto`, `vcell-core`). There is no cycle.
  `jackson-datatype-jsr310` moves from test to compile scope in `vcell-api-mapping`. This is Q7.

### 3.5 Coalescing progress; transitions always

`SimulationDatabaseDirect` keeps, per `(simKey, jobIndex, taskId)`, the last event it committed: the
scheduler status, `hasData`, the batch job id and the time. It is a Guava cache like the status cache (1,000
entries, 30 minutes after access), independent of `bCache`.

A write gets an event when, compared with that entry:

- there is no entry (any insert; the first write this process sees for the task);
- **the scheduler status differs** (waiting → dispatched → running → completed / stopped / failed);
- `hasData` changed (first data), or the batch job id changed (the "accepted" event that first names the
  Slurm job, so the owner sees it promptly);
- or none of these, but at least **30 s** have passed since the entry's time (progress, alive, phase text).

Otherwise the row is written and the event skipped. Properties:

- **A transition is never coalesced**, even one second after a progress event.
- The map is updated **only after the commit**, so a failed transaction never suppresses the next event.
- A done status drops the entry.
- **After a sched restart** the map is empty, so each active job's next write gets an event: a burst of at most one
  per active job.
- **No trailing flush.** If a solver reports at t = 0 s (event) and t = 25 s (skipped) and then falls silent,
  the 25 s progress reaches clients only through the status resource. A timer to flush it is not worth a
  thread in sched.
- The interval is a runtime setting (`vcell.eventlog.progressIntervalSeconds`, default 30). So is a kill
  switch, `vcell.eventlog.enabled` (default true). Off means no event is built or written, and sched behaves
  exactly as before this step. This is Q6.

### 3.6 Cleanup

As design §3.4 and P5-20: a Quarkus `@Scheduled` job in vcell-rest, every 15 minutes,
`concurrentExecution = SKIP`, deleting `WHERE serverID = :site AND insertDate < current_timestamp - :retention`
in batches of 10,000 (`id IN (SELECT id … FETCH FIRST 10000 ROWS ONLY)`, which works the same on both
databases) until none remain. Retention 24 h and batch size are runtime settings. It sits next to 2c's
`vc_simrunrequest` cleanup (`SimRunRequestCleanup`, which calls 2a's `deleteFinishedSimRunRequests`), as #2288 §3.1
planned. Replicas running it
at once are harmless.

It is not in sched: the cleanup isn't on any job's path, and vcell-rest already hosts 2c's cleanup.

_As built in 3c (#2338):_ `EventLogCleanup`, settings `vcell.eventlog.cleanup.{every,retention,batchSize}` (15m, 24h,
10000; `every=off` disables it). The `id IN (… FETCH FIRST n ROWS ONLY)` batch does **not** work the same on both
databases: on Oracle, whenever a batch is full, it hash-joins against a full scan of the whole table on every batch.
Oracle's batch is `DELETE … WHERE serverID = ? AND insertDate < ? AND ROWNUM <= ?`, which finds its rows in
`eventlog_site_insertdate` alone; PostgreSQL keeps the `IN` form (database-design-patterns.md, "Event log").

### 3.7 An event write never fails a status update (recommended)

The outbox's promise is "commit together or not at all" (P5-13). I recommend keeping half of it:

- **kept:** no event without its committed status change; per-job order; one transaction, no second commit;
- **relaxed:** if the event insert itself fails, the status still commits, and the event is lost. The failure is
  logged at `ERROR` at most once a minute per process, with a count of events lost since the last log line.

Why not fail the status update when the event can't be written:

1. **Dispatch would start duplicate solvers.** `onDispatch` sends the task **before** it writes `DISPATCHED`
   (`:531-534`). If that write failed because of the event, the dispatch pass would catch it (`SimulationDispatcher.java:402-405`),
   call `onSystemAbort`, whose write fails the same way, and leave the row `WAITING`. The next pass, 5 s later,
   would send the task again. A broken event table would turn into a stream of duplicate Slurm submissions.
2. **Stops and completions would fail.** `STOPPED` and `COMPLETED` writes would roll back, and jobs would
   stay `RUNNING` until the ZombieKiller or the TerminalStateReporter catches them.
3. **A notification table would become a single point of failure for sched**, and through the shared
   database a mistake in a dev-only table could stop dev's sched entirely (a missing grant, the DDL not yet
   applied, a full tablespace).

The cost of a lost event is bounded: events are notifications, and resources are the truth (design §3). A
client that missed one sees the right status at its next status read.

**Savepoint, not statement order.** On PostgreSQL a failed statement aborts the whole transaction, so the
event insert needs a savepoint to be undone alone. Oracle undoes a failed statement by itself, but the same
code runs on both. `releaseSavepoint` is not called (Oracle's driver doesn't support it); the commit
releases it. A write without an event sets no savepoint.

**A slow insert fails too: a 2 s query timeout** (approved by the lead architect 2026-12-01). The savepoint
covers an insert that fails, not one that is slow: a lock wait (DDL on `vc_eventlog`, a cascading delete of the
owner's `vc_userinfo` row, which the foreign key check waits for, another session's table lock) or a slow tablespace
would block while sched holds the job row's lock and the job's state-machine monitor. So the job-event insert, and
only it, runs with `Statement.setQueryTimeout` of `vcell.eventlog.insertTimeoutSeconds` (`PropertyLoader`, supplied
as `VCELL_EVENTLOG_INSERTTIMEOUTSECONDS`; default 2; 0 is no timeout; a negative or unreadable value is the
default). A timeout is handled exactly as any other failure of the insert: rolled back to the savepoint, counted in
the rate-limited loss log, and the status commits. The job-row SQL keeps no timeout, as before. How it surfaces:

- **Oracle:** `java.sql.SQLTimeoutException`, `ORA-01013: User requested cancel of current operation.` (error
  code 1013, SQLState `72000`), measured at 2.3-3.0 s. Oracle undoes the cancelled statement alone; the rollback to
  the savepoint is then a no-op, and the connection stays usable for the commit and for the next write. **The cancel
  reaches a server that waits for a lock only as an out-of-band break** (TCP urgent data). Measured 2026-12-01 with
  ojdbc11 23.3 and 23.6: with out-of-band breaks off (the server's `sqlnet.ora` `DISABLE_OOB=ON`, as the
  `gvenzl/oracle-free` test image ships it, or the client's `oracle.net.disableOob=true`), or through a port forwarder
  that drops urgent data (Docker Desktop's), neither the timeout nor an explicit `Statement.cancel()` interrupts a
  lock wait; the insert waits as it did before this change, no worse. Oracle's default is out-of-band breaks on, and
  a direct or NATed TCP path carries them, but **sched's path to the shared database has not been measured**: a
  rehearsal on dev (a held `LOCK TABLE vc_eventlog IN EXCLUSIVE MODE` from a DBA session, one status write) would
  settle it.
- **PostgreSQL:** a plain `PSQLException`, SQLState `57014`, "canceling statement due to user request" (pgjdbc
  sends a cancel request when the timer fires and waits for it to be delivered before the statement returns, so it
  cannot hit the next statement). The transaction is aborted until the rollback to the savepoint, after which the
  status commits as usual.

`SchedEventLogSqlTest` shows it on both databases: another session holds `LOCK TABLE vc_eventlog IN EXCLUSIVE MODE`
uncommitted; a start and a dispatch each commit their status in about 2 s (seen from another connection while the
lock is still held), with no event and two losses counted; the next write after the lock is gone has its event.
Without the timeout the start blocks until the lock goes away (the negative control, a 10 s guard). For Oracle the
test turns the image's out-of-band breaks on and connects to the container's own address; where that address is
unreachable (a macOS host, behind Docker Desktop's forwarder) it skips only this check and says so, and on Linux (CI)
it fails instead of skipping.

**A late or stray cancel never fails the status write** (pre-merge review of #2358, measured 2026-12-01). The one
outcome to rule out is an ORA-01013 that misses the insert and lands on the next call (the rollback to the savepoint,
the commit, or the next transaction's first statement), which would roll back the status. Two ways it could happen,
both tested in `SchedEventLogSqlTest`:

- **R1, out-of-band breaks off** (the server's `DISABLE_OOB=ON`, the client's `oracle.net.disableOob=true`, or a
  forwarded route): the cancel goes in band, and the server could act on it only after the lock is gone. With a lock
  held 5 s, in each of the three modes, the start's status committed at about 5 s with its event, the next two writes
  on the same pooled connection committed with theirs, and no status write reached `AdminDBTopLevel`'s failure path.
- **R2, a timeout racing the insert's completion:** with the timeout at 1 s and the lock released after a random
  0.7-2.6 s (0.8-1.3 s on PostgreSQL), 300 status writes per mode, each followed by a lock-free write on the same
  connection. Every status committed in every mode; the lost events (all with ORA-01013, or 57014, on the insert
  itself) show the cancel landed on both sides of the release, the closest within 1 ms of it:

  | Mode (300 writes each) | start events lost / written |
  |---|---|
  | Oracle, out-of-band breaks on | 173 / 127 |
  | Oracle, client `oracle.net.disableOob=true` | 1 / 299 |
  | Oracle, server `DISABLE_OOB=ON` | 4 / 296 |
  | PostgreSQL | 191 / 109 |

  The driver explains why: ojdbc 23.3's `OracleStatement.doCancel` sends a break only when
  `CancelLock.enterCanceling()` finds the statement still executing, and `CancelLock.exitExecuting()` waits while a
  cancel is in progress, so a break is never sent after the insert has returned and the insert never returns while
  one is being sent (read from the driver's bytecode; it has no published source). pgjdbc does the same
  (`PgStatement.killTimerTask` waits for a cancel in progress).

One more effect, harmless: ojdbc's timeout thread measures with `System.currentTimeMillis`, so a forward step of the
wall clock (an NTP correction) can fire the timeout early. Observed once in a test whose Docker VM clock jumped about
10 minutes: an event lost at 0.8 s, the status committed.

The suite runs 30 writes per mode; `-DschedEventLogSqlTest.raceWrites=300` repeats the measurement above.

**Read from dev's sched on the real Oracle path (RELEASING, "Before the first prod release from the master line", item
5; read 2026-12-06 from Loki, namespace `dev`, container `sched`, no prod access).** Loki holds 14 days of sched logs
(2026-11-22 to 2026-12-06, 10-12 thousand lines a day, so the container was logging throughout). Event writes reach
dev's sched from 8.3.7.02 (2026-12-01); the 2 s timeout (#2358) from 8.3.7.04, the same day. Dev's ReplicaSet history
shows 8.3.7.07 from about 2026-12-02, and 8.3.7.16 is running now, so about 4.5 days of event inserts with the timeout
are covered. Counts, by day, for the writer's loggers (`cbit.vcell.modeldb.AdminDBTopLevel`, which owns the
rate-limited `event log: N event(s) lost since the last report` ERROR line, `EventLogDbDriver`, `JobEventWriter`,
`SimulationDatabaseDirect`) and for the messages `ORA-01013`, `SQLTimeoutException`, `event log` and `lost since`:

| | 12-01 | 12-02 | 12-03 | 12-04 | 12-05 | 12-06 | whole 14 days |
|---|---|---|---|---|---|---|---|
| Event-insert timeouts (`ORA-01013`, `SQLTimeoutException`) | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Lost or failed event inserts (`event(s) lost`) | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Any WARN or ERROR line from the event writer's loggers | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Slow inserts | not logged | | | | | | |

There is no "slow insert" line to count: the code logs only a loss (ERROR, at most once a minute per process, so one
line can stand for many events) and, at DEBUG, each lost event. Sched logged 0 WARN lines and 29 ERROR lines in the 14 days, none about events: `ssh`
to the Slurm head node timing out (`CommandService`, `Executable`) on 11-30, 12-01, 12-03 and 12-04, and one
`NullPointerException` in `SimulationDispatcher` on 11-30 from a null line in a `squeue` answer. They are unrelated to the event
log.

What this does and does not show. **No event insert timed out or was lost on dev's route to the shared database**, so on
that route a 2 s timeout was never reached by a healthy insert: the inserts finish well inside it. It does **not** show
that the route carries an out-of-band break, because no insert waited on a lock and so no cancel was ever sent; the
question in RELEASING item 5 (does a cancelled insert on a lock wait get interrupted) is still answered only by the
rehearsal above (a held `LOCK TABLE vc_eventlog IN EXCLUSIVE MODE`, one status write). The number of inserts behind the
zero is not known: nothing logs a successful insert, and dev's load is light (a few jobs a day). **Caveat: prod's nodes
reach the database from a different network zone than dev's**, so this is evidence about dev's path only: latency,
firewalls and TCP urgent-data handling on prod's path are unmeasured, and a prod loss count of zero should not be
inferred from it. The first days of prod after the cutover are the real check: count `event log:` ERROR lines in
`{namespace="prod", container="sched"}`; a nonzero count costs events (notifications) and never a status.

_Noted 2026-12-09 (review round 10):_ #2468 (2026-12-05) retries the job-status insert, with its event, once on a bad
connection (`AdminDBTopLevel.insertSimulationJobStatus`). That retry of the row-plus-event unit is a path #2358's
cancel analysis did not cover.


**Option (fail together), not recommended:** a strict outbox, where a failed event insert rolls back the
status. It is simpler to state, but it brings the three failures above.

### 3.8 Settings and time

- Sched reads its three settings through `PropertyLoader`. They are supplied as `VCELL_EVENTLOG_ENABLED`,
  `VCELL_EVENTLOG_PROGRESSINTERVALSECONDS` and `VCELL_EVENTLOG_INSERTTIMEOUTSECONDS` (§3.7), in the UPPER_SNAKE
  environment form the config uses.
- `insertDate` uses `current_timestamp`, as 2a does, and the reader (step 7) and the cleanup compare with the
  same expression. Oracle's JDBC driver sets the session time zone from the JVM's, so writer and reader agree
  only if sched and vcell-rest run in the same zone. **Observed on dev, 2026-12-01: they did not** (the `rest` pod
  ran UTC and `sched` EST); fixed by #2335, which runs vcell-rest in America/New_York. The requirement, recorded in
  `database-design-patterns.md` ("Event log"): every writer and the cleaner run in America/New_York. 3a's
  `EventLogSqlTest` documents it (a cleaner in another zone deletes fresh events, or keeps old ones, by the offset);
  the deployment is fixed before 3b and 3c reach a site.

## 4. What changes, and what stays

**Changes (sched):**

- `SimulationDatabaseDirect`: the two write methods decide on, build and pass the event (§3.2, §3.5); a
  coalescing map; two settings. About 120 lines.
- `AdminDBTopLevel`: the two new write methods (row + event, savepoint), plus the cleanup and poll methods;
  `EventLogDbDriver`; `EventLogTable`. These are new code that only sched (writes) and vcell-rest (poll, cleanup)
  call.
- Per running job, **at most 2 extra inserts a minute**, inside commits that already happen (§6).

**Stays:**

- `SimulationStateMachine`: **no line changes.** `SimulationDispatcherEngine`, the dispatch pass, the
  ZombieKiller, the TerminalStateReporter, the request processor (2b) and B1's handling are unchanged.
- The `SimulationDatabase` interface, and so `MockSimulationDB` and every test that uses it.
- **The JMS messages**: the same messages, in the same order, to the same user names, `All` included (P5-23).
  v0 `/events` and released desktops see no difference.
- The job rows: same columns and values. The guarded update and the cache behave as now.
- Every other `SimulationDatabaseDirect` user: vcell-api, vcell-admin and the tests. They don't write job rows. If
  one did, it would now write an event as well, which is the outbox invariant.

## 5. Tests (written first; each with a negative control)

Each test is written against `master` first, where the new behaviour fails (or, for the unchanged JMS output,
is recorded). Reverting the change it covers makes it fail again.

**Store** (`EventLogSqlTest`, `@Tag("Oracle_IT")`, PostgreSQL 15 and Oracle Free testcontainers, 2a's
`SimRunRequestSqlTest` pattern):

| Test | Negative control |
|---|---|
| row update + event commit together; both visible after commit, neither before | event insert moved after the commit |
| a refused (done-row) update writes no event and throws `UpdateSynchronizationException` | event insert before the update |
| the event insert fails (payload `NULL`, and separately the table renamed): the status commits, no event, no exception, one `ERROR` | savepoint removed: on PostgreSQL the status is lost too |
| the owner is `vc_simulation.ownerRef`, even when the status carries another user; a missing simulation inserts nothing and raises nothing | owner taken from the status's `User` |
| deleting a user removes their events (cascade); neighbours untouched | |
| a payload of exactly 4,000 bytes (ASCII and multi-byte UTF-8) round-trips; one of 4,001 bytes is refused as a lost event and the status commits (amended 2026-12-01: `VARCHAR2(4000)`) | byte check removed: Oracle refuses it (ORA-12899) behind the savepoint; PostgreSQL accepts a multi-byte 4,001-byte payload |
| poll: two connections, insert *n* and hold, insert and commit *n*+1; inside the settle window nothing, after it both, in order (design §5.4) | settle filter removed |
| cleanup deletes only this site's rows older than retention, in batches; never newer rows, never another site's | site filter removed |
| **isolation** (design §5.4): the poll for user A never returns user B's events; another site's rows are invisible; announcements (`ownerRef IS NULL`) reach both A and B | the `ownerRef` filter, and separately the `serverID` filter, removed |
| **Oracle plan** (design §3.1, §5.4): `EXPLAIN PLAN` of the poll on Oracle Free shows both branches, `ownerRef = :caller` and `ownerRef IS NULL`, as range scans of `eventlog_owner_id`, not a full scan. Oracle indexes a `NULL` `ownerRef` only because `id` in the composite key is never null | index on `ownerRef` alone: the `IS NULL` branch becomes a full table scan |
| `current_timestamp` written and compared agree with writer and reader JVMs in different time zones, or the test documents that they must match | |

**Sched** (vcell-server, real `SimulationDatabaseDirect` with its cache on, a PostgreSQL testcontainer, mocked
message session, as `SimulationDispatcherExternalStopTest`):

| Test | Negative control |
|---|---|
| a full lifecycle through the real state machine: start, dispatch, accepted, running, progress every 5 s for 2 minutes (injected clock), new data, completed. Events: `waiting`, `dispatched`, batch id, `running`, first data, ≤ 1 progress per 30 s, `completed`, in id order | coalescing removed: 24 progress events; transition check removed: `completed` within 30 s of a progress is lost |
| **JMS unchanged:** the same lifecycle with events on and off sends identical `StatusMessage`s (type, user name, status, progress), and the recorded `master` output matches | |
| system abort: the event's `ownerRef` is the owner; the JMS message is still addressed to `All` (the existing `SimulationStateMachineTest` case stays as is) | owner from the message's user name |
| stop: one `stopped` event; a stop that loses the race to a completion (D's case) writes `completed`'s event and no `stopped` one | |
| a start of a 3-job scan: three `waiting` events, each committed with its row | |
| after a new `SimulationDatabaseDirect` (restart), the first progress write gets an event | |
| kill switch off: no rows, statuses and JMS identical | |
| event table missing: dispatch, worker events and stops still write their statuses; one `ERROR` per minute | §3.7 option "fail together": the job stays `WAITING` and is dispatched twice |

**Unchanged:** every existing `SimulationStateMachineTest`, `SimulationDispatcherTest`,
`SimulationDispatcherExternalStopTest`, `ZombieKillerStoppedJobTest`, `SimulationStopRaceTest`,
`V1StopVersusSchedCacheTest` case passes unmodified.

**Cleanup job** (vcell-rest, `@QuarkusTest`): it runs, deletes old rows of its site, and a second instance
running at once does no harm.

## 6. Volume and cost, honestly

**Per status update that gets an event:** one savepoint and one `INSERT … SELECT` (a primary-key lookup on
`vc_simulation`, three index entries, about 0.65 KB with the indexes), inside a transaction that already
commits. That adds 2 round trips and **no extra commit**. Updates whose event is coalesced cost nothing
extra. I haven't measured the latency; the dev measurement below does.

**Rows, from the rates in §2.3:**

| | at 30 s (default) | at 5 s (no coalescing) |
|---|---|---|
| one running job | ≤ 2 /min progress | ≤ 12 /min |
| one job's whole life, transitions | about 5 (`waiting`, `dispatched`, batch id, `running`/first data, end) | same |
| one user at the running cap (~140 jobs) | ≤ 280 /min | ≤ 1,680 /min |
| a 100-job scan that runs 1 h, all at once | ≤ 12,000 progress + 500 transitions | ≤ 72,000 + 500 |
| site with *N* jobs running on average, per day | ≈ 2,900·*N* rows ≈ 1.9·*N* MB | ≈ 17,300·*N* rows ≈ 11·*N* MB |

So with *N* = 200 running jobs, a day of retention holds about 580,000 rows, about 0.4 GB. Compared with
today: each running job already causes up to 12 `UPDATE`s and 12 commits a minute, so the events add at most
about one statement for every six progress updates, and no commits.

**I don't know *N* for prod**, so the 30 s default isn't proven. Measured before any release that writes
events (design §5.4), and recorded in design §3:

1. **On dev**: start a 100-job ODE scan that runs at least 15 minutes. Count rows per minute by `eventType`
   and job, at 30 s and at 5 s (setting change, sched restart), with a read-only query as the dev account
   (never as `vcell`). Compare sched's `updateSimulationJobStatus` time (p50/p95, DEBUG timing) with the kill
   switch on and off.
2. **Prod's *N***: a sample of prod's running-job count over a week, read-only, from the admin jobs view or
   sched's log. Never by connecting as a service account.
3. Prod's projected rows/day = dev's rows per running job × prod's *N*. This sets the default interval before
   the release that brings events to prod. If it is too large, the interval goes up, or the switch stays off
   on prod until step 7 needs it.

## 7. Size and PR order

| PR | Contents | Gated? | Size |
|---|---|---|---|
| 3a | `EventLogTable`, `EventLogDbDriver` (job insert with owner from `vc_simulation`, insert with explicit owner, poll, cleanup), `AdminDBTopLevel` row+event methods with savepoint, `init.sql`, Oracle DDL in the PR (SYSDBA-route script, rehearsed on the Oracle test container, rule 4) and the DDL log of `database-design-patterns.md`, store tests | DDL needs OK; no sched behaviour change (nothing calls it yet) | ~300 lines plus ~300 test |
| 3b | `SimulationDatabaseDirect` writes events (payload, coalescing, settings), `vcell-server` → `vcell-api-mapping`, the shared JSON mapper, sched tests | **yes, §4.3** | ~150 lines plus ~350 test |
| 3c | the vcell-rest cleanup job, next to 2c's `SimRunRequestCleanup` | no | ~60 lines plus ~80 test |

- 3a, then 3b and 3c in either order. Each is a risky-area PR and gets a correctness review before it merges
  (plan §5.2).
- **The DDL is applied before any image with 3b reaches a site.** With §3.7, an image that reaches a site
  first does no harm: every event insert fails and is logged, and sched works.
- 3b and 3c reach dev together, because rows accumulate from the first event.

## 8. Questions

**Q1. Write the event inside `SimulationDatabaseDirect` (§3.2, option A), leaving the state machine
untouched?** Recommended: **yes**. It is the one choke point every job-row write already passes through,
and it is already one transaction per write. The alternatives either edit the state machine in six places
(B) or put a trigger on prod's busiest table (C).

_Decided:_ yes: events are written inside `SimulationDatabaseDirect`, option A; the state machine is untouched.

**Q2. An event insert failure never fails the status update (§3.7)?** Recommended: **yes**. A strict
outbox would let a broken notification table stop dispatch, stops and completions, and start duplicate
solvers through `onDispatch`'s send-before-write. It keeps: no event without its status, order per job, one
commit.

_Decided:_ yes: an event insert failure never fails the status update (§3.7).

**Q3. v0 addressing of system aborts.** v2 events reach the owner by construction (§3.3), without touching
the state machine. The v0 JMS message stays addressed to `All` (`:618`), which v0 `/events` delivers to no
one. Fixing v0 too is a one-line state-machine change (use the owner's name). It would mean released
desktops start seeing sched's aborts, which changes v0. Recommended: **not in this step** (P5-23: v0
unchanged). If you want it, it is its own one-line PR, with the existing
`systemAbortIsAddressedToAllWhileWorkerEventsAreAddressedToTheOwner` test inverted.

_Decided:_ not in this step: v0 addressing stays `All`.

**Q4. The Langevin time estimate in events.** `SimulationJob.estimatedDurationSeconds` (added in step 4 for
the desktop's ETA column) can't be filled from the database layer: the estimate reaches only the JMS
message (§2.2). Carrying it means adding it to `RunningStateInfo`, which is built in the state machine
(`:365-368`, `:384-387`). That is two lines and changes no behaviour, but they are state-machine lines.
Recommended: **leave the gap now** (the field stays null in v2 events), and decide in step 8 when the
desktop's v2 events are built. Only the Langevin watchdog sends an estimate.

_Decided:_ leave the gap: `estimatedDurationSeconds` stays null in v2 events; decide in step 8.
_Superseded 2026-12-04 (lead architect, #2451):_ the state machine passes `getEstimatedTime()` into `RunningStateInfo`; an event is emitted when the estimate first appears or moves >5%.

**Q5. The DDL in §3.1** (table, two indexes, grant) **on the shared database.** It needs your explicit OK
before it runs, through the SYSDBA route after a rehearsal on the Oracle test container (rule 4; §3.1), before
3b reaches dev. Also please confirm the two departures:
`(serverID, insertDate)` instead of `insertDate`, and the body-only payload.

_Decided:_ the table design and its two departures are approved: `(serverID, insertDate)` and the body-only payload. The DDL itself runs only after the lead architect's explicit go, once 3a's rehearsed script is ready.

**Q6. Defaults: progress interval 30 s, kill switch on, retention 24 h.** Recommended: **yes, on dev**. The
dev measurement (§6) sets the interval before any prod release. The switch lets prod turn writing off without
a release.

_Decided:_ yes on dev: 30 s, kill switch on, 24 h retention.

**Q7. `vcell-server` depends on `vcell-api-mapping`**, so the stored payload is built by step 4's mapper
rather than a second serializer in sched (§3.4). Recommended: **yes**.

_Decided:_ yes.

**Q8. Anything sched does that this gets wrong?** In particular: is any job-row write made **outside**
`SimulationDatabaseDirect` that should have an event? I found none in `vcell-server` main code besides
`LocalAdminDbServer.insertSimulationJobStatus` / `updateSimulationJobStatus` (`:191`, `:229`), which nothing
in the repository calls for writing that I could find. And is there a case where the per-job order of events
must hold **across** jobs of a run?

_Decided:_ no to both (2026-12-01). No job-row write outside `SimulationDatabaseDirect` needs an event, and no case needs per-job order across the jobs of a run.

## 9. Design amendments (Q1, Q2 and Q5 approved 2026-12-01)

Q1, Q2 and Q5 were answered as recommended, so these change
[`api-v2-run-control-design.md`](api-v2-run-control-design.md). This PR applied each in the design at its
place, as plain text.

- **Design §3.1, table (Q5).** The cleanup index is `(serverID, insertDate)`, not `(insertDate)`; the payload
  is the event body, not the envelope; `EventLogTable` declares its own indexes in `getCreateIndexSQL()`, so
  `SQLCreateAllTables.createIndex` gets no multi-column overload; the Oracle DDL runs through the SYSDBA route
  after a rehearsal (rule 4).
- **Design §3.2, writers (Q1, Q2).** `simulation-job` events are written inside `SimulationDatabaseDirect`'s
  two write methods, not at the state machine's `sendToClient` call sites; the state machine does not change.
  A start's `waiting` events commit with each job's row insert, which settles the §3.2 table's open start row.
  The outbox is relaxed as in §3.7: an event-insert failure is rolled back to a savepoint and never fails the
  status update.
- **Design §3.4, cleanup (Q5).** The job deletes only its own site's rows (`serverID = :site`).
- **Design P5-13 (Q1, Q2).** "Same transaction as the status change, inside `SimulationDatabaseDirect`; an
  event-insert failure loses the event, never the status (sched-event-log-proposal §3.7)."
