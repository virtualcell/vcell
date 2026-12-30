# Edit

The **Edit** menu of a BioModel or MathModel window takes back changes to the model, and puts them
back again.

- **Undo** (**Cmd+Z** on macOS, **Ctrl+Z** on Windows and Linux) - takes back the last change to
  the model. When VCell can tell what the change was, the menu says so, such as **Undo Delete
  Reaction r1**, **Undo Rename s0 to ATP** or **Undo Move in Diagram**; otherwise it reads just
  **Undo**.
- **Redo** (**Cmd+Shift+Z** on macOS, **Ctrl+Shift+Z** or **Ctrl+Y** on Windows and Linux) - makes
  a change you undid again. Redo is only possible straight after an undo: making a new change
  instead starts a new line of changes.

Undo and Redo keep your place. While your changes are in the part of the model you are looking at,
the keyboard stays in the same field or table cell. In a BioModel, the same object usually stays
selected too, in the diagram and in its **Object Properties**. When the next change to take back was made somewhere else,
such as in another table or application, Undo moves there, so you can see it before you undo again.

The shortcuts also work in the windows a model opens, such as simulation results.

## What counts as a change

Each finished change to the model is one step, wherever you make it: a table cell you finish
editing, a species, reaction or structure added, deleted or renamed, a node moved in the reaction
diagram, an application or simulation added, copied or deleted, a geometry changed, or the VCML of a
math model applied. Changes VCell makes as a result, such as new math for an application, go with
the step that caused them.

- **While you are typing in a table cell**, Undo throws away what you typed and leaves the cell as
  it was.
- **In a text editor with its own undo**, such as a math model's VCML editor, Undo takes back
  typing in the editor while it has the focus. Applying the text is then one step of the model.
- **A dialog that edits a copy**, such as the simulation editor, makes one step when you click
  **OK**, and none when you cancel. Undo does nothing while such a dialog is open.

## When the history starts over

The history begins when you open a model, and starts over each time the model is saved
([Save, Save New Version or Save As](File.md)), [reverted to its saved version](RevertToSaved.md),
or replaced by a comparison or a change of unit system. VCell keeps up to 100 steps per model and
drops the oldest ones first when memory is short. VCell also keeps copies of the model on this
computer from time to time, listed in its [Version History](VersionHistory.md).

Undoing a step in a large model, such as one with big image-based geometries, can take a few
seconds; VCell shows its progress. Result windows of the model stay open. Windows that show part of
the model, such as a detached reaction diagram or the annotation editor, close, since they showed
the model as it was before.
