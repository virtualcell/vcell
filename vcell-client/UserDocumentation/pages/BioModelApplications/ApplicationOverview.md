# Applications Overview

Applications allow users to specify the quantitative conditions needed to define, run and visualize
a Virtual Experiment, i.e. a numerical simulation of the BioModel with specific initial conditions,
within a given geometry, and with a selected type of simulation method. In the Application,

- the mapping between the model and the geometry is established in the
  [Geometry](Geometry/GeometryOverview.md) tab
- [Specifications](Specifications/SpecificationsOverview.md) for species, reactions and network (for
  rule-based application) are defined,
- specific [Protocols](Protocols/ProtocolsOverview.md) (events, electric stimulation) can be
  included,
- for each application, multiple [Simulations](Simulations/simulations_overview.md) can be created
  that can include different initial conditions.
- [Parameter Estimation](ParameterEstimation/PEOverview.md) can be performed.

Applications can be

- [Deterministic](../Appendix/Definitions.md#deterministic)
- [Stochastic](../Appendix/Definitions.md#stochastic)
- [Hybrid Deterministic Stochastic](../Appendix/Definitions.md#hybrid-deterministic-stochastic), a
  stochastic model with at least 1 species specification set to 'Force Continuous' (See **Spatial
  Stochastic** or **Non-Spatial Stochastic** under
  [Species Specifications](Specifications/SpeciesSpecifications.md)).
- [Network-free](../Appendix/Definitions.md#rule-based), a special stochastic
  [network-free application](../RuleBasedChapter/NFSimApp.md) that does not require generating a
  network to simulate.
- [SpringSaLaD Langevin Dynamics](../Appendix/Definitions.md#springsalad), a spatial application
  using Langevin dynamics to simulate diffusion and reactions of molecular domains.

![](../../images/ApplicationTypes.png)

Additionally, by defining [Geometry](Geometry/GeometryOverview.md), deterministic, stochastic or
network-free applications can be made:

- **Compartmental** (1D, 2D or 3D), where the topology and size of compartments are defined, but
  species are assumed to be well mixed within their compartments. A compartmental application is
  simulated using either differential equations (for
  [deterministic](../Appendix/Definitions.md#deterministic) application), or using stochastic
  simulation algorithms (for [stochastic](../Appendix/Definitions.md#stochastic) application).
- **Spatial** (1D, 2D or 3D), where the geometry of compartments is defined, and species diffuse
  within compartments. A spatial application is simulated using either partial differential
  equations (for [deterministic](../Appendix/Definitions.md#deterministic) applications), or using
  the stochastic agent-based simulation algorithm SmolDyn (for
  [stochastic](../Appendix/Definitions.md#stochastic) applications). Deterministic spatial
  applications can also utilize our moving boundary solver in cases where movement of volumes or
  surfaces can be described within the simulation. Presently
  [Network-free](../Appendix/Definitions.md#rule-based) applications do not allow spatial geometry
  (compartmental only).

The Application directory displays the Applications associated with the BioModel. Its tab shows the
applications above, and the runs requested from them below:

- the applications table. At the right of each row, the copy button offers **Copy**, an exact copy
  of the application, and **Copy As**, a copy as another kind; the trash can deletes the
  application, with its simulations, once you confirm. The **Delete** key deletes the selected
  applications the same way, and the context-menu key (or **Shift+F10**) opens a menu of the selected
  row's buttons. The table's last row, **Add Application...**, offers the kinds of application to add;
- between the two, on the Run Queue's title line, **Compare Applications...**, available while two
  applications are selected (see [Comparing Applications](CompareApplications.md));
  **Open Detailed Run View...**, which opens [View Simulation Jobs](../Introduction/ViewSimStatus.md)
  to search all of your jobs on the server, from every model (like Account > View Simulation Jobs,
  it is available while connected); and **Search** (**Cmd+F**, or **Ctrl+F** on Windows and Linux,
  goes to it), which shows only the applications whose names contain its text;
- the **Run Queue**, the simulation runs requested from this model, the most recently dispatched
  first: each simulation's latest run on the VCell server, and each Quick Run started on this
  computer, with where it runs and its status (a running run shows its progress). While
  applications are selected above, it lists only their runs, and its title names them. Its title
  counts the runs listed, as in "2 Running: 5 Total (40%)", the percent being the share of them
  running. Double-click a run to open its application's simulations, with that simulation selected.

Click a table's empty space to deselect its rows, or the tab anywhere else outside the tables (the
title line, say) to deselect both; with no application selected, the Run Queue lists every run.

Properties for a selected object (e.g. species, reaction, simulation) are displayed in the
Properties Pane below the main window.

**Create** a new application with **New Application**, the last row under "Applications &
Simulations" in the left menu. On the left, give its name and choose:

- its **Kind**: deterministic, stochastic, network-free or, where available, SpringSaLaD;
- what it **Starts from**: empty, or a copy of one of the model's applications;
- its **Geometry**: **None (Non-Spatial)**; **Copy from original**, the geometry of the application
  it starts as a copy of; **From application...**, a copy of another of the model's applications'
  geometry; or **From a model in the database...**, chosen once you press **Create Application**.

In the middle, the form explains the kind chosen, says whether the application will be spatial or
non-spatial and why, and notes what the choices will do. Below that, **Add a simulation** gives the
new application a first simulation, with the name, end time and **Solver** you choose; the solvers
listed are those for the kind, and whether it's spatial, with the usual one chosen. Should the
application's math turn out to need another (one with fast reactions, say), the simulation gets the
default solver and VCell says so; change it, and the other settings, in its Simulations tab. A
simulation isn't offered with another application's geometry or one from the database, whose
structures start unmapped: add one once they're mapped.

At the right, **Warnings** say what the choices will do that you may not want: that simulations are
copied only to an application of the same kind, say, or that structures start unmapped in a geometry
from elsewhere (map them in the application's Geometry tab). **Errors** say what has to change
before the application can be created; while there are any, **Create Application** can't be
pressed. Applications can be added only to your own models: on someone else's (a tutorial, or a
published model), **Save As...** beside it saves a copy of your own to add them to. To draw a new
geometry, or make one from images, use the new application's Geometry tab. Right-clicking
"Applications" or **New Application**, and **Add Application...** at the bottom of the applications
table, offer the kinds as a menu.

**View/Edit** application components and properties by double-clicking, or selecting the + icon
beside, the 'Applications' tree in the navigation panel to expose the names of applications
contained in the BioModel; select one of the Application names to activate the 'view' and
'properties' panels that display all the application detail editors.

![](../../images/ApplicationOverview.png)
