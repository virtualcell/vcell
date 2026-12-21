# Version History

**File > Version History...** lists the versions of the model in the window, newest first. There are
two kinds:

- **Saved versions** are in the VCell database, in the order they were saved.
- **Versions VCell kept by itself** are on this computer, in the `recovery` folder of your `.vcell`
  folder. VCell keeps one:
  - **Saved** - each time you save the model, as it was saved.
  - **Autosaved** - every five minutes while the model has changes that are not saved.
  - **Older than Undo reaches** - when [Undo](Edit.md) has to let go of its oldest step.
  - **Before replacing** - when the model is replaced, as by [Revert to Saved](RevertToSaved.md)
    or a change of unit system: the changes that were replaced.
  - **Closed without saving** - when you close the window and choose not to save.

  The **Last change** column names the last change such a version holds, as the Edit menu does.
  They work without signing in and without a connection. VCell keeps a model's 20 newest for up to
  30 days, and at most 500 MB of them in all, dropping the models you worked on longest ago first.

## Named and record versions

Every save makes a new saved version; none is ever changed by a later save. A saved version is
either:

- **Named** - it has a name you gave it, shown in the **Version name** column. A named version is
  kept until you delete it.
- **Record** - it has no name. **Save** makes record versions. VCell may clean up older record
  versions as they age, keeping fewer the older they get.

The newest saved version is the model's **Latest**, named or not. The **Kind** column marks it
*Latest*, and the version the window was opened from, or last saved as, *open here*. The window's
title says *Latest* when that is the version it holds, or the version's name.

**Save New Version** asks for the new version's name, starting with a suggestion ("Saved" and the
date and time). Clear the name to save a record version instead. [Save As](SaveAs.md) asks for the
name of the new model's first version beside the model's name.

## Finding a version

**Show** narrows the list to named versions, record versions, or the versions VCell kept on this
computer. **Find** keeps the rows that contain what you type, in any column.

## What you can do with a version

Select a version, then:

- **Open** - opens it in a window of its own. A version VCell kept opens as a new model that has
  not been saved; save it with **Save As** to keep it.
- **Compare with Current** - shows how it differs from the model in the window, in
  [Compare Models](CompareModels.md).
- **Rename...** - names a saved version, or changes its name.
- **Remove Name...** - makes a named version a record version, which VCell may then clean up.
- **Delete...** - deletes a saved version from the VCell database, after asking. Its simulation
  results that no other version shares go with it, and it can't be undone. The version open in the
  window can't be deleted.

Only your own versions can be renamed or deleted, and not those that are archived or published.

## Keeping old results

When a save changes the math of simulations that have results, those results stay with the version
before the save. If that version has no name, VCell asks **Keep the Old Results?**, with a name for
it ready, selected:

- **Keep Results** - names that version, so it is kept with its results until you delete it.
- **Discard Results** - leaves it a record version, which VCell may clean up as it ages.
- **Cancel** - saves nothing; your changes stay in the window.

## Saving from a version that isn't Latest

If you **Save** (or run simulations, which saves first) while the window holds a version that is no
longer Latest - you opened an older version, or the model was saved from somewhere else since -
VCell asks how to save:

1. **Save as a new model** - your work becomes a separate model, through [Save As](SaveAs.md);
   this model and its versions stay as they are.
2. **Name the previous Latest, and make this work Latest** (selected to begin with; it loses
   nothing) - the current Latest is kept under the name you give it (or the name it has), and your
   work becomes the new Latest.
3. **Save this work as a named version; keep the previous Latest as Latest** - your work is kept
   under the name you give it, then the previous Latest is saved again on top, so it is Latest
   again, dated today.
4. **Make this work Latest, setting aside the previous work** - your work becomes Latest. The
   versions saved after the one you started from stay in Version History, where cleanup may remove
   the record versions among them; named ones are kept.

The **Up** and **Down** arrows move between the choices; **Tab** goes on to the name. **Continue**
(or **Enter**) saves; **Cancel** (or **Esc**) saves nothing. If another version is saved while you
choose, VCell asks again.

## After VCell stops unexpectedly

If VCell stops without closing a model window that had changes not yet saved (it crashed, or the
computer shut down), the next time VCell starts it offers to open those models as it last kept
them. Tick the models to open, then:

- **Open** - opens them; changes up to the last autosave are back.
- **Not Now** - asks again the next time VCell starts.
- **Discard** - does not offer them again. A model that had been saved keeps them in its Version
  History.
