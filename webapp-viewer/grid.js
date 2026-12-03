/**
 * The finite-volume grid, built in the browser from the mesh tables (docs/api-v2-hosted-viewer-design.md §5, HV-4):
 * a port of `CartesianMeshMapping.fromMeshData` (vcell-core, `org/vcell/vis/mapping/vcell/CartesianMeshMapping.java`)
 * as the desktop's field viewer server calls it for `/grid` (`FieldViewerServer.grid`, `handleGrid`).
 *
 * Its answer has the shape of today's `/grid`, so the viewer's `buildGrid` takes it unchanged and the smoothing
 * stays bit-identical to the pyvcell reference: the same points in the same order with the same doubles, the same
 * cells with the same point indices. A golden test holds it to that, fixture by fixture
 * (`test/js/grid-parity.test.mjs`, fed by `GridGoldenWriter` in vcell-client's tests).
 *
 * What exactness takes, and how the port keeps it:
 * - **Coordinates** are computed as Java computes them, `origin + i*extent/size` (left to right: the product, then
 *   the quotient), so every double is the same IEEE value. A 2D volume grid lies at z = 0, not at the origin's z,
 *   as in Java.
 * - **Point identity** is Java's: two points are one when `String.format("%.8f")` of their x, y and z agree
 *   (`toStringKey`), so points closer than that merge as they do there. {@link javaFixed8} reproduces that
 *   formatting (half-up rounding of the shortest decimal), and since a grid's coordinates are lattice values, it is
 *   evaluated once per lattice line per axis, not per point.
 * - **Order**: points in order of first use; cells in Java's loop order: volume elements in ascending element index
 *   (x fastest), membrane elements in table order, so `field-values?subdomain=` aligns cell for cell (#2371 §2.4).
 *
 * Inputs, in the shapes of #2371 §2.2 (FM-3):
 * - `mesh`: `{ dimension, size: [nx, ny, nz], origin: [x, y, z], extent: [x, y, z],
 *   volumeRegions: [{ index, subdomain }], membraneRegions: [{ index, membrane, insideVolumeRegion, outsideVolumeRegion }] }`
 * - `volumeElements`: `{ region }`, one volume region per volume element
 * - `membraneElements`: `{ inside, outside }` (volume element indexes) per membrane element, in element order
 *
 * No DOM, no vtk: it runs under Node for its tests.
 */

export const VTK_LINE = 3;
export const VTK_QUAD = 9;
export const VTK_VOXEL = 11;

/** The smoothing `/grid` sends with a volume grid (FieldViewerServer: SINC_ITERATIONS, …). */
export const FV_SINC = Object.freeze({ iterations: 16, feature_angle: 120.0, pass_band: 0.05 });

/**
 * Java's `String.format("%.8f", v)` up to the locale's decimal separator, which is all point identity needs: the
 * shortest decimal that reads back as `v` (Java's `FloatingDecimal` digits; JavaScript's `Number#toString` digits),
 * rounded half-up at the eighth decimal. Negative values keep their sign, -0.0 included ("-0.00000000").
 */
export function javaFixed8(v) {
  if (!Number.isFinite(v)) return String(v);
  const negative = v < 0 || Object.is(v, -0);
  const [mantissa, exponent] = Math.abs(v).toExponential().split('e');
  const digits = mantissa.replace('.', '');
  // the value is 0.<digits> × 10^(exponent + 1); keep the digits down to the eighth decimal
  const keep = Number(exponent) + 1 + 8;
  let kept;
  let roundUp;
  if (keep <= 0) {
    kept = '0';
    roundUp = false; // below 0.5e-8: the first dropped digit is a zero
    if (keep === 0) roundUp = digits[0] >= '5';
  } else if (keep >= digits.length) {
    kept = digits + '0'.repeat(keep - digits.length);
    roundUp = false;
  } else {
    kept = digits.slice(0, keep);
    roundUp = digits[keep] >= '5';
  }
  if (roundUp) kept = incrementDecimal(kept);
  kept = kept.padStart(9, '0');
  return `${negative ? '-' : ''}${kept.slice(0, -8)}.${kept.slice(-8)}`;
}

/** "1299" → "1300": one added to a string of decimal digits. */
function incrementDecimal(s) {
  const d = s.split('');
  let i = d.length - 1;
  while (i >= 0 && d[i] === '9') d[i--] = '0';
  if (i < 0) d.unshift('1');
  else d[i] = String(Number(d[i]) + 1);
  return d.join('');
}

