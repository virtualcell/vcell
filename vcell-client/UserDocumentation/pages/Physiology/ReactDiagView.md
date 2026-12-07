# Reactions Diagram

The reactions diagram shows a bipartite graph of the phsyiological components of the model; this
diagram can be used to construct the underlying physiology for the Biomodel. It consists of
[species](../Appendix/Definitions.md#species) (**green** balls for species without
[molecular details](Molecules.md), or **blue** balls for species with
[molecular details](Molecules.md)) and [reaction](../Appendix/Definitions.md#reactions)
nodes(**yellow** squares), each within the appropriate compartment. Lines connect species that
participate in a reaction. In rule-based models, species patterns representing reactants and
products defined within rules are depicted with ovals around balls (molecules) of various colors.

![](../../images/ReactDiagView2.png)

Structures are depicted as connected rectangles within the workspace. Lines each connect one species
(green or blue balls) with one reaction (yellow square): solid lines with arrows denote reactants
and products with the arrow indicating the direction of the forward reaction; dashed lines denote
catalysts as defined by the reaction kinetics. Stoichiometric coefficients, if different from one,
are displayed next to the appropriate lines. The toolbar above the diagram provides the tools to
edit it.

When a single object in the graph is selected, properties of that object are displayed in the
Properties Pane in the bottom right pane of the window. Kinetics of reactions and fluxes are edited
in this pane, as described in the [reaction](../PropertiesPanes/PP_Reactions.md) and the
[membrane flux](../PropertiesPanes/PP_MemFlux.md) Properties Pane Help.

**Create and edit the Physiology** using the five tools at the left of the toolbar; selecting a tool
alters the function of the mouse to edit different components of the physiology as described below.
With the keyboard, Tab reaches the tool chosen, and the left and right arrow keys choose another.

![](../../images/icon_arrowselect.gif)

The **Selection** tool selects Species (graph nodes), connecting lines (edges) or reactions by mouse
click, or drag the mouse to select multiple components. Add to the selection with shift and left
mouse button, toggle with control and left mouse button.

![](../../images/icon_addcompartment.png)

The **Structure** tool inserts a new structure by clicking between existing structures or appending
new structures to the ends. Dashed vertical lines appear on the reaction diagram to indicate where
structures can be added. Hovering with the mouse turns the dashed lines green with instructions to
**'click to insert structure'**. When clicked a menu appears to **'Add Compartment** to add a volume
compartment or **'Add Membrane"** to add a membrane compartment.

With the **Selection** tool, hovering over the edge of a structure (or between two) lights the same
green lines; clicking there shows the same menu, so you can add a structure without changing tools.
The right-click menu's **New Compartment** and **New Membrane** add one before or after the structure
clicked.

**Move a structure** using the 'Selection tool'. Click and drag on the **structure name** to enable
**drag to move**; releasing the mouse over any set of vertical dashed lines moves the structure and
contents to the new location.

![](../../images/icon_species.png)

The **Species** tool adds new species by clicking within a structure. Names automatically generated
for species can be edited in the [species property pane](../PropertiesPanes/PP_Species.md). New
species are created without molecular details and appear **green**; species change to **blue** if
the molecular composition of the species is specified using the
[species properties pane](../PropertiesPanes/PP_Species.md). A species can only be assigned to one
compartment; so, for example, calcium in the extracellular space is a different species from calcium
in the cytoplasm of a cell, and each must have a unique name.

![](../../images/Icon_Rxntool.png)

The **Reaction** tool creates reactants/products of a reaction or membrane flux, connecting them
with a line in the graph. For non-flux reactions, drag the mouse to assign reactant or product roles
by connecting species or reactions. The direction of the drag determines whether a reactant or
product role is assigned (e.g. dragging from species to reaction creates a reactant role, dragging
from reaction to species creates a product role). **Create a reaction** by dragging from species to
species. Dragging in open space automatically creates new reactant and product species.

**Create a destruction reaction** by dragging from an existing species to open space. **Make a
creation reaction**, by dragging from open space to an existing species. **Create an intermediary
species** by dragging from reaction to reaction (or open space).

If a reaction is drawn from species in one volume compartment to a different volume compartment, the
reaction is placed in the membrane. Reactions between species in different volume compartments is
allowed in nonspatial applications but act as source or sink reactions in spatial applications and
invoke a warning when a spatial application is created.

**Enter kinetics** for reactions in the Object Properties pane when the reaction is selected, as
described in the [Reaction](../PropertiesPanes/PP_Reactions.md) Properties Pane Help.

![](../../images/icon_flux.gif)

The **Membrane Flux** tool creates a membrane flux by clicking in a membrane structure. Add flux
participants by selecting the 'reaction tool' and dragging, first from an existing species to the
newly created flux component then click and drag again from the flux component to another existing
species. Dragging to or from open space automatically creates a new species.

**Enter kinetics** of fluxes in the Object Properties pane when the Membrane Flux is selected, as
described in the [membrane flux](../PropertiesPanes/PP_MemFlux.md) Properties Pane Help.

The rest of the toolbar's tools are grouped behind four buttons: **View**, **Layout**, **Rule View**
and **Display**. Click a group's button to show its tools in its place; the narrow **‹** after them
folds them back. Any number of groups can be open at once, and VCell remembers which you left open.

**View** holds the zoom buttons, which vary the display magnification of the reaction diagram (zoom
in, zoom out, fit the whole diagram, 100%), and **Expand Canvas** and **Shrink Canvas**.

**Layout** holds the layout buttons, which automatically arrange the components (graph elements) by
different algorithms. These include (from left to right) random, within an ellipse within each
structure, so that most lines point downward, to make lines shorter and more similar to each other
in lengths, and to place nodes more evenly across each structure.

**Rule View** and **Display** alter the depiction of species and reactions in the diagram and are
particularly useful for **Rule-based models**. Rule View only appears when a rule-based model is
opened.

![](../../images/RxDiag_RulePartUngroup.png)

Depicts reaction rules individually; species are repeated for each rule in which they participate.
Only appears when a rule-based model is opened.

![](../../images/RxDiag_RulePartGroup.png)

Depicts reaction rules organized by individual species. Only appears when a rule-based model is
opened.

![](../../images/RxDiag_HighlightCatalyst.png)

Toggles all catalysts to be colored distinct from reactant and product species.

![](../../images/RxDiag_EqSpecies.png)

Depicts all species as the same size.

![](../../images/RxDiag_RxSizeSpecies.png)

Depicts species as different sizes based on the number of reactions they are involved in.

![](../../images/RxDiag_MolSizeSpecies.png)

Depicts species as different sizes based on the number of molecules that make up the species.

![](../../images/RxDiag_Float.png)

Allows the Reaction Diagram pane to float free from the rest of the VCell workspace. This can be
useful when looking at simulation results or parameters, for example. Closing the Reaction diagram
window returns it to the VCell workspace.

The right-click menu provides several functions depending on what is clicked (structures,
reactions, species); right-clicking something not yet selected selects it first:

- **New Species Here** (in a structure's open space) adds a species where you clicked.
- **New Compartment** and **New Membrane** (in a structure) add one before or after that structure.
- **New Reaction From** (on a species) adds a reaction with that species as its reactant, just to its
  right, ready for its products to be drawn with the Reaction tool.
- **Save As Image** saves a snapshot of the whole reaction diagram to file. The width of the image
  in pixels needs to be specified. Zooming up the reaction diagram view increases the resolution of
  the image.
- **Search Reactions** searches for reactions by reaction name or species in all models accessible
  to the user, either private, shared or public models.
- **Delete** or **Copy** selected reactions and species.
- **Paste** copied reactions and species into selected structures.
- **Pathway Links**, as the toolbar's button has it.
- Below a separator each, the **View** tools, and **Layout**, **Rule View** and **Display** as
  submenus, as the toolbar's groups have them.

At the right of the toolbar, the **delete button** (the trash can) deletes selected elements. Delete
will fail if a species is connected to a reaction or flux; you must first delete the reaction or
disconnect the species from the reaction.

The [Pathway Links](PathLink.md) button (the chain) allows the user to follow links from model
elements (species, reactions or fluxes) to pathway elements, or to edit pathway links.

The **search** button (the magnifier, or ⌘F / Ctrl+F) shows a search field over the toolbar, which
selects the components whose names match as you type; **Done** (or Escape) closes it.

The bottom pane of the window displays the **Object Properties** for the selected
[reaction](../PropertiesPanes/PP_Reactions.md), [membrane flux](../PropertiesPanes/PP_MemFlux.md),
[species](../PropertiesPanes/PP_Species.md),
[stoichiometry](../PropertiesPanes/PP_Stoichiometries.md) or
[structure](../PropertiesPanes/PP_Structures.md) properties. **Enter kinetics** for reactions and
membrane fluxes in the selected Object Properties.
