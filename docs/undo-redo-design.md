# Undo / Redo, Recovery Versions and Named Versions — Design

Status: **draft, planning** (2026-12-07; open questions resolved and Phase 0 measured 2026-12-08). Branch: `undo-redo-stack`.
Scope: `vcell-client` desktop Swing UI, BioModel and MathModel documents; later phases touch
`vcell-core` (`ClientDocumentManager`), `vcell-server` (`DbDriver`, `ServerDocumentManager`) and the
`/api/v2` documents work.
Supersedes backlog [#210](https://github.com/virtualcell/vcell/issues/210) ("Create list of operations
for undo ability", shelved).

## 1. Goal

One history system with three layers, from short-lived to permanent:

| Layer | What it is | Where it lives | Who makes it |
|-------|-----------|----------------|--------------|
| **Undo stack** | Every finished edit since the last save; Undo / Redo walk it | Memory, per open document | Automatic, on each edit |
| **Recovery versions** | Quiet copies so nothing is lost: when the undo stack is cleared on save, periodically while editing, and for crash recovery | Local disk, `~/.vcell/recovery/` | Automatic, never asked about |
| **Official versions** | Versions the user chose to keep, with a name or comment | Server database (what "Save New Version" makes today) | The user |

Undo/Redo is bound through `ShortcutsWizard` (Cmd/Ctrl+Z, Shift+Cmd/Ctrl+Z, and Ctrl+Y off macOS) and
lives in a new **Edit** menu in each document window.

## 2. What exists today (exploration findings)

### 2.1 Edits reach the model directly
- There is **no command layer and no central edit event**. Swing code (table models' `setValueAt`,
  `ReactionCartoonTool`, `BioModelEditorModelPanel` add/delete/duplicate, `SimulationWorkspace`,
  `MathDescEditor.applyChanges`, …) calls model setters directly. About 20 distinct entry points.
- Model classes each carry their own `PropertyChangeSupport`/`VetoableChangeSupport`; propagation
  upward is partial (`BioModel.propertyChange` `BioModel.java:778`, `Model.propertyChange`
  `Model.java:3319`). Some edits fire **nothing**: diagram node moves (`ReactionCartoonTool.saveDiagram()`
  :2865 writes `NodeReference`s silently), annotations (own `AnnotationEventListener`).
- Several edits replace large pieces at once: kinetics type swap, math regeneration
  (`SimulationContext.refreshMathDescription`), geometry change (`ClientRequestManager.changeGeometry0`),
  Math VCML Apply, reaction paste, application copy.
- **Consequence:** fine-grained reversible commands (command pattern) would need an inverse for
  hundreds of setters with cascading side effects. Rejected. We use **document snapshots (memento)**.

### 2.2 Snapshot machinery already exists
- Serialize: `XmlHelper.bioModelToXML(bm, printKeys=true)` / `mathModelToXML`. Parse:
  `XmlHelper.XMLToBioModel` (+ `refreshDependencies()`). Keys and versions survive (`printKeys`),
  diagram layout survives (`Xmlproducer.java:3541`). Math is re-parsed, not regenerated.
- Swap into an open window: `DocumentWindowManager.resetDocument` (`BioModelWindowManager:426`,
  `MathModelWindowManager:304`) — used after **every save** (`FinishSave.java:40`), Revert to Saved,
  compare/merge, unit conversion. Sim status re-associates by sim key (`SimulationStatusHash`),
  data viewers by `VCSimulationIdentifier`.
- Change check: `ClientDocumentManager.isChanged` (`ClientDocumentManager.java:1787/1913`) =
  serialize + `VCMLComparator.compareEquals`. Run only on close/save/export today; no live dirty flag.
- Not in VCML (must ride alongside a snapshot): `Simulation.isDirty` (edited since last run),
  transient SimulationContext caches (`mostRecentlyCreatedMathMapping`, BNG `md5hash`/output spec),
  `MathModel.tempSmoldynWarningAcknowledged`, all UI/selection state.

### 2.3 Memory
Measured over the 327 `.vcml` files in the repo: median 53 KB raw / **4 KB gzipped**; p99 1.3 MB /
95 KB; largest 2.0 MB / 181 KB (~9× compression). 100 undo steps of the largest sample ≈ 18 MB
compressed.

**Image-based models break this.** Image pixels are written already compressed and then hex-encoded
(`Xmlproducer.java:166-180`), so gzip wins back only ~2× on them, and the image is repeated in every
application's geometry. Of the 38 samples with `<ImageData>`, the worst is 1.1 MB raw, of which
915 KB is 8 image blocks; gzipped it is still 531 KB, so 100 steps ≈ 53 MB for one modest model.
Real image-based models (large 3D stacks) are far bigger. Handling for this is §3.3; Phase 0 confirms
the scale on a real large image model.

### 2.4 Menus and shortcuts
- `DocumentWindow` builds one menu bar per window (`getDocumentWindowJMenuBar` :509); **no Edit menu**.
  Items act on the window's own `getWindowManager()`; enabling is manual (`updateConnectionStatus`).
- `ShortcutsWizard.Shortcut` has COPY, PASTE, SELECT_ALL, SAVE, SAVE_AS, CLOSE_WINDOW; menu items use
  `keyStrokeFor(Shortcut)`. Copy/paste dispatch is per panel (`WHEN_ANCESTOR_OF_FOCUSED_COMPONENT`).
- Child windows (`ChildWindowManager` `ModelessChild` etc.) are `JDialog`s with no menu bar, so a menu
  accelerator does not fire there; close-window is added per component for this reason
  (`ChildWindowManager:615`). Owner document resolves via `LWNamespace.findOwnerOfType(TopLevelWindow.class, c)`.
- Existing Ctrl+Z: `MultiPurposeTextPanel` (VCML/BNGL editors) has its own `UndoManager`, bound with a
  **hard-coded Ctrl** (`:614-615`, wrong on macOS); `OverlayEditorPanelJAI` (image/ROI editor) binds
  menu-mask+Z `WHEN_IN_FOCUSED_WINDOW` in its own window. Icons: `images/undo.gif` only, no redo.

### 2.5 Versioning (as it was before phase 4, §12)
- A "document" is the set of `Version` rows sharing a `versionBranchID`; every save makes a new row
  with a new key (sequence, so newer = larger). Full VCML is cached per version in
  `vc_biomodelxml`/`vc_mathmodelxml`; unchanged child rows are shared.
- **Save** = save new row, then `DeleteOldDocument` deletes the previous one (unless Archived/Published
  or the user cancels over sim results). **Save New Version** keeps the previous row. **Save As** starts
  a new branch. So history is kept only when the user picks Save New Version.
- `versionAnnot` holds the **model description**, not a per-version comment. There is no comment field.
- History is visible in the Model Explorer (versions under a model, Compare Previous/Latest/Another
  Edition, Open, Delete). The document window has only Revert to Saved and Compare with Saved.
- No autosave, no crash recovery, no local document store. Guests cannot save to the DB at all (only
  Export / Save to File).
- `/api/v2` Phase 6b (designed, not built): `GET/POST /api/v2/biomodels/{id}/versions`, `409` on a stale
  base (`docs/api-v2-documents-design.md:137-160, 236-260`).

## 3. Layer 1 — the undo stack

### 3.1 Model
New package `org.vcell.client.undo` (vcell-client), document-agnostic and testable headless:

- `DocumentHistory` — one per open document window, owned by its `DocumentWindowManager`.
  Holds `List<HistoryState>` and a cursor. `record(label)`, `undo()`, `redo()`, `canUndo/canRedo`,
  `undoLabel/redoLabel`, `clear()`, and a listener for menu enabling.
- `HistoryState` — gzipped VCML bytes + `SidecarState` (sim `isDirty` flags keyed by sim name within
  its owner, selected tree path, active tab) + label + timestamp.
- `DocumentSnapshotter` — per document type: `capture(doc) → String`, `restore(String) → doc`
  (wraps `XmlHelper` + `refreshDependencies`).

### 3.2 Recording: automatic, with optional labels
There is no edit hub, so steps are recorded **after each finished gesture**:

1. `DocumentEditor` already installs a global `AWTEventListener` for its window (`DocumentEditor.java:439-499`,
   drives `IssueManager.setDirty`). Reuse that hook: on mouse release, key release, focus change and
   table edit stop, schedule a **settle check** (short debounce, ~250 ms idle).
2. The settle check serializes the document **on the EDT** (the model is not thread-safe), and pushes a
   state only if the VCML differs from the stack top (`String.equals`; no-op gestures cost one serialize).
3. Each step is named by comparing its VCML with the step before (`VcmlEditDescriber`, Phase 2, §10):
   "Add Species s0", "Rename s0 to ATP", "Edit Reaction r0", "Move in Diagram". An edit site may still
   call `labelNextStep(...)` first to override that name. A step it cannot name reads plain "Undo".
4. A JTable cell that is still being edited, or a text field with uncommitted text, is not recorded
   until it commits — matching what the model actually holds.
5. Recording is suspended while a restore, save, open or Revert is running.

Child dialogs that edit a copy (e.g. the Simulation editor works on a clone until OK) are not tracked
while open: the copy keeps changes isolated, and the step is recorded when the dialog's OK writes them
back. Cancel records nothing (decided).

Background changes the user did not trigger directly, such as math regeneration, are part of the
state and undo with the step they fold into (decided).

Diagram drags are recorded as their own step (decided): `saveDiagram()` writes positions on mouse
release, so the settle check sees them. Background changes (math generation from a task) fold into the
next recorded step.

**Per-gesture cost (Phase 0, §8):** serializing is cheap — ≤ 13 ms on the largest ordinary model,
≤ ~125 ms on an 85 MB image-heavy one. Gzip is the expensive part, so the capture splits in two:
serialize on the EDT (consistent model), then lift image payloads and gzip on a background thread
(the captured string is immutable). If a pre-filter is ever needed: skip the serialize when no
`PropertyChangeEvent` was heard on the document tree since the last check.

### 3.3 Memory bounds

Base rules for every document:
- States are gzipped (~9× for ordinary VCML). Per-document cap on count (default 100) and a **global
  byte cap** across all open documents (default 64 MB). When over, the oldest states are dropped —
  and written as a recovery version first (§4), so nothing silently vanishes.

Image-based models (§2.3) need more. Edits almost never touch the image itself, so the strategy is to
**store each image once, not once per step and once per application**. Phase 0 (§8) chose **option 1,
required for every document**, with 3 and 4 as backstops; option 2 is not needed:

1. **Image pool (content-addressed).** After serializing, lift each `<ImageData>` payload out of the
   VCML, store it once in a per-document pool keyed by a hash of its bytes, and leave a short
   placeholder in the state. Restore puts the payloads back before parsing. Identical images across
   applications and across steps cost one copy; a state shrinks to the non-image part. Pool entries
   are reference-counted and freed when no state uses them. Safe even if an image does change: the
   new bytes get a new hash. Pool entries are stored hex-decoded (binary, half the size); they are
   already compressed, so they are not gzipped again.
2. **Skip pixels at serialize time.** A snapshot-only `Xmlproducer` mode writes a reference to the
   `VCImage` (hash or identity) instead of the pixels, and restore re-attaches the same in-memory
   image object. *Not needed:* Phase 0 found hex-encoding cheap (serialize ≤ ~125 ms even at 85 MB);
   the cost was gzip, which option 1 removes.
3. **Spill to disk.** Keep only the most recent states in memory; older states (and large pool
   entries) move to a temp file per document, read back on undo. Bounds memory regardless of size,
   at the cost of slower deep undo.
4. **Degrade gracefully.** If one state still exceeds a threshold (e.g. 8 MB after 1–3), lower that
   document's depth and say so once ("Undo history for this model is limited because of its size").

Optional later: store non-image states as text deltas against the previous state.

### 3.4 Restoring
New `DocumentWindowManager.restoreHistoryState(doc, sidecar)`, a lighter sibling of `resetDocument`:
- Swaps the document in (same `setBioModel`/`setMathModel` path), **without** `closeAllChildWindows`:
  sim data viewers re-point by `VCSimulationIdentifier` (logic exists, `BioModelWindowManager:245-273`);
  child windows whose objects no longer exist are closed.
- Re-applies sidecar: `Simulation.isDirty`, tree selection **by path/name** (today `restoreTreeSelection`
  matches by object identity, `DocumentEditorTreeModel.java:268`), active tab.
- Clears `SelectionManager` stale selection.
- Restore costs about a document open (parse + `refreshDependencies`): ≤ 0.3 s for ordinary models,
  1.6–4.8 s for the synthetic large-image models (§8). Run it under the usual `ClientTaskDispatcher`
  progress. Later optimisation if real image models restore slowly: reuse the current `Geometry`
  object when its VCML is unchanged between the two states, skipping image decode and region work.

**Which child windows survive a restore** (from the 28 `addChildWindow` call sites). `resetDocument`
already re-points result windows (`updateApplicationHash(true)` → `updateSimulationDataViewers`,
`BioModelWindowManager.java:198-273`; `checkValidSimulationDataViewerFrames` for MathModel), then
closes everything anyway. The restore variant replaces `closeAllChildWindows()` with a policy:

| Keep (re-pointed or not model-bound) | Close (hold objects from the replaced model) |
|---|---|
| Simulation result windows (`SimulationWindow` context) — re-pointed by sim identifier | Detached model diagram (`BioModelEditorModelPanel:1997`) |
| Plots / kymographs / time plots opened from a data viewer (`PDEDataViewer`, `ODEDataViewer`) — they hold data, not model objects | MIRIAM annotation viewer (`BioModelWindowManager:637`), Pathway Tools (`BioModelEditor:460`), Model Unit System (`BioModelParametersPanel:581`) |
| Preferences (`TopLevelWindowManager:137`), compare/diff result (`BioModelEditorApplicationsPanel:316`) | Network constraints editor (`NetworkConstraintsPanel:565`), Add Link (`MolecularStructuresPanel:983`), Create Reaction wizard (`ReactionCartoonTool:3090`), Apply-constraints dialog (`ReturnBNGOutput:116`) |

Implement as an explicit allowlist of surviving context types (default: close), so a new child window
type is safe until someone decides it can stay. The "close" list could later re-bind instead (the
diagram and MIRIAM viewer are the ones users will notice).

### 3.5 When the stack is cleared
On Save / Save New Version / Save As (keys and versions change; a pre-save state would restore stale
keys — `FinishSave` replaces the instance), Revert to Saved, compare-merge, unit conversion, and
reopen. Before clearing, the stack's last state is kept as a recovery version (§4) — decided.

### 3.6 Shortcuts and menus
- `ShortcutsWizard.Shortcut`: add `UNDO(VK_Z)`, `REDO(VK_Z, SHIFT)`; plus a non-macOS alternate
  `REDO_ALT(VK_Y)` (Ctrl+Y) — the enum gains an "alternate stroke" or a platform filter.
- New **Edit** menu in `DocumentWindow` (between File and Account): Undo *label*, Redo *label*;
  enabled from `DocumentHistory` listener. Copy/Paste/Select All could join later.
- Child windows: `ShortcutsWizard.addUndoRedoShortcuts(JComponent)` alongside
  `addCloseWindowShortcut` in `ChildWindowManager:615`, resolving the owning document through
  `LWNamespace.findOwnerOfType`.
- **Focus priority:** a focused text component with its own undo (MultiPurposeTextPanel, any future
  text undo) handles the key first; JTable in edit mode cancels/commits first. Fix
  `MultiPurposeTextPanel` to use the menu mask, not hard-coded Ctrl.
- Help: document Undo/Redo and the Edit menu in `vcell-client/UserDocumentation/`.

## 4. Layer 2 — recovery versions (local disk)

_The plan. As built, it differs in places, the folder layout and *Restore into this window* among them: §11._

- Location: `~/.vcell/recovery/<biomodel|mathmodel>/<branchId or unsaved-uuid>/<timestamp>.vcml.gz`,
  plus `index.json` (document name, version key it was based on, label, reason). Next to `simdata`,
  `logs`, `download` (`ResourceUtil`). Works for guests and offline.
- Written: when the undo stack is cleared (§3.5), when states fall off the byte cap (§3.3), every N
  minutes while the document has unsaved edits (crash recovery), and on close-without-saving (so
  "Don't Save" is recoverable).
- Retention (first guess, tune later): per document keep the last **20** recovery versions and none
  older than **30 days**; total store capped at **500 MB**, oldest documents pruned first. Image pools
  (§3.3) are shared by a document's recovery versions. Pruned on startup and after each write.
- Autosave interval for crash recovery: every **5 minutes** while the document has unsaved edits,
  only if it changed since the last recovery version.
- Recovery versions appear in the document's **Version History** alongside Official versions (decided),
  marked as automatic, and can be opened, compared, or restored into the window (restoring records an
  undo step, so it can itself be undone).
- Crash recovery: on startup, a recovery version newer than any save of its document whose window was
  not closed cleanly → offer "Recover unsaved changes to *Model X*?".
- Not on the server: it would add a row to the branch on every autosave, make the user's next real save
  look stale against the planned `409`, and the DB has no retention or quota.

## 5. Layer 3 — Official versions (server) — "a little love"

- **Per-version comment.** Today the "annotation" is the model description. Add a real comment
  (new column on the version row, or a separate table), entered on Save New Version.
- **Save semantics: unchanged for now (decided).** Save keeps replacing the previous server version;
  the state before the save is kept as a local recovery version. Save New Version stays as is until
  this phase adds a name/comment. Changing what Save keeps can come later if wanted.
- **History in the document window.** A "Version History…" view listing Official versions (server) and
  recovery versions (local) for this document: Open, Compare with current, Restore into this window.
- ~~**Waits for `/api/v2` completion (decided).**~~ Superseded 2026-12-17: names go through today's v1
  save, stored in `vc_softwareversion.givenName` ([#2542](https://github.com/virtualcell/vcell/pull/2542)),
  and move to `/api/v2` under [#2541](https://github.com/virtualcell/vcell/issues/2541). The build plan
  is §12.
- Until then, Phase 3 ships a Version History view that lists recovery versions (local) and today's
  server versions as the Model Explorer already reads them; Phase 4 adds comments and server-side changes.

## 6. Phases

| Phase | Content | Done when |
|-------|---------|-----------|
| **0 — spike** ✅ | Time `bioModelToXML` and restore on the largest test models and on large image-based models; measure state size with and without the image pool (§3.3 option 1); work out which child windows survive a restore | Done 2026-12-08 (§8): **go**; image pool required; child-window policy in §3.4 |
| **1 — undo core** ✅ | `org.vcell.client.undo` (+ unit tests), recording hook, restore path, clear rules, ShortcutsWizard UNDO/REDO, Edit menu, child-window bindings, MultiPurposeTextPanel mask fix, help page | Built 2026-12-08; checked in the running client for BioModel species add/undo/redo (§9) |
| **2 — labels & polish** ✅ | Step names from a VCML diff (`VcmlEditDescriber`) instead of labels at each edit site; focus-order audit (`bridge.sh focusorder`); no redo icon (no toolbar buttons were added) | Built 2026-12-08; menu reads "Undo Add Reaction r0", "Undo Rename s0 to ATP" in the running client (§10) |
| **3 — recovery versions** ✅ | Local store, retention, crash-recovery prompt, spill from byte cap, Version History view (recovery + existing server versions) | Built 2026-12-08; `kill -9` mid-edit offered recovery on restart; Version History lists, opens and compares (§11) |
| **4 — Official and Backup versions** (after #2542) | §12: names on save, rename, the results and stale-base prompts, thinning instead of deleting, Version History actions | Users name, rename and list versions; saving from an old version asks what Latest should be; Save no longer deletes |

## 7. Decisions

Resolved 2026-12-08:

1. **Plain Save** keeps deleting the previous server version for now; a local recovery version keeps
   the pre-save state. Revisit later if wanted.
2. **Recovery versions appear in Version History.** Retention defaults are first guesses (§4).
3. **Official versions (Phase 4) wait for `/api/v2` completion.**
4. **Undo crosses math regeneration** — it is part of the state.
5. **Child dialogs editing a copy** are not tracked until OK (one step) or Cancel (nothing).

Resolved by Phase 0 (§8):

6. **Per-gesture capture is fast enough** — go with automatic recording.
7. **Image pool (§3.3 option 1) is required for every document**; skip-pixels (option 2) is dropped.

Still open:

- Confirm restore time on a **real** large image-based model (the synthetic ones regenerate their
  regions on load, so they are a worst case — saved models store regions in VCML).

## 8. Phase 0 results (2026-12-08)

Harness: two standalone classes run against `vcell-core/target/classes` (JDK 17, Apple Silicon),
kept out of the repo. Times are medians of warm runs; "restore" is `XmlHelper.XMLToBioModel`.

**Ordinary models** (15 largest + all 38 with images, of the 327 repo `.vcml` files):

| Model | Raw | Gzip | Serialize | Gzip time | Restore |
|---|---|---|---|---|---|
| Median sample | 53 KB | 4 KB | ~1 ms | ~0.5 ms | ~30 ms |
| Largest (`biomodel_98150237`) | 2.2 MB | 137 KB | 13 ms | 14 ms | 322 ms |
| Worst image sample (`biomodel_26455186`, 8 image blocks) | 1.1 MB | 524 KB | 3 ms | 22 ms | 132 ms |
| … same, with image pool | — | **11 KB/step** + 148 KB once | | 1 ms | |

**Synthetic large images** (every image in `biomodel_26455186` replaced; same pixel values):

| Image (per application) | Voxels | VCML raw | Gzip / step (no pool) | Serialize | Gzip time | Pool: per step / once | Restore |
|---|---|---|---|---|---|---|---|
| 512×512×128, segmented blobs | 33.5 M | 1.8 MB | 0.3 MB | 7 ms | 25 ms | 10.5 KB / 0.1 MB | 1.6 s |
| 1024×1024×128, segmented blobs | 134 M | 4.8 MB | 1.0 MB | 12 ms | 62 ms | 10.5 KB / 0.3 MB | 4.4 s |
| 256×256×64, random labels | 4.2 M | 10.9 MB | 6.1 MB | 22 ms | 250 ms | 10.5 KB / 0.7 MB | (not run)¹ |
| 512×512×128, random labels | 33.5 M | 85.6 MB | **48.6 MB** | 125 ms | **1.9 s** | 10.5 KB / 5.3 MB | (not run)¹ |

¹ Random-label images make millions of one-voxel regions; region generation on load ran out of an
8 GB heap. Not a realistic model, so only capture was measured.

**What it means**
- The warning holds: without the pool, a noisy/large image model costs ~49 MB and ~2 s of gzip per
  step — unusable. With the pool, every model measured costs ~10 KB per step plus its images once.
- Serialization is never the problem (≤ 125 ms worst case); gzip is, and the pool removes it.
- Restore is the remaining cost on image models (seconds, worst case): show progress, and consider
  reusing an unchanged `Geometry` on restore if real models confirm it (§3.4).
- An earlier run with uncompressed `VCImage`s took 0.4–30 s per serialize, because those recompress
  their pixels on every `getPixelsCompressed()` call. Loaded models hold compressed images, so this
  does not apply — but a snapshot must never be taken while an image is held uncompressed (e.g.
  mid-edit in the image/ROI editor); worth an assertion in Phase 1.

## 9. Phase 1 status (2026-12-08)

Built: the `org.vcell.client.undo` package (`DocumentHistory`, `HistoryState`, `ImagePool`,
`HistoryBudget`, `HistoryRecorder`, `SidecarState`, `SimulationDirtyFlags`) with unit tests;
`DocumentWindowManager` history plumbing and `dispatchHistoryRestore`; BioModel and MathModel hosts
with the child-window keep list (§3.4); the Edit menu (`UndoRedoActions`); shortcuts in child
windows; `MultiPurposeTextPanel` on the platform keys; the *Edit* help page.

Checked in the running client (debug bridge, new BioModel): the Edit menu starts disabled with
Cmd+Z / Shift+Cmd+Z shown; adding a species enables Undo; **Edit > Undo** removes it and enables
Redo; **Edit > Redo** brings it back; the Species tab stays selected across a restore; Cmd+Z works;
client settings unchanged.

Open:
- **Shift+Cmd+Z needs a real-keyboard check.** Sent as synthetic events (the bridge's `/key`) to
  components inside the Physiology table tabs, Redo's accelerator did not fire, while the same
  stroke sent to the window, and Cmd+Z sent anywhere, did. No binding for it was found in those
  components or the look and feels; it may be an artifact of synthetic dispatch.
- MathModel undo is built the same way but not yet exercised in the client.
- Changes the client makes on its own just after opening (background work finishing after the
  history starts) fold into the user's first step; consider restarting the history once open-time
  tasks finish.
- ~~Not yet run: the new unit tests~~ (passed); the Fast suite has not been run.

## 10. Phase 2 status (2026-12-08)

**Names come from the VCML, not from edit sites.** VCell's edit sites are scattered (tables, diagram
tools, property panels, dialogs) and its model events are patchy: reaction renames, simulation edits
and diagram moves are not relayed. Every step, though, already holds the VCML before and after it, so
`VcmlEditDescriber` compares the two:

1. **Adds, deletes, renames** of named elements: for each kind, outermost first (Application,
   Simulation, Compartment, Membrane, Reaction, Flux Reaction, Reaction Rule, Molecule, Observable,
   Species, global Parameter), compare the element names. One gone and one new of a kind is a rename;
   only new ones an add ("Add 2 Species" for several); only gone ones a delete. The outermost kind
   wins, so deleting a compartment reads "Delete Compartment c1" rather than naming its species.
2. **Changes** to an element that kept its name: innermost first (Simulation, global Parameter,
   reactions, Species, Observable, Molecule, structures, Geometry, Application), so a kinetics edit
   reads "Edit Reaction r0" even though every application's generated math changed with it.
   Diagram layout is left out of this comparison.
3. **Only the diagram differs**: "Move in Diagram".
4. Otherwise no name, and the menu reads "Undo".

MathModel documents name simulations, the geometry and "Edit Math". Image pixels are replaced by a
hash before comparing, so a large image is read once per step, not once per kind. `labelNextStep`
still overrides the name; nothing calls it yet.

Checked in the running client (new BioModel): Add Species, Add Reaction, Undo (label moves to Redo),
Rename via the Species table, Undo and Redo of the rename (table and both labels follow).

Focus order of the BioModel window: 9 stops, 5 issues, all from earlier code: the split panes' four
arrow buttons are unreachable, and Tab goes from *Database Explorer* back up to the model tabs.

Open:
- Edits that reach the model with no mouse or key release (the bridge's `setcell`, timers) are
  recorded only at the next gesture or Undo, so the menu's name lags until then.
- Adds and deletes of one kind in one step (a paste that replaces) have no name.

## 11. Phase 3 status (2026-12-08)

**Store** (`org.vcell.client.undo.RecoveryStore`): `~/.vcell/recovery/<key>/` per document, where the
key is `<biomodel|mathmodel>-branch-<versionBranchID>` once saved, else `-new-<uuid>` of its window.
Each holds `index.json` (its versions, and the windows that have the document open: a window id, with
the pid and process start time of their VCell; each version names the window that wrote it), `versions/<id>.vcml.gz` (VCML with image pixels lifted out) and `images/<sha256>.bin` (shared by
the document's versions, written once). Files are written beside their place, forced to disk and moved in, so
a crash or a power cut mid-write leaves no half file. Indexes are changed under a file lock, since two
VCells can run at once; one that can't be parsed is put aside as `index.json.damaged`. Retention as §4 (20 per document, 30 days, 500 MB, least recently
written documents first); a document open in a running VCell keeps at least one version, and work still
to be offered after a crash is kept until it is opened or discarded. All writes
run on one background thread, which a shutdown hook lets finish (VCell quits with `System.exit` right
after closing its windows); nothing is shown on failure.

**When a version is written** (`DocumentWindowManager`):

| Reason | When | Content |
|--------|------|---------|
| Saved | `FinishSave` → `resetToSaved`, and the save made on closing a window (`noteSavedOnClose`) | the saved document, with its new keys |
| Before replacing | any other `resetDocument` (Revert, unit conversion, merge), if edited | the edits being replaced |
| Autosaved | every 5 minutes (`-Dvcell.recoveryIntervalSeconds` for testing) while edited and changed since the last version | the document as last recorded |
| Older than Undo reaches | an undo step falls off the history, at most once per interval | that step |
| Closed without saving | the window closes with edits since the last save, and was not saved on closing | the document |

A key that changes on first save moves the open mark to the new key; versions before it stay under
the old key.

**Crash recovery**: at startup a background check finds windows of a VCell no longer running that never
closed, and whose newest version is Autosaved (or, with nothing newer in content, Older than Undo
reaches). `RecoveryPrompt` offers them (Open / Not Now / Discard); Open restores the document as written
(keys kept, so Save carries on with it). The new window takes over the crashed one's id, which is what
ends the offer: a model that fails to open, and one left unticked, are offered again. Two windows on
versions of one model each have their own mark. Startup also prunes.

**Version History** (File menu, `VersionHistoryDialog`): recovery versions plus the database versions
sharing the document's version branch (from the cached document infos), newest first. **Open** opens
a saved version as usual and a recovery version as an unsaved copy (the model and all its parts lose
their keys, `clearAllVersions`), since its saved version may have been replaced and its parts deleted; **Compare with Current** uses the usual Compare Models dialog.
*Restore into this window* was left out: an older version's keys may name database rows a later save
deleted, so restoring it in place could make the next Save point at them.

Checked in the running client: autosave written with the last edit's name; `kill -9`, restart → the
prompt (4 stops, 0 issues) → Open restored both species in a new window, same recovery key, re-marked
open; Version History listed both autosaves (4 stops, 0 issues); Compare with Current showed the
difference; Open made a copy; quitting with **No** to saving wrote *Closed without saving* for the
edited window, nothing for the unedited copy, and cleared both marks. Client settings restored.

Checked on vcell-dev (signed in, test model `UndoRecoveryCheck_2026-12-08`): Save As wrote *Saved*
under the new `branch-` key and moved the open mark off the `new-` key; Save New Version wrote a
second *Saved*; Revert wrote *Before replacing* holding the discarded species; Version History listed
both database versions (the one in the window marked as the current one) beside the recovery versions, and
Compare and Open worked on a database version. MathModel windows: an applied math edit reads
**Undo Edit Math** (after a fix: a new math model's `<MathDescription>` has no `Name` until applied,
so kinds without identity are now matched by position), Undo and Redo work, autosave and *Closed
without saving* are written, and a window undone back to blank writes nothing. MathModel window focus
order: 7 stops, 8 issues, all in the existing editor (unreachable view radio button and split-pane
arrows; unnamed VCML text pane and search field). Since resolved: the VCML text and its search field
have names, and the focus audit now counts keys Swing gives besides Tab (a button group's arrows, a
tool bar's arrows, F8 for split-pane arrows) and column order; every Physiology tab of a BioModel
window and both views of a MathModel window audit at 0 issues.

Open:
- ~~Database version times 5 hours early~~ (fixed): after a save, `ClientDocumentManager` read the
  returned VCML's version date (the server's New York wall time) as UTC; it now reads it as
  `America/New_York`, the zone every VCell server pod runs in. Checked on vcell-dev: a just-saved
  version shows the save's time; test models deleted afterwards.
- Edits after the last autosave (up to 5 minutes) are lost in a crash.
- A never-saved document's versions are reachable only from the window that wrote them, or from the
  crash prompt; once that window closes cleanly they wait out retention unseen.
- Restoring a recovery version into its own window (see above), and *Not Now* asking again only at
  the next start.

## 12. Phase 4: Official and Backup versions (planned 2026-12-17; built 2026-12-21 except E)

**Built on `version-history-recovery` (#2628) after [#2542](https://github.com/virtualcell/vcell/pull/2542) merged**
(the `vc_softwareversion.givenName` column, applied on prod 2026-12-18 as `nvarchar2(255)`). Steps A-D, F, H and
part of G are built; E (thinning) is its own PR. What was built, and where it differs from the plan: §12.4.

### 12.1 The model

- **A version is Official when it has a name, and a Backup when it has none** (called "named" and "record" versions
  until 2026-12-22; the words changed, not the rule). The name lives in
  `vc_softwareversion.givenName` and can change after the save: renamed, or removed (the version becomes a Backup
  version). The desktop chooses the name it suggests for a new version. Names are Unicode (`nvarchar2` on Oracle),
  always bound, never escaped: up to 255 UTF-16 units, which is Java's `String.length()`.
- **Versions saved before names are Official to the user** (decided 2026-12-23). Internally there are three kinds
  (`VersionKind`): Official (named), Backup (unnamed) and *classic* (unnamed, but saved before versions could have names).
  A classic version is Official everywhere in the desktop: its kind in Version History, the caret's menu, the order in the
  Model Explorer, the rename button's text, and the save prompts, which never ask for a name to keep it. "Classic" is never
  shown. The desktop tells one by the server's VCell version recorded at the save (before 8.4, or none), not by the key
  cutoff below, which is not known until the release.
- **Versions saved before names are kept, by key** (decided 2026-12-18, instead of filling generated names): a
  version whose key is below the first key the release with names issues is never pruned, and shows no name (Version
  History shows its date, styled as not chosen). The cutoff is one number, recorded at that release.
- **A save never changes a stored version.** Every save inserts a new version row with a new key
  (`DbDriver.updateVersionable`); what users saw as overwriting was the client deleting the previous version after a
  plain Save (`DeleteOldDocument`). What can change about a version is its name, its access and curation, and whether
  it exists, and the desktop does each only through an explicit action.
- **Latest is the newest version on a model's branch** (`versionBranchID`), by key, named or not, among the versions
  the viewer may see. Nothing stores it; the welcome window's lists, Recent Models and the Model Explorer already
  compute it (by date: change them to key, as `/api/v2` does). The key, from the one `newSeq` sequence, only rises
  (prod is single-instance 19c SE2); the date is the saving pod's `new Date()` as New York wall time to the second,
  so it ties within a second (the stale-base dialog's option 3 saves twice back to back), repeats in November's
  1:00–2:00, and follows each pod's clock. Order versions by key everywhere, Version History included; show the date. An Official version that is the newest *is* Latest; saving
  on top of it makes a new Latest and leaves the Official version as it was.
- **Branches later.** A version saved "as its own model" is a Save As today (a new branch). `versionPRef`, unused for
  BioModels and MathModels, can record where such a branch came from when branches are revived; out of scope here.

### 12.2 Steps

**A. Server: write, read and rename names** (vcell-server, vcell-rest)
- v1 save (`saveBioModel`, `saveMathModel` and their Save As forms): an optional `givenName`, threaded through
  `ServerDocumentManager` and `DBTopLevel` to `DbDriver.insertSoftwareVersion`
  (bound with `SoftwareVersionTable.bindGivenName`). Refuse a name over 255 UTF-16 units (`400`); blank is no name.
- Read: the info queries already `LEFT OUTER JOIN` `vc_softwareversion`; add `givenName` to `BioModelInfo` and
  `MathModelInfo` and the v1 DTOs. Adding a field is safe on the RPC wire (`docs/rpc-wire-compatibility.md`, "Safe
  without a forced update"); accept it in `RpcWireCompatibilityTest` per that policy.
- Rename (name, rename, remove a name): `SoftwareVersionTable.getSQLGivenNameUpdate`, bound the same way. Owner only; refused on Published
  and Archived versions; a version with no `vc_softwareversion` row (saved before 2005) can't be named. **Decide
  first:** a new `/api/v2` operation designed to [`docs/api-style-guide.md`](api-style-guide.md) (preferred: it is a
  new capability, and transitional operations must not be extended), or a v1 stopgap tracked by #2541.
- Tests: the save and rename paths against PostgreSQL (`@QuarkusTest`), Oracle through the existing Oracle_IT test.

**B. Desktop: names on save**
- **Save New Version** asks for a name (an `LWDialog`): pre-filled with the client's suggestion, selected and
  focused; capped at 255 characters (`String.length()`) as typed. Clearing it saves a Backup version.
- **Save As** asks for the version name beside the model name.
- **Plain Save** saves a Backup version and **no longer deletes the previous version**; thinning (E) takes its place.

**C. Desktop: keeping old results** (replaces the "Saving the model will erase all existing simulation results"
prompt in `CheckBeforeDelete`, on Save and on Run)
- Asks whether to keep the old results as an Official version, with a name field pre-filled, selected and focused.
- **Keep** names the previous version (which holds the results); the user stays on the new one. **Discard** leaves it
  a Backup version, thinned like any other. **Cancel** as today.
- The low-precision variant keeps its explanation and gets the same choice.

**D. Desktop: saving from a version that isn't Latest** (the stale-base dialog; §12.3)

**E. Thinning instead of deleting** (replaces `DeleteOldDocument`)
- After each save, thin the branch's Backup versions by age: group neighbours closer than a window that grows with
  age (everything from the last day; one per hour for a week; one per day for a month; one per week for a year; one
  per month after) and keep the latest of each group. No maximum count.
- Never deleted: Official versions, versions saved before names (their key is below the cutoff, or a server before 8.4
  saved them: skip a version that either test calls so), Latest, Published and Archived versions, branch points,
  versions a test suite references. **Its own PR and review** (the lead architect's ask): it deletes versions on the
  shared database. A delete the server refuses is skipped and logged, not shown.
- Pure function from (versions, now) to the versions to delete, unit-tested on its own.

**F. Version History** (`VersionHistoryDialog`)
- Remove the help text. Add the search windows' filters and an Official / Backup / All filter; a Latest marker; the name
  column.
- **Rename…**, **Remove Name…** (warns that the version can then be cleaned up), **Delete…** (confirms; names what
  is lost). Each explicit, none on a double-click.
- The document window's title says what the edits are based on: "Latest", or "Latest (from 'Figure 3')" once edited.

**G. Latest in the welcome window and Model Explorer** (after F; may be its own PR): a version drop-down per model,
Latest first and the default, then Official versions newest first, then History… for Backup versions.

**H. Throughout:** help pages (Version History, Saving, the new prompts) with `HelpIds` and screenshots; a
`bridge.sh focusorder` audit of every new dialog in each of its states, 0 issues; a check on vcell-dev once the
server image with A is there.

### 12.3 The stale-base dialog (D)

**When:** a save (Save, and the save before Run) whose base version is not Latest any more: the user opened an older
version, or Latest moved since it was opened. Checked against fresh infos at save time, and again just before acting.

**Form:** an `LWDialog` titled "This isn't the latest version", naming the version the edits are based on and the
current Latest. Four radio buttons; selecting one shows its description below, and a name field or warning where it
has one. **Continue** (default button) and **Cancel** (Escape). Default selection: option 2, which loses nothing.

| Option | Description shown | Field / warning | What it does |
|---|---|---|---|
| 1. Save as a new model | Your work becomes a separate model; this model and its versions stay as they are. | — | The Save As flow (model name, version name). |
| 2. Name the previous Latest, and make this work Latest | The current Latest is kept under a name; your work becomes the new Latest. | Name for the previous Latest, pre-filled, selected, focused (shown read-only if it already has a name). | Names the previous Latest (if unnamed), then saves the work as a Backup version on top. |
| 3. Save this work as an Official version; keep the previous Latest as Latest | Your work is kept under a name; Latest stays what it was. | Name for this work. **Warning:** "The previous Latest will be refreshed to today's date." | Saves the work with the name, then saves the previous Latest's content again on top (its base set to the new Official version), so it is newest again. Unchanged parts, simulations and their results carry over; the copy gets the previous Latest's access. The original keeps its name if it had one, else becomes a Backup version (thinned; its content lives on in the copy). If the second save fails, say so: the named work is Latest until the user retries. |
| 4. Make this work Latest, setting aside the previous work | Your work becomes Latest; the versions saved after the one you started from drop out of Latest. | **Warning:** "Latest will no longer include work saved after '<ancestor>' (<date>). Those versions stay in Version History until cleanup removes them." Adds "N Official versions after it are kept." when there are any. | Saves the work as a Backup version on top; nothing is named or deleted now. Unnamed versions in between are thinned in time. |

`<ancestor>` is the newest Official version at or before the version the edits are based on, or "the version you
started from (<date>)" when there is none.

**Tests:** the option logic (which saves and renames, in what order) and the ancestor lookup as unit tests with a fake
document manager; the dialog through the debug bridge (each option's description, field and warning; keyboard:
arrows move within the radio group, Tab reaches the field, Escape cancels).

### 12.4 Status (2026-12-21)

**A. Built, decided as a new `/api/v2` operation**, not a v1 parameter: `/api/v1` gets no new endpoints and transitional
operations are not extended (style guide §0, §6.2). `GET`/`PUT /api/v2/{biomodels|mathmodels}/{id}/version-name`
(#22-#25 in [`api-v2-database-families-design.md`](api-v2-database-families-design.md) §2.10; owner only; `409
version-name-locked` for archived, published and pre-2005 versions). The v1 summaries gain a read-only `givenName`, so
the desktop's lists carry names. **Saving with a name is two calls**: the v1 save, unchanged, then the `PUT`
(`NameSavedVersion`). A name the server refuses leaves the version saved and unnamed, and the user is told.

**B. Built.** Save New Version asks first (`AskVersionName`, `VersionNameDialog`); Save As has a Version name field
beside the model's (`DocumentNameDialog`, now an `LWDialog`); names are capped as typed at 255 UTF-16 units
(`VersionNameField`). **Wherever the desktop asks for a version's name, it needs one** (decided in review,
2026-12-21): only a plain Save makes Backup versions. The explanations the prompts carried are gone; each name field
has one tooltip, "Enter the name to apply to this version of the Model." 
Suggestions are the desktop's (`VersionNames`): "Saved 21 Dec 2026, 14:05", "Results of …", "Latest until …".
Plain Save and the save before Run no longer delete: `DeleteOldDocument` is gone. **Until E lands, every Save keeps
its version**, so a model gains one Backup version per Save.

**C. Built** in `CheckBeforeDelete`: `LostResultsDialog`, "Losing Old Work": a warning that the model has changed
significantly since the simulations were run and how many simulations' results will be lost, then two radio buttons,
"1. Save the previous results as a new, specific version of this Model." (with the name field; selected at first) and
"2. Discard the previous results.", and Cancel / Confirm. It is not asked when the previous version already has a
name. Differs from the plan: **the low-precision-constants prompt is
unchanged.** Its "keep old results" already keeps the results in the new version, so it has nothing to name.

**D. Built**: `CheckLatest` before the save, `StaleBaseDialog`, `ResavePreviousLatest` after it; the logic is
`StaleBase`, the VCML step is `VcmlBase`. **The wording and order in §12.3 were replaced in review (2026-12-21)**: the dialog is
"Latest Version Conflict". The edits are the "Proposed" work and Latest the "Current" work; it says which older
version the changes are based on, which "Current" work they conflict with, and asks how to resolve it. The options,
in this order: "Save the 'Proposed' work as a brand-new Model." (1), "Save the 'Proposed' work as a special version
of the Model; don't touch the 'Current' work." (3), "Shelve a copy of the 'Current' work as its own special version,
then save the 'Proposed' work in its place." (2, still selected at first; "archive" was avoided, since Archived is a
version flag) and "Discard the 'Current'
work, and use the 'Proposed' work instead." (4); each is explained below when selected; Confirm / Cancel. What each option does is unchanged. The branch is read from the server (`getBranchVersionsFromServer`, the
user's own summaries), before asking and again before acting. If Latest moved meanwhile, the user is told and asked
again. Option 3 saves the previous Latest's VCML with the named work's top-level `<Version>`, so the server compares
it with the named work (it would refuse a save identical to its base) and reuses every part that keeps its key.
Differs from the plan:
- the shelved Latest is named after the save, not before it, so a save cancelled at Losing Old Work or refused leaves
  it as it was; if naming it then fails, the user is told and it stays a Backup version;
- "Discard" says what goes by the version the user started from, not by the newest Official version before it;
- a Latest that is archived or published is kept as it is, like an Official one, and gets no name (the server refuses one);
- the check covers a base that is archived or published too; a base that was deleted can only be saved as a new model,
  since the server refuses to save on top of it;
- the previous Latest is not saved again on top if someone saved another version meanwhile;
- the copy gets the access the server gives a save on top of the named work, not explicitly the previous Latest's;
- option 1 starts Save As and nothing after it: a Run's simulations don't run, and a window being closed stays open;
- a failed second save tells the user; it is not retried.

**F. Built**: Version History has a search field and a Filters button that opens a box per kind (Official / Backup /
Kept on this computer; the last one checked stays checked), as in the welcome window, a Version Name column, a Version
Kind column, a Tags column (★ the current version, the one open in the window; L Latest) with its key on a "?" in the
heading, key order (`VersionHistoryDialog.newestFirst`), and a rename button and Delete… (owner, current versions only;
never the version open in the window). **Remove Name… was dropped in review**: it was the one
way left to make a Backup version in the GUI. The rename button follows the selection: "Rename this Version" for an
Official version, "Make this Version Official" for a Backup one; the right-click menus say the same. There is no
Model column: a history never crosses Save As, which starts a new branch, and a Save keeps the name. The help text above
the list is gone. The window title shows "- Latest" or the base's name (`DocumentWindowManager.baseVersionLabel`, from
the cache). A model's window listens to the document manager (`SavedVersionsFollower`): its title and its open Version
History follow a save, rename or delete made in any window.
**Not built: "Latest (from 'Figure 3')" once edited**, which needs the title to follow every edit.

**G. Partly built.** The welcome window's lists, Recent Models and the Model Explorer find Latest by key
(`VersionOrder`), and so do **Newest first** and **Compare With**'s latest and previous editions. The Model Explorer lists
a model's versions Latest first, then Official, then Backup, and marks Latest and names on each row; "Latest" is only for
the model's newest version of all, which a search or a folder such as Published may leave out. **The per-model version drop-down is built** (2026-12-22): a model
with an Official version beside its Latest has a caret at the bottom right of its entry in the welcome window's
lists, after an italic count (no count in compact mode). The caret, or Alt+Down, lists Latest, then the Official versions
newest first (`VersionOrder.latestAndOfficial`, `ModelVersionsMenu`), and choosing one opens it. Nothing else opens the
menu, and opening the entry opens the version it is of: Latest, or in a list such as Published the latest that belongs
there. Backup versions stay in Version History. The model picker's lists have no caret.

**H. Built**: help (`VersionHistory.md`: Official and Backup versions, filters, actions, keeping old results, the
stale-base dialog; `File.md`; `SaveAs.md`), F1 on each new dialog. `bridge.sh focusorder` reports 0 issues on Save
New Version (also with the name empty), Losing Old Work (each choice), each of Latest Version Conflict's four options,
Save As with its version field (also empty), and Version History (a Backup Latest selected, an Official version current,
filters open and closed). These were checked through a
preview harness, since the save prompts need a signed-in session. Not done: a check on vcell-dev once a server image
with A is deployed; the pre-names key cutoff (needs the first key the release issues).

**Tests**: `VersionNamesTest`, `StaleBaseTest`, `VcmlBaseTest`, `VersionOrderTest`, `VersionHistoryDialogTest`,
`ModelVersionsMenuTest`, `SaveVersionTasksTest` (which tasks name and save what, with a fake document manager; all Fast,
vcell-client); step A's in
the database families design §2.10.
