package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.MembraneElement;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;

/**
 * Reads a dataset's mesh for a response (docs/api-v2-field-values-mesh-design.md §2.1 #4-#6, §2.2, §4.3, §5.2; build
 * step 5), for {@link SimulationDataStore}: the structure ({@link #mesh}) and the element tables ({@link #table}).
 *
 * <p><b>The read path</b>, after resolution (the database steps), all of it on one storage worker (with a secondary
 * permit for a dataset not on primary storage):
 * <ol>
 *   <li>the dataset's {@code DatasetInfo} (cached by its {@code resultsVersion}), whose {@code meshes} name the meshes
 *       it has: another {@code meshId}, or none (non-spatial and COMSOL results, or no saved time yet), is
 *       {@code 404 not-found}; a Chombo mesh (FM-8), and a moving boundary mesh's element tables, are
 *       {@code 400 validation-failed} {@code unsupported-mesh};</li>
 *   <li>the mesh's version from {@code stat}s of its files, <b>before</b> the mesh is read, so content read after a
 *       change is never labelled with the version from before it;</li>
 *   <li>the mesh, as the {@code Cachetable} holds it, read without changing it (row 3 (a)): only through
 *       {@code CartesianMeshFactory} and {@code MeshMapper}, which never inflate a mesh that has its fields;</li>
 *   <li>for a table: its size from the mesh, so a table of more rows than {@code vcell.api.data.field-max-values} is
 *       {@code 413 too-large}, and a JSON form of more values (rows × columns) than {@code vcell.api.data.json-max-values}
 *       too, before anything is built; then the memory reservation ({@link ByteReservations}, the field reads' budget):
 *       the table's primitive columns, and the JSON form's boxed values or the Arrow form's off-heap batch.</li>
 * </ol>
 *
 * <p><b>Versions</b> (§5.2): {@code meshVersion} hashes the data simulation, the job, the latest task id, the mesh id
 * and the {@code stat}s of {@code .mesh}, {@code .meshmetrics} and {@code .subdomains} (a moving boundary run's
 * {@code .h5}); it is the structure's {@code ETag}, and every table carries it so the desktop never stitches tables of
 * two versions together. A table's {@code ETag} adds the table, its columns and the representation, since one URL
 * answers JSON and Arrow.
 *
 * <p>No cache of its own: the tables are built from the mesh the {@code Cachetable} already holds, in one pass over its
 * elements, so a cache would hold a second copy of what the mesh holds.
 */
public final class MeshReader {

    /** Changes whenever the structure built from the same files changes: every {@code meshVersion} changes. */
    static final String MESH_VERSION = "mesh/1";

    /** Changes whenever a table's representation of the same mesh changes: every table {@code ETag} changes. */
    static final String TABLE_REPRESENTATION_VERSION = "mesh-elements/1";

    /** An element table of a mesh, by its path segment. */
    public enum Table {
        VOLUME("volume-elements"),
        MEMBRANE("membrane-elements");

        private final String path;

        Table(String path) {
            this.path = path;
        }

        public String path() {
            return path;
        }
    }

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final long maxRows;
    private final long jsonMaxValues;
    private final int batchRows;

