# Running FEniCSx Simulations

> **AI-drafted page.** An AI assistant wrote this page from VCell's source code. The VCell
> development team has not yet reviewed it, so it may be incomplete or wrong.
> ([Tracking issue](https://github.com/virtualcell/vcell/issues/2226))

A simulation that uses the [FEniCSx solver](FEniCSxSolver.md) runs either on the VCell servers
or, as a quick run, on your own computer. Both start from the
[Simulations](simulations.md) tab of the application, like any other simulation. Select
**FEniCSx Finite Element (Experimental)** in the Solver tab of the
[simulation editor](simulationEditor.md) first.

Before either kind of run, VCell checks that FEniCSx can solve the model. If it cannot, VCell
does not start the run and says why; see
[what FEniCSx does not support](FEniCSxSolver.md#what-fenicsx-does-not-support).

## On the VCell servers

Press **Run**. VCell saves the model and runs the simulation on the VCell servers, as it does
for other solvers. No software beyond VCell is needed on your computer. Parameter scans run
here.

While it runs, the simulation's status shows what the solver is doing: loading the model,
building the mesh, compiling, solving (with its progress), and writing results.

When the run has finished, press **Results**. FEniCSx results open in the
[3D field viewer](Results/Spatial/FieldViewer3D.md) in your web browser, not in VCell's own
results window. For a parameter scan the viewer opens the scan's first simulation.

Viewing FEniCSx results from the servers requires you to be signed in to VCell.

## Quick Run on your own computer

Press **Quick Run** to run the simulation on your own computer. VCell runs FEniCSx in a
container, so the quick run needs **Docker**:

- **Docker installed.** On Windows and macOS install
  [Docker Desktop](https://www.docker.com/products/docker-desktop/); on Linux, Docker Desktop or
  the Docker engine.
- **Docker running.** Start Docker Desktop (or the Docker engine) before you press Quick Run.

The first quick run downloads the FEniCSx solver image, `ghcr.io/virtualcell/vcell-fenics:0.2.0`,
a download of about 750 MB (it takes more space once Docker has unpacked it). VCell shows the
download's progress, and you can cancel it. Later quick runs use the downloaded image.

When the run has finished, the results open in the
[3D field viewer](Results/Spatial/FieldViewer3D.md) in your web browser. As with other quick
runs, the results are kept on your computer only, not saved on the VCell servers.

Quick Run does not run parameter scans with FEniCSx; use **Run** for a scan.

### If Docker is missing or not running

- **Docker is not installed** (or VCell cannot find it): the **Quick Run** button is disabled for
  a FEniCSx simulation. Its tooltip says "FEniCSx quick run needs Docker Desktop" and gives the
  address to download it. Install Docker Desktop and start it. The **Run** button (servers)
  still works.
- **Docker is installed but not running:** pressing Quick Run gives the message "Docker is
  installed but not running. Start Docker Desktop and run the simulation again."
