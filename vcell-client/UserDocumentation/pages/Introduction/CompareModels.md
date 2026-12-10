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
- In the Welcome window or the [Model Explorer](../DatabaseSources/ModelExplorer.md), right-click a model and choose
  **Compare With** its previous or latest edition, another edition, or another model.

One model is the **baseline** and the other the **modified** model; the window names both. Items
only the modified model has count as **new**, and items only the baseline has as **removed**.

[Comparing Applications](../BioModelApplications/CompareApplications.md) uses the same window to
compare two applications of one BioModel.

## Reading the trees

Click the **?** at the top right for a key to the marks and colors, with a button that opens this
page:

![](../../images/CompareModelsKey.png)

- A plain icon: the same in both models.
- **X** on a folder: something inside it differs. Follow the X marks down the tree to the items that
  changed.
- **?** and orange text: altered, in both models with a different value.
- **N** and blue text: new, only in the modified model.
- **R** and red text: removed, only in the baseline.

Hovering over an item says the same ("New ...", "Removed ...", "Altered ...").

### Only differences

Tick **Only differences** to hide everything that is the same in both models, in either view. What
stays is each item that differs, the folders that lead to it, and the **Name** of each of those
folders, so that a changed species still says which species it is. Everything inside a new or
removed folder stays. Untick it to see the whole model again; what was open stays open.

## Two views

**View:** at the top left switches between two views of the same comparison. VCell opens the next
comparison in the view, and with the **Only differences** setting, you used last. What is selected
and expanded stays as it was when you switch.

### Integrated

![](../../images/CompareModelsIntegrated.png)

One tree merges both models, each item marked as [Reading the trees](#reading-the-trees) says. Select
an item to see its value in each model in the two areas below the tree, **Baseline** and
**Modified**. An area is empty when that model does not have the item.

### Side by Side

![](../../images/CompareModelsSideBySide.png)

The baseline is on the left and the modified model on the right, row for row. Something only one
model has leaves a row in the other that says so, *(not in the baseline)* or *(not in the modified
model)*, so each row stays beside its counterpart. An altered value shows in both columns, the
baseline's on the left and the modified model's on the right. The screenshot shows it with **Only
differences** ticked.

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

**Tab** moves between the view buttons, **Only differences**, the help button, the trees and the
value areas; **Space** ticks **Only differences**. In a tree,
the arrow keys move between items, and **Right** and **Left** expand and collapse a folder.
**Escape** closes the window. **F1** opens this page.
