# Version History

**File > Version History...** lists the versions of the model in the window, newest first. There are
two kinds:

- **Saved versions** are in the VCell database.
- **Versions VCell kept by itself** are on this computer, in the `recovery` folder of your `.vcell`
  folder. VCell keeps one:
  - **Saved** - each time you save the model, as it was saved.
  - **Autosaved** - every five minutes while the model has changes that are not saved.
  - **Older than Undo reaches** - when [Undo](Edit.md) has to let go of its oldest step, at most
    one every five minutes.
  - **Before replacing** - when the model is replaced, as by [Revert to Saved](RevertToSaved.md)
    or a change of unit system: the changes that were replaced.
  - **Closed without saving** - when you close the window and choose not to save.

  The **Last Change** column names the last change such a version holds, as the Edit menu does.
  They work without signing in and without a connection. VCell keeps a model's 20 newest for up to
  30 days, and at most 500 MB of them in all, dropping the models you worked on longest ago first.

## Official and Backup versions

Every save makes a new saved version; none is ever changed by a later save. A saved version is
either:

- **Official** - it has a name you gave it, shown in the **Version Name** column. An Official version
  is kept until you delete it. Versions saved before versions could have names (before VCell 8.4) are
  Official too, though they have no name until you give them one.
- **Backup** - a version that **Save** made, without a name. VCell may clean up older Backup
  versions as they age, keeping fewer the older they get.

The newest saved version is the model's **Latest**, Official or not. The **Tags** column marks:

- **★** - the current version: the one open in the model's window (opened there, or last saved from
  it).
- **L** - the latest version: the newest one saved to the VCell database.

The **?** in the column's heading shows this key. A version can have both tags. The window's
title says *Latest* when that is the version it holds, or else the version's name. An older version
without a name shows only its date there.

**Save New Version** asks for the new version's name, starting with a suggestion ("Saved" and the
date and time). [Save As](SaveAs.md) asks for the name of the new model's first version beside the
model's name. Wherever VCell asks for a version's name it needs one; only **Save** makes Backup
versions.

## Finding a version

**Search versions** keeps the rows that contain what you type, in any column (*current* and *latest* find
the tags); **Esc** clears it.
**Filters** opens the filters under the search: check the kinds of version to list - **Official**,
**Backup**, and those **Kept on this computer**. The button says how many kinds are hidden, and
**Reset** lists them all again.

The list holds this model's versions only. [Save As](SaveAs.md) makes a new model, which starts a
history of its own.

## What you can do with a version

Select a version, then:

- **Open** - opens it in a window of its own. The Welcome window opens a model's latest and Official
  versions directly, from the **▾** on its entry (see [VCell Database](../DatabaseSources/VCellDatabase.md)).
  A version VCell kept opens as a new model that has not been saved, without the original's simulation
  results; save it with **Save As** to keep it.
- **Compare with Current** - shows how it differs from the model in the window, in
  [Compare Models](CompareModels.md).
- **Make this Version Official** - gives the selected Backup version a name, so it is kept until you
  delete it. For an Official version the button is **Rename this Version**, which changes its name.
  Either can be done without opening the model: right-click it in the Model Explorer or in the
  Welcome window's lists.
- **Delete...** - deletes a saved version from the VCell database, after asking. Its simulation
  results that no other version shares go with it, and it can't be undone. The version open in the
  window can't be deleted.

Only your own versions can be renamed or deleted, and not those that are archived or published.

## Keeping old results

When a save changes the math of simulations that have results, those results stay with the version
before the save. If it is a Backup version, VCell warns that the model has changed significantly
since the simulations were run, says how many simulations' results will be lost, and offers two
choices:

1. **Save the previous results as a new, specific version of this Model** (selected to begin with) -
   names the version before the save, with the name in **Version name** ("Results of" and its date
   to begin with), so it is kept with its results until you delete it.
2. **Discard the previous results** - leaves that version a Backup version, which VCell may clean up
   as it ages.

**Confirm** (or **Enter**) goes ahead; **Cancel** (or **Esc**) saves nothing, and your changes stay in
the window.

## Saving from a version that isn't Latest

If you **Save** (or run simulations, which saves first) while the window holds a version that is no
longer Latest - you opened an older version, or the model was saved from somewhere else since -
VCell shows **Latest Version Conflict**. Your changes are the **"Proposed"** work; the model's
Latest is the **"Current"** work. The dialog names both, and offers four choices:

- **Save the "Proposed" work as a brand-new Model** - your changes become a separate model, through
  [Save As](SaveAs.md); this model and its versions stay as they are. If you were closing the window
  or running simulations, do that again afterwards.
- **Save the "Proposed" work as a special version of the Model; don't touch the "Current" work** -
  your changes are kept under the name you give them, then the "Current" work is saved again on
  top, so it is still the newest version, dated today.
- **Shelve a copy of the "Current" work as its own special version, then save the "Proposed" work
  in its place** (selected to begin with; it loses nothing) - the "Current" work is shelved under
  the name you give it (or the name it already has), and your changes become Latest.
- **Discard the "Current" work, and use the "Proposed" work instead** - your changes become Latest.
  What was saved after the version you started from is no longer part of the model, but stays in
  Version History until VCell cleans it up; Official versions among it are kept.

The **Up** and **Down** arrows move between the choices; **Tab** goes on to the name. **Confirm** (or
**Enter**) saves; **Cancel** (or **Esc**) saves nothing. If another version is saved while you
choose, VCell asks again. If the version you started from has been deleted, your changes can only be
saved as a new model.

**Save New Version** does not ask: the version it makes becomes Latest, whichever version the window
holds.

## After VCell stops unexpectedly

If VCell stops without closing a model window that had changes not yet saved (it crashed, or the
computer shut down), the next time VCell starts it offers to open those models as it last kept
them. Tick the models to open, then:

- **Open** - opens them; changes up to the last autosave are back. VCell offers the models you
  leave unticked again the next time it starts.
- **Not Now** - asks again the next time VCell starts.
- **Discard** - does not offer them again. A model that had been saved keeps them in its Version
  History; one that was never saved can't be recovered after that.
