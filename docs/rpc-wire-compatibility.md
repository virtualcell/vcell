# RPC wire compatibility

_Approved 2026-12-06 (lead architect). Core tier, enforced by `RpcWireCompatibilityTest` (vcell-server, Fast group)._

## Why

The desktop still makes some calls over the legacy RPC path: Java-serialized objects posted to vcell-api, which
forwards them to the data and database services. Both sides deserialize with their own copy of the classes. A server
release that changes one of those classes in an incompatible way breaks every deployed desktop until it is updated.

This policy lets server releases go to prod **without forcing a desktop update**, for as long as that RPC is in use.
The baseline is the master-line release cut for the prod cutover on **2027-01-05**: desktops from that release on must
keep working against every later server, unless a release deliberately forces an update.

It is interim. It ends when the remaining RPC paths move to thin `/api/v2` endpoints (plan Phase 6,
[`api-v0-to-v1-migration-plan.md`](api-v0-to-v1-migration-plan.md)), which have a reviewed OpenAPI contract instead.

## What is on the wire

The **live** scope: the RPC methods a current desktop still calls (simulation results, export, the field viewer,
`getSpecialUsers`), plus the shelved reaction-database and testing-framework calls, which stay live until those
features are hidden. The list, and the class closure that follows from it, are in
`vcell-server/src/test/java/cbit/vcell/message/rpcwire/RpcWireConfig.java`. At the baseline the closure has 248
classes: 195 VCell classes with a stream descriptor, 23 enums, 5 interfaces, 21 JDK classes and 4 classes that are
not serializable. All 195 declare `serialVersionUID`; 184 of them were pinned for this baseline to the value they
already computed, so the wire did not change. (Two exceptions outside the closure, `DataAccessException` and
`ServerRejectedSaveException`, were pinned the same way, making 186 pins.)

Older desktops (8.1 and earlier master-line builds) call more methods (`RpcMethodAllowlist`); they are not covered.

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

## Accepted changes

| Date | Change | Category |
|---|---|---|
| 2026-12-06 | Baseline: 186 classes pinned to their computed UIDs (wire unchanged). | — |
| 2026-12-06 | `DerivativeNode.symbolTableEntryVariable` made `transient` (a symbol-table binding, like `ASTIdNode`'s; only `Expression.derivative()` builds a `DerivativeNode`). The field leaves the stream; compatible both ways, because a missing field reads as `null` and an extra one is discarded. | safe |
