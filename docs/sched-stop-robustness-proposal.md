# Proposal: stops that hold, solvers that stop, kills that stay on their site (sched)

**Status: proposed 2026-11-30, for review.** Nothing here is built. These are findings of the round-2
independent review (plan §5.2), each confirmed against the code at `4682c6f1b2`. Per the sched review gate
(run-control design §4.3), this proposal states which code changes, which behaviour changes, and which
stays. §6 lists the questions.

**`SimulationStateMachine` does not change in the recommended options (D, E, F, G).** Option E2, the
alternative to E, would change it, and is shown only for comparison.

## 1. The findings, confirmed

### 1.1 A stop fails when one of its jobs finishes during the stop (regression from A, #2283)

`SimulationDispatcherEngine.onStopRequest` (`:124-143`) does three things:

1. reads the simulation's active jobs once;
2. calls `SimulationStateMachine.onStopRequest(user, simJobStatus, …)` for each job;
3. on `UpdateSynchronizationException`, retries that call **with the same `simJobStatus`**.

Before A, a status update never threw that exception, so the retry never ran. Now, suppose a job reaches
`COMPLETED` or `FAILED` between the read and its `STOPPED` write:

- the guarded update changes 0 rows and throws;
- the retry tests the same stale, still-active status, sends a **second** `StopSimulation`, and is refused
  again;
- the exception escapes the loop, so **the remaining jobs are not stopped**.

`UpdateSynchronizationException` is a `DataAccessException`. `SimulationServiceImpl.stopSimulation` catches
only `VCMessagingException | SQLException` (`SimulationDispatcher.java:119-123`), so it also skips
`htcProxy.killJobs` (`:132`), and the desktop shows an error. vcell-rest's copy of the engine
(`restq/Simulations/SimulationDispatcherEngine.java:116-122`) has the same retry, so a v1 stop returns a 500
after a partial stop.

This is most likely with a parameter scan that is stopped while some of its jobs are finishing.

### 1.2 A stop that lands during dispatch leaves a solver running that nothing stops

`SimulationStateMachine.onDispatch` sends the `SimulationTaskMessage` **before** it writes `DISPATCHED`
(`:531-534`). Now suppose a stop writes `STOPPED` after the dispatch pass has read the job as `WAITING`.
The window includes loading the simulation's XML. Either an RPC stop on sched's own RPC thread or a v1 stop
can do this.

