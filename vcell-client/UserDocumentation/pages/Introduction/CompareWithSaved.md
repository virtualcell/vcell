# Compare Models

> **AI-drafted page.** An AI assistant wrote this page from VCell's source code. The VCell
> development team has not yet reviewed it, so it may be incomplete or wrong.
> ([Tracking issue](https://github.com/virtualcell/vcell/issues/2226))

The **Compare Models** window shows how two versions of a model differ, item by item: the
species, reactions, structures, applications, simulations and everything else the model holds.
Comparing changes nothing in either model.

## Opening a comparison

- **File > Compare with Saved** compares the model in the window with its latest saved version in
  the VCell database.
- **File > [Version History...](VersionHistory.md)**: select a version and click **Compare with
  Current** to compare it with the model in the window. This works for the versions VCell kept on
  this computer too.
- In the Welcome window or the [Model Explorer](../DatabaseSources/ModelExplorer.md), right-click a model and choose
  **Compare With** its previous or latest edition, another edition, or another model.

One model is the **baseline** and the other the **modified** model; the window names both. Items
only the modified model has count as **new**, and items only the baseline has as **removed**.

[Comparing Applications](../BioModelApplications/CompareApplications.md) uses the same window to
compare two applications of one BioModel.

## Two views

**View:** at the top left switches between two views of the same comparison. VCell opens the next
comparison in the view you used last. What is selected and expanded stays as it was when you
switch.

### Integrated

![](../../images/CompareModelsIntegrated.png)

One tree merges both models. The icon beside each item marks how it differs, and hovering over an
item says so too ("New ...", "Removed ...", "Altered ..."):

- **X** on a folder: something inside it differs. Follow the X marks down the tree to the items that
  changed.
- **?** (an altered item): it is in both models, with a different value.
- **N** (blue text): new, only in the modified model.
- **R** (red text): removed, only in the baseline.
- A plain icon: the same in both.

Select an item to see its value in each model in the two areas below the tree, **Baseline** and
**Modified**. An area is empty when that model does not have the item.

### Side by Side

![](../../images/CompareModelsSideBySide.png)

The baseline is on the left and the modified model on the right, row for row. Something only one
model has leaves a row in the other that says so, *(not in the baseline)* or *(not in the modified
model)*, so each row stays beside its counterpart. An altered value shows in both columns, the
baseline's on the left and the modified model's on the right.

The two columns scroll together, and expanding a folder on one side expands it on the other.
Select an item on either side to see its value in each model under its column. Drag the line
between the columns to widen one.

## Associating items

When the comparison did not match two items that are really the same thing (one shows as removed
and a similar one as new), pair them yourself, in either view:

- **Associate**: select the two items and click **Associate** to treat them as one altered item.
- **Disassociate**: select an altered item and click **Disassociate** to treat its two versions as
  separate items, one removed and one new.

Associating changes only how the comparison is shown, not either model.

## Using the keyboard

**Tab** moves between the view buttons, the help button, the trees and the value areas. In a tree,
the arrow keys move between items, and **Right** and **Left** expand and collapse a folder.
**Escape** closes the window. **F1** opens this page.