    /**
     * @param maxRows       {@code vcell.api.data.field-max-values}: the most rows of a table
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}: the most values (rows × columns) of the JSON form
     * @param batchRows     rows per Arrow record batch ({@link ArrowStream#DEFAULT_BATCH_VALUES})
     */
    public MeshReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                      Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxRows,
                      long jsonMaxValues, int batchRows) {
        if (maxRows < 1 || jsonMaxValues < 0 || batchRows < 1) {
            throw new IllegalArgumentException("mesh limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.maxRows = maxRows;
        this.jsonMaxValues = jsonMaxValues;
        this.batchRows = batchRows;
    }

    // ------------------------------------------------------------------ reads

    /**
     * The structure of mesh {@code meshId} (#4).
     *
     * @throws ProblemException {@code not-found}, {@code validation-failed} ({@code unsupported-mesh}),
     *                          {@code no-results}, or {@code 503} with {@code Retry-After}
     */
    public Mesh mesh(ResolvedDataset dataset, String meshId) throws DataAccessException {
        return onStorage(dataset, "mesh " + meshId + " of " + dataset, () -> {
            DatasetStorage store = storage.get();
            MeshSummary summary = served(infos.info(dataset), meshId, false);
            String version = requiredMeshVersion(store, dataset, summary.meshId());
            CartesianMesh mesh = readMesh(store, dataset, false);
            return MeshMapper.toDto(mesh, summary.meshId(), version);
        });
    }

    /**
     * The {@code meshVersion} (the structure's {@code ETag}) {@link #mesh} would answer, for a conditional request
     * (§4.2): the dataset's {@code info} (cached by its {@code resultsVersion}) must list the mesh and this API serve it
     * ({@link #served}, the same {@code 404}/{@code 400} as the read), then the version from {@code stat}s; the mesh
     * itself is not read. Null for a mesh id the dataset cannot have, or no results files: a version never issued never
     * matches. (#2407 review: without the served check, an ETag would revalidate a mesh no longer served.)
     *
     * @param elementTable whether the request is for an element table (a moving boundary mesh has none)
     */
    public String meshVersion(ResolvedDataset dataset, String meshId, boolean elementTable) throws DataAccessException {
        if (!MeshMapper.MESH_ID.equals(meshId)) {
            return null;
        }
        return onStorage(dataset, "mesh version of " + dataset, () -> {
            served(infos.info(dataset), meshId, elementTable);
            return meshVersionOnWorker(storage.get(), dataset, meshId);
        });
    }

    /** {@link #meshVersion(ResolvedDataset, String, boolean)} for the structure. */
    public String meshVersion(ResolvedDataset dataset, String meshId) throws DataAccessException {
        return meshVersion(dataset, meshId, false);
    }

    /**
     * An element table of mesh {@code meshId} (#5, #6) for a response in {@code form}, holding the response's memory
     * reservation (the caller releases it, {@link MeshTableRead}).
     *
     * @param columns the membrane table's columns, in table order (validated by the endpoint); ignored for the volume
     *                table, which has one
     * @throws ProblemException as {@link #mesh}, and {@code too-large}, or {@code 503} with no memory reservation free
     */
    public MeshTableRead table(ResolvedDataset dataset, String meshId, Table table, Set<String> columns,
                               BulkRepresentations.Form form) throws DataAccessException {
        String what = table.path() + " of mesh " + meshId + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> tableOnWorker(dataset, meshId, table, columns, form, reservation));
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    private MeshTableRead tableOnWorker(ResolvedDataset dataset, String meshId, Table table, Set<String> columns,
                                        BulkRepresentations.Form form, ByteReservations.Reservation reservation)
            throws DataAccessException {
        DatasetStorage store = storage.get();
        MeshSummary summary = served(infos.info(dataset), meshId, true);
        String meshVersion = requiredMeshVersion(store, dataset, summary.meshId());
        CartesianMesh mesh = readMesh(store, dataset, true);
        // the size from the mesh, before anything is built
        long rows;
        int intColumns, metricColumns;
        if (table == Table.VOLUME) {
            rows = mesh.getISize().getXYZ();
            intColumns = 1;
            metricColumns = 0;
        } else {
            MembraneElement[] elements = CartesianMeshFactory.membraneElements(mesh);
            rows = elements == null ? 0 : elements.length;
            intColumns = (int) columns.stream().filter(MeshMapper.MEMBRANE_INT_COLUMNS::contains).count();
            metricColumns = columns.size() - intColumns;
        }
        if (rows > maxRows) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The table has " + rows + " rows, over the limit of "
                    + maxRows + " for one response. Export the results instead.");
        }
        long values = rows * (intColumns + metricColumns);
        if (form == BulkRepresentations.Form.JSON && values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The table has " + values + " values (" + rows + " rows of "
                    + (intColumns + metricColumns) + " columns), over the JSON limit of " + jsonMaxValues + ". Ask for it as "
                    + ArrowStream.MEDIA_TYPE + " (the Accept header), or for fewer columns.");
        }
        reservation.resize(reservedBytes(rows, intColumns, metricColumns, form, batchRows));
        String tableVersion = tableVersion(meshVersion, table, columns, form);
        if (table == Table.VOLUME) {
            return new MeshTableRead(table, summary.meshId(), meshVersion, tableVersion, MeshMapper.volumeElementRegions(mesh),
                    null, reservation, batchRows);
        }
        return new MeshTableRead(table, summary.meshId(), meshVersion, tableVersion, null,
                MeshMapper.membraneTable(mesh, columns), reservation, batchRows);
    }

    // ------------------------------------------------------------------ checks

    /**
     * The summary of mesh {@code meshId} in the dataset's {@code info}, if this API serves it for the request.
     *
     * @throws ProblemException {@code not-found} for a mesh the dataset does not list; {@code validation-failed}
     *                          ({@code unsupported-mesh}) for one it does not serve
     */
    static MeshSummary served(DatasetInfo info, String meshId, boolean elementTable) {
        MeshSummary summary = null;
        if (info.meshes() != null) {
            for (MeshSummary m : info.meshes()) {
                if (m.meshId().equals(meshId)) {
                    summary = m;
                }
            }
        }
        if (summary == null) {
            throw new ProblemException(ProblemType.NOT_FOUND, info.meshes() == null
                    ? "These results have no mesh: they are not spatial."
                    : "These results have no mesh '" + meshId + "'" + (info.meshes().isEmpty() ? " (no time is saved yet)." : "."));
        }
        // the kind alone decides here; whether a finite volume mesh is representable is known once it is read
        requireServed(MeshMapper.validateServed(summary.kind(), true, elementTable));
        return summary;
    }

    /** The shared mesh, never changed; refused when this API does not represent it after all. */
    private static CartesianMesh readMesh(DatasetStorage store, ResolvedDataset dataset, boolean elementTable)
            throws DataAccessException {
        CartesianMesh mesh = store.mesh(dataset.dataIdentifier());
        requireServed(MeshMapper.validateServed(MeshMapper.kindOf(mesh), MeshMapper.isRepresentable(mesh), elementTable));
        return mesh;
    }

    private static void requireServed(List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
        }
    }

    /**
     * The bytes a table's response holds: its primitive columns (4 bytes a row per int32 column, 8 per metric column and
     * the metrics' null bits), and the JSON form's boxed values ({@value FieldReader#JSON_BYTES_PER_VALUE} bytes each)
     * or the Arrow form's off-heap record batch (one vector per column, each rounded up as Arrow allocates it).
     */
    static long reservedBytes(long rows, int intColumns, int metricColumns, BulkRepresentations.Form form, int batchRows) {
        long bytes = 4 * rows * intColumns + 8 * rows * metricColumns + (metricColumns > 0 ? rows / 8 + 8 : 0);
        if (form == BulkRepresentations.Form.JSON) {
            return bytes + FieldReader.JSON_BYTES_PER_VALUE * rows * (intColumns + metricColumns);
        }
        return bytes + intColumns * FieldReader.arrowVectorBytes(rows, batchRows, 4)
                + metricColumns * FieldReader.arrowVectorBytes(rows, batchRows, 8);
    }

    // ------------------------------------------------------------------ versions (§5.2)

    private static String meshVersionOnWorker(DatasetStorage store, ResolvedDataset dataset, String meshId)
            throws DataAccessException {
        String fingerprint = store.meshFingerprint(dataset.dataIdentifier());
        return fingerprint == null ? null : meshVersion(dataset, meshId, fingerprint);
    }

    /** The version of a mesh about to be read: its results files are there, as its {@code info} was just read. */
    private static String requiredMeshVersion(DatasetStorage store, ResolvedDataset dataset, String meshId)
            throws DataAccessException {
        String version = meshVersionOnWorker(store, dataset, meshId);
        if (version == null) {
            throw new ProblemException(ProblemType.NO_RESULTS, "Simulation " + dataset.simulationKey()
                    + " has no results for job " + dataset.jobIndex() + ".");
        }
        return version;
    }

    /** The mesh's version: the data simulation, job, task, mesh id and its files' {@code stat}s. 16 hex digits. */
    static String meshVersion(ResolvedDataset dataset, String meshId, String meshFingerprint) {
        return hash(MESH_VERSION, dataset.dataSimulationKey().toString(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), meshId, meshFingerprint);
    }

    /**
     * A table's {@code ETag}: the mesh's version, the table, its columns (put in table order here, so the same columns
     * asked in another order are the same representation) and the representation.
     */
    static String tableVersion(String meshVersion, Table table, Set<String> columns, BulkRepresentations.Form form) {
        return hash(TABLE_REPRESENTATION_VERSION, meshVersion, table.path(),
                table == Table.VOLUME ? MeshMapper.REGION : String.join(",", MeshMapper.membraneColumns(columns)),
                form.name());
    }

    private static String hash(String... parts) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        VCSimulationDataIdentifier id = dataset.dataIdentifier();
        return w.call(dataset.share(), what, () -> store.onPrimary(id) ? read.call() : w.onSecondary(what, read));
    }
}
