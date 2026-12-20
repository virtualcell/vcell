# FEniCSx Finite Element Solver

> **AI-drafted page.** An AI assistant wrote this page from VCell's source code. The VCell
> development team has not yet reviewed it, so it may be incomplete or wrong.
> ([Tracking issue](https://github.com/virtualcell/vcell/issues/2226))

FEniCSx is a finite-element solver for deterministic spatial simulations. In the **Solver** tab of
the [simulation editor](simulationEditor.md) it is listed as **FEniCSx Finite Element**, next
to the finite-volume solvers.

VCell's finite-volume solvers (see [Numerical Solvers](numerical_solvers.md)) work on a
rectangular grid, and a membrane cuts across the grid's cells. FEniCSx instead builds a mesh of
triangles (2D) or tetrahedra (3D) whose edges follow each membrane, and solves the model's
reaction-diffusion (and advection) equations on that mesh. It takes the same model and the same
simulation settings as the other spatial solvers; no change to the model is needed to try it.

FEniCSx runs in two kinds of application:

- **Spatial applications without moving boundaries**, in 2D and 3D, on an analytic geometry or a
  geometry made from a segmented image.
- **Moving-boundary applications**, in 2D and 3D, where one membrane moves with the velocity you
  prescribe in the geometry's [Kinematics](../Geometry/Kinematics.md). It is the default solver
  for new simulations of the moving-boundary applications it supports (see
  [below](#the-default-for-moving-boundary-applications)).

## The default for moving-boundary applications

A **new** simulation in a moving-boundary application uses FEniCSx when FEniCSx can solve it
(see [What FEniCSx supports](#what-fenicsx-supports)), and the Moving Boundary solver otherwise:
for example with more than one moving membrane, with a species that does not diffuse, in 1D,
when the math predates the membrane's `Dilution` setting, or when the moving membrane carries all
of the model's species and moves along its own normal (or, on a 3D image geometry, moves at all). The same holds
for a new simulation in a MathModel whose math has a moving membrane. The new simulation starts
with the same settings it would have if you had chosen FEniCSx in the **Solver** tab yourself.

Simulations you have already saved keep their solver: opening a model never switches a Moving
Boundary simulation to FEniCSx. A copy of a simulation keeps the solver of the original. You can
switch any moving-boundary simulation between the two solvers in the **Solver** tab of the
[simulation editor](simulationEditor.md).

If FEniCSx is switched off at your site, new moving-boundary simulations use the Moving Boundary
solver, as before.

How to start a run and what you need on your own computer is described in
[Running FEniCSx Simulations](FEniCSxRunning.md). Its results open in the
[3D field viewer](Results/Spatial/FieldViewer3D.md).

## When to choose FEniCSx

Consider FEniCSx rather than a finite-volume solver when:

- the shape of a membrane matters to the question, and you want the mesh to follow the membrane
  rather than approximate it with grid cells;
- the model has a **moving boundary in 3D**. The older Moving Boundary solver runs 2D geometries
  only;
- species live **on a moving membrane**. The Moving Boundary solver does not solve membrane
  species on a moving membrane; FEniCSx does, and they dilute as the membrane stretches.

Keep a finite-volume solver when the model uses something FEniCSx does not support (listed
below). The two methods discretize space differently, so their results for the same model are
not identical; running a new model with both is a useful check.

## Settings

FEniCSx uses the settings of the [simulation editor](simulationEditor.md):

- **Mesh tab:** FEniCSx takes the size of its mesh elements from the grid you set here. The
  element size is the grid spacing (the geometry's size divided by the number of grid points),
  taking the smallest spacing over the axes. A finer grid gives a finer mesh.
- **Solver tab:** the time bounds, the time step and the output interval. FEniCSx steps with a
  fixed time step, the default time step shown in the Solver tab, and saves results at uniform
  output times.

## What FEniCSx supports

**Geometries**

- **Analytic geometries**, in 2D and 3D.
- **Image geometries**: a geometry made from a segmented 2D or 3D image (see
  [Geometry from images](../Geometry/geom_from_images.md)). VCell smooths the boundaries
  between the image's regions and builds a mesh that follows the smoothed boundaries, rather than
  the pixel steps. This includes regions nested inside one another, regions cut by the edge of
  the image, and places where three regions meet. Image geometries are supported in
  moving-boundary applications too (see below).
- Any number of compartments and membranes, such as a nucleus inside a cytoplasm inside
  extracellular space, or two cells side by side. Compartments may touch the edge of the domain.

**Moving boundaries**

In a moving-boundary application FEniCSx supports:

- **one moving membrane**, whose velocity you prescribe in the geometry's
  [Kinematics](../Geometry/Kinematics.md) (in 3D, with a Z component). The velocity may depend on
  the species; FEniCSx then evaluates it with the species values of the previous time step. It may
  also read the membrane's unit normal (`normalX()`, `normalY()` and, in 3D, `normalZ()`), as long
  as the moving membrane does not carry all of the model's species (see
  [below](#what-fenicsx-does-not-support)). A sphere whose velocity is `c` times its normal grows
  with radius exactly `r0 + c t`. FEniCSx reads the normal only in the membrane's velocity;
  a model that uses it in a rate or another equation is refused before the run;
- **analytic and image geometries**. On an image geometry the moving membrane must be one closed
  curve (in 3D, one closed surface): the moving compartment in one piece, with no pockets of the
  outside compartment inside it, not reaching the edge of the image, and not meeting a third
  compartment where it meets the outside. FEniCSx checks this on the mesh it builds and stops the
  run at its start if it does not hold, saying where; edit the image (the **Edit Image** button in
  the application's Geometry view) to fix it. Specks of segmentation noise much smaller than the
  mesh are smoothed away. In 3D a region thinner than the mesh can follow is refused (a finer mesh
  carries it);
- species in any compartment, and species on the moving membrane. **Every species must
  diffuse**: give each one a diffusion coefficient greater than zero;
- **dilution**: species on the moving membrane are carried by it and dilute as it stretches.
  VCell states this in the math it generates for the application (the membrane's `Dilution`
  setting). Math generated by an older VCell lacks it, and VCell asks you to regenerate the math.

The mesh moves with the membrane and is rebuilt when it becomes too distorted; the amount of each
species is kept across each rebuild. In 3D, with species outside the moving compartment or on its
membrane, the membrane's own surface mesh is rebuilt too as it degrades, and the species on it are
carried over with their amounts kept.

### When a moving-boundary run stops part-way

Some moving membranes cannot be followed at the mesh size you chose. FEniCSx then stops the run
with an error that names the reason. "A finer mesh" means more grid points in the
simulation editor's **Mesh** tab; "a smaller time step" means a smaller time step in its
**Solver** tab.

- **`MembraneRemeshTooCoarse`** (3D): rebuilding the membrane's surface would change its area, or
  the density of a species on it, by more than FEniCSx allows. This happens where the membrane
  forms a crease or a groove narrower than the mesh, so a sharp furrow or pinch run at an ordinary
  mesh size ends this way by design. The message suggests a mesh size that would resolve it.
- **`MembraneRemeshContact`** (3D): the rebuilt membrane comes too close to itself, to the edge of
  the domain or to another membrane, for example where a pinching cell is about to divide.
- **`MembraneRemeshTooPoor`** (3D): the rebuilt membrane's triangles are too poor where it is
  folded most sharply. A finer mesh may resolve the fold.
- **`MembraneRemeshLoop`** (3D): the membrane needed rebuilding again before one time step had
  completed on it; the front moves too far in one time step for this mesh. Use a smaller time step
  or a finer mesh.
- **"cannot take a stable step"**: only in a moving-cell model, whose membrane moves by a force
  balance (VCell's own applications do not write these yet). FEniCSx shortens the time step on its
  own when the moving front needs it; this stop (`StepGuardExhausted` in the solver's log) means
  even a much shorter step could not keep the front stable. The message gives the next time step
  to try.
- A time step whose solve fails also stops the run with a message saying so.

## What FEniCSx does not support

- **CSG geometries.** A geometry with a CSG subdomain is refused. Convert it to an image geometry
  (the **Edit Image** button in the application's Geometry view), describe it with analytic
  expressions, or choose another spatial solver.
- **Image geometries in moving-boundary applications whose moving membrane is not one closed
  curve or surface** (see [above](#what-fenicsx-supports)).
- **A moving membrane that carries all of the model's species and moves along its own normal**
  (its velocity reads `normalX()`, `normalY()` or `normalZ()`, and nothing else in the model has an
  equation). FEniCSx then has no mesh beside the membrane to take the normal from. Add a diffusing
  species in a compartment next to the membrane, or write the velocity as a function of position
  (x, y, z). On a 3D image geometry such a membrane is refused however it moves, since FEniCSx
  cannot yet rebuild its surface mesh alone; add a diffusing species next to it. On a 3D analytic
  geometry it runs until its surface mesh would need rebuilding, and then stops with an error.
- **More than one moving membrane.**
- **Non-diffusing species in a moving-boundary application** (species with no diffusion, such as
  buffers or gating variables), in a compartment or on the moving membrane.
- **Microscope Measurements** (a convolution with a point spread function, or a Z projection).
  The finite-volume solvers compute these as the simulation runs, for the post-processing results
  that the [post-processing image](Results/Spatial/PostProcessingImage.md) and VirtualFRAP read.
  FEniCSx does not compute them yet, so it refuses an application with a
  [Microscope Measurement](../Protocols/MicroscopeMeasurement.md). Choose a finite-volume solver, or
  remove the measurement.
- **1D geometries.** FEniCSx runs 2D and 3D geometries.
- **Fast systems** (rapid-equilibrium reactions). VCell does not offer FEniCSx for a model with a
  fast system; it runs on the finite-volume solvers.
- **Region variables in a model whose equations all live in one place.** A region variable has
  one value for a whole compartment or membrane: a well-mixed species, or a membrane potential.
  FEniCSx solves region variables only when the model's equations (its species and its region
  variables together) live in two or more compartments or membranes. When they all live in a
  single compartment or a single membrane, in a moving-boundary application or not, FEniCSx stops
  the run at its start, before writing any results, with a message that names each region
  variable. VCell does not check this before the run.
- **Parallel runs.** VCell runs FEniCSx as a single process.
- **Quick Run of a parameter scan.** A scan runs on the VCell servers only (see
  [Running FEniCSx Simulations](FEniCSxRunning.md)).

For the cases above that VCell can check before a run (all except region variables, and fast
systems, for which FEniCSx is not offered), the simulation shows an error in the **Problems**
tab, and VCell does not start the run but says why. Each error says what FEniCSx cannot solve
and, in its tip, what you can do about it.
