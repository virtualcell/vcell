package org.vcell.api.mapping.data;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.arrow.vector.FieldVector;
import org.apache.arrow.vector.Float8Vector;
import org.apache.arrow.vector.IntVector;
import org.apache.arrow.vector.types.pojo.ArrowType;
import org.apache.arrow.vector.types.pojo.Field;
import org.apache.arrow.vector.types.pojo.Schema;
import org.vcell.api.dto.data.ElementCenters;
import org.vcell.api.dto.data.MembraneRegion;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSubdomain;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.VolumeRegion;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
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
 * are null on the wire (style §2.3 rule 1), not the sentinel. The Arrow form (design §2.3) carries the same columns:
 * int32 index columns, nullable float64 metric columns, the mesh's id and version in the schema metadata; both forms
 * are encoded from the same primitive arrays ({@link #volumeElementRegions}, {@link MembraneTable}), and
 * {@link #volumeElementsFromArrow}/{@link #membraneElementsFromArrow} read a stream back into the JSON form's records.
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

    /** The int32 columns of the membrane element table, in table order; the others are float64 metrics. */
    public static final List<String> MEMBRANE_INT_COLUMNS = List.of(INSIDE, OUTSIDE, REGION, N0, N1, N2, N3);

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
        return volumeElementsToDto(volumeElementRegions(mesh), meshId, meshVersion);
    }

    /** Domain to wire: the volume element table of {@link #volumeElementRegions}. */
    public static MeshVolumeElements volumeElementsToDto(int[] regions, String meshId, String meshVersion) {
        return new MeshVolumeElements(meshId, meshVersion, regions.length, ints(regions));
    }

    /**
     * The volume region of every volume element of a finite volume mesh, in element index order: the volume element
     * table's one column, in a new array.
     *
     * @throws IllegalArgumentException for a mesh {@link #toDto} does not map with tables
     */
    public static int[] volumeElementRegions(CartesianMesh mesh) {
        requireRepresentable(mesh);
        return CartesianMeshFactory.volumeElementRegions(mesh);
    }

    /**
     * Domain to wire: the membrane element table of a finite volume mesh, with the columns asked for.
     *
     * @param columns the columns ({@link #MEMBRANE_COLUMNS}); null or empty for all
     * @throws IllegalArgumentException for an unknown column, or a mesh {@link #toDto} does not map with tables
     */
    public static MeshMembraneElements membraneElementsToDto(CartesianMesh mesh, String meshId, String meshVersion,
                                                             Collection<String> columns) {
        return membraneElementsToDto(membraneTable(mesh, columns), meshId, meshVersion);
    }

    /** Domain to wire: a {@link MembraneTable}'s columns as the JSON form's column-major table. */
    public static MeshMembraneElements membraneElementsToDto(MembraneTable t, String meshId, String meshVersion) {
        return new MeshMembraneElements(meshId, meshVersion, t.count,
                intColumn(t, INSIDE), intColumn(t, OUTSIDE), intColumn(t, REGION),
                intColumn(t, N0), intColumn(t, N1), intColumn(t, N2), intColumn(t, N3),
                metricColumn(t, AREA), metricColumn(t, NORMAL_X), metricColumn(t, NORMAL_Y), metricColumn(t, NORMAL_Z),
                metricColumn(t, CENTROID_X), metricColumn(t, CENTROID_Y), metricColumn(t, CENTROID_Z));
    }

    /**
     * The columns of a membrane element table as primitive arrays, built once from the mesh for one response, so the
     * JSON and Arrow forms are encoded from the same arrays. Holds only the columns asked for. The metric columns
     * ({@code area}, normal, centroid) are missing together at an element whose results stored no metrics.
     */
    public static final class MembraneTable {
        private final int count;
        private final Set<String> columns;
        private final Map<String, int[]> ints;
        private final Map<String, double[]> metrics;
        private final BitSet noMetrics;

        private MembraneTable(int count, Set<String> columns, Map<String, int[]> ints, Map<String, double[]> metrics,
                              BitSet noMetrics) {
            this.count = count;
            this.columns = Collections.unmodifiableSet(columns);
            this.ints = ints;
            this.metrics = metrics;
            this.noMetrics = noMetrics;
        }

        /** The number of rows: the mesh's membrane elements. */
        public int count() {
            return count;
        }

        /** The columns held, in table order. */
        public Set<String> columns() {
            return columns;
        }
    }

    /**
     * The membrane element table of a finite volume mesh, with the columns asked for, as primitive arrays. Reads the
     * membrane elements from the mesh's field, never inflating it (design row 3 (a)).
     *
     * @param columns the columns ({@link #MEMBRANE_COLUMNS}); null or empty for all
     * @throws IllegalArgumentException for an unknown column, or a mesh {@link #toDto} does not map with tables
     */
    public static MembraneTable membraneTable(CartesianMesh mesh, Collection<String> columns) {
        requireRepresentable(mesh);
        Set<String> want = membraneColumns(columns);
        MembraneElement[] elements = CartesianMeshFactory.membraneElements(mesh);
        int n = elements == null ? 0 : elements.length;
        Map<String, int[]> ints = new HashMap<>();
        Map<String, double[]> metrics = new HashMap<>();
        for (String c : want) {
            if (MEMBRANE_INT_COLUMNS.contains(c)) {
                ints.put(c, c.equals(REGION) ? CartesianMeshFactory.membraneElementRegions(mesh) : new int[n]);
            } else {
                metrics.put(c, new double[n]);
            }
        }
        int[] inside = ints.get(INSIDE), outside = ints.get(OUTSIDE);
        int[][] neighbors = {ints.get(N0), ints.get(N1), ints.get(N2), ints.get(N3)};
        double[] area = metrics.get(AREA), nx = metrics.get(NORMAL_X), ny = metrics.get(NORMAL_Y),
                nz = metrics.get(NORMAL_Z), cx = metrics.get(CENTROID_X), cy = metrics.get(CENTROID_Y),
                cz = metrics.get(CENTROID_Z);
        BitSet noMetrics = new BitSet(n);
        for (int i = 0; i < n; i++) {
            MembraneElement e = elements[i];
            if (inside != null) inside[i] = e.getInsideVolumeIndex();
            if (outside != null) outside[i] = e.getOutsideVolumeIndex();
            int[] nb = e.getMembraneNeighborIndexes();
            if (nb != null && nb.length > 4) {
                throw new IllegalArgumentException("membrane element " + i + " has " + nb.length + " neighbours");
            }
            for (int k = 0; k < 4; k++) {
                if (neighbors[k] != null) {
                    neighbors[k][i] = nb != null && k < nb.length ? nb[k] : MembraneElement.NEIGHBOR_UNDEFINED;
                }
            }
            if (e.getArea() == MembraneElement.AREA_UNDEFINED) {
                noMetrics.set(i);
                continue;
            }
            // MembraneElement exposes its floats only as doubles of them; each converts back exactly
            if (area != null) area[i] = e.getArea();
            if (nx != null) nx[i] = e.getNormal().getX();
            if (ny != null) ny[i] = e.getNormal().getY();
            if (nz != null) nz[i] = e.getNormal().getZ();
            if (cx != null) cx[i] = e.getCentroid().getX();
            if (cy != null) cy[i] = e.getCentroid().getY();
            if (cz != null) cz[i] = e.getCentroid().getZ();
        }
        return new MembraneTable(n, want, ints, metrics, noMetrics);
    }

    private static List<Integer> intColumn(MembraneTable t, String column) {
        int[] values = t.ints.get(column);
        return values == null ? null : ints(values);
    }

    private static List<Double> metricColumn(MembraneTable t, String column) {
        double[] values = t.metrics.get(column);
        if (values == null) {
            return null;
        }
        Double[] boxed = new Double[values.length];
        for (int i = 0; i < values.length; i++) {
            boxed[i] = t.noMetrics.get(i) ? null : values[i];
        }
        return Collections.unmodifiableList(Arrays.asList(boxed));
    }

    // ------------------------------------------------------------------ the Arrow form (design §2.3)

    /** Schema metadata key of an element table's Arrow stream: the mesh's version (the JSON form's meshVersion). */
    public static final String META_MESH_VERSION = "vcell.meshVersion";

    /**
     * Domain to wire: the volume element table as an Arrow IPC stream: one non-nullable int32 column {@code region},
     * {@code batchRows} rows per record batch (one batch for a mesh of up to {@code batchRows} elements), with
     * {@code vcell.meshId} and {@value #META_MESH_VERSION} in the schema metadata.
     */
    public static ArrowStream volumeElementsToArrow(int[] regions, String meshId, String meshVersion, int batchRows) {
        return table(List.of(ArrowStream.int32Field(REGION)), List.of(regions), null, regions.length, meshId,
                meshVersion, batchRows);
    }

    /**
     * Domain to wire: a {@link MembraneTable} as an Arrow IPC stream: its columns in table order, int32 (not nullable)
     * and float64 (nullable: null where the results stored no metrics), {@code batchRows} rows per record batch, with
     * {@code vcell.meshId} and {@value #META_MESH_VERSION} in the schema metadata.
     */
    public static ArrowStream membraneElementsToArrow(MembraneTable t, String meshId, String meshVersion, int batchRows) {
        List<Field> fields = new ArrayList<>();
        List<Object> arrays = new ArrayList<>();
        for (String c : t.columns) {
            boolean isInt = MEMBRANE_INT_COLUMNS.contains(c);
            fields.add(isInt ? ArrowStream.int32Field(c) : ArrowStream.float64Field(c));
            arrays.add(isInt ? t.ints.get(c) : t.metrics.get(c));
        }
        return table(fields, arrays, t.noMetrics, t.count, meshId, meshVersion, batchRows);
    }

    /** A table of int32 ({@code int[]}) and float64 ({@code double[]}, null where {@code nulls} is set) columns. */
    private static ArrowStream table(List<Field> fields, List<Object> arrays, BitSet nulls, int rows, String meshId,
                                     String meshVersion, int batchRows) {
        if (batchRows < 1) {
            throw new IllegalArgumentException("batchRows must be positive: " + batchRows);
        }
        Map<String, String> metadata = new HashMap<>();
        metadata.put(FieldValuesMapper.META_MESH_ID, meshId);
        if (meshVersion != null) {
            metadata.put(META_MESH_VERSION, meshVersion);
        }
        metadata.put(ArrowStream.BATCH_ROWS_KEY, Integer.toString(batchRows));
        return new ArrowStream(new Schema(fields, metadata), rows, (root, sink) -> {
            int capacity = Math.min(batchRows, rows);
            for (int k = 0; k < arrays.size(); k++) {
                // one buffer for every batch: each batch sets every slot, so nothing needs zeroing again
                if (arrays.get(k) instanceof int[]) {
                    ((IntVector) root.getVector(k)).allocateNew(capacity);
                } else {
                    ((Float8Vector) root.getVector(k)).allocateNew(capacity);
                }
            }
            int offset = 0;
            do {
                int n = Math.min(batchRows, rows - offset);
                for (int k = 0; k < arrays.size(); k++) {
                    if (arrays.get(k) instanceof int[] ints) {
                        IntVector v = (IntVector) root.getVector(k);
                        for (int i = 0; i < n; i++) {
                            v.set(i, ints[offset + i]);
                        }
                        v.setValueCount(n);
                    } else {
                        double[] doubles = (double[]) arrays.get(k);
                        Float8Vector v = (Float8Vector) root.getVector(k);
                        for (int i = 0; i < n; i++) {
                            if (nulls != null && nulls.get(offset + i)) {
                                v.set(i, 0.0);   // not the previous batch's value (see ArrowStream.float64Column)
                                v.setNull(i);
                            } else {
                                v.set(i, doubles[offset + i]);
                            }
                        }
                        v.setValueCount(n);
                    }
                }
                sink.writeBatch(n);
                offset += n;
            } while (offset < rows);
        });
    }

    /**
     * Wire to domain: the volume element table read from its Arrow stream (through {@link ArrowStream#read}, which
     * checks the declared row count), as the JSON form's record.
     *
     * @throws IOException the stream is malformed, short, or not a volume element table
     */
    public static MeshVolumeElements volumeElementsFromArrow(InputStream in) throws IOException {
        TableReader t = TableReader.read(in);
        List<Integer> region = t.ints.get(REGION);
        if (region == null) {
            throw new IOException("the stream has no " + REGION + " column: not a volume element table");
        }
        return new MeshVolumeElements(t.meshId, t.meshVersion, t.rows, region);
    }

    /**
     * Wire to domain: the membrane element table read from its Arrow stream (through {@link ArrowStream#read}, which
     * checks the declared row count), as the JSON form's record: the columns the stream has, the others null.
     *
     * @throws IOException the stream is malformed, short, or has a column that is not a membrane element column
     */
    public static MeshMembraneElements membraneElementsFromArrow(InputStream in) throws IOException {
        TableReader t = TableReader.read(in);
        for (String c : t.ints.keySet()) {
            if (!MEMBRANE_INT_COLUMNS.contains(c)) {
                throw new IOException("not a membrane element column: " + c);
            }
        }
        for (String c : t.doubles.keySet()) {
            if (!MEMBRANE_COLUMNS.contains(c) || MEMBRANE_INT_COLUMNS.contains(c)) {
                throw new IOException("not a membrane element metric column: " + c);
            }
        }
        return new MeshMembraneElements(t.meshId, t.meshVersion, t.rows,
                t.ints.get(INSIDE), t.ints.get(OUTSIDE), t.ints.get(REGION),
                t.ints.get(N0), t.ints.get(N1), t.ints.get(N2), t.ints.get(N3),
                t.doubles.get(AREA), t.doubles.get(NORMAL_X), t.doubles.get(NORMAL_Y), t.doubles.get(NORMAL_Z),
                t.doubles.get(CENTROID_X), t.doubles.get(CENTROID_Y), t.doubles.get(CENTROID_Z));
    }

    /** An element table's stream read into lists: int32 columns and nullable float64 columns. */
    private static final class TableReader {
        String meshId;
        String meshVersion;
        int rows;
        final Map<String, List<Integer>> ints = new HashMap<>();
        final Map<String, List<Double>> doubles = new HashMap<>();

        static TableReader read(InputStream in) throws IOException {
            TableReader t = new TableReader();
            Schema schema = ArrowStream.read(in, batch -> {
                for (FieldVector v : batch.getFieldVectors()) {
                    String name = v.getField().getName();
                    if (v instanceof IntVector iv) {
                        List<Integer> list = t.ints.computeIfAbsent(name, k -> new ArrayList<>());
                        for (int i = 0; i < batch.getRowCount(); i++) {
                            if (iv.isNull(i)) {
                                throw new IOException("column " + name + " has a null at row " + (list.size()));
                            }
                            list.add(iv.get(i));
                        }
                    } else if (v instanceof Float8Vector fv) {
                        List<Double> list = t.doubles.computeIfAbsent(name, k -> new ArrayList<>());
                        for (int i = 0; i < batch.getRowCount(); i++) {
                            list.add(fv.isNull(i) ? null : fv.get(i));
                        }
                    } else {
                        throw new IOException("column " + name + " is neither int32 nor float64");
                    }
                }
            });
            Map<String, String> md = schema.getCustomMetadata();
            t.meshId = md.get(FieldValuesMapper.META_MESH_ID);
            t.meshVersion = md.get(META_MESH_VERSION);
            t.rows = Math.toIntExact(Long.parseLong(md.get(ArrowStream.ROW_COUNT_KEY)));
            // a column with no batch read (no rows) is still a column of the table
            for (Field f : schema.getFields()) {
                if (f.getType() instanceof ArrowType.Int) {
                    t.ints.computeIfAbsent(f.getName(), k -> new ArrayList<>());
                } else {
                    t.doubles.computeIfAbsent(f.getName(), k -> new ArrayList<>());
                }
            }
            t.ints.replaceAll((k, v) -> Collections.unmodifiableList(v));
            t.doubles.replaceAll((k, v) -> Collections.unmodifiableList(v));
            return t;
        }
    }

    // ------------------------------------------------------------------ request validation (design §2.6)

    /** {@code validation-failed} code: the mesh is not served by v2 (Chombo, FM-8), or has no element tables. */
    public static final String UNSUPPORTED_MESH = org.vcell.api.dto.problem.FieldError.UNSUPPORTED_MESH;

    /**
     * The membrane columns a request's {@code columns} parameter names (comma-separated, in any order; each
     * occurrence of the parameter adds its names), in table order, or the {@code validation-failed} errors:
     * {@link FieldError#REQUIRED} when it names none (FM-3 as noted in step 1: the table has no default set of
     * columns, a caller asks for the ones it uses), {@value FieldValuesMapper#UNKNOWN_NAME} for a name that is not a
     * column. Exactly one of the two results is non-empty.
     */
    public static List<FieldError> validateColumns(List<String> parameters, Set<String> columnsOut) {
        List<FieldError> errors = new ArrayList<>();
        Set<String> named = new LinkedHashSet<>();
        if (parameters != null) {
            for (String p : parameters) {
                if (p == null) {
                    continue;
                }
                for (String name : p.split(",", -1)) {
                    String c = name.trim();
                    if (c.isEmpty()) {
                        continue;
                    }
                    if (!MEMBRANE_COLUMNS.contains(c)) {
                        errors.add(new FieldError("columns", FieldValuesMapper.UNKNOWN_NAME, "'" + c
                                + "' is not a membrane element column; the columns are " + String.join(",", MEMBRANE_COLUMNS) + "."));
                    }
                    named.add(c);
                }
            }
        }
        if (errors.isEmpty() && named.isEmpty()) {
            errors.add(new FieldError("columns", FieldError.REQUIRED, "Name the columns to return, comma-separated, "
                    + "from " + String.join(",", MEMBRANE_COLUMNS) + " (all of them to rebuild the mesh)."));
        }
        if (errors.isEmpty()) {
            columnsOut.addAll(membraneColumns(named));
        }
        return errors;
    }

    /**
     * The {@code validation-failed} errors of a request for a mesh of {@code kind}: {@value #UNSUPPORTED_MESH} for a
     * Chombo mesh (FM-8: its mesh stays on RPC) or one of another kind than finite volume and moving boundary, and,
     * when the request is for an element table, for a moving boundary mesh (served as its structure only) or a finite
     * volume mesh that is not {@code representable} (contour elements, or no regions). Empty when served.
     */
    public static List<FieldError> validateServed(MeshKind kind, boolean representable, boolean elementTable) {
        String why = null;
        if (kind != MeshKind.CARTESIAN && kind != MeshKind.MOVING_BOUNDARY) {
            why = "A " + kind.value() + " mesh is not available here.";
        } else if (kind == MeshKind.CARTESIAN && !representable) {
            why = "This mesh (with contour elements, or without regions) is not available here.";
        } else if (kind == MeshKind.MOVING_BOUNDARY && elementTable) {
            why = "A moving boundary mesh has no element tables: its structure (the grid) is all there is.";
        }
        return why == null ? List.of() : List.of(new FieldError("meshId", UNSUPPORTED_MESH, why));
    }

    /**
     * For {@link #validateServed}: whether a finite volume mesh has the regions and lacks the contour elements this API
     * needs; true for a mesh of another kind, which its kind alone decides.
     */
    public static boolean isRepresentable(CartesianMesh mesh) {
        return kindOf(mesh) != MeshKind.CARTESIAN || CartesianMeshFactory.isRepresentable(mesh);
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
