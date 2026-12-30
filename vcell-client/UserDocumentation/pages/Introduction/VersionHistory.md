# Version History

**File > Version History...** lists the versions of the model in the window, newest first. There are
two kinds:

- **Saved versions** are in the VCell database. **Save** replaces the previous saved version, so a
  model has more than one only when you use **Save New Version**. The one the window was opened
  from, or last saved as, is marked *open here*.
- **Versions VCell kept by itself** are on this computer, in the `recovery` folder of your `.vcell`
  folder. VCell keeps one:
  - **Saved** - each time you save the model, as it was saved.
  - **Autosaved** - every five minutes while the model has changes that are not saved.
  - **Older than Undo reaches** - when [Undo](Edit.md) has to let go of its oldest step, at most
    one every five minutes.
  - **Before replacing** - when the model is replaced, as by [Revert to Saved](RevertToSaved.md)
    or a change of unit system: the changes that were replaced.
  - **Closed without saving** - when you close the window and choose not to save.

  The **Last change** column names the last change such a version holds, as the Edit menu does.
  They work without signing in and without a connection. VCell keeps a model's 20 newest for up to
  30 days, and at most 500 MB of them in all, dropping the models you worked on longest ago first.

Select a version, then:

- **Open** - opens it in a window of its own. A version VCell kept opens as a new model that has
  not been saved, without the original's simulation results; save it with **Save As** to keep it.
- **Compare with Current** - shows how it differs from the model in the window, in
  [Compare Models](CompareModels.md).

## After VCell stops unexpectedly

If VCell stops without closing a model window that had changes not yet saved (it crashed, or the
computer shut down), the next time VCell starts it offers to open those models as it last kept
them. Tick the models to open, then:

- **Open** - opens them; changes up to the last autosave are back. VCell offers the models you
  leave unticked again the next time it starts.
- **Not Now** - asks again the next time VCell starts.
- **Discard** - does not offer them again. A model that had been saved keeps them in its Version
  History; one that was never saved can't be recovered after that.
