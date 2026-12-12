package org.vcell.restq.v2.data;

import java.io.File;
import java.util.List;
import java.util.Set;

import cbit.vcell.field.FieldFunctionArguments;
import cbit.vcell.math.RowColumnResultSet;
import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.DataSetControllerImpl;
import org.vcell.util.document.TimeSeriesJobResults;
import org.vcell.util.document.TimeSeriesJobSpec;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import org.vcell.util.document.SimResampleInfoProvider;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.util.DataAccessException;

/**
 * Simulation storage as the data area reads it (docs/api-v2-dataset-metadata-design.md §2.7 step 6). Every method may
 * block for as long as storage does, so it is called only on a {@link DataStorageWorkers} thread. The production
 * implementation is {@link SimulationStorage}; tests substitute stand-ins (a stalled storage, one that fails if
 * touched).
 */
public interface DatasetStorage {

    /**
     * Whether the dataset's {@code .log} is on primary storage (new-style name, or job 0's old-style one). Touches primary
     * storage only, so a read can take a secondary permit ({@link DataStorageWorkers#onSecondary}) before it touches
     * secondary storage.
     */
    boolean onPrimary(SimResampleInfoProvider id);

    /**
     * The storage part of the results' version (design §4.2): the length and modification time of the job's {@code .log}
     * and {@code .functions}, found as {@code SimulationData} finds them (primary, then secondary; new-style names, then
     * job 0's old-style ones), and for non-spatial results also of the data file the {@code .log} names, which grows
     * while the run is live when {@code .log} and {@code .functions} were written once at its start.
     *
     * @return null when storage has no results files for the dataset
     */
    String fingerprint(SimResampleInfoProvider id) throws DataAccessException;

    /**
     * The metadata of the dataset's stored results, as D1, D2 (D24), D3, D14 and D25's existence answer it, and which
     * non-spatial tables and Langevin files exist (D7, D8; docs/api-v2-nonspatial-results-design.md §3.4).
     */
    StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException;

    // ------------------------------------------------------------------ fields (docs/api-v2-field-values-mesh-design.md, step 4)

