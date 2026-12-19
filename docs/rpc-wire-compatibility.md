# RPC wire compatibility

_Approved 2026-12-06 (lead architect). Core tier, enforced by `RpcWireCompatibilityTest` (vcell-server, Fast group);
strong tier (golden samples), enforced by `RpcWireSamplesTest` (Fast group) and the `rpc-wire-reverse` workflow._

## Why

The desktop still makes some calls over the legacy RPC path: Java-serialized objects posted to vcell-api, which
forwards them to the data and database services. Both sides deserialize with their own copy of the classes. A server
release that changes one of those classes in an incompatible way breaks every deployed desktop until it is updated.

This policy lets server releases go to prod **without forcing a desktop update**, for as long as that RPC is in use.
The baseline is the master-line release cut for the prod cutover on **2027-01-05**: desktops from that release on must
keep working against every later server, unless a release deliberately forces an update.

It is interim. It ends when the remaining RPC paths move to thin `/api/v2` endpoints (plan Phase 6,
[`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)), which have a reviewed OpenAPI contract instead.

**Which desktops it protects** (corrected 2026-12-10). Only desktops built from the baseline, the 2027-01-05 release,
or later. It does not protect:

- **8.1 desktops.** They are not supported after Jan 5: the cutover refuses them (`RELEASING.md`, "Moving prod to the
  master line").
- **Master-line builds older than the baseline** (dev and stage installs, 8.3.x). The fixtures and the reverse check
  compare against the baseline only, so a change made before the baseline is cut can still break them; the
  `RunningStateInfo` row below is an example.

Prod's minimum client version is the Jan 5 desktop itself (lead architect, 2026-12-16; `VCELL_CLIENT_MINIMUM_VERSION`
set right after the cutover's installers are verified). No master-line build older than the baseline connects to prod.
Dev and stage keep the per-release rule in [`RELEASING.md`](RELEASING.md).

**Since 2026-12-10 the gate matters only for groups still on their fallback.** The lead architect set the goal that
the Jan 5 desktop makes no RPC call and no other `/api/v0` call (plan §5.1.1). RPC past Jan 5 is only a per-group
fallback: the off position of that group's desktop switch. A Jan 5 desktop with every switch on sends nothing this
gate covers.

The gate still matters for each group whose switch is off on some site, or can be turned off in a user's `vmoptions`.
Its methods stay in `LIVE_METHODS` until `VCELL_CLIENT_MINIMUM_VERSION` passes a release whose desktop no longer has
that group's RPC code (EX-10, PP-5, VD-6). Two exceptions left `LIVE_METHODS` when their PRs merged:

- the testing framework's calls, because its desktop UI is removed (left 2026-12-10);
- sched's `getSimpleJobStatus`, because the jobs dialog's RPC branch is replaced by a local refusal (plan §5.1.1, G12;
  left 2026-12-10).

_Corrected 2026-12-16:_ the dictionary is not an exception. Its RPC calls (`getDatabaseSpecies`,
`getReactionStepAsModel`, `getReactionStepInfos`, `getUserReactionDescriptions`) are the off position of
`vcell.desktop.dictionaryV2` (#2556; plan §5.1.1, fallback rule 4), so they stay in `LIVE_METHODS` like any other
group's. _Update 2026-12-18 (D-26):_ the master-line desktop no longer has that switch or any RPC position; the methods
stay listed while the server still serves RPC to older clients.

## What is on the wire

The **live** scope: the RPC methods a current desktop still calls (simulation results, export, the field viewer,
and `getSpecialUsers`), plus the
species and reaction dictionary's calls, which stay live while RPC is the off position of the dictionary's switch
(_corrected 2026-12-16:_ the v2 port, #2556, did not take them out of the live scope; fallback rule 4). The testing-framework calls
(`doTestSuiteOP`, `getSimulationXML`, `getTestSuite`, `getTestSuiteInfos`) left the live scope on 2026-12-10, when
the desktop's testing-framework UI was removed (plan D-21); 44 classes left the closure with them. So did sched's
`getSimpleJobStatus` (G12): the jobs dialog reads `/api/v2` #7 and refuses any other query locally; 44 more classes
left. Their pins stay in the classes. The list, and
the class closure that follows from it, are in
`vcell-server/src/test/java/cbit/vcell/message/rpcwire/RpcWireConfig.java`. At the baseline the closure had 248
classes: 195 VCell classes with a stream descriptor, 23 enums, 5 interfaces, 21 JDK classes and 4 classes that are
not serializable. All 195 declare `serialVersionUID`; 184 of them were pinned for this baseline to the value they
already computed, so the wire did not change. (Two exceptions outside the closure, `DataAccessException` and
`ServerRejectedSaveException`, were pinned the same way, making 186 pins.) `getSimpleJobStatus` joined the scope on
2026-12-09 (it had been left out by mistake) and brought the closure to 292 classes (229 with a stream descriptor,
32 enums, 5 interfaces, 22 JDK, 4 not serializable) and 34 more pins, 220 in all.

Older desktops (8.1 and earlier master-line builds) call more methods (`RpcMethodAllowlist`); they are not covered. 8.1
desktops, and master-line builds before 8.3.5.02, are refused at the Jan 5 cutover (`RELEASING.md`).

## Safe without a forced update

- **Adding a field** to a class on the wire, if both sides cope with it missing (an old desktop skips a field it does
  not know; a field an old desktop does not send reads as `null`, `0` or `false`).
- **Adding a method**, to a wire class or to a service.
- Making a field `transient` when nothing on the other side relies on its value (as done for
  `DerivativeNode.symbolTableEntryVariable` at the baseline).
- Anything that does not change a class's serialized form: method bodies, new non-wire classes, static members.

## Needs a forced update (`VCELL_CLIENT_MINIMUM_VERSION`)

These need the site's minimum client version raised in the same release ([`RELEASING.md`](RELEASING.md)), so that
older desktops are told to update instead of failing:

- **renaming, removing or retyping a field.** With a pinned UID Java matches fields by name and type, so a renamed
  field silently arrives as `null`. Commit `51eb1bba23` did this to `RowColumnResultSet` between 8.1 and master;
  pinning alone would have turned it into silent data loss;
- **changing a `serialVersionUID`**, or removing the pin from a class;
- **a new class, subclass or enum constant on the wire.** An old desktop that receives a class it lacks fails with
  `ClassNotFoundException`, and one that receives an unknown enum constant fails the read. A removed constant breaks
  requests from old desktops;
- **moving or renaming a class.** To an old desktop it is a new class;
- **changing a custom serialized format** (`writeObject`/`readObject`, as in `SimDataBlock`, `CartesianMesh` and
  `BigString`);
- **changing the expression grammar.** An `Expression` travels as its parse tree (`cbit.vcell.parser` nodes, such as
  `ASTFuncNode`'s `FunctionType`) plus its infix string, so a new node class, function or operator is new to an old
  desktop.

## The gate

`RpcWireCompatibilityTest` walks the closure from the live methods and the request envelope (about half a second)
and fails when:

1. a live method is not on the allowlist or not sent by its proxy, or a proxy method is neither live nor listed as
   not live;
2. a VCell class on the wire has no explicit `serialVersionUID` (the message gives the value to pin: the one it
   computes now);
3. a UID differs from `rpc-wire/serial-uids.tsv`;
4. a class's serialized fields (name and type) or custom-serialization hooks differ from `rpc-wire/serial-fields.tsv`;
5. a class enters or leaves the closure (`serial-uids.tsv`);
6. an enum on the wire gains, loses or reorders constants (`rpc-wire/enum-constants.tsv`);
7. an interface, abstract class or subclassed class on the wire gains an implementor (`rpc-wire/open-types.tsv`);
8. a baseline pin no longer holds the value the class computed before it was pinned (`rpc-wire/pre-pin-uids.tsv`,
   never regenerated).

Fields declared as `Object`, `Serializable` or a raw collection say nothing about what is sent; each one the walk meets
must be listed in `RpcWireConfig.UNBOUNDED_SITES` with what a live call puts there. Two fields are not followed at all
(`RpcWireConfig.CUT_FIELDS`, each with its reason). Golden files are under `vcell-server/src/test/resources/rpc-wire/`.

## Accepting a change

1. Classify the change with the lists above: safe, or forced update.
2. Regenerate the golden files:

   ```bash
   mvn test -pl vcell-server -am -Dgroups=Fast -Dtest=RpcWireCompatibilityTest \
       -Dsurefire.failIfNoSpecifiedTests=false -Drpc.wire.update=true
   ```

3. Commit the golden diff with the change and name its category in the PR. The reviewer approves the diff against
   this policy. A forced-update change also needs the `VCELL_CLIENT_MINIMUM_VERSION` raise scheduled for its release,
   and an entry below.

When a desktop code path starts or stops calling an RPC method, move it between `LIVE_METHODS` and
`PROXY_METHODS_NOT_LIVE` in `RpcWireConfig` and regenerate; the closure follows.

## Strong tier: golden samples

The core tier compares descriptors. It cannot see a change that keeps a class's UID, field list and hooks but changes
what the bytes mean: a reordered `writeObject`, a different layout inside one of the compressed `Object[]` formats, or
a getter that decodes or evaluates the data differently (function columns, expressions). The strong tier reads real
bytes, in both directions.

**The samples.** `RpcWireSamples` (vcell-server tests) builds 33 deterministic cases (fixed values, no clock or random
data) of the classes where that matters:

| Area | Cases |
|---|---|
| custom stream formats | `BigString-multiline`; `SimDataBlock-volume`, `-membrane`; `CartesianMesh-2d` (read from mesh files); `CartesianMeshChombo-2d`, `-3d` (both branches of its format); `CartesianMeshMovingBoundary-2d` |
| non-spatial results | `ODESimData-functions` (data and function columns, one built on another, one user-defined); `ODESimData-domain-errors` (function columns that evaluate to NaN); `LangevinBatchResultSet-batch`; `SpringSaladTrajectory-frames` |
| time series | `TimeSeriesJobSpec-roi-stats`, `-indices`; `TSJobResultsNoStats-points`, `TSJobResultsSpaceStats-roi`, `TSJobResultsTimeStats-roi` |
| particles | `ParticleDataBlock-positions` |
| post-processing (`doDataOperation`, PP-5) | requests `DataProcessingOutputInfoOP-info`, `DataProcessingOutputDataValuesOP-values`, `DataProcessingOutputTimeSeriesOP-time-series`; results read from fv3d_1003's post-processing file (`rpc-wire/sample-inputs/postprocessing-fv3d.hdf5`): `DataProcessingOutputInfo-fv3d` (statistics and the function-to-image map), `DataProcessingOutputDataValues-fv3d`, `DataProcessingOutputTimeSeriesValues-fv3d` |
| output functions | `OutputContext-functions`: functions, relational and logical operators, powers, unary minus, division |
| export | one `ExportSpecs` per `FormatSpecificSpecs` subclass: `-ascii` (with two spatial selections, Java-serialized inside `GeometrySpecs`), `-image`, `-movie`, `-n5`, `-ply`, `-raster` |
| job queries | `SimpleJobStatus-running`: a running job with its `RunningStateInfo`, written by the code before #2451 |
| request envelope | `VCellApiRpcBody-getTimeSeriesValues`, `-getSimDataBlock`: the body the desktop posts, with a typical `Object[] args` |

Under `vcell-server/src/test/resources/rpc-wire/samples/`, each case has `<Class>-<case>.ser`, the case serialized by
the **baseline** code, and `<Class>-<case>.txt`, what the baseline read back from those bytes. `manifest.tsv` lists each
case's class, the commit that wrote it, whether writing it twice gives identical bytes (all do today), and a
description. The mesh files the mesh cases are read from are in `rpc-wire/sample-inputs/`.

**Descriptions, not bytes.** `RpcWireDescriber` turns what a reader got into `path<TAB>value` lines: the values of the
probes that decode a custom format or evaluate data (`SimDataBlock.getData()`, the inflated `CartesianMesh` state,
`RowColumnResultSet.extractColumn(i)` for every column, `Expression.infix()`, `GeometrySpecs.getSelections()`), then
the fields. Maps and sets are sorted, so hash order does not matter; a container of more than 128 elements gets one
digest line per relative path (`$.vertices[*].x`) instead of a line per element. Two descriptions agree when every path
of the expected one has the same value; extra paths are fields the expected side did not have, which the policy allows.
The describer uses the JDK only, because the reverse check runs it against released jars.

**What each test guards:**

1. **Forward: old bytes, new code** (`RpcWireSamplesTest`, Fast). The current code reads every baseline `.ser` and must
   see what the baseline saw. Catches a reader-side change: a reordered or reinterpreted custom format, a changed
   decoding or evaluation.
2. **Current writer** (`RpcWireSamplesTest`, Fast). The current code builds each case, writes it, reads it back, and
   must see the same as the baseline did, or the accepted drift (below). Catches a writer-side change in the Fast
   group, before the reverse check runs; also fails when someone edits a case instead of adding one.
3. **Reverse: new bytes, released desktop** (`tools/rpc-wire-reverse-check.sh`, workflow `rpc-wire-reverse`). The
   direction that breaks deployed desktops. The script has the current code write the samples, builds the baseline's
   `vcell-util`, `vcell-math`, `vcell-core` and `vcell-api-types` jars from the ref in `rpc-wire/baseline-ref`
   (`mvn package`, never `install`), compiles the JDK-only reader against them, and runs it in a JVM with only those
   jars on its classpath. Each case must deserialize (a new class or subclass fails with `ClassNotFoundException`, an
   unknown enum constant with `InvalidObjectException`) and read as the committed description says. The workflow runs
   on pull requests that touch those modules' main code or the gate, and on demand; it caches the baseline jars per
   baseline commit, and is not a required check. Locally: `tools/rpc-wire-reverse-check.sh` (set `JAVA_HOME` to a
   JDK 17; `MVN="mvn -o"` works offline).

**Negative controls** (2026-12-06, in a scratch worktree, not committed): swapping two elements of `SimDataBlock`'s
`writeObject` array (and the matching `inflate`) left the UID and field list alone, so the core tier passed; the
forward test failed (and so did the reverse check, run on the same change). Putting function columns before data
columns in `RowColumnResultSet.getColumnDescriptions()` failed the forward and current-writer tests; dropping the
`flatten()` of a function column's expression on the server failed the current-writer test only (the old bytes still
read the same). Writing `0` instead of `NaN` for a function column that divides by zero passed everything until the
`ODESimData-domain-errors` case was added; the gate only sees the paths its cases exercise. A new `ExportEnums.TimeMode`
constant used in the export cases, and a new `TimeSeriesJobResults` subclass, each failed the reverse check against the
baseline jars.

**Not covered:** `ODESimData.hdf5FileBytes` (the multi-trial statistics file, written by the solver and passed through
as opaque bytes, so its format is the solver's); classes with no case (the rest of the closure has only the core tier);
and paths a case does not exercise, as the `NaN` control showed. Add a case to cover more.

### Regenerating the samples

A committed fixture is **never** rewritten to make a test pass: it records what the baseline wrote. So:

- **A new case**: add it to `RpcWireSamples` (never edit an existing one) and run

  ```bash
  mvn test -pl vcell-server -am -Dgroups=Fast -Dtest=RpcWireSamplesTest \
      -Dsurefire.failIfNoSpecifiedTests=false -Drpc.wire.update=true
  ```

  which writes only the new case's fixture (with this checkout's commit in the manifest) and drops the fixtures of cases
  that were removed. Write new cases on a commit whose wire code is still the baseline's, if you can.
- **A deliberate change in what the current code writes**: classify it as above, then run the same command. It leaves
  the baseline `.ser` and `.txt` alone and records what the current writer's bytes read as in
  `<Class>-<case>.current.txt` ("accepted drift"), which the current-writer test and the reverse check then expect.
  Commit the file with the change and name its category in the PR; a forced-update change still fails the reverse check,
  as it should, until the baseline moves.
- **Moving the baseline** (at the release; next section) is the only time every fixture is rewritten.

### Moving the baseline at a release

The baseline is **one value**, the git ref in `vcell-server/src/test/resources/rpc-wire/baseline-ref`. Until the
2027-01-05 master-line release is cut it is `master`, and the fixtures were written by master `ccba6ec943`. When the
release is tagged:

1. Set `baseline-ref` to the release tag.
2. Rewrite the fixtures with the tag's code:

   ```bash
   git worktree add ../vcell-baseline <tag>
   cd ../vcell-baseline
   mvn test -pl vcell-server -am -Dgroups=Fast -Dtest=RpcWireSamplesTest \
       -Dsurefire.failIfNoSpecifiedTests=false -Drpc.wire.rebaseline=true
   ```

   then copy `vcell-server/src/test/resources/rpc-wire/samples/` from that worktree over master's (this also removes the
   `.current.txt` files: the drift they recorded is part of the new baseline). Every manifest row now names the tag's
   commit.
3. On master, run the Fast tests: if master's writer has changed since the tag, the current-writer test says so, and
   cases added on master after the tag have no fixture; `-Drpc.wire.update=true` records the drift and writes those.

4. Commit `baseline-ref` and the samples together. The next `rpc-wire-reverse` run builds the tag's jars.

This step is in [`RELEASING.md`](RELEASING.md), in the checklist before the first prod release from the master line.

## Accepted changes


| Date | Change | Category |
|---|---|---|
| 2026-12-06 | Baseline: 186 classes pinned to their computed UIDs (wire unchanged). | — |
| 2026-12-06 | `DerivativeNode.symbolTableEntryVariable` made `transient` (a symbol-table binding, like `ASTIdNode`'s; only `Expression.derivative()` builds a `DerivativeNode`). The field leaves the stream; compatible both ways, because a missing field reads as `null` and an extra one is discarded. | safe |
| 2026-12-09 | `getSimpleJobStatus` (sched, `SimulationDispatcher$SimulationServiceImpl`) added to the live scope: the desktop's jobs dialog still sends it for queries `/api/v2` cannot answer. 44 classes join the closure; the 34 unpinned ones are pinned to the values they computed on `ddcc4f9097` (the parent of #2451), recorded in `pre-pin-uids.tsv`. For 32 of them that is their computed value on master (wire unchanged). | — |
| 2026-12-09 | `RunningStateInfo` pinned back to `2536080454675987159`, its UID before #2451 (8.3.7.14) added `estimatedDurationSec` and changed it to `-3354170003316373417`; desktops 8.2.0.09 to 8.3.7.13 failed with `InvalidClassException` on any job list with a running job. (Earlier desktops, 8.1 included, cannot read any job list from master anyway: `SimulationMessage`, in every job status, has computed `-3133774116261079272` since 8.2.0.09 and `1541401245614464902` before; it is pinned at the master value, as `SimulationStatus` was, and 8.1 desktops are refused at the cutover.) The added field is compatible both ways under the old UID (an old reader skips it, a new reader of old bytes gets `null`). Desktops 8.3.7.14 to 8.3.9.01 (dev and stage only) have the other value and fail on such a list until they update. | — (a UID change, but before the 2027-01-05 baseline is cut; restores the earlier wire) |
| 2026-12-09 | `RefinementRoi` pinned back to `3024107315149238791`, its UID before #2496 (8.3.7.19) added the package-private `getLegacyTagsGrow()` and changed it to `-5602542149167683192`; its serialized fields did not change. It reaches the wire in the `ChomboSolverSpec` of a Chombo job's task description. Desktops 8.3.7.19 to 8.3.9.01 (dev and stage only) have the other value. | — (a UID change, but before the 2027-01-05 baseline is cut; restores the earlier wire) |
| 2026-12-10 | The testing-framework calls (`doTestSuiteOP`, `getSimulationXML`, `getTestSuite`, `getTestSuiteInfos`) leave the live scope: the desktop's testing-framework UI is removed (plan D-21). 44 classes leave the closure; none enters; no remaining class changes. | classes leaving only (safe) |
| 2026-12-10 | `getSimpleJobStatus` leaves the live scope (plan §5.1.1, G12): the jobs dialog's queries go over `/api/v2` #7, and a query #7 cannot answer (or one without a signed-in user) is refused locally. 44 classes leave the closure; their `serialVersionUID` pins stay in the classes; no remaining class changes. | classes leaving only (safe) |