1. The `DISPATCHED` write is refused, and the dispatch pass logs it and moves on (`SimulationDispatcher.java:371-373`).
2. The task is already on the queue. The submit service runs `sbatch` and sends worker events.
3. Those events read `STOPPED` and are dropped by `isWorkerEventOkay` (`SimulationStateMachine.java:137`).
   No update is attempted, so B1 (#2285), which acts only on a refused update, never fires.
4. The ZombieKiller would kill a job that is done in the database after 10 minutes without worker events.
   But `onWorkerEvent` resets that clock **before** the `isWorkerEventOkay` check (`:339`), so a solver
   that keeps reporting is never killed.

So the solver runs to completion and writes results for a job the user stopped.

### 1.3 B1 makes one attempt, on the worker-event thread

B1 (`stopSolverOfJobStoppedElsewhere`, `SimulationDispatcher.java:786-820`) runs on the first refused
event. After that, sched's cache holds `STOPPED`, and later events are dropped by `isWorkerEventOkay`
without reaching it. If its one attempt fails, nothing retries. It can fail because the `squeue` over ssh
timed out (slurmctld has slow bursts; the ssh timeout is 120 s), or because the job is not in `squeue` yet.

It also runs `htcProxy.getRunningJobs()` **on the worker-event consumer thread**, which stalls every other
worker event while it waits.

### 1.4 A stop on one site can kill the other site's solver

`SlurmProxy.killJobs(substring)` (`:161-182`) kills every running job whose name **contains**
`_<simKey>_`, from `squeue` for the HTC user and partition. Job names are
`V_<SITE>_<simKey>_<job>_<task>` (`HtcProxy.createHtcSimJobName`). Dev and prod use the same HTC user and
partition (`VCELL_HTC_USER=vcell`, `VCELL_SLURM_PARTITION=vcell` in both sites' config).

So an RPC stop of simulation S on dev kills prod's Slurm job for S, if prod is also running S. The
simulation table is shared, so the same simulation can run on both sites. Prod's row stays `RUNNING`
until prod's TerminalStateReporter sees the job cancelled in `sacct` and records it as `STOPPED`, "cancelled
on the cluster". Prod's user didn't stop it.

`killJobs` has one caller, RPC stop. `isMySimulationJob` (`HtcProxy.java:141`), which checks the site
prefix, already exists and is used by B1 and the ZombieKiller, but not here.

This predates the API work.

### 1.5 Every refusal is logged as an error with a stack trace

`SimulationJobDbDriver.executeUpdate` (`:84-90`) logs at `ERROR`, with a generated stack trace, whenever an
update changes anything other than one row. Since A, 0 rows is an expected outcome of the guarded
job-status update, so every refusal logs an `ERROR` with a stack trace before the intended `WARN`.

## 2. Proposed changes

### D. A stop skips a job that is already done (engine; recommended)

In `SimulationDispatcherEngine.onStopRequest`, sched's and vcell-rest's copies alike: on
`UpdateSynchronizationException`, **re-read the job's latest status** and act on it.

- If it is done, skip the job: it finished, so there is nothing to stop.
- If it is still active (a stale cache), retry once with the fresh status.
- The loop always continues to the next job.

In `SimulationServiceImpl.stopSimulation`, call `killJobs` in a `finally` block, so the batch jobs are
killed even if the status part fails.

*What changes:* a stop that races a finishing job stops every other job, and the call succeeds. *What
stays:* the state machine's `onStopRequest`, the messages, and the order of work.

### E. Stop any solver that reports for a task the database shows STOPPED (dispatcher; recommended)

This generalizes B1. After **every** worker event, the dispatcher checks the database's latest status for
that job. It acts only when the status is `STOPPED` and the task id **equals** the event's task id:

1. send `StopSimulation` for that exact task;
2. kill the matching batch job, with B1's exact matcher: this site, this simKey, this job index, this task.

- **Rate-limited:** at most once per task per 60 s. While the solver keeps reporting, the kill is retried
  every minute, which fixes 1.3's single attempt. A solver that stops reporting causes no more work.
- **Off the event thread:** the kill runs on a single-thread executor. A slow `squeue` no longer stalls
  worker events (1.3).
- **Older runs:** an event whose task is older than the latest one is not matched. Stray processes from
  older runs are left to the ZombieKiller's existing "newer task found" rule, as today.
- **Finished jobs:** a `COMPLETED` or `FAILED` job whose solver still reports is left alone, as B1 does.

This covers 1.2, the dispatch race, because the submit service sends an "accepted" event with the Slurm id
right after `sbatch` (`HtcSimulationWorker.java:252`). It covers 1.3. It also covers any stop whose own
kill failed.

B1's call on refusal becomes one case of E, so `stopSolverOfJobStoppedElsewhere` gets the rate limit and
the executor.

*Cost:* one status read per worker event. Sched reads the cache first (`SimulationDatabaseDirect`), and the
event has just been processed, so this is normally a cache hit. *What stays:* the state machine,
`isWorkerEventOkay`, the ZombieKiller and its clock.

#### E2 (for comparison, not recommended now): write DISPATCHED before sending the task

E2 swaps the two lines in `SimulationStateMachine.onDispatch`, so a refused write means no task is sent.
That closes 1.2 at its source. But it changes the state machine, and it adds a new failure: the write
succeeds and the send fails, leaving a job `DISPATCHED` with no task. Today the opposite failure is
handled. E covers 1.2 without either change.

### F. `killJobs` kills only this site's jobs (recommended)

In `SlurmProxy.killJobs`, add `HtcProxy.isMySimulationJob(jobInfo) &&` to the name test.

*What changes:* a stop on one site no longer kills the other site's Slurm job for the same simulation.
That kill was never consistent anyway: it doesn't change the other site's database row, because sched's
stop only touches this site's active jobs. *What stays:* everything else about the kill. RPC stop is the
only caller.

### G. The guarded update doesn't log a refusal as an error (driver; recommended)

`SimulationJobDbDriver.updateSimulationJobStatus` calls the update with a flag that makes 0 rows a
`DEBUG` line instead of an `ERROR` plus stack trace. Every other caller of `executeUpdate` is unchanged.
The engine's `WARN` stays the one line per refusal.

## 3. What does not change

- `SimulationStateMachine`: no line changes (unless E2 is chosen).
- `isWorkerEventOkay`, and its handling of older tasks' events.
- The dispatch pass, the ZombieKiller (including its clock, see Q4), the TerminalStateReporter and the
  queue flusher.
- RPC start, and v1 start.

## 4. Tests

Each test is written first, against `master`, and fails there. Each change makes its test pass, and
reverting the change makes it fail again (negative control).

| Change | Test | Where |
|---|---|---|
| D | a 3-job scan, with job 1 set to `COMPLETED` after the stop reads the active jobs: jobs 0 and 2 end `STOPPED`, job 1 stays `COMPLETED`, exactly one `StopSimulation` per stopped job, `killJobs` called once, no exception | `SimulationDispatcherTest` (sched); `V1StopVersusSchedCacheTest` (v1, real database) |
| E | the dispatch race: the pass reads `WAITING`, a stop writes `STOPPED`, then `onDispatch`; an "accepted" event for that task leads to one kill request, a second event within 60 s to none, one after 60 s to another | `V1StopVersusSchedCacheTest`, with the real `SimulationDatabaseDirect` and its cache, not a mock. This also answers the round-2 finding that the B1 test uses a mock |
| E | a slow `getRunningJobs` (mocked, 5 s) doesn't delay the next worker event | `SimulationDispatcherTest` |
| E | an event from an older task, and an event for a `COMPLETED` job, lead to no kill | `SimulationDispatcherTest` |
| F | `killJobs("_123_")` with running jobs `V_REL_123_0_0` and `V_ALPHA_123_0_0`, run as site `ALPHA`: only the `ALPHA` job is killed | a `SlurmProxy` unit test with a mocked command service |
| G | a refused guarded update logs no `ERROR` | `SimulationJobDoneIsFinalSqlTest` (log capture) |

All existing `SimulationStateMachineTest`, `SimulationDispatcherTest` and `SimulationDispatcherExternalStopTest`
cases stay unchanged and must pass.

## 5. Size and order

| PR | Contents | Size |
|---|---|---|
| D + G | engine skip-and-continue (both copies), `killJobs` in `finally`, driver log flag, tests | ~40 lines plus ~200 test |
| E | per-event check, rate limit, executor, B1 folded in, tests on the real database | ~80 lines plus ~250 test |
| F | site filter in `killJobs`, test | ~3 lines plus ~60 test |

The three PRs are independent. Each is a risky-area PR, so each gets a correctness review before it
merges (plan §5.2).

**#2288 interaction:** #2288's STOP path calls `killJobs`, so it gets F for free. Its §3.2 will rely on D
and E instead of repeating them.

## 6. Questions

**Q1. E (stop a reporting solver of a STOPPED task, outside the state machine) rather than E2 (reorder
dispatch inside it)?** Recommended: **E**. It needs no state-machine change, and it also fixes B1's single
attempt and the event-thread stall.

**Q2. E's rate limit of one attempt per task per 60 s, on a single-thread executor?** Recommended:
**yes**.

**Q3. F: is there any reason a stop should kill another site's jobs?** Recommended: **no**, filter by site.

**Q4. The ZombieKiller's clock.** `onWorkerEvent` resets it before deciding to ignore an event, so a done
job whose solver keeps reporting is never "silent for 10 minutes". Is that a deliberate grace period?
Nothing here changes it, because E makes the question less urgent. The answer would go into the code as a
comment.