/**
 * One axis's lattice: the coordinate of lattice line `n` (`origin + n*extent/size`, as `getVolumeElementBox`), and
 * the identity Java's point key gives it, as the index of the first lattice line that formats the same.
 */
function axisLattice(origin, extent, size, fixed = null) {
  const count = fixed === null ? size + 1 : 1;
  const coord = new Float64Array(count);
  const id = new Int32Array(count);
  const seen = new Map();
  for (let n = 0; n < count; n++) {
    coord[n] = fixed === null ? origin + n * extent / size : fixed;
    const key = javaFixed8(coord[n]);
    if (!seen.has(key)) seen.set(key, n);
    id[n] = seen.get(key);
  }
  return { coord, id, count };
}

/** Points added in order of first use, one per Java point key. */
class PointSet {
  constructor(xs, ys, zs) {
    this.xs = xs;
    this.ys = ys;
    this.zs = zs;
    this.index = new Map();
    this.points = [];
  }

  /** The index of lattice point (i, j, k), added on first use with that lattice point's coordinates. */
  add(i, j, k) {
    const key = (this.xs.id[i] * this.ys.count + this.ys.id[j]) * this.zs.count + this.zs.id[k];
    let p = this.index.get(key);
    if (p === undefined) {
      p = this.points.length / 3;
      this.index.set(key, p);
      this.points.push(this.xs.coord[i], this.ys.coord[j], this.zs.coord[k]);
    }
    return p;
  }
}

const vec3 = (a, what) => {
  if (!a || a.length < 3) throw new Error(`mesh ${what} needs three components`);
  return [Number(a[0]), Number(a[1]), Number(a[2])];
};

/** The volume regions of a compartment subdomain (`MeshRegionInfo.getVolumeRegionIDs`). */
function volumeRegionsOf(mesh, subdomain) {
  return new Set((mesh.volumeRegions ?? []).filter((r) => r.subdomain === subdomain).map((r) => r.index));
}

/** Is `domain` a membrane of this mesh (it has membrane regions), rather than a volume subdomain? */
export function isMembraneDomain(mesh, domain) {
  return (mesh.membraneRegions ?? []).some((r) => r.membrane === domain);
}

/**
 * The finite-volume grid of one domain, in the shape of today's `/grid`:
 * `{ dimension, membrane?, numPoints, points, cellType, cells, elementIndices, domain, sinc? }`. `points` is flat
 * x, y, z; `cells` lists each cell's point indexes; `elementIndices[c]` is cell c's volume or membrane element.
 */
