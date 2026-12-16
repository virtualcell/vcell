# Surface Object Kinematics Properties Pane

When a **Spatial Object** is selected, Object Properties are displayed for that Object. The Surface
Object Kinematics Properties Pane is used to display and enable properties that will be used to
describe the surface's kinematic process.

![](../../images/PP_KinematicsSurfaceObject.png)

Use the **check box** to enable those properties that will be used to describe the kinematics for
the selected object.

When a **Surface Object** is selected, the table displays

- **Surface Normal** to use the components of the surface's unit normal (x and y; in a 3D geometry
  also z) in the surface's velocity. Only the moving-boundary solvers have a surface normal: the
  [FEniCSx solver](../BioModelApplications/Simulations/FEniCSxSolver.md) reads all three in 3D, and
  the Moving Boundary solver, which runs 2D geometries, reads x and y. Any other solver refuses a
  model that uses the normal before the run.
- **Surface Velocity** to specify the x and y components of the surface velocity (in 3D, also z).
- **Distance to Surface** to specify the shortest distance from a point object to the surface.
  Currently unavailable.
- **Direction to Surface** to specify the x and y direction from a point object to the surface.
  Currently unavailable.
- **Surface Size** to specify the surface area.
