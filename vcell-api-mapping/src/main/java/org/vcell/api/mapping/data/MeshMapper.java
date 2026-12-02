package org.vcell.api.mapping.data;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.vcell.api.dto.data.ElementCenters;
import org.vcell.api.dto.data.MembraneRegion;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSubdomain;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.VolumeRegion;
import org.vcell.util.Extent;
import org.vcell.util.ISize;
import org.vcell.util.Origin;

import cbit.vcell.math.MathException;
import cbit.vcell.math.MathFormatException;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;
import cbit.vcell.solvers.MembraneElement;
import cbit.vcell.solvers.SubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.CompartmentSubdomainInfo;
import cbit.vcell.solvers.SubdomainInfo.MembraneSubdomainInfo;

/**
 * Maps a dataset's mesh between the wire ({@link Mesh} and its element tables {@link MeshVolumeElements},
 * {@link MeshMembraneElements}) and the {@link CartesianMesh} that RPC {@code getMesh} (D5) answers
 * (docs/api-v2-field-values-mesh-design.md §2.2, §2.5, FM-3).
 *
 * <p>The server maps a finite volume mesh to its structure and two tables, and a moving boundary mesh to its
 * structure alone; Chombo meshes stay on RPC (FM-8). The desktop rebuilds the same {@link CartesianMesh} from the
 * three (through {@link CartesianMeshFactory}) or the {@link CartesianMeshMovingBoundary} from the structure.
 *
 * <p>Element tables are column-major in JSON: one array per column, one entry per element in element index order.
 * Membrane metrics (area, normal, centroid) that the results did not store ({@link MembraneElement#AREA_UNDEFINED})
 * are null on the wire (style §2.3 rule 1), not the sentinel.
 */
public final class MeshMapper {

    /** The id of a dataset's one mesh: every family in this group has one mesh for all its times. */
    public static final String MESH_ID = "0";

    /** VCell's fixed length unit. */
    public static final String LENGTH_UNIT = "um";

    public static final String INSIDE = "inside";
    public static final String OUTSIDE = "outside";
    public static final String REGION = "region";
    public static final String N0 = "n0";
    public static final String N1 = "n1";
    public static final String N2 = "n2";
    public static final String N3 = "n3";
    public static final String AREA = "area";
    public static final String NORMAL_X = "normalX";
    public static final String NORMAL_Y = "normalY";
    public static final String NORMAL_Z = "normalZ";
    public static final String CENTROID_X = "centroidX";
    public static final String CENTROID_Y = "centroidY";
    public static final String CENTROID_Z = "centroidZ";

    /** Every column of the membrane element table, in the order the table lists them. */
    public static final List<String> MEMBRANE_COLUMNS = List.of(INSIDE, OUTSIDE, REGION, N0, N1, N2, N3, AREA,
            NORMAL_X, NORMAL_Y, NORMAL_Z, CENTROID_X, CENTROID_Y, CENTROID_Z);

    private MeshMapper() {
    }

    // ------------------------------------------------------------------ enums and small values

    /** Domain to wire: the kind of a mesh. */
    public static MeshKind kindOf(CartesianMesh mesh) {
        if (mesh instanceof CartesianMeshChombo) {
            return MeshKind.CHOMBO;
        }
        if (mesh instanceof CartesianMeshMovingBoundary) {
            return MeshKind.MOVING_BOUNDARY;
        }
        return MeshKind.CARTESIAN;
    }

    /**
     * How a mesh of this kind places its volume elements: the finite volume solvers on nodes (FM-6,
     * {@link CartesianMesh#getCoordinate}), the moving boundary solver on cell centres
     * ({@link CartesianMeshMovingBoundary#getCoordinate}).
     */
    public static ElementCenters elementCentersOf(MeshKind kind) {
        return switch (kind) {
            case CARTESIAN -> ElementCenters.NODES;
            case MOVING_BOUNDARY, CHOMBO -> ElementCenters.CELL_CENTERS;
            case UNKNOWN -> ElementCenters.UNKNOWN;
        };
    }

    /** Domain to wire: [x, y, z]. */
    static List<Double> toList(Origin origin) {
        return List.of(origin.getX(), origin.getY(), origin.getZ());
    }