    /**
     * The dataset's mesh, as the data service holds it: the object its {@code Cachetable} keeps, shared by every request
     * for the dataset. <b>Never change it</b>, and read it only through {@code CartesianMeshFactory} and the mappers,
     * which never inflate a mesh that has its fields (design row 3 (a)): {@code getMembraneElements} and
     * {@code getContourElements} inflate whenever their field is null and so replace the fields other threads read.
     */
    default CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no meshes");
    }

    /**
     * The storage part of the mesh's version (field-values design §5.2, {@code meshVersion}), from {@code stat}s only:
     * the length and modification time of the dataset's mesh files, {@code .mesh} (and {@code .mesh.hdf5}),
     * {@code .meshmetrics} and {@code .subdomains}, or a moving boundary run's {@code .h5}.
     *
     * @return null when storage has no results files for the dataset
     */
    default String meshFingerprint(SimResampleInfoProvider id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no meshes");
    }

    /**
     * The storage part of one saved time's version (design §5.2), from {@code stat}s only: the length and modification
     * time of the file the {@code .log} names for {@code time} and of the zip holding it, and of {@code .functions}
     * when {@code function}. A run that saves a later time does not change it, unless that time goes into the same zip.
     *
     * @throws DataAccessException the results have no data at exactly this time
     */
    default String timeFingerprint(SimResampleInfoProvider id, double time, boolean function) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no fields");
    }

    /**
     * What the field data a stored or client function reads ({@code vcField} calls, {@code calls}) adds to its version and
     * to its read's memory (CD-19), from the owner's field data list and {@code stat}s: each distinct call's field data
     * set, looked up by name among the results' owner's as evaluation looks it up, by its key and the {@code stat}s of
     * its files at the call's time; and the size of the blocks evaluation will resample, those whose resampled file
     * ({@code SimulationData.getFieldDataFile}) is missing, each held beside its resampled array.
     *
     * @return {@link FieldDataInputs#NONE} for no calls
     */
    default FieldDataInputs fieldDataInputs(SimResampleInfoProvider id, List<FieldFunctionArguments> calls)
            throws DataAccessException {
        if (calls.isEmpty()) {
            return FieldDataInputs.NONE;
        }
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no field data");
    }

    /** {@link #fieldDataInputs}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class FieldDataInputs {
        public static final FieldDataInputs NONE = new FieldDataInputs("", 0);

        private final String fingerprint;
        private final long resamplingValues;

        public FieldDataInputs(String fingerprint, long resamplingValues) {
            this.fingerprint = fingerprint;
            this.resamplingValues = resamplingValues;
        }

        /** The storage part of the field data's version; empty for no calls. */
        public String fingerprint() {
            return fingerprint;
        }

        /**
         * The values of the field data blocks the read will resample (those whose resampled file is missing), each held
         * beside its resampled array while it is resampled; 0 when every resampled file exists.
         */
        public long resamplingValues() {
            return resamplingValues;
        }
    }

    /**
     * The values of {@code variable} at {@code time}, read from storage into an array of the caller's own, never one a
     * cache shares: a stored variable's block exactly as stored (a Chombo block keeps its sentinel, design row 3 (b)),
     * a stored function evaluated from its arguments' blocks; with the kind the block has, which for a function is the
     * kind its evaluation produced, not always the declared one ({@link StoredField#kind}).
     *
     * @param function whether {@code variable} is one of the functions stored with the results
     */
    default StoredField readField(SimResampleInfoProvider id, String variable, double time, boolean function)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no fields");
    }

    /**
     * The values of the client's own function {@code variable} at {@code time} (field-values design §2.1 #8, build
     * step 7): as {@link #readField} reads a stored function, but evaluated beside the request's functions
     * ({@code clientFunctions}, the desktop's {@code OutputContext}), as RPC {@code getSimDataBlock} evaluates them.
     *
     * @param clientFunctions the request's functions, each after those it uses; empty for none
     * @throws ClientFunctionException storage could not evaluate the function (a symbol it cannot bind, such as a
     *                                 region size the results do not store)
     */
    default StoredField readField(SimResampleInfoProvider id, String variable, double time,
                                  AnnotatedFunction[] clientFunctions) throws DataAccessException {
        if (clientFunctions == null || clientFunctions.length == 0) {
            return readField(id, variable, time, true);
        }
        throw new UnsupportedOperationException(getClass().getSimpleName() + " evaluates no client functions");
    }

    /**
     * {@link #readField}'s answer: the values and the kind of the block storage produced (a class, not a record: no
     * records in v2 code outside the DTOs).
     */
    final class StoredField {
        private final double[] values;
        private final VariableKind kind;

        public StoredField(double[] values, VariableKind kind) {
            this.values = values;
            this.kind = kind;
        }

        /** The values, an array of the caller's own. */
        public double[] values() {
            return values;
        }

        /**
         * The kind of the values, as the block storage produced is labelled ({@code SimDataBlock.getVariableType}): for
         * a function, the kind its evaluation produced, which is not the declared one when the mesh has no elements of
         * the declared kind. {@code DataSetControllerImpl.evaluateFunction} then evaluates it over its arguments' kind,
         * or over every volume element when it has none (Chombo's {@code KFlux_nm_cyt = 1.0}, declared volume-region:
         * Chombo meshes have no region table), as RPC answers it.
         */
        public VariableKind kind() {
            return kind;
        }
    }

    /**
     * A client's function (field-values design §2.1 #8) that storage could not evaluate: an expression error, not a
     * storage failure, so the request is answered {@code 400 validation-failed} ({@code expression-rejected}), not
     * {@code 500}.
     */
    final class ClientFunctionException extends DataAccessException {
        public ClientFunctionException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    // ------------------------------------------------------------------ particles (field-values design §2.1 #9, step 8)

    /**
     * The particle (Smoldyn output) file of one saved time, from {@code stat}s only: the storage part of its version
     * (its name, length and modification time) and its length.
     *
     * @throws DataAccessException the results have no particle file for exactly this time
     */
    default ParticleFile particleFile(SimResampleInfoProvider id, double time) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no particles");
    }

    /**
     * Reads the particles of {@code time} into {@code sink}, one at a time in the file's order, as RPC
     * {@code getParticleDataBlock} reads them ({@code ParticleDataBlock.readParticles}), without holding the file. What
     * the sink throws propagates.
     *
     * @throws DataAccessException the results have no particle file for this time, or it is not a particle file
     */
    default void readParticles(SimResampleInfoProvider id, double time, cbit.vcell.simdata.ParticleDataBlock.ParticleSink sink)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no particles");
    }

    // ------------------------------------------------------------------ the 3D viewer's data (docs/api-v2-3d-viewer-data-design.md)

    /**
     * The variables of the dataset's VTU meshes, as RPC {@code getVtuVarInfos} answers them with an empty
     * {@code OutputContext} (design §4 V1), for Chombo and moving boundary results.
     */
    default org.vcell.vis.io.VtuVarInfo[] vtuVariables(SimResampleInfoProvider id, ResultsFormat format)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no VTU meshes");
    }

    /**
     * The VTU meshes of saved time {@code timeIndex}, as RPC {@code getEmptyVtuMeshFiles} answers them (design §4 V2),
     * written into and read from {@code directory}, never into storage (VD-1). The caller makes the directory and keeps
     * concurrent writers of it apart.
     */
    default org.vcell.vis.io.VtuFileContainer vtuMeshes(SimResampleInfoProvider id, ResultsFormat format, int timeIndex,
                                                        java.io.File directory) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no VTU meshes");
    }

    /**
     * The values of {@code variable} at {@code time}, as RPC {@code getVtuMeshData} answers them with an empty
     * {@code OutputContext} (design §4 V3), reading the index files of {@link #vtuMeshes} in {@code directory} (the
     * caller has written them there first). Null where RPC answers null (a kind the writer has no values of).
     */
    default double[] vtuFieldValues(SimResampleInfoProvider id, ResultsFormat format, org.vcell.vis.io.VtuVarInfo variable,
                                    double time, java.io.File directory) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no VTU meshes");
    }

    /** The Chombo results' {@code .mesh.hdf5} (design §4 M1); null when there is none. */
    default java.io.File chomboMeshFile(SimResampleInfoProvider id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no Chombo meshes");
    }

    /**
     * Whether the dataset has a FEniCSx results bundle ({@code SimID_<key>_<job>_.fenics}) on primary or secondary
     * storage; {@link #onPrimary} answers for the bundle when there is one.
     */
    default boolean hasFenicsBundle(SimResampleInfoProvider id) {
        return false;
    }

    /** Whether the dataset's FEniCSx bundle is on primary storage. */
    default boolean fenicsBundleOnPrimary(SimResampleInfoProvider id) {
        return true;
    }

    /**
     * One file of the dataset's FEniCSx bundle, found as RPC {@code getFenicsBundleFile} finds it (design §4 B1,
     * {@code DataSetControllerImpl.resolveFenicsBundleFile}); null when it does not exist (yet).
     *
     * @throws IllegalArgumentException the path is not a plain relative path
     * @throws DataAccessException      it escapes the bundle or is not a regular file of it, or storage failed
     */
    default java.nio.file.Path fenicsBundleFile(SimResampleInfoProvider id, String relativePath) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no FEniCSx bundles");
    }

    /** RPC {@code getFenicsBundleSamples} with a budget of {@code maxValues} (design §4 B3). */
    default org.vcell.solver.fenics.FenicsSamples fenicsBundleSamples(SimResampleInfoProvider id, String[] arrays,
                                                                      int[] indices, int[] rows, long maxValues)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no FEniCSx bundles");
    }

    /** RPC {@code getFenicsBundleLocatedSamples} with budgets (design §4 B4). */
    default org.vcell.solver.fenics.FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id,
            String meshPath, String coordsPath, String[] arrays, double[] points, boolean snap, int[] rows, long maxValues,
            long maxWork) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no FEniCSx bundles");
    }

    /**
     * {@link #fenicsBundleLocatedSamples(SimResampleInfoProvider, String, String, String[], double[], boolean, int[], long,
     * long)} with the segment's mesh from {@code meshes} (B4's mesh cache, {@link FenicsBundleReader}); by default the
     * mesh is read and parsed as RPC reads it.
     */
    default org.vcell.solver.fenics.FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id,
            org.vcell.solver.fenics.FenicsBundle.MeshLoader meshes, String meshPath, String coordsPath, String[] arrays,
            double[] points, boolean snap, int[] rows, long maxValues, long maxWork) throws DataAccessException {
        return fenicsBundleLocatedSamples(id, meshPath, coordsPath, arrays, points, snap, rows, maxValues, maxWork);
    }

    /**
     * The storage part of a post-processing variable's version (design VD-5): the {@code stat}s of the results'
     * post-processing file, which holds every post-processing variable at every time.
     */
    default String postProcessingFingerprint(SimResampleInfoProvider id) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no post-processing data");
    }

    /**
     * RPC D18 {@code doDataOperation} for this dataset, exactly as the data service answers it
     * ({@code DataSetControllerImpl.doDataOperation}: the post-processing file read by {@code Hdf5DataProcessingReaderPure};
     * null for results that are not a simulation's own data); the post-processing endpoints' only storage read
     * (docs/api-v2-exports-postprocessing-design.md §5). Opens the file on every call: no shared cache (§5.3). One
     * difference: an info operation without statistics ({@code shouldIncludeStatValuesInInfo()} false) is answered
     * without their values ({@code getVariableStatValues()} null), where RPC reads and sends them whatever the flag.
     */
    default cbit.vcell.simdata.DataOperationResults postProcessing(SimResampleInfoProvider id,
                                                                   cbit.vcell.simdata.DataOperation operation)
            throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no post-processing data");
    }

    /** {@link #particleFile}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class ParticleFile {
        private final String fingerprint;
        private final long length;

        public ParticleFile(String fingerprint, long length) {
            this.fingerprint = fingerprint;
            this.length = length;
        }

        /** The file's name, length and modification time. */
        public String fingerprint() {
            return fingerprint;
        }

        /** The file's length in bytes. */
        public long length() {
            return length;
        }
    }

    // ------------------------------------------------------------------ non-spatial results (docs/api-v2-nonspatial-results-design.md)

    /**
     * A non-spatial table's file, from {@code stat}s only (§5.5): the storage part of its version (the length and
     * modification time of its file, of {@code .functions}, and of the results' data file, whose modification time the
     * table reports) and its file's length (the bound of its size, §5.2).
     *
     * @return null when the dataset has no file for the table
     */
    default TableFile tableFile(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no non-spatial tables");
    }

    /**
     * A non-spatial table read as RPC reads it, never through the shared {@code Cachetable} (§5.2): {@code values} as
     * {@code getODEData} reads the results' data file (without the multi-trial statistics file, NS-4), a batch table
     * as {@code getLangevinBatchResultSet} reads its file. Into objects of the caller's own.
     *
     * @return null when the dataset has no file for the table
     * @throws DataAccessException the file cannot be read or parsed
     */
    default RowColumnResultSet readTable(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no non-spatial tables");
    }

    /**
     * A file a non-spatial result serves as stored (§3.2, §3.3), found as RPC finds it, from {@code stat}s only.
     *
     * @return null when the dataset has no such file
     */
    default StoredFile outputFile(SimResampleInfoProvider id, OutputFile which) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no output files");
    }

    // ------------------------------------------------------------------ time series and line scans (D16, D4)

    /**
     * What {@link #timeSeries} would do for {@code spec}, from metadata only (nothing is read): whether the controller
     * takes its special path (whole fields read each time) and RPC's job memory estimate, which its 20 MB rule limits
     * (docs/api-v2-time-series-design.md §5.2).
     *
     * @param numTimes        the saved times the request selects
     * @param clientFunctions the request's functions (the desktop's {@code OutputContext}); empty for none
     */
    default TimeSeriesPlan timeSeriesPlan(SimResampleInfoProvider id, TimeSeriesJobSpec spec, int numTimes,
                                          AnnotatedFunction[] clientFunctions) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no time series");
    }

    /**
     * The values or space statistics of {@code spec} as {@code DataSetControllerImpl.getTimeSeriesValues} computes them
     * (RPC D16), with the request's functions and statistics by {@code rule}.
     *
     * @throws ClientFunctionException storage could not evaluate one of the request's functions
     */
    default TimeSeriesJobResults timeSeries(SimResampleInfoProvider id, TimeSeriesJobSpec spec,
                                            AnnotatedFunction[] clientFunctions,
                                            DataSetControllerImpl.TimeSeriesRule rule) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no time series");
    }

    /**
     * A line scan's values at already sampled elements, as {@code DataSetControllerImpl.getLineScanValues} computes them
     * (RPC D4 after the sampling, TS-4); null when the results have no block for this variable and time.
     *
     * @throws ClientFunctionException storage could not evaluate one of the request's functions
     */
    default double[] lineScan(SimResampleInfoProvider id, String variable, double time, boolean volumeSelection,
                              VariableType selectionType, int[] sampledIndexes, int[] crossings,
                              AnnotatedFunction[] clientFunctions) throws DataAccessException {
        throw new UnsupportedOperationException(getClass().getSimpleName() + " has no line scans");
    }

    /** {@link #timeSeriesPlan}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class TimeSeriesPlan {
        private final boolean special;
        private final long memory;

        public TimeSeriesPlan(boolean special, long memory) {
            this.special = special;
            this.memory = memory;
        }

        /** True when every time's whole fields are read (the controller's special path). */
        public boolean special() {
            return special;
        }

        /** RPC's job memory estimate in bytes ({@code DataSetControllerImpl.timeSeriesMemory}). */
        public long memory() {
            return memory;
        }
    }

    /** The files of {@link #outputFile}. */
    enum OutputFile {
        /** A SpringSaLaD run's trajectory of its first run, the viewer file (D8). */
        LANGEVIN_TRAJECTORY,
        /** The names of the trajectory's sites, {@code SiteIDs.csv} (D8). */
        LANGEVIN_SITE_IDS,
        /** An NFSim run's species list at its end, {@code .species} (D25). */
        NFSIM_SPECIES
    }

    /** {@link #tableFile}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class TableFile {
        private final String fingerprint;
        private final long length;
        private final long modified;

        public TableFile(String fingerprint, long length, long modified) {
            this.fingerprint = fingerprint;
            this.length = length;
            this.modified = modified;
        }

        /** The table file's, {@code .functions}' and the data file's names, lengths and modification times. */
        public String fingerprint() {
            return fingerprint;
        }

        /** The table file's length in bytes. */
        public long length() {
            return length;
        }

        /** The results' data file's modification time (RPC's {@code ODEDataInfo}), in ms since the epoch. */
        public long modified() {
            return modified;
        }
    }

    /** {@link #outputFile}'s answer (a class, not a record: no records in v2 code outside the DTOs). */
    final class StoredFile {
        private final File file;
        private final String fingerprint;
        private final long length;

        public StoredFile(File file, String fingerprint, long length) {
            this.file = file;
            this.fingerprint = fingerprint;
            this.length = length;
        }

        /** The file, to be read only on a storage worker or by the response that streams it. */
        public File file() {
            return file;
        }

        /** The file's name, length and modification time. */
        public String fingerprint() {
            return fingerprint;
        }

        /** The file's length in bytes. */
        public long length() {
            return length;
        }
    }

    /** What {@link #read} found, in domain types; mapped to the wire by {@code DatasetInfoMapper}. */
    final class StoredMetadata {
        final ResultsFormat format;
        final double[] times;
        final DataIdentifier[] identifiers;
        final AnnotatedFunction[] functions;
        final boolean particles;
        final boolean nfsimMolecularConfigurations;
        /** The Langevin batch tables whose files exist (non-spatial IDA results only). */
        final Set<NonSpatialTableId> batchTables;
        final boolean langevinTrajectory;
        final boolean langevinSiteIds;
        /**
         * Whether the results have VTU meshes (3D viewer design §7): Chombo results saved in Chombo's format, and moving
         * boundary results.
         */
        final boolean vtu;
        /**
         * Whether the run saved post-processing results: the file RPC D18 ({@code doDataOperation}) reads
         * (docs/api-v2-exports-postprocessing-design.md §5.1).
         */
        final boolean postProcessing;

        public StoredMetadata(ResultsFormat format, double[] times, DataIdentifier[] identifiers, AnnotatedFunction[] functions,
                              boolean particles, boolean nfsimMolecularConfigurations) {
            this(format, times, identifiers, functions, particles, nfsimMolecularConfigurations, Set.of(), false, false);
        }

        /** Without VTU meshes. */
        public StoredMetadata(ResultsFormat format, double[] times, DataIdentifier[] identifiers, AnnotatedFunction[] functions,
                              boolean particles, boolean nfsimMolecularConfigurations, Set<NonSpatialTableId> batchTables,
                              boolean langevinTrajectory, boolean langevinSiteIds) {
            this(format, times, identifiers, functions, particles, nfsimMolecularConfigurations, batchTables,
                    langevinTrajectory, langevinSiteIds, false);
        }

        public StoredMetadata(ResultsFormat format, double[] times, DataIdentifier[] identifiers, AnnotatedFunction[] functions,
                              boolean particles, boolean nfsimMolecularConfigurations, Set<NonSpatialTableId> batchTables,
                              boolean langevinTrajectory, boolean langevinSiteIds, boolean vtu) {
            this(format, times, identifiers, functions, particles, nfsimMolecularConfigurations, batchTables,
                    langevinTrajectory, langevinSiteIds, vtu, false);
        }

        public StoredMetadata(ResultsFormat format, double[] times, DataIdentifier[] identifiers, AnnotatedFunction[] functions,
                              boolean particles, boolean nfsimMolecularConfigurations, Set<NonSpatialTableId> batchTables,
                              boolean langevinTrajectory, boolean langevinSiteIds, boolean vtu, boolean postProcessing) {
            this.format = format;
            this.times = times;
            this.identifiers = identifiers;
            this.functions = functions;
            this.particles = particles;
            this.nfsimMolecularConfigurations = nfsimMolecularConfigurations;
            this.batchTables = Set.copyOf(batchTables);
            this.langevinTrajectory = langevinTrajectory;
            this.langevinSiteIds = langevinSiteIds;
            this.vtu = vtu;
            this.postProcessing = postProcessing;
        }
    }
}