export function buildFiniteVolumeGrid(mesh, volumeElements, membraneElements, domain) {
  const dimension = Number(mesh.dimension);
  const [nx, ny, nz] = vec3(mesh.size, 'size').map((n) => Math.trunc(n));
  const origin = vec3(mesh.origin, 'origin');
  const extent = vec3(mesh.extent, 'extent');
  const membrane = isMembraneDomain(mesh, domain);
  if (!membrane && !(mesh.volumeRegions ?? []).some((r) => r.subdomain === domain)) {
    throw new Error(`no domain '${domain}' in this mesh`);
  }
  if (dimension !== 2 && dimension !== 3) {
    throw new Error(`unsupported: mesh dimension = ${dimension}, volumeDomain = ${!membrane}`);
  }
  const xs = axisLattice(origin[0], extent[0], nx);
  const ys = axisLattice(origin[1], extent[1], ny);
  // a 2D volume grid is drawn at z = 0 (CartesianMeshMapping.fromMesh2DVolume); everything else at its box's z
  const zs = dimension === 2 && !membrane ? axisLattice(0, 0, 1, 0) : axisLattice(origin[2], extent[2], nz);
  const pts = new PointSet(xs, ys, zs);
  const cells = [];
  const elementIndices = [];
  let cellType;

  if (!membrane) {
    const regions = volumeRegionsOf(mesh, domain);
    const region = volumeElements.region;
    cellType = dimension === 2 ? VTK_QUAD : VTK_VOXEL;
    let v = 0;
    for (let k = 0; k < nz; k++) {
      for (let j = 0; j < ny; j++) {
        for (let i = 0; i < nx; i++, v++) {
          if (!regions.has(region[v])) continue;
          if (dimension === 2) {
            // counter-clockwise: (minX, minY), (minX, maxY), (maxX, maxY), (maxX, minY)
            cells.push([pts.add(i, j, 0), pts.add(i, j + 1, 0), pts.add(i + 1, j + 1, 0), pts.add(i + 1, j, 0)]);
          } else {
            // VTK_VOXEL order: x fastest, then y, then z
            cells.push([
              pts.add(i, j, k), pts.add(i + 1, j, k), pts.add(i, j + 1, k), pts.add(i + 1, j + 1, k),
              pts.add(i, j, k + 1), pts.add(i + 1, j, k + 1), pts.add(i, j + 1, k + 1), pts.add(i + 1, j + 1, k + 1),
            ]);
          }
          elementIndices.push(v);
        }
      }
    }
  } else {
    // CartesianMesh.getMembraneElements(domain): the elements from a voxel of the membrane's inside compartment to
    // one of its outside compartment, in element order. The compartments are the membrane regions' (#2371's
    // MembraneRegion names the membrane and its inside and outside volume regions).
    const first = mesh.membraneRegions.find((r) => r.membrane === domain);
    const subdomainOf = new Map((mesh.volumeRegions ?? []).map((r) => [r.index, r.subdomain]));
    const insideRegions = volumeRegionsOf(mesh, subdomainOf.get(first.insideVolumeRegion));
    const outsideRegions = volumeRegionsOf(mesh, subdomainOf.get(first.outsideVolumeRegion));
    const region = volumeElements.region;
    const { inside, outside } = membraneElements;
    cellType = dimension === 2 ? VTK_LINE : VTK_QUAD;
    const nxy = nx * ny;
    for (let m = 0; m < inside.length; m++) {
      const vin = inside[m];
      const vout = outside[m];
      if (!insideRegions.has(region[vin]) || !outsideRegions.has(region[vout])) continue;
      const ii = vin % nx;
      const oi = vout % nx;
      if (dimension === 2) {
        const ij = Math.trunc(vin / nx);
        const oj = Math.trunc(vout / nx);
        let a;
        let b;
        if (ii === oi + 1) { a = [ii, ij]; b = [ii, ij + 1]; } // x-
        else if (oi === ii + 1) { a = [ii + 1, ij + 1]; b = [ii + 1, ij]; } // x+
        else if (ij === oj + 1) { a = [ii, ij]; b = [ii + 1, ij]; } // y-
        else if (oj === ij + 1) { a = [ii + 1, ij + 1]; b = [ii, ij + 1]; } // y+
        else throw new Error(`inside/outside volume indices not reconciled in membraneElement ${m} in domain ${domain}`);
        cells.push([pts.add(a[0], a[1], 0), pts.add(b[0], b[1], 0)]);
      } else {
        const ij = Math.trunc((vin % nxy) / nx);
        const ik = Math.trunc(vin / nxy);
        const oj = Math.trunc((vout % nxy) / nx);
        const ok = Math.trunc(vout / nxy);
        const [i0, i1, j0, j1, k0, k1] = [ii, ii + 1, ij, ij + 1, ik, ik + 1];
        let q;
        if (ii === oi + 1) q = [[i0, j0, k0], [i0, j0, k1], [i0, j1, k1], [i0, j1, k0]]; // x-
        else if (oi === ii + 1) q = [[i1, j0, k0], [i1, j1, k0], [i1, j1, k1], [i1, j0, k1]]; // x+
        else if (ij === oj + 1) q = [[i0, j0, k0], [i1, j0, k0], [i1, j0, k1], [i0, j0, k1]]; // y-
        else if (oj === ij + 1) q = [[i0, j1, k0], [i0, j1, k1], [i1, j1, k1], [i1, j1, k0]]; // y+
        else if (ik === ok + 1) q = [[i0, j0, k0], [i0, j1, k0], [i1, j1, k0], [i1, j0, k0]]; // z-
        else if (ok === ik + 1) q = [[i0, j0, k1], [i1, j0, k1], [i1, j1, k1], [i0, j1, k1]]; // z+
        else throw new Error(`inside/outside volume indices not reconciled in membraneElement ${m} in domain ${domain}`);
        cells.push(q.map(([i, j, k]) => pts.add(i, j, k)));
      }
      elementIndices.push(m);
    }
  }
  if (!cells.length) {
    throw new Error('mesh has neither voxels nor polygons; 1D runs are not supported by the field viewer');
  }
  const grid = {
    dimension,
    ...(membrane ? { membrane: true } : {}),
    numPoints: pts.points.length / 3,
    points: pts.points,
    cellType,
    cells,
    elementIndices: Int32Array.from(elementIndices),
    domain,
  };
  if (!membrane) grid.sinc = { ...FV_SINC };
  return grid;
}