    /** Domain to wire: [x, y, z]. */
    static List<Double> toList(Extent extent) {
        return List.of(extent.getX(), extent.getY(), extent.getZ());
    }

    /**
     * The membrane columns a request names, in table order: all of them for null or an empty collection.
     *
     * @throws IllegalArgumentException for a name that is not a column
     */
    public static Set<String> membraneColumns(Collection<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return new LinkedHashSet<>(MEMBRANE_COLUMNS);
        }
        for (String c : requested) {
            if (!MEMBRANE_COLUMNS.contains(c)) {
                throw new IllegalArgumentException("not a membrane element column: " + c);
            }
        }
        Set<String> set = new LinkedHashSet<>();
        for (String c : MEMBRANE_COLUMNS) {
            if (requested.contains(c)) {
                set.add(c);
            }
        }
        return set;
    }

    // ------------------------------------------------------------------ domain to wire

    /**
     * Domain to wire: the structure of a finite volume or moving boundary mesh.
     *
     * @throws IllegalArgumentException for a Chombo mesh (FM-8), or a finite volume mesh this API does not
     *                                  represent (contour elements, or no regions)
     */
    public static Mesh toDto(CartesianMesh mesh, String meshId, String meshVersion) {
        MeshKind kind = kindOf(mesh);
        List<Integer> size = List.of(mesh.getSizeX(), mesh.getSizeY(), mesh.getSizeZ());
        List<Double> origin = toList(mesh.getOrigin());
        List<Double> extent = toList(mesh.getExtent());
        int volumeCount = mesh.getSizeX() * mesh.getSizeY() * mesh.getSizeZ();
        switch (kind) {
            case MOVING_BOUNDARY:
                return new Mesh(meshId, kind, ((CartesianMeshMovingBoundary) mesh).getDimension(), size, origin,
                        extent, elementCentersOf(kind), volumeCount, 0, List.of(), List.of(), null, meshVersion);
            case CARTESIAN:
                requireRepresentable(mesh);
                break;
            default:
                throw new IllegalArgumentException("a " + kind.value() + " mesh is not served by v2 (FM-8)");
        }
        List<CartesianMeshFactory.VolumeRegion> volumeRegions = CartesianMeshFactory.volumeRegions(mesh);
        SubdomainInfo subdomainInfo = CartesianMeshFactory.subdomainInfo(mesh);
        Map<Integer, Integer> handleOfRegion = new HashMap<>();
        List<VolumeRegion> volumes = new ArrayList<>();
        for (CartesianMeshFactory.VolumeRegion r : volumeRegions) {
            handleOfRegion.put(r.id(), r.subvolumeHandle());
            volumes.add(new VolumeRegion(r.id(), r.subdomain(), r.volume(), r.subvolumeHandle()));
        }
        List<MembraneRegion> membranes = new ArrayList<>();
        for (CartesianMeshFactory.MembraneRegion r : CartesianMeshFactory.membraneRegions(mesh)) {
            membranes.add(new MembraneRegion(r.id(), membraneName(subdomainInfo, handleOfRegion.get(r.insideVolumeRegion()),
                    handleOfRegion.get(r.outsideVolumeRegion())), r.insideVolumeRegion(), r.outsideVolumeRegion(), r.area()));
        }
        return new Mesh(meshId, kind, mesh.getGeometryDimension(), size, origin, extent, elementCentersOf(kind),
                volumeCount, membraneCount(mesh), List.copyOf(volumes), List.copyOf(membranes),
                subdomainsToDto(subdomainInfo), meshVersion);
    }

    /**
     * Domain to wire: the volume element table of a finite volume mesh.
     *
     * @throws IllegalArgumentException for a mesh {@link #toDto} does not map with tables
     */
    public static MeshVolumeElements volumeElementsToDto(CartesianMesh mesh, String meshId, String meshVersion) {
        requireRepresentable(mesh);
        int[] regions = CartesianMeshFactory.volumeElementRegions(mesh);
        return new MeshVolumeElements(meshId, meshVersion, regions.length, ints(regions));
    }

    /**
     * Domain to wire: the membrane element table of a finite volume mesh, with the columns asked for.
     *
     * @param columns the columns ({@link #MEMBRANE_COLUMNS}); null or empty for all
     * @throws IllegalArgumentException for an unknown column, or a mesh {@link #toDto} does not map with tables
     */
    public static MeshMembraneElements membraneElementsToDto(CartesianMesh mesh, String meshId, String meshVersion,
                                                             Collection<String> columns) {
        requireRepresentable(mesh);
        Set<String> want = membraneColumns(columns);
        MembraneElement[] elements = CartesianMeshFactory.membraneElements(mesh);
        int n = elements == null ? 0 : elements.length;
        int[] inside = new int[n], outside = new int[n];
        int[][] neighbors = new int[4][n];
        Double[][] metrics = new Double[7][n];   // area, normal x y z, centroid x y z
        for (int i = 0; i < n; i++) {
            MembraneElement e = elements[i];
            inside[i] = e.getInsideVolumeIndex();
            outside[i] = e.getOutsideVolumeIndex();
            int[] nb = e.getMembraneNeighborIndexes();
            for (int k = 0; k < 4; k++) {
                neighbors[k][i] = nb != null && k < nb.length ? nb[k] : MembraneElement.NEIGHBOR_UNDEFINED;
            }
            if (nb != null && nb.length > 4) {
                throw new IllegalArgumentException("membrane element " + i + " has " + nb.length + " neighbours");
            }
            if (e.getArea() != MembraneElement.AREA_UNDEFINED) {
                metrics[0][i] = (double) e.getArea();
                // MembraneElement exposes its floats only as doubles of them; each converts back exactly
                metrics[1][i] = e.getNormal().getX();
                metrics[2][i] = e.getNormal().getY();
                metrics[3][i] = e.getNormal().getZ();
                metrics[4][i] = e.getCentroid().getX();
                metrics[5][i] = e.getCentroid().getY();
                metrics[6][i] = e.getCentroid().getZ();
            }
        }
        int[] regions = CartesianMeshFactory.membraneElementRegions(mesh);
        return new MeshMembraneElements(meshId, meshVersion, n,
                want.contains(INSIDE) ? ints(inside) : null,
                want.contains(OUTSIDE) ? ints(outside) : null,
                want.contains(REGION) ? ints(regions) : null,
                want.contains(N0) ? ints(neighbors[0]) : null,
                want.contains(N1) ? ints(neighbors[1]) : null,
                want.contains(N2) ? ints(neighbors[2]) : null,
                want.contains(N3) ? ints(neighbors[3]) : null,
                want.contains(AREA) ? doubles(metrics[0]) : null,
                want.contains(NORMAL_X) ? doubles(metrics[1]) : null,
                want.contains(NORMAL_Y) ? doubles(metrics[2]) : null,
                want.contains(NORMAL_Z) ? doubles(metrics[3]) : null,
                want.contains(CENTROID_X) ? doubles(metrics[4]) : null,
                want.contains(CENTROID_Y) ? doubles(metrics[5]) : null,
                want.contains(CENTROID_Z) ? doubles(metrics[6]) : null);
    }

    private static int membraneCount(CartesianMesh mesh) {
        MembraneElement[] elements = CartesianMeshFactory.membraneElements(mesh);
        return elements == null ? 0 : elements.length;
    }

    private static void requireRepresentable(CartesianMesh mesh) {
        if (kindOf(mesh) != MeshKind.CARTESIAN || !CartesianMeshFactory.isRepresentable(mesh)) {
            throw new IllegalArgumentException("only a finite volume mesh with regions and no contour elements has "
                    + "element tables (a " + kindOf(mesh).value() + " mesh was given)");
        }
    }

    /** The membrane subdomain between two compartments, or null when the results name none. */
    private static String membraneName(SubdomainInfo info, Integer insideHandle, Integer outsideHandle) {
        if (info == null || insideHandle == null || outsideHandle == null) {
            return null;
        }
        try {
            return info.getMembraneSubdomainName(insideHandle, outsideHandle);
        } catch (MathException e) {
            return null;
        }
    }

    private static List<MeshSubdomain> subdomainsToDto(SubdomainInfo info) {
        if (info == null) {
            return null;
        }
        List<MeshSubdomain> list = new ArrayList<>();
        for (CompartmentSubdomainInfo c : info.getCompartmentSubdomainInfos()) {
            list.add(new MeshSubdomain(c.getName(), c.getHandle(), null, null));
        }
        for (MembraneSubdomainInfo m : info.getMembraneSubdomainInfos()) {
            list.add(new MeshSubdomain(m.getName(), null, m.getInsideCompartmentSubdomainInfo().getName(),
                    m.getOutsideCompartmentSubdomainInfo().getName()));
        }
        return List.copyOf(list);
    }

    private static List<Integer> ints(int[] values) {
        return Arrays.stream(values).boxed().toList();
    }

    private static List<Double> doubles(Double[] values) {
        return java.util.Collections.unmodifiableList(Arrays.asList(values.clone()));
    }

    // ------------------------------------------------------------------ wire to domain

    /**
     * Wire to domain: the mesh RPC's {@code getMesh} answers. A finite volume ({@link MeshKind#CARTESIAN}) mesh
     * needs both tables with every column; a moving boundary mesh needs neither.
     *
     * @throws IllegalArgumentException for another kind, a missing table or column, tables of another meshId or
     *                                  meshVersion than the structure, lengths that disagree with the
     *                                  structure, or a membrane metric that is not a float
     */
    public static CartesianMesh toCartesianMesh(Mesh mesh, MeshVolumeElements volumeElements,
                                                MeshMembraneElements membraneElements) {
        ISize size = new ISize(mesh.size().get(0), mesh.size().get(1), mesh.size().get(2));
        Origin origin = new Origin(mesh.origin().get(0), mesh.origin().get(1), mesh.origin().get(2));
        Extent extent = new Extent(mesh.extent().get(0), mesh.extent().get(1), mesh.extent().get(2));
        if (mesh.kind() == MeshKind.MOVING_BOUNDARY) {
            return CartesianMeshMovingBoundary.create(mesh.dimension(), size, origin, extent);
        }
        if (mesh.kind() != MeshKind.CARTESIAN) {
            throw new IllegalArgumentException("cannot rebuild a " + mesh.kind().value() + " mesh");
        }
        if (volumeElements == null || membraneElements == null) {
            throw new IllegalArgumentException("a finite volume mesh needs both element tables");
        }
        // the three reads are separate requests: a mesh that changed between them must not be stitched together
        if (!Objects.equals(mesh.meshId(), volumeElements.meshId()) || !Objects.equals(mesh.meshId(), membraneElements.meshId())
                || !Objects.equals(mesh.meshVersion(), volumeElements.meshVersion())
                || !Objects.equals(mesh.meshVersion(), membraneElements.meshVersion())) {
            throw new IllegalArgumentException("the element tables are not of mesh " + mesh.meshId() + " version "
                    + mesh.meshVersion() + " (volume: " + volumeElements.meshId() + " " + volumeElements.meshVersion()
                    + ", membrane: " + membraneElements.meshId() + " " + membraneElements.meshVersion() + ")");
        }
        if (volumeElements.count() != mesh.volumeElementCount() || volumeElements.region().size() != volumeElements.count()) {
            throw new IllegalArgumentException("the volume element table does not have the mesh's "
                    + mesh.volumeElementCount() + " rows");
        }
        int n = membraneElements.count();
        if (n != mesh.membraneElementCount()) {
            throw new IllegalArgumentException("the membrane element table does not have the mesh's "
                    + mesh.membraneElementCount() + " rows");
        }
        List<List<Integer>> intColumns = Arrays.asList(membraneElements.inside(), membraneElements.outside(),
                membraneElements.region(), membraneElements.n0(), membraneElements.n1(), membraneElements.n2(),
                membraneElements.n3());
        List<List<Double>> metricColumns = Arrays.asList(membraneElements.area(), membraneElements.normalX(),
                membraneElements.normalY(), membraneElements.normalZ(), membraneElements.centroidX(),
                membraneElements.centroidY(), membraneElements.centroidZ());
        for (List<?> column : intColumns) {
            requireColumn(column, n);
        }
        for (List<?> column : metricColumns) {
            requireColumn(column, n);
        }
        MembraneElement[] elements = new MembraneElement[n];
        int[] membraneRegions = new int[n];
        for (int i = 0; i < n; i++) {
            membraneRegions[i] = membraneElements.region().get(i);
            Double area = membraneElements.area().get(i);
            float[] m = new float[7];
            if (area == null) {
                for (List<Double> column : metricColumns) {
                    if (column.get(i) != null) {
                        throw new IllegalArgumentException("membrane element " + i + " has metrics but no area");
                    }
                }
                m[0] = MembraneElement.AREA_UNDEFINED;
            } else {
                for (int k = 0; k < 7; k++) {
                    m[k] = toFloat(metricColumns.get(k).get(i), i);
                }
            }
            try {
                elements[i] = new MembraneElement(i, membraneElements.inside().get(i), membraneElements.outside().get(i),
                        membraneElements.n0().get(i), membraneElements.n1().get(i), membraneElements.n2().get(i),
                        membraneElements.n3().get(i), m[0], m[1], m[2], m[3], m[4], m[5], m[6]);
            } catch (MathFormatException e) {
                throw new IllegalArgumentException("membrane element " + i + ": " + e.getMessage(), e);
            }
        }
        List<CartesianMeshFactory.VolumeRegion> volumes = new ArrayList<>();
        for (VolumeRegion r : mesh.volumeRegions()) {
            volumes.add(new CartesianMeshFactory.VolumeRegion(r.index(), r.subdomainHandle(), r.volume(), r.subdomain()));
        }
        List<CartesianMeshFactory.MembraneRegion> membranes = new ArrayList<>();
        for (MembraneRegion r : mesh.membraneRegions()) {
            membranes.add(new CartesianMeshFactory.MembraneRegion(r.index(), r.insideVolumeRegion(),
                    r.outsideVolumeRegion(), r.area()));
        }
        int[] volumeRegions = volumeElements.region().stream().mapToInt(Integer::intValue).toArray();
        return CartesianMeshFactory.create(size, origin, extent, volumes, membranes, volumeRegions, elements,
                membraneRegions, toSubdomainInfo(mesh.subdomains()));
    }

    private static void requireColumn(List<?> column, int rows) {
        if (column == null) {
            throw new IllegalArgumentException("rebuilding a mesh needs every membrane element column");
        }
        if (column.size() != rows) {
            throw new IllegalArgumentException("a membrane element column has " + column.size() + " rows, not " + rows);
        }
    }

    /** A metric as the float it was stored as; anything else did not come from a server. */
    private static float toFloat(Double value, int element) {
        if (value == null) {
            throw new IllegalArgumentException("membrane element " + element + " has an area but a missing metric");
        }
        float f = value.floatValue();
        if (!Double.isNaN(value) && (double) f != value) {
            throw new IllegalArgumentException("membrane element " + element + ": " + value + " is not a float");
        }
        return f;
    }

    private static SubdomainInfo toSubdomainInfo(List<MeshSubdomain> subdomains) {
        if (subdomains == null) {
            return null;
        }
        List<CompartmentSubdomainInfo> compartments = new ArrayList<>();
        Map<String, CompartmentSubdomainInfo> byName = new HashMap<>();
        for (MeshSubdomain s : subdomains) {
            if (s.handle() != null) {
                CompartmentSubdomainInfo c = new CompartmentSubdomainInfo(s.name(), s.handle());
                compartments.add(c);
                byName.put(s.name(), c);
            }
        }
        List<MembraneSubdomainInfo> membranes = new ArrayList<>();
        for (MeshSubdomain s : subdomains) {
            if (s.handle() == null) {
                CompartmentSubdomainInfo in = byName.get(s.insideSubdomain());
                CompartmentSubdomainInfo out = byName.get(s.outsideSubdomain());
                if (in == null || out == null) {
                    throw new IllegalArgumentException("membrane " + s.name() + " names a compartment the mesh "
                            + "does not list");
                }
                membranes.add(new MembraneSubdomainInfo(s.name(), in, out));
            }
        }
        return new SubdomainInfo(compartments.toArray(new CompartmentSubdomainInfo[0]),
                membranes.toArray(new MembraneSubdomainInfo[0]));
    }
}
