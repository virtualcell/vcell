# Browser tests for the field viewer

End-to-end tests of `webapp-viewer/` in real browsers. The page is served by VCell's own
`FieldViewerServer`, over the fixture runs in vcell-client's test resources, by a small Java main in
vcell-client's test sources, `org.vcell.client.viz.FieldViewerFixtureServer`. It registers:

| role | run |
|---|---|
| `fv2d` | finite volume, 2D (15 × 15, `Cyt` in `EC`; the test membrane function `xy_PM = x + 2y + 10t` on their membrane) |
| `fv3d` | finite volume, 3D (5 × 5 × 5, two compartments) |
| `fvMembrane3d` | finite volume, 3D: MembraneFrap3D (21³, membrane variables `r_PM`, `rf_PM` on a ball's membrane, no volume variables) |
| `fenics2d` | FEniCSx, a 2D disk, with the VCell function `u_times_x = u·(x + 2)` evaluated by the viewer |
| `fenicsMoving` | FEniCSx, a 2D disk moving along x (ALE) |
| `fenics3d` | FEniCSx, a sphere in a box with its membrane (3D) |
| `fenics2dMembrane` | FEniCSx, a 2D disk in a box with its membrane, a closed curve of line cells (`receptor_2d.fenics`) |
| `fvHybrid` | finite volume, 3D: a hybrid run saved with "save particle files" (9 × 9 × 5, species A converting to the field B; 196 … 165 molecules at five times, in `SimID_1000_0__00<n>.smoldynOutput`) |
| `fenicsParticles` | FEniCSx, the 3D receptor bundle with molecule positions added (the bundle's `particles` extension): species A with 12, 8 and 4 molecules at the three times, B with 3 (`receptor_3d_particles.fenics`) |
| `fenicsNucleus` | FEniCSx, VCell's nucleus model in 2D (`nucleus_2d.fenics`: a nucleus in a cytosol in a 2 × 2 box, the species-less nuclear envelope `ne_dom` and the plasma membrane `pm_dom` with receptors `R`), written with membrane-to-volume point maps; the membrane functions `Jne = 30·(s_cyto − s_nuc)·(1 + s_cyto·s_nuc)` and `Jpm = R·s_ext_OUTSIDE/(1 + s_cyto_INSIDE²) + x` read the adjacent volume values |
| `movingBoundary` | a stand-in MovingBoundary run (`FakeMovingBoundaryRun`), served through the real VTU seam |
| `chombo2d` | a stand-in Chombo run (`FakeChomboRun`), 2D: a disk of quads and cut pentagons, through the VTU seam |
| `chombo3d` | the same, 3D: a ball of voxels with polyhedra at its surface |
| `chomboRun2d` | a real Chombo run, 2D (a disk on an 8 × 8 mesh) with its membrane (`s2` on `subdomain1.vol0_Membrane`), read as the desktop reads a local run (vcell-core's `org/vcell/vis/chombo` fixture) |
| `chomboRun3d` | the same, 3D (a ball on an 8 × 8 × 8 mesh: voxels and cut-cell polyhedra, and a membrane of triangles) |

Every test runs in Chromium (WebGL 2 through SwiftShader), WebKit and Firefox, Playwright's own builds,
and fails if the console shows an `is not permitted` refusal from the wasm invoker or an uncaught error.

| module | covers |
|---|---|
| `test_probes.py` | probes: click, shift-click, the Add toggle, markers, the time cursor, CSV |
| `test_kymograph.py` | kymographs: the Line tool and the typed line, the image, the crosshair (click, drag, arrow keys) and its line scan and time series, click → time, shift-click → probe, the exports, the retries, and the desktop cross-check |
| `test_kymograph_bodyfitted.py` | kymographs of FEniCSx (2D, 3D, ALE), Chombo (2D, 3D) and MovingBoundary runs: evenly spaced samples, the lab-frame label, gaps in the other domain |
| `test_fv_membranes.py` | finite-volume membrane variables: drawn on their faces, probed there, curves along them in 2D and in the 3D cut plane, Stats, and the desktop cross-check for membrane curves |
| `test_chombo_membranes.py` | real Chombo runs: a 3D membrane drawn as a surface in 3D and probed on it, the 3D volume with its cut cells, switching between them, a 2D membrane drawn in the plane |
| `test_membrane_curves.py` | curves along a 2D FEniCSx membrane: the curve follows the membrane between the snapped picks, the overlay follows its samples, the long way round, the tool off on a 3D membrane surface |
| `test_fenics_functions.py` | VCell functions of a FEniCSx run: offered next to the stored variables, drawn, kymographed and probed; membrane functions of the adjacent volume values, on a membrane with and without species |
| `test_particles.py` | the particle layer of a hybrid PDE/particle run: offered only when `/info` lists `particleSpecies`, follows the time slider, hides the molecules beyond a cut, toggles |
| `test_session_token.py` | the local server's per-session token: read from the fragment, sent as a bearer token, kept out of the address bar, bound to the API origin it came with (a same-tab address naming another loopback port gets none) |
| `test_data_layer.py` | `data.js` and `grid.js` under Node (`test/js/data.test.mjs`, `grid.test.mjs`: credentials, problem types, `Retry-After`, `304`, Arrow and JSON), once; and, per engine, the vendored Arrow reader loaded on first use and decoding a field |
| `test_grid_parity.py` | `grid.js` against today's `/grid` on `fv2d`, `fv3d`, `fvMembrane3d` and `fvHybrid`, every domain, element by element: `GridGoldenWriter` (vcell-client test sources) writes the mesh tables and the grids, `test/js/grid-parity.test.mjs` builds and compares; once |

The Node tests need Node 22 or later on the `PATH`.

The desktop cross-check compares the viewer's *Desktop CSV* with the golden files in
`vcell-client/src/test/resources/org/vcell/client/viz/kymo/`. Those are what the desktop kymograph shows for
the same lines, computed by `KymographDesktopResampleTest` with the desktop's own sampling and resampling; that
Java test checks them, and rewrites them with `-Dvcell.kymographGolden.write=<dir>`. The `-m<n>` files are membrane
curves: desktop selections of membrane segments, with the lines typed for them (which that test checks select the
same samples).

## Running them

Once:

```bash
python3 -m venv .venv && . .venv/bin/activate    # any Python 3.10+
pip install -r webapp-viewer/test/requirements.txt
playwright install chromium webkit firefox
(cd webapp-viewer && npm run fetch:vtk-wasm)     # the vtk.wasm bundle the page loads
```

Then, from the repository root:

```bash
pytest webapp-viewer/test                        # all three engines
pytest webapp-viewer/test --engine webkit        # one engine (repeatable)
pytest webapp-viewer/test --no-build             # skip the Maven step, reuse vcell-client/target
```

Before starting the server, the tests run Maven to compile vcell-client's tests and everything they
depend on (`mvn -pl vcell-client -am test-compile dependency:build-classpath`, about half a minute on a
warm `~/.m2`). The classpath goes to `vcell-client/target/fixture-classpath.txt`. The server then runs
as `java -cp <that classpath> org.vcell.client.viz.FieldViewerFixtureServer webapp-viewer` on a free
loopback port. To look at the fixtures by hand, start it the same way and open the
`http://127.0.0.1:<port>/?sim=<sim>&job=0` it prints.

The browser tests are not in CI. Run them by hand before merging a change to the viewer. The CI job
`webapp-viewer` (`.github/workflows/ci.yml`, not a required check) runs what needs no browser: `npm test`, the
grid parity test (it compiles vcell-client's tests and runs `GridGoldenWriter` first), and
`scripts/check-installer-files.mjs`, which fails when the installer image leaves out a file the page loads.
