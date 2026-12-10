# 3D Field Viewer

> **AI-drafted page.** An AI assistant wrote this page from VCell's source code. The VCell
> development team has not yet reviewed it, so it may be incomplete or wrong.
> ([Tracking issue](https://github.com/virtualcell/vcell/issues/2226))

The 3D field viewer shows the results of a 2D or 3D spatial simulation in your web browser. It
draws the mesh the solver used and colors it by the variable you choose. It shows the results of
the [FEniCSx solver](../../FEniCSxSolver.md), the finite-volume solvers, Chombo and the Moving
Boundary solver. FEniCSx results open only here; the others also open in VCell's own
[spatial results window](SpatialSimResultsOverview.md).

The viewer runs on your own computer: VCell serves the page and the data to your browser itself,
and the page contacts nothing else.

## Opening the viewer

- **FEniCSx results** open only in the field viewer. After a quick run it opens by itself when
  the run finishes. For a run on the VCell servers, select the simulation and press **Results**.
  See [Running FEniCSx Simulations](../../FEniCSxRunning.md).
- **Other spatial results:** in VCell's spatial results window, press **View in 3D**. The viewer
  opens on the variable and time shown in that window, and from then on you can choose other
  variables and times in the browser. 1D results cannot be shown; use the results window's
  **Plot** button for them.

Without signing in, FEniCSx, Chombo and Moving Boundary results cannot yet be opened in the
field viewer; sign in to view them.

## Browser requirements

The viewer needs a current browser: **Safari 26** or later, **Chrome** or **Edge 137** or later,
or a current **Firefox**. It uses WebGL 2 and a recent WebAssembly feature (JavaScript Promise
Integration). An older browser shows a message saying what it lacks and which browsers work,
with the page's address to copy into one of them. Updating the browser may be enough.

## Choosing a variable and a time

- **Variable** lists the run's variables. For FEniCSx results it also lists the model's
  functions (expressions of its variables, position and time), which are drawn and plotted like
  any variable.
- **Time** is a slider over the saved output times; drag it to move through the run. While a run
  is still in progress, **Refresh** fetches the output times written since the page loaded; the
  viewer also checks for them every 10 seconds.
- **Stats** plots the minimum, mean and maximum of each variable over space, against time.

**Moving meshes.** In a moving-boundary run the mesh changes from one saved time to the next. As
you move the time slider the viewer draws each time's own mesh, and keeps the camera where you
put it.

## Looking at the mesh

- **Rotate, pan and zoom:** in 3D, drag to rotate; shift-drag or right-drag to pan; scroll to
  zoom. In 2D, drag to pan and scroll to zoom.
- **Slice:** choose **X**, **Y** or **Z** to cut a 3D mesh with a plane, and move the slider
  beside it to place the plane. **Cut through cells** shows a flat cross-section of the field;
  **Whole cells** keeps every cell the plane touches, so the cut face shows the mesh's own
  elements.
- **Mesh:** **Surface** (the colored field only), **Surface + edges** (with the mesh's edges drawn
  over it) or **Wireframe** (edges only). The **m** key cycles through them.
- **Color bar** and **Axes** show or hide the color scale and the axes.
- **Particles** (hybrid PDE/particle runs only) draws the molecules over the fields.
- **Smoothing** (finite-volume results) smooths the outline of the grid's cells for display.

Membrane variables are drawn on the membrane itself: a surface in 3D, a curve in 2D.

## Probes: a time course at a point

Click a point in the picture to plot the variable there over time. Shift-click adds another point,
each with its own trace in the same plot; **+ Add points** makes every click add a point. **CSV**
saves the traces (one row per time, one column per point), and **Clear** removes the points. In
a moving-boundary run a trace has gaps where the boundary has passed the point.

## Kymographs: a variable along a line

Press **Line** and click in the picture to place the line's points; press Enter or double-click
to finish (Backspace removes the last point, Esc cancels). The viewer then shows a kymograph: the
variable along the line at every saved time, with crosshairs for a time and a distance; the arrow
keys move the crosshairs. For a membrane variable in 2D the line becomes a curve that follows the
membrane between the points you click; in 3D, turn on a slice first and click along the membrane
where the plane cuts it.

In a moving-boundary run the line stays fixed in space while the mesh moves through it, so the
kymograph has gaps where the boundary has passed.

The kymograph can be saved as a PNG image, or as CSV: the samples, the whole kymograph, the line
scan at the crosshair's time, or the time series at the crosshair's distance. **Desktop CSV**
resamples it the way VCell's own kymograph does, for comparison with that.
