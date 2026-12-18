package org.vcell.api.messaging;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FenicsBundleFilesQuery;
import org.vcell.api.dto.data.FenicsLocatedSamplesQuery;
import org.vcell.api.dto.data.FenicsSamplesQuery;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.Mesh;
import org.vcell.api.dto.data.MeshKind;
import org.vcell.api.dto.data.MeshMembraneElements;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.MeshVolumeElements;
import org.vcell.api.dto.data.NfsimSpecies;
import org.vcell.api.dto.data.NonSpatialTable;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.Particles;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.LineScan;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeWindow;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.data.LineScanMapper;
import org.vcell.api.mapping.data.TimeSeriesMapper;
import org.vcell.api.dto.data.VtuVariables;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.api.mapping.data.FenicsBundleMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.LangevinTrajectoryMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.vcell.api.mapping.problem.ProblemMapper;
import org.vcell.restclient.ApiException;
import org.vcell.restclient.RetryAfterHttpClient;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.ResultsNotAvailableYetException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.simdata.SpringSaladTrajectory;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.ode.ODESimData;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshChombo;

/**
 * The desktop's reads of simulation results and field data over {@code /api/v2/data} (field values step 9 with dataset
 * metadata step 7, and field values step 10 with dataset metadata step 8 for field data:
 * docs/api-v2-field-values-mesh-design.md §6.1, docs/api-v2-dataset-metadata-design.md §5.1).
 * {@code LocalDataSetControllerMessaging} delegates these eight {@code DataSetController} methods here; the viewers
 * above it do not change.
 *
 * <p><b>What goes over v2</b>, for a {@link VCSimulationDataIdentifier}:
 * <ul>
 *   <li>D1 {@link #getDataIdentifiers}, D2 {@link #getDataSetTimes}, D3 {@link #getFunctions}, D14
 *       {@link #getParticleDataExists}, D24 {@link #getVtuTimes}: {@code GET …/info} (#1), the desktop's
 *       {@code OutputContext} functions appended to D1 and D3 as {@code SimulationData} appends them (DM §2.6), for
 *       spatial results only (RPC reads no {@code OutputContext} for ODE, rules or Langevin results);</li>
 *   <li>D5 {@link #getMesh}: #4, and for a finite volume mesh #5 and #6 with every column, rebuilt by
 *       {@link MeshMapper#toCartesianMesh};</li>
 *   <li>D15 {@link #getSimDataBlock}: #7 for a stored variable or stored function, #8 for one of the
 *       {@code OutputContext}'s functions, sending only that function and the {@code OutputContext} functions it uses
 *       (FM §9 row 9: #8 checks every function of its body);</li>
 *   <li>D13 {@link #getParticleDataBlock}: #9.</li>
 * </ul>
 * For an {@link ExternalDataIdentifier} (field data, exact class; FM §9 row 10), the same methods over the same
 * mappers and caches, under {@code {fd}} = {@code /api/v2/data/field-data/{id}}: D1, D2, D3, D14, D24 from
 * {@code GET {fd}/info} (DM #2; a copy of a simulation's results lists the functions copied with it, decided
 * 2026-12-04, option (a)), D5 from {@code {fd}/meshes/0} and its two element tables, D15 of a stored variable or stored
 * function from {@code GET {fd}/field-values}, and D15 of an {@code OutputContext} function not stored with the field
 * data (the field data viewer's output functions) from {@code POST {fd}/field-values/query}
 * ({@code queryFieldDataFieldValues}; docs/api-v2-3d-viewer-data-design.md §4 E2, §10), by the same code as a job's #8.
 * There are no particles under {@code {fd}} (FM §2.1): D13 of field data is refused with RPC's own message (below).
 *
 * <p><b>The 3D viewer's data</b> (docs/api-v2-3d-viewer-data-design.md §8, build step 10), for a
 * {@link VCSimulationDataIdentifier} and only while the group switch {@value #VIEWER_DATA_PROPERTY} is on (default
 * off: RPC, as before):
 * <ul>
 *   <li>VTU: D23 {@link #getVtuVarInfos} V1, D21 {@link #getEmptyVtuMeshFiles} V2 (Arrow), D22 {@link #getVtuMeshData}
 *       V3 (Arrow, the time matched exactly against {@code info.times}, Chombo's sentinel filled back). V1 and V3 take
 *       no {@code OutputContext} functions: a non-empty one is refused before any request (design §4 notes);</li>
 *   <li>FEniCSx bundles: D9 {@link #getFenicsBundleFile} B1, D12 {@link #getFenicsBundleFiles} B2 (Arrow), D11
 *       {@link #getFenicsBundleSamples} B3 (Arrow, RPC's 2²⁰-value budget), D10 {@link #getFenicsBundleLocatedSamples}
 *       B4 (JSON). B2-B4 answer a prefix of what they are asked, as RPC does, and the caller asks again
 *       ({@code DataServerBundleStore}). Where RPC answers {@code null} (an absent file, or no bundle at all) v2
 *       answers {@code 404} or {@code 400 unsupported-format}; both are {@code null} here again;</li>
 * </ul>
 * With the group switch off these seven methods go to RPC.
 *
 * <p><b>Outside the group</b> (lead architect, 2026-12-09): D5 {@link #getMesh} of Chombo results is M1 whenever
 * {@value #SWITCH_PROPERTY} is on, whatever the group switch says: the {@code .mesh.hdf5} streamed to a temporary file
 * and read by the server's own {@link CartesianMeshChombo#readMeshFile}, cached with its {@code ETag} like the other
 * meshes. A desktop that is not signed in opens Chombo results in the 2D viewer this way (8.1's guests had D5 over RPC).
 *
 * <p><b>Non-spatial results</b> (docs/api-v2-nonspatial-results-design.md §6, build step 6), for a
 * {@link VCSimulationDataIdentifier} and only while the group switch {@value #NON_SPATIAL_PROPERTY} is on (default off:
 * RPC, as before). Each decides from the cached {@code info.outputs} (§3.4) which requests to make, so an ODE open is
 * {@code info} and one table:
 * <ul>
 *   <li>D7 {@link #getLangevinBatchResultSet}: {@code null} without a request unless {@code info.outputs.tables} lists a
 *       batch table; else each listed one {@code GET …/tables/{table}} (Arrow, in parallel), built into the
 *       {@code LangevinBatchResultSet} RPC answers (RPC's all-empty set for IDA results without batch files is
 *       {@code null} here: {@code ODEDataManager} treats both alike);</li>
 *   <li>D6 {@link #getODEData}: {@code GET …/tables/values} (Arrow), its function columns rebuilt as expressions and
 *       evaluated on the client (NS-1), without {@code hdf5FileBytes} (NS-4);</li>
 *   <li>D25 {@link #getNFSimMolecularConfigurations}: {@code null} without a request unless
 *       {@code info.outputs.nfsimMolecularConfigurations}; else {@code GET …/nfsim-species};</li>
 *   <li>D8 {@link #getLangevinTrajectory}: {@code null} without a request unless {@code info.outputs.langevinTrajectory};
 *       else {@code GET …/langevin-trajectory/site-ids} (when listed) and {@code GET …/langevin-trajectory}, parsed by
 *       the server's own parser (NS-3).</li>
 * </ul>
 * With the group switch off these four methods go to RPC. Merged datasets and other identifiers stay on RPC (below).
 *
 * <p><b>Refused cleanly</b> (docs/api-v2-3d-viewer-data-design.md §10): a {@link DataAccessException} with no RPC call,
 * where v2 has no path, saying what is not available for this kind of data and why:
 * <ul>
 *   <li>D15 and D16 of a {@code nonspatial} or {@code undetermined} variable, and D4 too, {@link #refusedKind} (plan
 *       §5.1.1 G2, FM-21);</li>
 *   <li>D5, D15 and D13 of non-spatial and COMSOL results: D5 of non-spatial results is RPC's own answer,
 *       {@code null}; D5 of COMSOL results {@link #COMSOL_MESH_REFUSED}; D15 {@link #refusedFormat}; D13
 *       {@link #noParticles}, RPC's wording for missing particles (RPC's own answer for non-spatial results is a
 *       {@code NullPointerException}'s text);</li>
 *   <li>D13 of field data, RPC's own message, {@link #noParticles}.</li>
 * </ul>
 * Where RPC's message is one a person can read (D13 of field data) it is RPC's; where RPC answered something else (a
 * {@code NullPointerException}'s text, a failure that depends on the files) it is the server's own words for the same
 * refusal, or RPC's wording for the same case elsewhere (D13).
 *
 * <p><b>The last rare edges, refused too</b> (lead architect, 2026-12-16: the desktop makes no RPC call with every switch
 * on; this supersedes CD-20, which kept the first two on RPC):
 * <ul>
 *   <li>D5 of a finite volume mesh the server answers {@code 400 unsupported-mesh} for (contour elements, no regions:
 *       FM §2.6), {@link #UNSUPPORTED_MESH_REFUSED};</li>
 *   <li>D15 of a stored variable or function with no field values here: contour variables, point functions, kinds this
 *       client does not know, post-processing functions of another kind, post-processing and point variables of field
 *       data, {@link #refusedVariable};</li>
 *   <li>D5 of a mesh of a kind other than {@code cartesian} and {@code moving-boundary}, {@link #refusedMeshKind}, and
 *       of field data made from Chombo results, {@link #CHOMBO_FIELD_DATA_MESH_REFUSED};</li>
 *   <li>D5, D15, D13, D16 and D4 of a results format this client does not know, {@link #refusedUnknownFormat}, and D16
 *       and D4 of non-spatial and COMSOL results, {@link #refusedSeriesFormat};</li>
 *   <li>D16 crossings on a membrane or other variable that is not a volume, volume-region or post-processing variable
 *       (no desktop selection makes one),
 *       {@link #refusedCrossings}; a D4 contour selection, {@link #CONTOUR_SELECTION_REFUSED};</li>
 *   <li>field data asked for the 3D viewer's data or non-spatial results with their group on (no endpoints under
 *       {@code {fd}}; no desktop caller asks), {@link #FIELD_DATA_VIEWER_DATA_REFUSED},
 *       {@link #FIELD_DATA_NON_SPATIAL_REFUSED}.</li>
 * </ul>
 * Served, not refused (lead architect, 2026-12-16, option A): D16 and D4 crossings on a volume-region variable (a
 * well-mixed species' kymograph or line scan across a membrane) are dropped, and the region values are read from v2
 * unadjusted. RPC's adjustment there compares the membrane's volume indexes with the selection's region indexes: it
 * fires only where the numbers happen to coincide, so on nearly every line RPC answered the same unadjusted values, and
 * on the rest it adjusted them by mistake or threw (docs/api-v2-time-series-design.md §6.3a).
 * The facade decides from the cached {@code DatasetInfo} (its {@code format}, a variable's {@code kind} and
 * {@code functionOrigin}, the mesh's {@code kind}), and for an unsupported mesh from the server's {@code 400}.
 *
 * <p><b>What stays on RPC</b>: every method with its switch off (as before), and every identifier but a
 * {@link VCSimulationDataIdentifier} and an {@link ExternalDataIdentifier} (with a key) of exactly those classes. None of
 * the others reaches this facade from the desktop (checked 2026-12-16):
 * <ul>
 *   <li>{@code MergedDataInfo} (merged datasets, DM-16): the desktop builds one only in Virtual FRAP
 *       ({@code FRAPStudyPanel}, {@code FRAPStudy}), over {@code LocalWorkspace.getVCDataManager()}, a
 *       {@code LocalDataSetController} on a local {@code DataSetControllerImpl}; its movie export runs a local
 *       {@code ExportServiceImpl} ({@code VirtualFrapWindowManager.startExportMovie}). The one remote path,
 *       {@code ClientRequestManager.getMergedDatasetViewerController}, has no caller;</li>
 *   <li>{@code VCSimulationDataIdentifierOldStyle}: built only by {@code SimulationData} (the data service's file
 *       naming, inside the service) and the admin reclaim tools; no desktop code builds one: the viewers read the
 *       {@code VCSimulationDataIdentifier} they build themselves ({@code ClientRequestManager.getDataViewerController},
 *       {@code SimulationJob.getVCDataIdentifier}).</li>
 *   <li>{@code ClientSimManager.LocalVCSimulationDataIdentifier} (a local run's results): read over a local
 *       {@code DataSetControllerImpl} through {@code LocalDataSetControllerProvider}, never the remote one.</li>
 * </ul>
 * Each goes to RPC here, as before, should one ever arrive.
 *
 * <p><b>No RPC fallback and no capability check</b> (plan D-25). A v2 failure, a transport failure, a timeout, a
 * {@code 5xx}, a {@code 503}, a {@code 401} or a {@code 400}, is reported as a {@link DataAccessException} and never
 * repeated over RPC; a {@code 401} is not retried after a token refresh. A {@code 404} ({@code not-found},
 * {@code no-results}) is final: an {@link ObjectNotFoundException} or the {@link ResultsNotAvailableYetException} (a
 * {@link DataAccessException}) the viewers show for missing data.
 *
 * <p><b>Arrow</b> (FM-16, §6.1): #5-#9 are read as Arrow IPC streams through {@link ArrowStream#read}, which checks the
 * declared row count. A JVM started without {@code --add-opens=java.base/java.nio=ALL-UNNAMED} cannot read them, and
 * every such read fails with {@link #ARROW_MISSING} (no JSON or RPC fallback).
 *
 * <p><b>Caches</b> (FM §5.3, DM §4.3), per facade (one per connection):
 * <ul>
 *   <li>the last {@code DatasetInfo} per dataset with its {@code ETag}. The metadata calls revalidate it with
 *       {@code If-None-Match} once it is older than {@link #INFO_FRESH_MILLIS}, so the four calls of a viewer opening a
 *       dataset are one request and each {@code getDataSetTimes} of a live run one revalidation. The bulk reads use the
 *       cached one and revalidate only when it lacks what they need (a time, a mesh) or the answer is of another
 *       time;</li>
 *   <li>meshes of at most {@link #MESH_ENTRIES} datasets within {@link #MESH_CACHE_BYTES}, weighed by
 *       {@link #meshWeight} from their element counts, with the mesh's {@code ETag}: each {@code getMesh} revalidates #4,
 *       and a {@code 304} answers with the mesh already rebuilt;</li>
 *   <li>fields of #7, {@link #FIELD_CACHE_BYTES} by weight, least recently used first, keyed by (dataset, variable,
 *       time index) with their {@code ETag}: a read revalidates, and a {@code 304} answers from the cache (the
 *       duplicate block read when a dataset opens is one {@code 304}). <b>#8 is not cached</b>: its answer has no
 *       {@code ETag} (§5.2), so a cached copy could not be revalidated and would outlive a re-run of the simulation;
 *       the server's field cache already keys it by the functions' hash, so a repeat costs the transfer, not a storage
 *       read or an evaluation.</li>
 * </ul>
 *
 * <p><b>Measurement switch.</b> The JVM system property {@value #SWITCH_PROPERTY} (default {@code true}) set to
 * {@code false} sends these eight methods to RPC as before this step. It exists only for the A/B measurement of the
 * desktop path (FM §7.4 item 2), is read on each call, and is not a fallback: nothing switches it on a failure.
 *
 * <p><b>Timing.</b> Each v2 call logs one line (requests, bytes on the wire, milliseconds) at debug level, or at warn
 * level when the JVM system property {@value #TIMING_PROPERTY} is {@code true} (§7.4): the desktop's root logger is
 * WARN ({@code log4j2-vcell-client.xml}), so a line at info would never appear.
 */
public final class SimulationDataV2Facade {

    private static final Logger lg = LogManager.getLogger(SimulationDataV2Facade.class);

    /** The measurement switch (see the class comment): {@code false} sends these methods to RPC. Default true. */
    public static final String SWITCH_PROPERTY = "vcell.desktop.dataV2";

    /**
     * The 3D viewer data group's switch (docs/api-v2-3d-viewer-data-design.md §8): {@code true} sends D9-D12 and D21-D23
     * over v2 (Chombo's D5 is not in the group: it goes over v2 whenever {@value #SWITCH_PROPERTY} is on); anything else (the default) keeps them on RPC. Read on each call, so it can be turned on
     * per site (an installer vmoption) or per user (the launcher's {@code vmoptions} file) without the other groups.
     * {@value #SWITCH_PROPERTY} {@code false} turns it off too.
     */
    public static final String VIEWER_DATA_PROPERTY = "vcell.desktop.dataV2.viewerData";

    /**
     * The non-spatial results group's switch (docs/api-v2-nonspatial-results-design.md §6): {@code true} sends D6, D7,
     * D8 and D25 over v2; anything else (the default) keeps them on RPC. Read on each call, so it can be turned on per
     * site (an installer vmoption) or per user (the launcher's {@code vmoptions} file) without the other groups.
     * {@value #SWITCH_PROPERTY} {@code false} turns it off too.
     */
    public static final String NON_SPATIAL_PROPERTY = "vcell.desktop.dataV2.nonSpatial";

    /** What V1 and V3 refuse: they take no {@code OutputContext} functions (design §4 notes). */
    static final String NO_OUTPUT_FUNCTIONS = "The 3D viewer's VTU data takes no OutputContext functions over /api/v2";

    /** {@code true}: the per-call timing lines at warn level (which the desktop's WARN root logger shows) instead of debug. */
    public static final String TIMING_PROPERTY = "vcell.desktop.dataV2.timing";

    /** How long a {@code DatasetInfo} answers the metadata calls before they revalidate it. */
    public static final long INFO_FRESH_MILLIS = 1_000;

    /** Datasets whose {@code DatasetInfo} is kept. */
    static final int INFO_ENTRIES = 64;

    /** Datasets whose mesh is kept at most (within {@link #MESH_CACHE_BYTES}). */
    static final int MESH_ENTRIES = 8;

    /**
     * The mesh cache's budget, by {@link #meshWeight}: 32 MB, as the field cache's. A mesh over it is not kept (a
     * 10⁷-voxel 3D mesh, about 40 MB, is read again by each {@code getMesh}, as RPC did).
     */
    public static final long MESH_CACHE_BYTES = 32L << 20;

    /**
     * The estimated heap of a rebuilt {@code CartesianMesh}, from its element counts: per volume element the region
     * map ({@code MeshRegionInfo} keeps a byte or short per voxel, and its compressed copy), 4 bytes; per membrane
     * element a {@code MembraneElement} (3 ints, 7 floats, a 4-int neighbour array, two object headers) and its
     * region, 112 bytes; 4 KB for the rest. An estimate from the classes' fields, not a measurement.
     */
    static long meshWeight(long volumeElements, long membraneElements) {
        return 4 * volumeElements + 112 * membraneElements + 4096;
    }

    private volatile long meshCacheBytes = MESH_CACHE_BYTES;

    /** For tests: another budget for the mesh cache. */
    void setMeshCacheBytesForTesting(long bytes) {
        meshCacheBytes = bytes;
    }

    /** The field cache's budget (FM §5.3): 32 MB of float64 values; a field over a quarter of it is not kept. */
    public static final long FIELD_CACHE_BYTES = 32L << 20;

    /** The membrane element columns rebuilding a {@code CartesianMesh} needs: all of them (§2.5). */
    static final List<String> ALL_MEMBRANE_COLUMNS = MeshMapper.MEMBRANE_COLUMNS;

    /** What every Arrow read reports in a JVM without {@code --add-opens=java.base/java.nio=ALL-UNNAMED}. */
    public static final String ARROW_MISSING = "VCell cannot read simulation results: it was started without the Java "
            + "option --add-opens=java.base/java.nio=ALL-UNNAMED, which reading results needs. Start VCell with its "
            + "installed launcher (which sets the option), or add the option to the Java options you start it with.";

    /**
     * The RPC calls of these methods, as {@code LocalDataSetControllerMessaging} makes them: the path of what has no v2
     * endpoint, and of every call when the measurement switch is off.
     */
    public interface Legacy {
        DataIdentifier[] getDataIdentifiers(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException;

        double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException;

        AnnotatedFunction[] getFunctions(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException;

        boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException;

        double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException;

        CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException;

        SimDataBlock getSimDataBlock(OutputContext outputContext, VCDataIdentifier id, String variable, double time)
                throws DataAccessException;

        ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException;

        /** D16. A stand-in that does not serve it answers {@code UnsupportedOperationException}. */
        default org.vcell.util.document.TimeSeriesJobResults getTimeSeriesValues(OutputContext outputContext,
                VCDataIdentifier id, org.vcell.util.document.TimeSeriesJobSpec spec) throws DataAccessException {
            throw new UnsupportedOperationException("getTimeSeriesValues");
        }

        /** D4. A stand-in that does not serve it answers {@code UnsupportedOperationException}. */
        default cbit.plot.PlotData getLineScan(OutputContext outputContext, VCDataIdentifier id, String variable,
                double time, cbit.vcell.simdata.SpatialSelection selection) throws DataAccessException {
            throw new UnsupportedOperationException("getLineScan");
        }

        // the 3D viewer's data: refused unless implemented (a fake of the methods above need not have them)

        default VtuVarInfo[] getVtuVarInfos(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
            throw new UnsupportedOperationException("getVtuVarInfos");
        }

        default VtuFileContainer getEmptyVtuMeshFiles(VCDataIdentifier id, int timeIndex) throws DataAccessException {
            throw new UnsupportedOperationException("getEmptyVtuMeshFiles");
        }

        default double[] getVtuMeshData(OutputContext outputContext, VCDataIdentifier id, VtuVarInfo variable, double time)
                throws DataAccessException {
            throw new UnsupportedOperationException("getVtuMeshData");
        }

        default byte[] getFenicsBundleFile(VCDataIdentifier id, String relativePath) throws DataAccessException {
            throw new UnsupportedOperationException("getFenicsBundleFile");
        }

        default byte[][] getFenicsBundleFiles(VCDataIdentifier id, String[] relativePaths) throws DataAccessException {
            throw new UnsupportedOperationException("getFenicsBundleFiles");
        }

        default FenicsSamples getFenicsBundleSamples(VCDataIdentifier id, String[] arrayPaths, int[] indices, int[] rows)
                throws DataAccessException {
            throw new UnsupportedOperationException("getFenicsBundleSamples");
        }

        default FenicsLocatedSamples getFenicsBundleLocatedSamples(VCDataIdentifier id, String meshPath, String coordsPath,
                                                                   String[] arrayPaths, double[] points, boolean snap,
                                                                   int[] rows) throws DataAccessException {
            throw new UnsupportedOperationException("getFenicsBundleLocatedSamples");
        }

        // non-spatial results: refused unless implemented, as the 3D viewer's

        default ODESimData getODEData(VCDataIdentifier id) throws DataAccessException {
            throw new UnsupportedOperationException("getODEData");
        }

        default LangevinBatchResultSet getLangevinBatchResultSet(VCDataIdentifier id) throws DataAccessException {
            throw new UnsupportedOperationException("getLangevinBatchResultSet");
        }

        default SpringSaladTrajectory getLangevinTrajectory(VCDataIdentifier id) throws DataAccessException {
            throw new UnsupportedOperationException("getLangevinTrajectory");
        }

        default org.vcell.solver.nfsim.NFSimMolecularConfigurations getNFSimMolecularConfigurations(VCDataIdentifier id)
                throws DataAccessException {
            throw new UnsupportedOperationException("getNFSimMolecularConfigurations");
        }
    }

    private final Legacy rpc;
    private final SimulationDataClient v2;
    private final BooleanSupplier arrowAvailable;
    private final BooleanSupplier enabled;
    private final BooleanSupplier viewerData;
    private final BooleanSupplier nonSpatial;
    private final LongSupplier clock;

    /** What a dataset is on the server: a simulation job's results, or field data (FM §9 row 10). */
    enum Kind { SIMULATION, FIELD_DATA }

    /**
     * A dataset over v2: a simulation's key and job, or a field data set's key (job 0). The kind is part of the key, so
     * a simulation and a field data set of the same number never share an entry of the caches below.
     */
    private record DatasetKey(Kind kind, String id, int jobIndex) {
        boolean fieldData() {
            return kind == Kind.FIELD_DATA;
        }
    }

    private record FieldKey(DatasetKey dataset, String variable, int timeIndex) {
    }

    private static final class CachedInfo {
        final DatasetInfo info;
        final String eTag;
        final long sent;   // the order its request was sent in
        volatile long checkedAt;

        CachedInfo(DatasetInfo info, String eTag, long sent, long checkedAt) {
            this.info = info;
            this.eTag = eTag;
            this.sent = sent;
            this.checkedAt = checkedAt;
        }
    }

    /** Orders the {@code info} requests: of two answers, the one to the later request is kept. */
    private final java.util.concurrent.atomic.AtomicLong infoRequests = new java.util.concurrent.atomic.AtomicLong();

    private record CachedMesh(String eTag, CartesianMesh mesh, long weight) {
    }

    private record CachedField(String eTag, double time, double[] values, cbit.vcell.math.VariableType type) {
        long weight() {
            return 8L * values.length + 128;
        }
    }

    private final Map<DatasetKey, CachedInfo> infos = lru(INFO_ENTRIES);
    private final LinkedHashMap<DatasetKey, CachedMesh> meshes = new LinkedHashMap<>(16, 0.75f, true);
    private long meshBytes;   // guarded by meshes
    private final LinkedHashMap<FieldKey, CachedField> fields = new LinkedHashMap<>(16, 0.75f, true);
    private long fieldBytes;   // guarded by fields

    /** The facade of a connection: the session's generated client, Arrow as this JVM has it, the switches, the clock. */
    public SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2) {
        this(rpc, v2, () -> Boolean.parseBoolean(System.getProperty(VIEWER_DATA_PROPERTY, "false")),
                () -> Boolean.parseBoolean(System.getProperty(NON_SPATIAL_PROPERTY, "false")));
    }

    /**
     * The facade of a connection with the 3D viewer data group switched by {@code viewerData} instead of
     * {@value #VIEWER_DATA_PROPERTY}, and the non-spatial group off (tests, which must not set a JVM-wide property).
     */
    public SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier viewerData) {
        this(rpc, v2, viewerData, () -> false);
    }

    /**
     * The facade of a connection with the 3D viewer data and non-spatial groups switched by {@code viewerData} and
     * {@code nonSpatial} instead of their properties (tests, which must not set a JVM-wide property).
     */
    public SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier viewerData, BooleanSupplier nonSpatial) {
        this(rpc, v2, ArrowStream::available, () -> Boolean.parseBoolean(System.getProperty(SWITCH_PROPERTY, "true")),
                viewerData, nonSpatial, System::currentTimeMillis);
    }

    /** For tests: Arrow's availability, the switch and the clock as given; the 3D viewer data and non-spatial groups off. */
    SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier arrowAvailable, BooleanSupplier enabled,
                           LongSupplier clock) {
        this(rpc, v2, arrowAvailable, enabled, () -> false, () -> false, clock);
    }

    /** For tests: Arrow's availability, the switch, the 3D viewer data group's and the clock as given; non-spatial off. */
    SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier arrowAvailable, BooleanSupplier enabled,
                           BooleanSupplier viewerData, LongSupplier clock) {
        this(rpc, v2, arrowAvailable, enabled, viewerData, () -> false, clock);
    }

    /** For tests: Arrow's availability, the three switches and the clock as given. */
    SimulationDataV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier arrowAvailable, BooleanSupplier enabled,
                           BooleanSupplier viewerData, BooleanSupplier nonSpatial, LongSupplier clock) {
        this.rpc = rpc;
        this.v2 = v2;
        this.arrowAvailable = arrowAvailable;
        this.enabled = enabled;
        this.viewerData = viewerData;
        this.nonSpatial = nonSpatial;
        this.clock = clock;
    }

    private static <K, V> Map<K, V> lru(int entries) {
        return java.util.Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
                return size() > entries;
            }
        });
    }

    /**
     * The dataset over v2, or null when this identifier stays on RPC (or the measurement switch is off): a
     * {@link VCSimulationDataIdentifier} or an {@link ExternalDataIdentifier}, each of exactly that class.
     */
    private DatasetKey v2Dataset(VCDataIdentifier id) {
        if (!enabled.getAsBoolean() || id == null) {
            return null;
        }
        if (id.getClass() == VCSimulationDataIdentifier.class) {
            VCSimulationDataIdentifier sim = (VCSimulationDataIdentifier) id;
            return new DatasetKey(Kind.SIMULATION, sim.getSimulationKey().toString(), sim.getJobIndex());
        }
        if (id.getClass() == ExternalDataIdentifier.class && ((ExternalDataIdentifier) id).getKey() != null) {
            return new DatasetKey(Kind.FIELD_DATA, ((ExternalDataIdentifier) id).getKey().toString(), 0);
        }
        return null;
    }

    // ------------------------------------------------------------------ the requests, by kind of dataset

    private SimulationDataClient.Answer<DatasetInfo> requestInfo(DatasetKey key, String ifNoneMatch) throws ApiException {
        return key.fieldData() ? v2.getFieldDataInfo(key.id(), ifNoneMatch)
                : v2.getDatasetInfo(key.id(), key.jobIndex(), ifNoneMatch);
    }

    private SimulationDataClient.Answer<Mesh> requestMesh(DatasetKey key, String meshId, String ifNoneMatch) throws ApiException {
        return key.fieldData() ? v2.getFieldDataMesh(key.id(), meshId, ifNoneMatch)
                : v2.getMesh(key.id(), key.jobIndex(), meshId, ifNoneMatch);
    }

    private SimulationDataClient.Answer<MeshVolumeElements> requestVolumeElements(DatasetKey key, String meshId)
            throws ApiException {
        return key.fieldData() ? v2.getFieldDataMeshVolumeElements(key.id(), meshId, MeshMapper::volumeElementsFromArrow)
                : v2.getMeshVolumeElements(key.id(), key.jobIndex(), meshId, MeshMapper::volumeElementsFromArrow);
    }

    private SimulationDataClient.Answer<MeshMembraneElements> requestMembraneElements(DatasetKey key, String meshId)
            throws ApiException {
        return key.fieldData()
                ? v2.getFieldDataMeshMembraneElements(key.id(), meshId, ALL_MEMBRANE_COLUMNS, MeshMapper::membraneElementsFromArrow)
                : v2.getMeshMembraneElements(key.id(), key.jobIndex(), meshId, ALL_MEMBRANE_COLUMNS,
                        MeshMapper::membraneElementsFromArrow);
    }

    private <T> SimulationDataClient.Answer<T> requestField(DatasetKey key, String variable, int timeIndex, String ifNoneMatch,
                                                            SimulationDataClient.Decoder<T> decoder) throws ApiException {
        return key.fieldData() ? v2.getFieldDataFieldValues(key.id(), variable, timeIndex, ifNoneMatch, decoder)
                : v2.getFieldValues(key.id(), key.jobIndex(), variable, timeIndex, ifNoneMatch, decoder);
    }

    private <T> SimulationDataClient.Answer<T> requestQuery(DatasetKey key, FieldValuesQuery query,
                                                            SimulationDataClient.Decoder<T> decoder) throws ApiException {
        return key.fieldData() ? v2.queryFieldDataFieldValues(key.id(), query, decoder)
                : v2.queryFieldValues(key.id(), key.jobIndex(), query, decoder);
    }

    // ------------------------------------------------------------------ dataset metadata (#1)

    /** D1: {@code info.variables}, then the {@code OutputContext}'s functions with {@code SimulationData}'s checks. */
    public DataIdentifier[] getDataIdentifiers(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getDataIdentifiers(outputContext, id);
        }
        Trace trace = new Trace("getDataIdentifiers", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<DataIdentifier> list = new ArrayList<>(List.of(DatasetInfoMapper.toDataIdentifiers(info)));
        Appended appended = appendOutputFunctions(info, outputContext);
        if (appended.failure != null) {
            trace.done("refused: " + appended.failure);
            throw new DataAccessException(appended.failure);
        }
        for (AnnotatedFunction f : appended.functions) {
            list.add(new DataIdentifier(f.getName(), f.getFunctionType(), f.getDomain(), true, f.getDisplayName()));
        }
        trace.done(list.size() + " identifiers");
        return list.toArray(new DataIdentifier[0]);
    }

    /**
     * D3: the stored functions of {@code info}, then the {@code OutputContext}'s functions up to the first one
     * {@code SimulationData} refuses (RPC's D3 logs that refusal and answers the functions added before it).
     */
    public AnnotatedFunction[] getFunctions(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getFunctions(outputContext, id);
        }
        Trace trace = new Trace("getFunctions", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<AnnotatedFunction> list = new ArrayList<>();
        try {
            list.addAll(List.of(DatasetInfoMapper.toFunctions(info)));
        } catch (ExpressionException e) {
            throw new DataAccessException("The results' functions could not be read: " + e.getMessage(), e);
        }
        Appended appended = appendOutputFunctions(info, outputContext);
        if (appended.failure != null) {
            lg.error(appended.failure);
        }
        list.addAll(appended.functions);
        trace.done(list.size() + " functions");
        return list.toArray(new AnnotatedFunction[0]);
    }

    /** D2: {@code info.times}; on a live run each call after {@link #INFO_FRESH_MILLIS} is one revalidation. */
    public double[] getDataSetTimes(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getDataSetTimes(id);
        }
        Trace trace = new Trace("getDataSetTimes", key);
        double[] times = DatasetInfoMapper.toTimes(info(key, Revalidate.IF_STALE, trace));
        trace.done(times.length + " times");
        return times;
    }

    /** D24: {@code info.times} (the server takes them from the VTU source for COMSOL, DM §2.3). */
    public double[] getVtuTimes(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getVtuTimes(id);
        }
        Trace trace = new Trace("getVtuTimes", key);
        double[] times = DatasetInfoMapper.toTimes(info(key, Revalidate.IF_STALE, trace));
        trace.done(times.length + " times");
        return times;
    }

    /** D14: {@code info.outputs.particles}. */
    public boolean getParticleDataExists(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getParticleDataExists(id);
        }
        Trace trace = new Trace("getParticleDataExists", key);
        boolean exists = DatasetInfoMapper.particleDataExists(info(key, Revalidate.IF_STALE, trace));
        trace.done(Boolean.toString(exists));
        return exists;
    }

    private enum Revalidate { NEVER, IF_STALE, ALWAYS }

    /** The dataset's info: the cached one, revalidated as {@code when} says, or read. */
    private DatasetInfo info(DatasetKey key, Revalidate when, Trace trace) throws DataAccessException {
        CachedInfo cached = infos.get(key);
        long now = clock.getAsLong();
        if (cached != null && (when == Revalidate.NEVER
                || (when == Revalidate.IF_STALE && now - cached.checkedAt < INFO_FRESH_MILLIS))) {
            return cached.info;
        }
        SimulationDataClient.Answer<DatasetInfo> answer;
        long sent = infoRequests.incrementAndGet();
        try {
            answer = requestInfo(key, cached == null ? null : cached.eTag);
        } catch (ApiException e) {
            throw failure("Reading the description of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (answer.notModified()) {
            if (cached == null) {
                throw new DataAccessException("Reading the description of " + describe(key)
                        + " failed: the server answered 304 to a request without If-None-Match");
            }
            cached.checkedAt = now;
            return cached.info;
        }
        // a concurrent read sent later may have answered first: keep its answer (and answer with it)
        CachedInfo kept = infos.compute(key, (k, current) -> current != null && current.sent > sent ? current
                : new CachedInfo(answer.body(), answer.eTag(), sent, now));
        return kept.info;
    }

    /** The {@code OutputContext} functions D1 and D3 append, and the first refusal, as {@code SimulationData} has them. */
    private record Appended(List<AnnotatedFunction> functions, String failure) {
    }

    /**
     * {@code SimulationData.readFunctions}/{@code addFunctionToList}: each function in order, refused (and the rest not
     * added) when its name is a stored function's or an earlier one's ("already defined"), a variable's ("identifier
     * exists with same name"), or its expression uses its own name. Binding is not repeated here: the server checks
     * the expressions of the functions a field read sends (#8).
     */
    private static Appended appendOutputFunctions(DatasetInfo info, OutputContext outputContext) {
        List<AnnotatedFunction> added = new ArrayList<>();
        if (outputContext == null || outputContext.getOutputFunctions() == null
                || !DatasetInfoMapper.MESH_FORMATS.contains(info.format())) {
            // SimulationData reads the OutputContext only for spatial results (not ODE, rules or COMSOL data)
            return new Appended(added, null);
        }
        Set<String> functionNames = new HashSet<>();
        Set<String> otherNames = new HashSet<>();
        for (DatasetVariable v : info.variables()) {
            (v.function() ? functionNames : otherNames).add(v.name());
        }
        for (AnnotatedFunction f : outputContext.getOutputFunctions()) {
            String name = f.getName();
            if (functionNames.contains(name)) {
                return new Appended(added, "Error adding function '" + name + "', already defined");
            }
            if (otherNames.contains(name)) {
                return new Appended(added, "Error adding function '" + name + "', identifier exists with same name");
            }
            String[] symbols = f.getExpression() == null ? null : f.getExpression().getSymbols();
            if (symbols != null && List.of(symbols).contains(name)) {
                return new Appended(added, "Could not add function " + name + " to annotatedFunctionList: "
                        + "Error adding function '" + name + "', cannot refer to self");
            }
            functionNames.add(name);
            added.add(f);
        }
        return new Appended(added, null);
    }

    // ------------------------------------------------------------------ mesh (#4-#6)

    /**
     * D5: #4, and for a finite volume mesh #5 and #6 with every column; Chombo's M1 whatever the 3D viewer data group's
     * switch says (lead architect, 2026-12-09), except for field data. Without any RPC call (3D viewer data design §10):
     * non-spatial results are RPC's own {@code null} (they have no mesh), COMSOL results are refused
     * ({@link #COMSOL_MESH_REFUSED}). Refused too, with no RPC call (lead architect, 2026-12-16, superseding CD-20): a
     * finite volume mesh the server answers {@code 400 unsupported-mesh} for ({@link #UNSUPPORTED_MESH_REFUSED}), a mesh
     * of a kind other than {@code cartesian} and {@code moving-boundary} ({@link #refusedMeshKind}), the mesh of
     * Chombo-format field data ({@link #CHOMBO_FIELD_DATA_MESH_REFUSED}) and of results of a format this client does
     * not know ({@link #refusedUnknownFormat}).
     */
    public CartesianMesh getMesh(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getMesh(id);
        }
        Trace trace = new Trace("getMesh", key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (info.format() == ResultsFormat.CHOMBO && !key.fieldData()) {
            return chomboMesh(key, trace);
        }
        if (info.format() == ResultsFormat.NONSPATIAL) {
            // RPC's own answer: SimulationData finds no mesh file and DataSetControllerImpl.getMesh answers null
            trace.done("non-spatial results: no mesh, null");
            return null;
        }
        if (info.format() == ResultsFormat.COMSOL) {
            trace.done("refused: comsol results");
            throw new DataAccessException(COMSOL_MESH_REFUSED);
        }
        if (info.format() == ResultsFormat.CHOMBO) {
            // M1 serves simulations only (no Chombo mesh under {fd})
            trace.done("refused: chombo field data");
            throw new DataAccessException(CHOMBO_FIELD_DATA_MESH_REFUSED);
        }
        if (!DatasetInfoMapper.MESH_FORMATS.contains(info.format())) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedUnknownFormat(MESH_OF_THESE_RESULTS));
        }
        if (info.meshes() == null || info.meshes().isEmpty()) {
            info = info(key, Revalidate.ALWAYS, trace);
            if (info.meshes() == null || info.meshes().isEmpty()) {
                throw new DataAccessException("The results of " + describe(key) + " have no mesh yet (no saved time)");
            }
        }
        MeshSummary summary = info.meshes().get(0);
        if (summary.kind() != MeshKind.CARTESIAN && summary.kind() != MeshKind.MOVING_BOUNDARY) {
            trace.done("refused: a " + summary.kind().value() + " mesh");
            throw new DataAccessException(refusedMeshKind(summary.kind()));
        }
        if (summary.kind() == MeshKind.CARTESIAN) {
            requireArrow();
        }
        CachedMesh cached;
        synchronized (meshes) {
            cached = meshes.get(key);
        }
        // Without a cached mesh to revalidate, the element tables are asked for alongside the structure (their mesh id
        // is the summary's); with one, after it, since a 304 needs neither. Either way the two tables go together.
        Tables tables = cached == null && summary.kind() == MeshKind.CARTESIAN ? new Tables(key, summary.meshId()) : null;
        try {
            SimulationDataClient.Answer<Mesh> structure;
            try {
                structure = requestMesh(key, summary.meshId(), cached == null ? null : cached.eTag());
            } catch (ApiException e) {
                if (isUnsupportedMesh(e)) {
                    // the server serves no such mesh (a finite volume mesh with contour elements or without regions,
                    // FM §2.6): refused, no RPC call (lead architect, 2026-12-16, superseding CD-20)
                    trace.done("refused: unsupported-mesh");
                    throw new DataAccessException(UNSUPPORTED_MESH_REFUSED, e);
                }
                throw failure("Reading the mesh of " + describe(key) + " failed", e);
            }
            trace.request(structure.wireBytes());
            if (structure.notModified()) {
                if (cached == null) {
                    throw new DataAccessException("Reading the mesh of " + describe(key)
                            + " failed: the server answered 304 to a request without If-None-Match");
                }
                trace.done("304, cached mesh");
                return cached.mesh();
            }
            Mesh mesh = structure.body();
            CartesianMesh rebuilt;
            try {
                if (mesh.kind() == MeshKind.CARTESIAN) {
                    requireArrow();
                    if (tables == null || !tables.meshId.equals(mesh.meshId())) {
                        if (tables != null) {
                            tables.cancel();
                        }
                        tables = new Tables(key, mesh.meshId());
                    }
                    SimulationDataClient.Answer<MeshVolumeElements> volume = tables.volume();
                    trace.request(volume.wireBytes());
                    SimulationDataClient.Answer<MeshMembraneElements> membrane = tables.membrane();
                    trace.request(membrane.wireBytes());
                    rebuilt = MeshMapper.toCartesianMesh(mesh, volume.body(), membrane.body());
                } else {
                    rebuilt = MeshMapper.toCartesianMesh(mesh, null, null);
                }
            } catch (ApiException e) {
                throw failure("Reading the mesh of " + describe(key) + " failed", e);
            } catch (IllegalArgumentException e) {
                // e.g. the mesh changed between the three reads (their meshVersions differ)
                throw new DataAccessException("Reading the mesh of " + describe(key) + " failed: " + e.getMessage(), e);
            }
            rememberMesh(key, new CachedMesh(structure.eTag(), rebuilt,
                    meshWeight(mesh.volumeElementCount(), mesh.membraneElementCount())));
            trace.done(mesh.volumeElementCount() + " volume and " + mesh.membraneElementCount() + " membrane elements");
            return rebuilt;
        } finally {
            if (tables != null) {
                tables.cancel();   // nothing if both were read; otherwise their answers are not wanted
            }
        }
    }

    /** Runs the element table reads (#5, #6) of {@link #getMesh} beside the caller's thread; daemon threads. */
    private static final java.util.concurrent.ExecutorService TABLE_READS = java.util.concurrent.Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "v2-data-mesh-tables");
        t.setDaemon(true);
        return t;
    });

    /**
     * A mesh's two element tables (#5, #6 with every column), both asked for at once, on {@link #TABLE_READS}: a mesh
     * is three requests, and the latency of the two tables is then one request's, not two (FM §7.4).
     */
    private final class Tables {
        final String meshId;
        private final java.util.concurrent.Future<SimulationDataClient.Answer<MeshVolumeElements>> volume;
        private final java.util.concurrent.Future<SimulationDataClient.Answer<MeshMembraneElements>> membrane;

        Tables(DatasetKey key, String meshId) {
            this.meshId = meshId;
            this.volume = TABLE_READS.submit(() -> requestVolumeElements(key, meshId));
            this.membrane = TABLE_READS.submit(() -> requestMembraneElements(key, meshId));
        }

        SimulationDataClient.Answer<MeshVolumeElements> volume() throws ApiException, DataAccessException {
            return join(volume);
        }

        SimulationDataClient.Answer<MeshMembraneElements> membrane() throws ApiException, DataAccessException {
            return join(membrane);
        }

        /** Abandons what is still running (interrupting its request); a finished read is unaffected. */
        void cancel() {
            volume.cancel(true);
            membrane.cancel(true);
        }

        private <T> T join(java.util.concurrent.Future<T> f) throws ApiException, DataAccessException {
            try {
                return f.get();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DataAccessException("Reading the mesh was interrupted", e);
            } catch (java.util.concurrent.CancellationException e) {
                throw new DataAccessException("Reading the mesh was cancelled", e);
            } catch (java.util.concurrent.ExecutionException e) {
                Throwable cause = e.getCause();
                if (cause instanceof ApiException a) {
                    throw a;
                }
                if (cause instanceof RuntimeException r) {
                    throw r;
                }
                if (cause instanceof Error err) {
                    throw err;
                }
                throw new ApiException(cause);
            }
        }
    }

    /** Keeps the mesh within {@link #MESH_ENTRIES} and the budget, least recently used first; one over it is not kept. */
    private void rememberMesh(DatasetKey key, CachedMesh mesh) {
        synchronized (meshes) {
            CachedMesh old = meshes.remove(key);
            if (old != null) {
                meshBytes -= old.weight();
            }
            if (mesh.weight() > meshCacheBytes) {
                return;
            }
            meshes.put(key, mesh);
            meshBytes += mesh.weight();
            var it = meshes.entrySet().iterator();
            while ((meshBytes > meshCacheBytes || meshes.size() > MESH_ENTRIES) && it.hasNext()) {
                CachedMesh eldest = it.next().getValue();
                it.remove();
                meshBytes -= eldest.weight();
            }
        }
    }

    private static boolean isUnsupportedMesh(ApiException e) {
        if (e.getCode() != 400) {
            return false;
        }
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        if (problem == null || problem.errors() == null) {
            return false;
        }
        for (FieldError error : problem.errors()) {
            if (MeshMapper.UNSUPPORTED_MESH.equals(error.code())) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ field values (#7, #8)

    /**
     * D15. A variable or function stored with the results, of a kind with field values: #7, revalidating the field
     * cache. A post-processing image variable (kind {@code post-processing}) is #7 too, served as stored on its own grid
     * (VD-5; plan §5.1.1 G2 (a)), whatever the post-processing switch says. One of the {@code OutputContext}'s functions: #8 with it and the {@code OutputContext} functions it uses.
     * A clashing {@code OutputContext} is read as RPC reads it: {@code SimulationData} logs the clash and keeps the
     * functions added before it, so a stored name is read as stored, and a function after the clash is not found.
     * The time is matched exactly against {@code info.times}, as {@code SimulationData} does. Field data: the same, under
     * {@code {fd}} (#7, and #8 since the 3D viewer data design's E2). Refused without any RPC call (§10): non-spatial
     * and COMSOL results ({@link #refusedFormat}), results of a format this client does not know
     * ({@link #refusedUnknownFormat}), and a stored variable or function with no field values here: contour, point
     * functions, kinds this client does not know, post-processing functions of another kind, post-processing and point
     * variables of field data ({@link #refusedVariable}; lead architect, 2026-12-16, superseding CD-20).
     */
    public SimDataBlock getSimDataBlock(OutputContext outputContext, VCDataIdentifier id, String variable, double time)
            throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getSimDataBlock(outputContext, id, variable, time);
        }
        Trace trace = new Trace("getSimDataBlock " + variable + " t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (info.format() == ResultsFormat.NONSPATIAL || info.format() == ResultsFormat.COMSOL) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedFormat(info.format()));
        }
        if (!FieldValuesMapper.FIELD_FORMATS.contains(info.format())) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedUnknownFormat(FIELD_VALUES_OF_THESE_RESULTS));
        }
        DatasetVariable stored = FieldValuesMapper.variableOf(info, variable);
        boolean named = outputContext != null && outputContext.getOutputFunction(variable) != null;
        if (stored == null && !named) {
            // a variable the cached description does not list yet: once more with a fresh one
            info = info(key, Revalidate.ALWAYS, trace);
            stored = FieldValuesMapper.variableOf(info, variable);
        }
        if (fieldValuesRefusal(variable, stored, key) != null) {
            // the description may predate a re-run that writes the variable with a served kind: refuse on a fresh one
            info = info(key, Revalidate.ALWAYS, trace);
            stored = FieldValuesMapper.variableOf(info, variable);
        }
        String refusal = fieldValuesRefusal(variable, stored, key);
        if (refusal != null) {
            trace.done("refused: a " + stored.kind().value() + " variable");
            throw new DataAccessException(refusal);
        }
        // as SimulationData.getFunction: the OutputContext functions added before the first refused one (logged, not
        // thrown); a stored variable or function of the name is read as stored, whatever the OutputContext defines
        Appended appended = appendOutputFunctions(info, outputContext);
        AnnotatedFunction own = null;
        if (stored == null) {
            for (AnnotatedFunction f : appended.functions()) {
                if (f.getName().equals(variable)) {
                    own = f;
                    break;
                }
            }
            if (own == null && named && appended.failure() != null) {
                // defined after the refused one: RPC cannot find it either
                throw new DataAccessException("Reading " + variable + " of " + describe(key) + " failed: "
                        + appended.failure());
            }
        }
        if (appended.failure() != null) {
            lg.error(appended.failure());
        }
        requireArrow();
        double fill = FieldValuesMapper.fillFor(info.format());
        FieldValuesQuery query = own == null ? null : FieldValuesMapper.queryOf(variable, 0, null,
                new OutputContext(dependencies(own, appended.functions()).toArray(new AnnotatedFunction[0])));
        for (int attempt = 0; ; attempt++) {
            int timeIndex = timeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                continue;
            }
            if (timeIndex < 0) {
                throw new DataAccessException("data at time=" + time + " not found");
            }
            SimDataBlock block = query == null
                    ? storedField(key, id, variable, timeIndex, time, fill, trace)
                    : clientFunction(key, id, new FieldValuesQuery(variable, timeIndex, null, query.functions()), time, fill, trace);
            if (block != null) {
                trace.done(block.getData().length + " values");
                return block;
            }
            if (attempt > 0) {
                throw new DataAccessException("Reading " + variable + " of " + describe(key) + " at t=" + time
                        + " failed: the server answered another time for its index (the results changed while reading)");
            }
            // the results changed (a re-run): the index named another time; read the description again
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    /**
     * Why D15 of {@code stored} is refused here, or null when it is read over v2 (or {@code stored} is null: not a stored
     * variable or function). Served: a kind in {@link FieldValuesMapper#FIELD_KINDS} not of post-processing origin, a
     * post-processing image variable (VD-5) and a stored point variable (FM-20), both of a simulation's results.
     * Refused: {@link #REFUSED_KINDS} ({@link #refusedKind}, G2 item 1), and every other stored name
     * ({@link #refusedVariable}; lead architect, 2026-12-16, superseding CD-20, which kept them on RPC).
     */
    private static String fieldValuesRefusal(String variable, DatasetVariable stored, DatasetKey key) {
        if (stored == null) {
            return null;
        }
        if (REFUSED_KINDS.contains(stored.kind())) {
            return refusedKind(variable, stored.kind());
        }
        if (stored.kind() == VariableKind.POST_PROCESSING && !key.fieldData()) {
            return null;   // VD-5: #7, as stored on its own grid
        }
        if (FieldValuesMapper.isStoredPoint(stored) && !key.fieldData()) {
            return null;   // a moving boundary point object's position: its one value over #7 (FM-20)
        }
        if (FieldValuesMapper.FIELD_KINDS.contains(stored.kind()) && stored.functionOrigin() != FunctionOrigin.POST_PROCESSING) {
            return null;
        }
        return refusedVariable(variable, stored, key.fieldData());
    }

    /** #7 through the field cache; null when the answer is of another time than {@code time}. */
    private SimDataBlock storedField(DatasetKey key, VCDataIdentifier id, String variable, int timeIndex, double time,
                                     double fill, Trace trace) throws DataAccessException {
        FieldKey fieldKey = new FieldKey(key, variable, timeIndex);
        CachedField cached;
        synchronized (fields) {
            cached = fields.get(fieldKey);
        }
        if (cached != null && !sameTime(cached.time(), time)) {
            cached = null;
        }
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> answer;
        try {
            answer = requestField(key, variable, timeIndex, cached == null ? null : cached.eTag(),
                    in -> FieldValuesMapper.blockFromArrow(in, id.getOwner(), id.getID(), 0L, fill));
        } catch (ApiException e) {
            throw failure("Reading " + variable + " of " + describe(key) + " at t=" + time + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (answer.notModified()) {
            if (cached == null) {
                throw new DataAccessException("Reading " + variable + " of " + describe(key)
                        + " failed: the server answered 304 to a request without If-None-Match");
            }
            trace.note("304, cached field");
            return new SimDataBlock(new PDEDataInfo(id.getOwner(), id.getID(), variable, cached.time(), 0L),
                    cached.values().clone(), cached.type());
        }
        SimDataBlock block = answer.body().block();
        if (!sameTime(answer.body().header().time(), time) || !variable.equals(answer.body().header().variable())) {
            return null;
        }
        remember(fieldKey, new CachedField(answer.eTag(), time, block.getData().clone(), block.getVariableType()));
        return block;
    }

    /** #8, a job's or under {@code {fd}} (E2); null when the answer is of another time than {@code time}. */
    private SimDataBlock clientFunction(DatasetKey key, VCDataIdentifier id, FieldValuesQuery query, double time,
                                        double fill, Trace trace) throws DataAccessException {
        SimulationDataClient.Answer<FieldValuesMapper.ArrowBlock> answer;
        try {
            answer = requestQuery(key, query,
                    in -> FieldValuesMapper.blockFromArrow(in, id.getOwner(), id.getID(), 0L, fill));
        } catch (ApiException e) {
            throw failure("Evaluating " + query.variable() + " of " + describe(key) + " at t=" + time + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (!sameTime(answer.body().header().time(), time)) {
            return null;
        }
        return answer.body().block();
    }

    /**
     * {@code function} and the {@code OutputContext} functions it uses, directly or through each other, in the
     * {@code OutputContext}'s order: what #8 needs to evaluate it, and nothing else (FM §9 row 9: one bad function
     * elsewhere in the document would otherwise refuse every query).
     */
    static List<AnnotatedFunction> dependencies(AnnotatedFunction function, OutputContext outputContext) {
        return dependencies(function, List.of(outputContext.getOutputFunctions()));
    }

    /** {@link #dependencies(AnnotatedFunction, OutputContext)} among {@code functions}; of two of a name, the first. */
    static List<AnnotatedFunction> dependencies(AnnotatedFunction function, List<AnnotatedFunction> functions) {
        Map<String, AnnotatedFunction> byName = new LinkedHashMap<>();
        for (AnnotatedFunction f : functions) {
            byName.putIfAbsent(f.getName(), f);
        }
        Set<String> needed = new LinkedHashSet<>();
        List<AnnotatedFunction> stack = new ArrayList<>(List.of(function));
        while (!stack.isEmpty()) {
            AnnotatedFunction f = stack.remove(stack.size() - 1);
            if (!needed.add(f.getName())) {
                continue;
            }
            String[] symbols = f.getExpression() == null ? null : f.getExpression().getSymbols();
            if (symbols != null) {
                for (String s : symbols) {
                    AnnotatedFunction used = byName.get(s);
                    if (used != null && !needed.contains(s)) {
                        stack.add(used);
                    }
                }
            }
        }
        List<AnnotatedFunction> list = new ArrayList<>();
        for (AnnotatedFunction f : byName.values()) {
            if (needed.contains(f.getName())) {
                list.add(f);
            }
        }
        return list;
    }

    private void remember(FieldKey key, CachedField field) {
        if (field.weight() > FIELD_CACHE_BYTES / 4) {
            synchronized (fields) {
                CachedField old = fields.remove(key);
                if (old != null) {
                    fieldBytes -= old.weight();
                }
            }
            return;
        }
        synchronized (fields) {
            CachedField old = fields.put(key, field);
            if (old != null) {
                fieldBytes -= old.weight();
            }
            fieldBytes += field.weight();
            var it = fields.entrySet().iterator();
            while (fieldBytes > FIELD_CACHE_BYTES && it.hasNext()) {
                CachedField eldest = it.next().getValue();
                it.remove();
                fieldBytes -= eldest.weight();
            }
        }
    }

    /** Bytes the field cache holds (tests). */
    long fieldCacheBytes() {
        synchronized (fields) {
            return fieldBytes;
        }
    }

    // ------------------------------------------------------------------ particles (#9)

    /**
     * D13: #9 at the time's index. Field data, non-spatial and COMSOL results have no particles: refused with
     * {@link #noParticles} without any RPC call (3D viewer data design §10), field data without reading {@code info}
     * (and so before any access check: a field data set the caller cannot read gets the same message). Results of a
     * format this client does not know are refused too ({@link #refusedUnknownFormat}, 2026-12-16).
     */
    public ParticleDataBlock getParticleDataBlock(VCDataIdentifier id, double time) throws DataAccessException {
        DatasetKey key = v2Dataset(id);
        if (key == null) {
            return rpc.getParticleDataBlock(id, time);
        }
        if (key.fieldData()) {
            // no particles under {fd} (FM §2.1), and field data has none: RPC's answer, without the call
            new Trace("getParticleDataBlock t=" + time, key).done("refused: field data has no particles");
            throw new DataAccessException(noParticles(time));
        }
        Trace trace = new Trace("getParticleDataBlock t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (info.format() == ResultsFormat.NONSPATIAL || info.format() == ResultsFormat.COMSOL) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(noParticles(time));
        }
        if (!DatasetInfoMapper.MESH_FORMATS.contains(info.format())) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedUnknownFormat(PARTICLES_OF_THESE_RESULTS));
        }
        requireArrow();
        for (int attempt = 0; ; attempt++) {
            int timeIndex = timeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                continue;
            }
            if (timeIndex < 0) {
                throw new DataAccessException(noParticles(time));
            }
            SimulationDataClient.Answer<Particles> answer;
            try {
                answer = v2.getParticles(key.id(), key.jobIndex(), timeIndex, ParticlesMapper::fromArrow);
            } catch (ApiException e) {
                throw failure("Reading the particles of " + describe(key) + " at t=" + time + " failed", e);
            }
            trace.request(answer.wireBytes());
            if (sameTime(answer.body().time(), time)) {
                ParticleDataBlock block;
                try {
                    block = ParticlesMapper.toParticleDataBlock(answer.body(), id.getOwner(), id.getID(), 0L);
                } catch (IllegalArgumentException e) {
                    throw new DataAccessException("Reading the particles of " + describe(key) + " failed: " + e.getMessage(), e);
                }
                trace.done(answer.body().species().size() + " species");
                return block;
            }
            if (attempt > 0) {
                throw new DataAccessException("Reading the particles of " + describe(key) + " at t=" + time
                        + " failed: the server answered another time for its index (the results changed while reading)");
            }
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    // ------------------------------------------------------------------ the 3D viewer's data (V1-V3, B1-B4, M1)

    /** The dataset over v2 for the 3D viewer data group: a simulation's, with both switches on; else null (RPC). */
    private DatasetKey viewerDataset(VCDataIdentifier id) throws DataAccessException {
        if (!viewerData.getAsBoolean()) {
            return null;
        }
        DatasetKey key = v2Dataset(id);
        if (key != null && key.fieldData()) {
            // no VTU or bundle endpoints under {fd}: refused, no RPC call (2026-12-16; no desktop caller asks)
            throw new DataAccessException(FIELD_DATA_VIEWER_DATA_REFUSED);
        }
        return key;
    }

    private static void refuseOutputFunctions(OutputContext outputContext) throws DataAccessException {
        if (outputContext != null && outputContext.getOutputFunctions() != null
                && outputContext.getOutputFunctions().length > 0) {
            throw new DataAccessException(NO_OUTPUT_FUNCTIONS + " (got " + outputContext.getOutputFunctions().length + ")");
        }
    }

    /** D23: V1. */
    public VtuVarInfo[] getVtuVarInfos(OutputContext outputContext, VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getVtuVarInfos(outputContext, id);
        }
        refuseOutputFunctions(outputContext);
        Trace trace = new Trace("getVtuVarInfos", key);
        SimulationDataClient.Answer<VtuVariables> answer;
        try {
            answer = v2.getVtuVariables(key.id(), key.jobIndex());
        } catch (ApiException e) {
            throw failure("Reading the VTU variables of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        VtuVarInfo[] infos = VtuMapper.fromDto(answer.body());
        trace.done(infos.length + " variables");
        return infos;
    }

    /** D21: V2 as Arrow, the VTU bytes per domain unchanged. */
    public VtuFileContainer getEmptyVtuMeshFiles(VCDataIdentifier id, int timeIndex) throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getEmptyVtuMeshFiles(id, timeIndex);
        }
        requireArrow();
        Trace trace = new Trace("getEmptyVtuMeshFiles t#" + timeIndex, key);
        SimulationDataClient.Answer<VtuFileContainer> answer;
        try {
            answer = v2.getVtuMeshes(key.id(), key.jobIndex(), timeIndex, VtuMapper::meshesFromArrow);
        } catch (ApiException e) {
            throw failure("Reading the VTU meshes of " + describe(key) + " at time index " + timeIndex + " failed", e);
        }
        trace.request(answer.wireBytes());
        trace.done(answer.body().getVtuMeshes().size() + " meshes");
        return answer.body();
    }

    /**
     * D22: V3 as Arrow at the index of {@code time} in {@code info.times} (exact equality, as RPC matches it), with the
     * results format's missing values filled back as RPC answered them.
     */
    public double[] getVtuMeshData(OutputContext outputContext, VCDataIdentifier id, VtuVarInfo variable, double time)
            throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getVtuMeshData(outputContext, id, variable, time);
        }
        refuseOutputFunctions(outputContext);
        requireArrow();
        Trace trace = new Trace("getVtuMeshData " + variable.name + "@" + variable.domainName + " t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        for (int attempt = 0; ; attempt++) {
            int timeIndex = vtuTimeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                attempt++;
                timeIndex = vtuTimeIndex(info, time);
            }
            if (timeIndex < 0) {
                // RPC's own text (DataSetControllerImpl.getVtuMeshData)
                throw new DataAccessException("data for dataset " + id + " not found at time " + time);
            }
            double fill = VtuMapper.fillFor(info.format());
            SimulationDataClient.Answer<VtuMapper.TimedField> answer;
            try {
                answer = v2.getVtuFieldValues(key.id(), key.jobIndex(), variable.name, variable.domainName, timeIndex,
                        in -> VtuMapper.timedFieldFromArrow(in, fill));
            } catch (ApiException e) {
                throw failure("Reading " + variable.name + " of " + describe(key) + " at t=" + time + " failed", e);
            }
            trace.request(answer.wireBytes());
            if (answer.body().time() == time) {
                trace.done(answer.body().values().length + " values");
                return answer.body().values();
            }
            // the index came from a stale info (the results changed since): look the time up again, once
            if (attempt > 0) {
                throw new DataAccessException("Reading " + variable.name + " of " + describe(key) + " at t=" + time
                        + " failed: the server answered t=" + answer.body().time() + " for its index (the results changed"
                        + " while reading)");
            }
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    /** The index of {@code time} by {@code ==}, as RPC's VTU reads match it (DataSetControllerImpl); -1 if none. */
    static int vtuTimeIndex(DatasetInfo info, double time) {
        List<Double> times = info.times();
        for (int i = 0; times != null && i < times.size(); i++) {
            if (times.get(i) == time) {
                return i;
            }
        }
        return -1;
    }

    /**
     * The {@code maxTimes} of a {@code 413 too-large} problem: the most saved times the server reads in one time-series
     * or region-statistics request (time-series design §5.2); null for any other problem, or one without it.
     */
    static Integer maxTimesOf(ApiException e) {
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        return problem == null || problem.maxTimes() == null || problem.maxTimes() < 1
                || org.vcell.api.dto.problem.ProblemType.fromType(problem.type())
                        != org.vcell.api.dto.problem.ProblemType.TOO_LARGE ? null : problem.maxTimes();
    }

    /**
     * Whether a bundle read's failure is what RPC answers {@code null} for, there being no bundle: {@code 400
     * unsupported-format} (results without a bundle directory), or {@code 404 no-results} (no results written yet).
     * {@code 404 not-found} is not one: it is an absent file or a simulation the caller cannot read, which only
     * {@link #getFenicsBundleFile} tells apart.
     */
    private static boolean noBundle(ApiException e) {
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        if (e.getCode() == 400) {
            return hasErrorCode(problem, VtuMapper.UNSUPPORTED_FORMAT);
        }
        return e.getCode() == 404 && problem != null
                && org.vcell.api.dto.problem.ProblemType.fromType(problem.type()) == org.vcell.api.dto.problem.ProblemType.NO_RESULTS;
    }

    private static boolean notFound(ApiException e) {
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        return e.getCode() == 404 && problem != null
                && org.vcell.api.dto.problem.ProblemType.fromType(problem.type()) == org.vcell.api.dto.problem.ProblemType.NOT_FOUND;
    }

    private static boolean hasErrorCode(Problem problem, String code) {
        if (problem == null || problem.errors() == null) {
            return false;
        }
        for (FieldError error : problem.errors()) {
            if (code.equals(error.code())) {
                return true;
            }
        }
        return false;
    }

    /**
     * D9: B1, the file's bytes as RPC answered them (read once into the array, as RPC's reply was); null if absent, or
     * if there is no bundle. B1's {@code 404 not-found} means an absent file or a simulation the caller cannot read;
     * the file is then asked for once more through B2, which answers an absent file of readable results as a null row
     * (and the file itself, should it have been written in between), and the simulation's own {@code 404} otherwise.
     */
    public byte[] getFenicsBundleFile(VCDataIdentifier id, String relativePath) throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getFenicsBundleFile(id, relativePath);
        }
        Trace trace = new Trace("getFenicsBundleFile " + relativePath, key);
        SimulationDataClient.Answer<byte[]> answer;
        try {
            answer = v2.getFenicsBundleFile(key.id(), key.jobIndex(), relativePath, InputStream::readAllBytes);
        } catch (ApiException e) {
            if (noBundle(e)) {
                trace.done("no bundle");
                return null;
            }
            if (notFound(e)) {
                // an absent file and an unreadable simulation are both B1's 404: only B2 tells them apart, and B2
                // is Arrow (B1 itself is not), so without Arrow this fails as every other Arrow read does
                requireArrow();
                byte[][] confirmed;
                try {
                    SimulationDataClient.Answer<byte[][]> again = v2.queryFenicsBundleFiles(key.id(), key.jobIndex(),
                            new FenicsBundleFilesQuery(List.of(relativePath)), FenicsBundleMapper::filesFromArrow);
                    trace.request(again.wireBytes());
                    confirmed = again.body();
                } catch (ApiException notReadable) {
                    if (noBundle(notReadable)) {
                        // the bundle went away between the two requests (a re-run): RPC's null for no bundle
                        trace.done("no bundle");
                        return null;
                    }
                    throw failure("Reading " + relativePath + " of the FEniCSx results of " + describe(key) + " failed",
                            notReadable);
                }
                if (confirmed.length != 1) {
                    throw new DataAccessException("Reading " + relativePath + " of the FEniCSx results of " + describe(key)
                            + " failed: the server answered " + confirmed.length + " files for one");
                }
                trace.done(confirmed[0] == null ? "absent" : "written since: " + confirmed[0].length + " bytes");
                return confirmed[0];
            }
            throw failure("Reading " + relativePath + " of the FEniCSx results of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        trace.done(answer.body().length + " bytes");
        return answer.body();
    }

    /** D12: B2 as Arrow, a prefix of {@code relativePaths} (null for an absent file), as RPC answers. */
    public byte[][] getFenicsBundleFiles(VCDataIdentifier id, String[] relativePaths) throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getFenicsBundleFiles(id, relativePaths);
        }
        if (relativePaths == null || relativePaths.length == 0) {
            return new byte[0][];   // as RPC, without a request (B2 takes 1 to 256 paths)
        }
        requireArrow();
        Trace trace = new Trace("getFenicsBundleFiles " + relativePaths.length + " paths", key);
        SimulationDataClient.Answer<byte[][]> answer;
        try {
            answer = v2.queryFenicsBundleFiles(key.id(), key.jobIndex(), new FenicsBundleFilesQuery(List.of(relativePaths)),
                    FenicsBundleMapper::filesFromArrow);
        } catch (ApiException e) {
            if (noBundle(e)) {
                trace.done("no bundle");
                return new byte[relativePaths.length][];   // RPC: every file absent
            }
            throw failure("Reading " + relativePaths.length + " files of the FEniCSx results of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        trace.done(answer.body().length + " of " + relativePaths.length + " files");
        return answer.body();
    }

    /** D11: B3 as Arrow, a prefix of {@code rows} within RPC's budget, as RPC answers. */
    public FenicsSamples getFenicsBundleSamples(VCDataIdentifier id, String[] arrayPaths, int[] indices, int[] rows)
            throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getFenicsBundleSamples(id, arrayPaths, indices, rows);
        }
        requireArrow();
        Trace trace = new Trace("getFenicsBundleSamples " + arrayPaths.length + " arrays, " + rows.length + " rows", key);
        SimulationDataClient.Answer<FenicsSamples> answer;
        try {
            answer = v2.queryFenicsBundleSamples(key.id(), key.jobIndex(),
                    new FenicsSamplesQuery(List.of(arrayPaths), boxed(indices), boxed(rows)), FenicsBundleMapper::samplesFromArrow);
        } catch (ApiException e) {
            throw failure("Sampling the FEniCSx results of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        trace.done(answer.body().rows.length + " of " + rows.length + " rows");
        return answer.body();
    }

    /** D10: B4 (JSON), a prefix of {@code rows} within RPC's budgets, as RPC answers. */
    public FenicsLocatedSamples getFenicsBundleLocatedSamples(VCDataIdentifier id, String meshPath, String coordsPath,
                                                              String[] arrayPaths, double[] points, boolean snap, int[] rows)
            throws DataAccessException {
        DatasetKey key = viewerDataset(id);
        if (key == null) {
            return rpc.getFenicsBundleLocatedSamples(id, meshPath, coordsPath, arrayPaths, points, snap, rows);
        }
        Trace trace = new Trace("getFenicsBundleLocatedSamples " + points.length / 3 + " points, " + rows.length + " rows", key);
        List<Double> pointList = new ArrayList<>(points.length);
        for (double p : points) {
            pointList.add(p);
        }
        SimulationDataClient.Answer<org.vcell.api.dto.data.FenicsLocatedSamples> answer;
        try {
            answer = v2.queryFenicsBundleLocatedSamples(key.id(), key.jobIndex(), new FenicsLocatedSamplesQuery(meshPath,
                    coordsPath, List.of(arrayPaths), pointList, snap, boxed(rows)));
        } catch (ApiException e) {
            throw failure("Locating points in the FEniCSx results of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        FenicsLocatedSamples located;
        try {
            located = FenicsBundleMapper.locatedFromDto(answer.body());
        } catch (RuntimeException e) {
            throw new DataAccessException("Locating points in the FEniCSx results of " + describe(key)
                    + " failed: the answer could not be read (" + e.getMessage() + ")", e);
        }
        trace.done((located.rows == null ? 0 : located.rows.length) + " of " + rows.length + " rows");
        return located;
    }

    private static List<Integer> boxed(int[] values) {
        List<Integer> list = new ArrayList<>(values.length);
        for (int v : values) {
            list.add(v);
        }
        return list;
    }

    /**
     * D5 of Chombo results: M1, revalidated against the mesh cache's {@code ETag}; the {@code .mesh.hdf5} goes to a
     * temporary file (deleted after), never whole into memory, and is read by the server's own reader.
     */
    private CartesianMesh chomboMesh(DatasetKey key, Trace trace) throws DataAccessException {
        CachedMesh cached;
        synchronized (meshes) {
            cached = meshes.get(key);
        }
        SimulationDataClient.Answer<CartesianMeshChombo> answer;
        try {
            answer = v2.getChomboMeshFile(key.id(), key.jobIndex(), MeshMapper.MESH_ID, cached == null ? null : cached.eTag(),
                    SimulationDataV2Facade::readChomboMesh);
        } catch (ApiException e) {
            throw failure("Reading the Chombo mesh of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        if (answer.notModified()) {
            if (cached == null) {
                throw new DataAccessException("Reading the Chombo mesh of " + describe(key)
                        + " failed: the server answered 304 to a request without If-None-Match");
            }
            trace.done("304, cached Chombo mesh");
            return cached.mesh();
        }
        // the parsed mesh weighed as a few times its file: the cache's budget, not a measurement
        rememberMesh(key, new CachedMesh(answer.eTag(), answer.body(), 4 * answer.wireBytes() + 4096));
        trace.done("Chombo mesh, " + answer.wireBytes() + " bytes");
        return answer.body();
    }

    /** M1's body: copied to a temporary file and read with {@link CartesianMeshChombo#readMeshFile}, as the server does. */
    static CartesianMeshChombo readChomboMesh(InputStream in) throws java.io.IOException {
        java.nio.file.Path file = java.nio.file.Files.createTempFile("vcell-chombo-", ".mesh.hdf5");
        try {
            java.nio.file.Files.copy(in, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return CartesianMeshChombo.readMeshFile(file.toFile());
        } catch (java.io.IOException e) {
            throw e;
        } catch (Exception e) {
            throw new java.io.IOException("the Chombo mesh file could not be read: " + e.getMessage(), e);
        } finally {
            try {
                java.nio.file.Files.deleteIfExists(file);
            } catch (java.io.IOException e) {
                // Windows refuses to delete a file a reader still has mapped (jhdf maps contiguous datasets) until the
                // mapping is collected: never let that discard a mesh already read
                file.toFile().deleteOnExit();
            }
        }
    }

    // ------------------------------------------------------------------ non-spatial results (D6, D7, D8, D25)

    /** The dataset over v2 for the non-spatial group: a simulation's, with both switches on; else null (RPC). */
    private DatasetKey nonSpatialDataset(VCDataIdentifier id) throws DataAccessException {
        if (!nonSpatial.getAsBoolean()) {
            return null;
        }
        DatasetKey key = v2Dataset(id);
        if (key != null && key.fieldData()) {
            // no tables, trajectory or species under {fd}: refused, no RPC call (2026-12-16; no desktop caller asks)
            throw new DataAccessException(FIELD_DATA_NON_SPATIAL_REFUSED);
        }
        return key;
    }

    /** {@code info.outputs}, or none: an older server's {@code info} may lack it. */
    private static org.vcell.api.dto.data.DatasetOutputs outputs(DatasetInfo info) {
        return info.outputs() == null ? new org.vcell.api.dto.data.DatasetOutputs(false, false) : info.outputs();
    }

    /** One table as Arrow, checked to be the one asked for, as the {@code ODESimData} RPC answers for it. */
    private ODESimData table(DatasetKey key, VCDataIdentifier id, NonSpatialTableId table, Trace trace)
            throws DataAccessException {
        return toODESimData(key, id, table, requestTable(key, table), trace);
    }

    private SimulationDataClient.Answer<NonSpatialTable> requestTable(DatasetKey key, NonSpatialTableId table)
            throws DataAccessException {
        try {
            return v2.getNonSpatialTable(key.id(), key.jobIndex(), table.value(), NonSpatialTableMapper::fromArrow);
        } catch (ApiException e) {
            throw failure("Reading the " + table.value() + " table of " + describe(key) + " failed", e);
        }
    }

    private static ODESimData toODESimData(DatasetKey key, VCDataIdentifier id, NonSpatialTableId table,
                                           SimulationDataClient.Answer<NonSpatialTable> answer, Trace trace)
            throws DataAccessException {
        trace.request(answer.wireBytes());
        NonSpatialTable body = answer.body();
        if (body == null || body.table() != table) {
            throw new DataAccessException("Reading the " + table.value() + " table of " + describe(key)
                    + " failed: the server answered " + (body == null ? "no table" : "the " + body.table().value() + " table"));
        }
        try {
            return NonSpatialTableMapper.toODESimData(body, id);
        } catch (IllegalArgumentException e) {
            throw new DataAccessException("Reading the " + table.value() + " table of " + describe(key)
                    + " failed: the answer could not be read (" + e.getMessage() + ")", e);
        }
    }

    /** D6: {@code tables/values} (Arrow) as RPC's {@code ODESimData}. */
    public ODESimData getODEData(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = nonSpatialDataset(id);
        if (key == null) {
            return rpc.getODEData(id);
        }
        requireArrow();
        Trace trace = new Trace("getODEData", key);
        ODESimData data = table(key, id, NonSpatialTableId.VALUES, trace);
        trace.done(data.getRowCount() + " rows, " + data.getColumnDescriptionsCount() + " columns");
        return data;
    }

    /**
     * D7: the batch tables {@code info.outputs.tables} lists, read in parallel, as RPC's {@code LangevinBatchResultSet};
     * {@code null} without a table request when it lists none.
     */
    public LangevinBatchResultSet getLangevinBatchResultSet(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = nonSpatialDataset(id);
        if (key == null) {
            return rpc.getLangevinBatchResultSet(id);
        }
        Trace trace = new Trace("getLangevinBatchResultSet", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<NonSpatialTableId> listed = new ArrayList<>();
        List<NonSpatialTableId> tables = outputs(info).tables();
        for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
            if (tables != null && tables.contains(t)) {
                listed.add(t);
            }
        }
        if (listed.isEmpty()) {
            trace.done("no batch tables");
            return null;
        }
        requireArrow();
        List<java.util.concurrent.Future<SimulationDataClient.Answer<NonSpatialTable>>> reads = new ArrayList<>();
        try {
            for (NonSpatialTableId t : listed) {
                reads.add(TABLE_READS.submit(() -> requestTable(key, t)));
            }
            LangevinBatchResultSet batch = null;
            for (int i = 0; i < listed.size(); i++) {
                NonSpatialTableId t = listed.get(i);
                SimulationDataClient.Answer<NonSpatialTable> answer = joinTable(reads.get(i), key, t);
                ODESimData data = toODESimData(key, id, t, answer, trace);
                if (batch == null) {
                    // every table's modified is the data file's time, RPC's ODEDataInfo (design §8 step 4)
                    batch = new LangevinBatchResultSet(new cbit.vcell.simdata.ODEDataInfo(id.getOwner(), id.getID(),
                            answer.body().modified()));
                }
                switch (NonSpatialTableMapper.batchFileOf(t)) {
                    case Avg -> batch.setOdeSimDataAvg(data);
                    case Min -> batch.setOdeSimDataMin(data);
                    case Max -> batch.setOdeSimDataMax(data);
                    case Std -> batch.setOdeSimDataStd(data);
                    case ClusterCounts -> batch.setOdeSimDataClusterCounts(data);
                    case ClusterMean -> batch.setOdeSimDataClusterMean(data);
                    case ClusterOverall -> batch.setOdeSimDataClusterOverall(data);
                }
            }
            trace.done(listed.size() + " batch tables");
            return batch;
        } finally {
            for (java.util.concurrent.Future<?> f : reads) {
                f.cancel(true);   // nothing if read; otherwise (a failure) their answers are not wanted
            }
        }
    }

    private static SimulationDataClient.Answer<NonSpatialTable> joinTable(
            java.util.concurrent.Future<SimulationDataClient.Answer<NonSpatialTable>> f, DatasetKey key, NonSpatialTableId t)
            throws DataAccessException {
        try {
            return f.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DataAccessException("Reading the " + t.value() + " table of " + describe(key) + " was interrupted", e);
        } catch (java.util.concurrent.CancellationException e) {
            throw new DataAccessException("Reading the " + t.value() + " table of " + describe(key) + " was cancelled", e);
        } catch (java.util.concurrent.ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof DataAccessException d) {
                throw d;
            }
            if (cause instanceof RuntimeException r) {
                throw r;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw new DataAccessException("Reading the " + t.value() + " table of " + describe(key) + " failed: " + cause, cause);
        }
    }

    /** D25: {@code nfsim-species}, or {@code null} without a request when {@code info} lists none. */
    public org.vcell.solver.nfsim.NFSimMolecularConfigurations getNFSimMolecularConfigurations(VCDataIdentifier id)
            throws DataAccessException {
        DatasetKey key = nonSpatialDataset(id);
        if (key == null) {
            return rpc.getNFSimMolecularConfigurations(id);
        }
        Trace trace = new Trace("getNFSimMolecularConfigurations", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        if (!outputs(info).nfsimMolecularConfigurations()) {
            trace.done("no species");
            return null;
        }
        SimulationDataClient.Answer<NfsimSpecies> answer;
        try {
            answer = v2.getNfsimSpecies(key.id(), key.jobIndex());
        } catch (ApiException e) {
            throw failure("Reading the NFSim species of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        try {
            org.vcell.solver.nfsim.NFSimMolecularConfigurations configurations =
                    NfsimSpeciesMapper.toMolecularConfigurations(answer.body());
            trace.done(answer.body().species().size() + " species");
            return configurations;
        } catch (RuntimeException e) {
            throw new DataAccessException("Reading the NFSim species of " + describe(key)
                    + " failed: the answer could not be read (" + e.getMessage() + ")", e);
        }
    }

    /**
     * D8: the trajectory file parsed with its site names (when {@code info} lists them), or {@code null} without a
     * request when {@code info} lists no trajectory. Site names that went away between {@code info} and their read
     * ({@code 404}) cost only the names, as an unreadable site-ids file does over RPC; any other failure is one.
     */
    public SpringSaladTrajectory getLangevinTrajectory(VCDataIdentifier id) throws DataAccessException {
        DatasetKey key = nonSpatialDataset(id);
        if (key == null) {
            return rpc.getLangevinTrajectory(id);
        }
        Trace trace = new Trace("getLangevinTrajectory", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        if (!outputs(info).langevinTrajectory()) {
            trace.done("no trajectory");
            return null;
        }
        byte[] siteIds = null;
        if (outputs(info).langevinSiteIds()) {
            try {
                SimulationDataClient.Answer<byte[]> ids = v2.getLangevinSiteIds(key.id(), key.jobIndex(), InputStream::readAllBytes);
                trace.request(ids.wireBytes());
                siteIds = ids.body();
            } catch (ApiException e) {
                if (!notFound(e)) {
                    throw failure("Reading the SpringSaLaD site names of " + describe(key) + " failed", e);
                }
                trace.note("site names gone");
            }
        }
        byte[] names = siteIds;
        SimulationDataClient.Answer<SpringSaladTrajectory> answer;
        try {
            answer = v2.getLangevinTrajectory(key.id(), key.jobIndex(), in -> LangevinTrajectoryMapper.toTrajectory(in,
                    names == null ? null : new java.io.ByteArrayInputStream(names)));
        } catch (ApiException e) {
            throw failure("Reading the SpringSaLaD trajectory of " + describe(key) + " failed", e);
        }
        trace.request(answer.wireBytes());
        trace.done(answer.body().getFrames().size() + " frames");
        return answer.body();
    }

    // ------------------------------------------------------------------ time series and line scans (D16, D4)

    /*
     * docs/api-v2-time-series-design.md §6: D16 and D4 over TS-1's endpoints, behind their own switch (rolled out per
     * site, §6.4): time statistics refused (TS-2); a job split into time windows, with the progress delivered locally as
     * DataJobEvents and a cancel between windows (TS-5); a job RPC could not finish in its 120 s refused with RPC's
     * text. Finite-volume, Chombo and moving-boundary results ({@link #TIME_SERIES_FORMATS}). A request over one query's
     * caps is split into several queries, and region-variable statistics are computed here from v2 values (G5,
     * {@link #queriesOf}). Other formats and contour selections are refused here with no RPC call, and crossings on a
     * volume-region variable are dropped, its region values read unadjusted (lead architect, 2026-12-16).
     */

    /**
     * The switch of D16 and D4 over v2: {@code true} sends them to v2 (with {@value #SWITCH_PROPERTY} also true).
     * Default {@code false}; the installers set it per site (on for dev).
     */
    public static final String TIME_SERIES_PROPERTY = "vcell.desktop.dataV2.timeSeries";

    /** TS-2: what a request for time statistics is refused with, before any request. */
    public static final String TIME_STATISTICS_REFUSED = "time statistics are not served";

    /**
     * What a time series naming no variable is refused with, here, before any request on either path (the Time Plot
     * window with every Y-axis variable deselected sent one; RPC failed it with an index out of bounds). The same text
     * as {@code DataSetControllerImpl.NO_TIME_SERIES_VARIABLES}.
     */
    public static final String NO_TIME_SERIES_VARIABLES = cbit.vcell.simdata.DataSetControllerImpl.NO_TIME_SERIES_VARIABLES;

    /**
     * The kinds of stored variable whose values (D15) and time series (D16) of a spatial result are refused here, with
     * no request and no RPC path (Jim, 2026-12-11, G2 item 1): a {@code nonspatial} variable (only an old
     * {@code .functions} file lists one in a spatial result; RPC evaluated it as a volume function, or failed its time
     * series) and, defensively, an {@code undetermined} one (RPC's {@code getDataIdentifiers} fails before it is listed).
     */
    static final java.util.Set<VariableKind> REFUSED_KINDS = java.util.Collections.unmodifiableSet(
            java.util.EnumSet.of(VariableKind.NONSPATIAL, VariableKind.UNDETERMINED));

    /** The refusal's message, in the style of the server's {@code 400 not-spatial}. */
    static String refusedKind(String variable, VariableKind kind) {
        return "Values of '" + variable + "', a " + kind.value() + " variable, are not available in a spatial result.";
    }

    // ------------------------------------------------------------------ §10's clean refusals (no RPC call)

    /**
     * D15 of non-spatial or COMSOL results, in the server's words ({@code field-values}' {@code not-spatial} and
     * {@code unsupported-variable}). RPC fails too, but with no message for a person: a non-spatial result's is a
     * {@code NullPointerException}'s text, a COMSOL result's depends on its files.
     */
    static String refusedFormat(ResultsFormat format) {
        return format == ResultsFormat.NONSPATIAL ? "These results are not spatial: they have no field values."
                : "Field values of " + format.value() + " results are not available.";
    }

    /** D5 of COMSOL results, in the server's words ({@code unsupported-mesh}); RPC's failure depends on the files. */
    static final String COMSOL_MESH_REFUSED = "A comsol mesh is not available here.";

    // ------------------------------------------------------------------ the last rare edges, refused (2026-12-16)
    //
    // Lead architect, 2026-12-16: with every switch on, the desktop makes no RPC call for these; each is refused here
    // with a message saying what is not available for this kind of data, and why (superseding CD-20, which kept
    // unsupported meshes and contour variables on RPC). With a switch off they are RPC's, as before.

    /** D5 of a finite volume mesh the server answers {@code 400 unsupported-mesh} for (FM §2.6). */
    static final String UNSUPPORTED_MESH_REFUSED = "The mesh of these results is not available for this kind of data: "
            + "VCell no longer shows a finite volume mesh with contour elements or without regions.";

    /** D5 of field data made from Chombo results: M1 serves a simulation's Chombo mesh only, none under {@code {fd}}. */
    static final String CHOMBO_FIELD_DATA_MESH_REFUSED = "The mesh of this field data is not available for this kind "
            + "of data: VCell does not show the mesh of field data made from Chombo (embedded boundary) results.";

    /**
     * The 3D viewer's VTU and FEniCSx bundle data (D9-D12, D21-D23) of field data, with the group on: v2 has no such
     * endpoints under {@code {fd}}, and the desktop's 3D viewer opens simulations only ({@code FieldViewerServer}).
     */
    static final String FIELD_DATA_VIEWER_DATA_REFUSED = "The 3D viewer's data is not available for this kind of data: "
            + "field data has no VTU or FEniCSx results.";

    /**
     * D6-D8 and D25 of field data, with the group on: field data is spatial; it has no ODE, Langevin or NFSim results.
     */
    static final String FIELD_DATA_NON_SPATIAL_REFUSED = "Non-spatial results are not available for this kind of "
            + "data: field data is spatial, and has no ODE, Langevin or NFSim results.";

    /** D4 of a contour selection: no desktop code builds one, and contour elements are no longer read (FM §3). */
    static final String CONTOUR_SELECTION_REFUSED = "A line scan along a contour is not available for this kind of "
            + "data: VCell no longer reads contour elements, which no current solver writes.";

    static final String MESH_OF_THESE_RESULTS = "The mesh of these results is";
    static final String FIELD_VALUES_OF_THESE_RESULTS = "Values of these results are";
    static final String PARTICLES_OF_THESE_RESULTS = "Particles of these results are";
    static final String TIME_SERIES_OF_THESE_RESULTS = "Time series of these results are";
    static final String LINE_SCANS_OF_THESE_RESULTS = "Line scans of these results are";
    static final String KYMOGRAPH = "A kymograph";

    /**
     * D5, D15, D13, D16 and D4 of results whose {@code format} this client does not know ({@code unknown}: a value a
     * newer server sends); {@code what} is one of the {@code …_OF_THESE_RESULTS} phrases.
     */
    static String refusedUnknownFormat(String what) {
        return what + " not available for this kind of data: these results are stored in a format this version of "
                + "VCell does not know. A newer version of VCell may read them.";
    }

    /** D16 and D4 of results of a format v2 has no time series or line scans of (non-spatial, COMSOL, unknown). */
    static String refusedSeriesFormat(ResultsFormat format, String what) {
        if (format == ResultsFormat.NONSPATIAL) {
            return what + " not available for this kind of data: these results are not spatial.";
        }
        if (format == ResultsFormat.COMSOL) {
            return what + " not available for this kind of data: VCell does not read time series or line scans of "
                    + "comsol results.";
        }
        return refusedUnknownFormat(what);
    }

    /** D5 of a mesh of a kind other than {@code cartesian} and {@code moving-boundary}. */
    static String refusedMeshKind(MeshKind kind) {
        if (kind == MeshKind.UNKNOWN) {
            return MESH_OF_THESE_RESULTS + " not available for this kind of data: it is a kind of mesh this version of "
                    + "VCell does not know. A newer version of VCell may read it.";
        }
        return MESH_OF_THESE_RESULTS + " not available for this kind of data: VCell does not show a " + kind.value()
                + " mesh of these results.";
    }

    /**
     * D15 of a stored variable or function with no field values here (other than {@link #REFUSED_KINDS}, which
     * {@link #refusedKind} words): contour variables, point functions, kinds this client does not know, a
     * post-processing function of another kind, and post-processing or point variables of field data.
     */
    static String refusedVariable(String variable, DatasetVariable stored, boolean fieldData) {
        String values = "Values of '" + variable + "'";
        VariableKind kind = stored.kind();
        if (kind == VariableKind.CONTOUR || kind == VariableKind.CONTOUR_REGION) {
            return values + ", a " + kind.value() + " variable, are not available for this kind of data: VCell no "
                    + "longer reads contour elements, which no current solver writes.";
        }
        if (kind == VariableKind.UNKNOWN) {
            return values + " are not available for this kind of data: it is a kind of variable this version of VCell "
                    + "does not know. A newer version of VCell may read it.";
        }
        if (fieldData && (kind == VariableKind.POST_PROCESSING || kind == VariableKind.POINT)) {
            return values + ", a " + kind.value() + " variable, are not available for this kind of data: field data "
                    + "has volume and membrane values only.";
        }
        if (kind == VariableKind.POINT && stored.function()) {
            return values + ", a point function, are not available for this kind of data: VCell reads a point "
                    + "variable's stored values, not functions of them.";
        }
        if (stored.functionOrigin() == FunctionOrigin.POST_PROCESSING) {
            return values + ", a post-processing function of kind " + kind.value() + ", are not available for this "
                    + "kind of data: VCell reads post-processing functions only as post-processing images.";
        }
        return values + ", a " + kind.value() + " variable, are not available for this kind of data.";
    }

    /**
     * D16 (a kymograph) along a line that crosses a membrane, of a membrane, membrane-region or other variable that is
     * not a volume, volume-region or post-processing variable (no desktop selection makes one: membrane selections carry
     * no crossings): v2 adjusts the values beside a membrane for volume variables only. A volume-region or
     * post-processing variable's crossings are dropped instead (RPC never adjusts post-processing).
     */
    static String refusedCrossings(String what, String variable, VariableKind kind) {
        return what + " of '" + variable + "', a " + kind.value() + " variable, across a membrane is not available "
                + "for this kind of data: values beside a membrane are read only for volume variables. Draw the line "
                + "inside one compartment.";
    }

    /**
     * D13 where there are no particles at {@code time}: RPC's wording ({@code SimulationData}), which is RPC's exact
     * answer for field data and for spatial results without particles. For non-spatial results RPC fails with a
     * {@code NullPointerException}'s text instead (its {@code pdeDataMap} is never set); the facade uses this wording.
     */
    static String noParticles(double time) {
        return "particle data doesn't exist for time = " + time;
    }

    /**
     * The values read per window the facade aims at: about a second of server time (2^25, a quarter of the server's
     * {@code timeseries-max-work}), so nearly every C1-C3 request is one window.
     */
    static final long WINDOW_WORK = 1L << 25;

    /** The result values per window the facade aims at, well under the server's result cap (2^24). */
    static final long WINDOW_RESULT_VALUES = 1L << 22;

    /**
     * A whole job reading more values than this is refused before the first request, with RPC's text: about what RPC
     * could read in its 120 s timeout (TS-6, §6.2).
     */
    public static final long JOB_MAX_WORK = 1L << 30;

    /**
     * The saved-time files one window reads at most (each series reads each saved time's file once, a crossing series
     * three times): measured on dev (2026-12-17), a file not read before took 25-35 ms, so a window of 512 stays well
     * inside the server's 30 s storage timeout on a cold result, and takes well under a second warm. A time series of
     * a few points reads a few pages per file, so this, not {@link #WINDOW_WORK}, sizes its windows.
     */
    static final long WINDOW_TIME_FILES = 512;

    /**
     * A D16 job's measure, per saved time (design §6.2): the most values one query reads ({@code query}), the most result
     * values one query answers ({@code result}), the values every query reads ({@code job}), the most saved-time files
     * one query reads ({@code files}), and whether a function is read.
     */
    record Work(long query, long result, long job, long files, boolean functions) {
    }

    /**
     * The work of {@code queries} per saved time, as the server measures it (TimeSeriesReader): a query the server reads
     * by its indexed path ({@link #indexedPath}, and {@code pages}) by the pages around its points
     * ({@link TimeSeriesMapper#indexedValuesReadPerTime}); otherwise each series' whole array and each function
     * argument's (at most the largest) per time. A series split over several queries is read by each of them.
     */
    private static Work workOf(List<Query> queries, DatasetInfo info, OutputContext outputContext, String[] names,
                               VariableKind[] kinds, int[][] indices, int[][] crossings, CartesianMesh mesh,
                               boolean pages) {
        long work = 0;
        long result = 0;
        long job = 0;
        long files = 0;
        boolean hasFunctions = false;
        long largest = Math.max(1, Math.max(mesh.getNumVolumeElements(), mesh.getNumMembraneElements()));
        int blocks = 0;   // the stored variables, each a block of every saved time's file (its headers' pages)
        for (DatasetVariable dv : info.variables()) {
            blocks += dv.function() ? 0 : 1;
        }
        for (Query q : queries) {
            boolean indexed = pages && !q.regionStatistics()
                    && indexedPath(info, outputContext, names, kinds, indices, mesh, q);
            long queryWork = 0;
            long queryResult = 0;
            long queryFiles = 0;
            for (Piece piece : q.pieces()) {
                int v = piece.variable();
                long size = Math.max(1, TimeSeriesMapper.arraySize(mesh, kinds[v]));
                int arguments = arguments(info, outputContext, names[v]);
                hasFunctions |= arguments > 0;
                int crossed = q.regionStatistics() || crossings == null || crossings[v] == null ? 0
                        : TimeSeriesMapper.crossingCount(java.util.Arrays.copyOfRange(crossings[v],
                                Math.min(piece.from(), crossings[v].length), Math.min(piece.to(), crossings[v].length)));
                if (indexed) {
                    long[] argumentSizes = new long[functionOf(info, outputContext, names[v]) == null ? 0 : arguments];
                    java.util.Arrays.fill(argumentSizes, largest);
                    queryWork += TimeSeriesMapper.indexedValuesReadPerTime(
                            java.util.Arrays.copyOfRange(indices[v], piece.from(), piece.to()), size, argumentSizes,
                            crossed, blocks);
                } else {
                    queryWork += size + arguments * largest;
                }
                queryFiles += crossed > 0 ? 3 : 1;
                queryResult += piece.regionStatistics() ? TimeSeriesMapper.STATISTIC_COLUMNS.size() : piece.to() - piece.from();
            }
            job += queryWork;
            work = Math.max(work, queryWork);
            result = Math.max(result, queryResult);
            files = Math.max(files, queryFiles);
        }
        return new Work(work, result, job, files, hasFunctions);
    }

    /**
     * {@code window}'s {@code total} saved times in windows within the values read ({@link #WINDOW_WORK}), the result
     * values and the saved-time files ({@link #WINDOW_TIME_FILES}) a window aims at, and at most {@code maxTimes} saved
     * times (the server's own cap, once a {@code 413} has told it; {@link Integer#MAX_VALUE} before). A query reads each
     * saved time's file at least once, so a window never has more than {@link #WINDOW_TIME_FILES} saved times: the
     * server's default cap (512, time-series design §5.2) is never met.
     */
    private List<TimeWindow> slicesOf(TimeWindow window, int total, Work work, int maxTimes) {
        long perWindow = Math.min(total, Math.min(windowWork / Math.max(1, work.query()),
                WINDOW_RESULT_VALUES / Math.max(1, work.result())));
        perWindow = Math.min(perWindow, windowFiles / Math.max(1, work.files()));
        perWindow = Math.min(perWindow, maxTimes);
        return TimeSeriesMapper.slices(window, (int) Math.max(1, perWindow));
    }

    /**
     * Whether the server reads query {@code q} by the controller's indexed path, as far as the facade can tell; false
     * when it cannot (the server's own predicate, {@code DataSetControllerImpl.isSpecialTimeSeriesPath}, decides). Only
     * finite-volume results; a whole-field read is taken when any series has more points than 20 % of its kind's
     * elements or 10,000, or is a function using a gradient, field data or another of VCell's {@code vc} functions, an
     * expression not parsed, or more than 10,000 points times its symbols (the server's limits, applied here to every
     * kind and every symbol, so stricter).
     * A wrong answer costs a 413 on the first window, after which the job is sized by whole fields.
     */
    static boolean indexedPath(DatasetInfo info, OutputContext outputContext, String[] names, VariableKind[] kinds,
                               int[][] indices, CartesianMesh mesh, Query q) {
        if (info.format() != ResultsFormat.FINITE_VOLUME) {
            return false;
        }
        for (Piece piece : q.pieces()) {
            int v = piece.variable();
            int points = piece.to() - piece.from();   // the controller decides on each series it is sent
            long elements = TimeSeriesMapper.arraySize(mesh, kinds[v]);
            if (elements < 0 || points > 0.2 * elements || points > 10_000) {
                return false;
            }
            String expression = functionOf(info, outputContext, names[v]);
            if (expression != null) {
                try {
                    cbit.vcell.parser.Expression e = new cbit.vcell.parser.Expression(expression);
                    String[] symbols = e.getSymbols();
                    int n = Math.max(1, symbols == null ? 0 : symbols.length);
                    if ((long) n * points > 10_000) {
                        return false;
                    }
                    for (cbit.vcell.parser.FunctionInvocation invocation : e.getFunctionInvocations(null)) {
                        String name = invocation.getFunctionName();
                        // vcGrad, vcField and VCell's other whole-field functions (vcConv, vcProject); field(...)
                        String lower = name == null ? "" : name.toLowerCase(java.util.Locale.ROOT);
                        if (lower.startsWith("vc") || lower.startsWith("field")) {
                            return false;
                        }
                    }
                } catch (ExpressionException | RuntimeException e) {
                    return false;
                }
            }
        }
        return true;
    }

    /** The expression of {@code name} if it is a function (the dataset's or the caller's), else null. */
    private static String functionOf(DatasetInfo info, OutputContext outputContext, String name) {
        DatasetVariable v = FieldValuesMapper.variableOf(info, name);
        if (v != null) {
            return v.function() ? (v.expression() == null ? "" : v.expression()) : null;
        }
        AnnotatedFunction f = outputContext == null ? null : outputContext.getOutputFunction(name);
        return f == null || f.getExpression() == null ? null : f.getExpression().infix();
    }

    private volatile BooleanSupplier timeSeriesEnabled =
            () -> Boolean.parseBoolean(System.getProperty(TIME_SERIES_PROPERTY, "false"));

    /** The formats whose time series and line scans v2 serves (time-series design §0.1 (a)); others are refused. */
    static final java.util.Set<ResultsFormat> TIME_SERIES_FORMATS =
            java.util.EnumSet.of(ResultsFormat.FINITE_VOLUME, ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY);

    /** For tests: the time-series switch as given. */
    void setTimeSeriesEnabledForTesting(BooleanSupplier enabled) {
        timeSeriesEnabled = enabled;
    }

    private volatile long windowWork = WINDOW_WORK;
    private volatile long jobMaxWork = JOB_MAX_WORK;
    private volatile long windowFiles = WINDOW_TIME_FILES;

    /** For tests: another number of saved-time files per window. */
    void setTimeSeriesFilesForTesting(long files) {
        windowFiles = files;
    }

    /** For tests: other window and job sizes (values read). */
    void setTimeSeriesWorkForTesting(long window, long job) {
        windowWork = window;
        jobMaxWork = job;
    }

    private volatile java.util.function.Consumer<cbit.rmi.event.DataJobEvent> dataJobEvents;

    /**
     * Where the progress of a background time-series job goes (the session's {@code AsynchMessageManager}, so the
     * viewers' {@code DataJobListener}s move their dialogs as the data service's events did); null for nowhere.
     */
    public void setDataJobEvents(java.util.function.Consumer<cbit.rmi.event.DataJobEvent> sink) {
        dataJobEvents = sink;
    }

    private DatasetKey timeSeriesDataset(VCDataIdentifier id) {
        return timeSeriesEnabled.getAsBoolean() ? v2Dataset(id) : null;
    }

    /**
     * D16 {@code getTimeSeriesValues}: {@code time-series/query}, or {@code region-statistics/query} for space
     * statistics, as Arrow, in windows of saved times; the answers joined and mapped back to RPC's results (§4.1).
     */
    public org.vcell.util.document.TimeSeriesJobResults getTimeSeriesValues(OutputContext outputContext,
            VCDataIdentifier id, org.vcell.util.document.TimeSeriesJobSpec spec) throws DataAccessException {
        if (spec.getVariableNames() == null || spec.getVariableNames().length == 0) {
            throw new DataAccessException(NO_TIME_SERIES_VARIABLES);
        }
        DatasetKey key = timeSeriesDataset(id);
        if (key == null) {
            return rpc.getTimeSeriesValues(outputContext, id, spec);
        }
        Trace trace = new Trace("getTimeSeriesValues", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        if (!TIME_SERIES_FORMATS.contains(info.format())) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedSeriesFormat(info.format(), TIME_SERIES_OF_THESE_RESULTS));
        }
        for (String name : spec.getVariableNames()) {
            DatasetVariable stored = FieldValuesMapper.variableOf(info, name);
            if (stored != null && REFUSED_KINDS.contains(stored.kind())) {
                trace.done("refused: a " + stored.kind().value() + " variable");
                throw new DataAccessException(refusedKind(name, stored.kind()));
            }
        }
        if (spec.isCalcTimeStats()) {
            throw new DataAccessException(TIME_STATISTICS_REFUSED);
        }
        int[][] crossings = spec.getCrossingMembraneIndices() == null ? null : spec.getCrossingMembraneIndices().clone();
        for (int v = 0; crossings != null && v < crossings.length; v++) {
            if (crossings[v] == null) {
                continue;
            }
            VariableKind kind = kindOf(info, outputContext, spec.getVariableNames()[v]);
            if (kind == VariableKind.VOLUME) {
                continue;
            }
            if (kind == VariableKind.VOLUME_REGION || kind == VariableKind.POST_PROCESSING
                    || java.util.Arrays.stream(crossings[v]).noneMatch(c -> c >= 0)) {
                // v2 refuses crossings, even all -1, on any kind but a volume variable, so these are not sent. A
                // post-processing variable: RPC never adjusts it (DataSetControllerImpl skips post-processing). A
                // volume-region variable (a well-mixed kymograph across a membrane): its region values, unadjusted
                // (lead architect, 2026-12-16, option A); RPC's adjustment there is an index-confusion artefact, the
                // selection's region indexes compared with the membrane's volume indexes (time-series design §6.3a)
                crossings[v] = null;
            } else {
                // no desktop selection gives crossings to another kind (membrane selections carry none)
                trace.done("refused: crossings on a " + kind.value() + " variable");
                throw new DataAccessException(refusedCrossings(KYMOGRAPH, spec.getVariableNames()[v], kind));
            }
        }
        requireArrow();
        String[] names = spec.getVariableNames();
        int[][] indices = TimeSeriesMapper.indicesOf(spec);
        TimeWindow window = windowOf(spec, info);
        if (window == null) {
            info = info(key, Revalidate.ALWAYS, trace);   // a time saved since the description was read
            window = windowOf(spec, info);
        }
        if (window == null) {
            throw new DataAccessException("Couldn't find startTime " + spec.getStartTime());
        }
        List<org.vcell.api.dto.data.FunctionDefinition> functions = functionsFor(info, outputContext, names, key);
        CartesianMesh mesh = getMesh(id);
        String meshId = info.meshes().get(0).meshId();
        boolean statistics = spec.isCalcSpaceStats();
        VariableKind[] kinds = new VariableKind[names.length];
        for (int v = 0; v < names.length; v++) {
            kinds[v] = kindOf(info, outputContext, names[v]);
        }
        List<Query> queries = queriesOf(spec, crossings, indices, kinds, functions);
        int every = TimeSeriesMapper.every(window);
        int total = (window.toTimeIndex() - window.fromTimeIndex()) / every + 1;
        // the server's measure where the facade can tell its path; whole fields where it cannot, or after a 413 (below)
        // field data's zips are compressed: an indexed read inflates the file before each element, so whole fields
        Work estimate = workOf(queries, info, outputContext, names, kinds, indices, crossings, mesh, !key.fieldData());
        if (estimate.job() * total > jobMaxWork) {
            throw new DataAccessException(jobTooLargeMessage(estimate.functions(), estimate.job() * total, jobMaxWork));
        }
        // per query, its answer in each window
        List<List<TimeSeries>> series = new ArrayList<>();
        List<List<RegionStatistics>> regions = new ArrayList<>();
        for (int q = 0; q < queries.size(); q++) {
            series.add(new ArrayList<>());
            regions.add(new ArrayList<>());
        }
        int maxTimes = Integer.MAX_VALUE;   // the server's saved-time cap, once a 413 has said it (below)
        List<TimeWindow> slices = slicesOf(window, total, estimate, maxTimes);
        int sent = 0;
        boolean wholeFields = false;
        for (int i = 0; i < slices.size(); i++) {
            TimeWindow slice = slices.get(i);
            for (int q = 0; q < queries.size(); q++) {
                if (Thread.currentThread().isInterrupted()) {
                    trace.done("cancelled after " + sent + " of " + slices.size() * queries.size() + " requests");
                    throw org.vcell.util.UserCancelException.CANCEL_GENERIC;
                }
                Query query = queries.get(q);
                try {
                    if (query.regionStatistics()) {
                        SimulationDataClient.Answer<RegionStatistics> answer = v2.query(key.fieldData(), key.id(),
                                key.jobIndex(), SimulationDataClient.REGION_STATISTICS,
                                query.regionStatisticsQuery(names, indices, slice, meshId, functions),
                                ArrowStream.MEDIA_TYPE, TimeSeriesMapper::regionStatisticsFromArrow);
                        trace.request(answer.wireBytes());
                        requireTimes(info, slice, answer.body().timeIndexes(), answer.body().times(), key);
                        regions.get(q).add(answer.body());
                    } else {
                        SimulationDataClient.Answer<TimeSeries> answer = v2.query(key.fieldData(), key.id(),
                                key.jobIndex(), SimulationDataClient.TIME_SERIES,
                                query.timeSeriesQuery(names, indices, crossings, slice, meshId, functions),
                                ArrowStream.MEDIA_TYPE, TimeSeriesMapper::timeSeriesFromArrow);
                        trace.request(answer.wireBytes());
                        requireTimes(info, slice, answer.body().timeIndexes(), answer.body().times(), key);
                        series.get(q).add(answer.body());
                    }
                } catch (ApiException e) {
                    if (Thread.currentThread().isInterrupted()) {
                        trace.done("cancelled during request " + (sent + 1) + " of " + slices.size() * queries.size());
                        throw org.vcell.util.UserCancelException.CANCEL_GENERIC;
                    }
                    Integer serverMaxTimes = e.getCode() == 413 ? maxTimesOf(e) : null;
                    if (serverMaxTimes != null && serverMaxTimes < TimeSeriesMapper.timeIndexes(slice).length) {
                        // the server reads fewer saved times a request than this window has (a site set its
                        // time-series.max-times below the facade's 512): the job again in windows of at most that many.
                        // Usually the first window finds this out (it is the largest); a later one can while pods with
                        // different caps serve the job (a config roll), so any window restarts the job. Each retry has
                        // fewer times a window than the last, so this ends
                        maxTimes = serverMaxTimes;
                        slices = slicesOf(window, total, estimate, maxTimes);
                        series.forEach(List::clear);
                        regions.forEach(List::clear);
                        i = -1;
                        break;
                    }
                    if (e.getCode() == 413 && serverMaxTimes == null && i == 0 && !wholeFields) {
                        // a cap the server applies that the facade's paged estimate did not foresee: the server read a
                        // query by whole fields where the facade counted pages (its path decided otherwise), or RPC's
                        // 20 MB rule met by a larger paged window. The job again in windows sized by whole fields, as
                        // before 2026-12-17. Every window is as large as the first, so only the first can find this out
                        wholeFields = true;
                        estimate = workOf(queries, info, outputContext, names, kinds, indices, crossings, mesh, false);
                        if (estimate.job() * total > jobMaxWork) {
                            trace.done("refused: too large by whole fields after a 413");
                            throw new DataAccessException(jobTooLargeMessage(estimate.functions(),
                                    estimate.job() * total, jobMaxWork));
                        }
                        slices = slicesOf(window, total, estimate, maxTimes);
                        series.forEach(List::clear);
                        regions.forEach(List::clear);
                        i = -1;
                        break;
                    }
                    throw failure("Reading the time series of " + String.join(", ", names) + " of " + describe(key)
                            + " failed", e);
                }
                sent++;
            }
            if (i >= 0) {
                progress(spec, id, 100.0 * (i + 1) / slices.size());
            }
        }
        trace.done(slices.size() + " window(s) x " + queries.size() + " quer" + (queries.size() == 1 ? "y" : "ies")
                + (wholeFields ? ", sized by whole fields after a 413" : "")
                + (maxTimes < Integer.MAX_VALUE ? ", at most " + maxTimes + " saved times each after a 413" : ""));
        // each query's windows joined, then each variable's pieces joined in the request's order
        List<TimeSeriesPart> seriesParts = new ArrayList<>();
        List<org.vcell.api.dto.data.RegionStatisticsValues> statisticsOf =
                new ArrayList<>(java.util.Collections.nCopies(names.length, null));
        List<Integer> timeIndexes = java.util.Arrays.stream(TimeSeriesMapper.timeIndexes(window)).boxed().toList();
        List<Double> times = timeIndexes.stream().map(info.times()::get).toList();   // each answer's, by requireTimes
        for (int q = 0; q < queries.size(); q++) {
            Query query = queries.get(q);
            if (query.regionStatistics()) {
                RegionStatistics joined = TimeSeriesMapper.concatStatistics(regions.get(q));
                for (int r = 0; r < query.pieces().size(); r++) {
                    statisticsOf.set(query.pieces().get(r).variable(), joined.regions().get(r));
                }
            } else {
                TimeSeries joined = TimeSeriesMapper.concat(series.get(q));
                for (int r = 0; r < query.pieces().size(); r++) {
                    seriesParts.add(new TimeSeriesPart(query.pieces().get(r), joined, r));
                }
            }
        }
        org.vcell.api.dto.data.TimeSeriesValues[] valuesOf = new org.vcell.api.dto.data.TimeSeriesValues[names.length];
        for (int v = 0; v < names.length; v++) {
            List<TimeSeriesPart> parts = new ArrayList<>();
            for (TimeSeriesPart part : seriesParts) {
                if (part.piece().variable() == v) {
                    parts.add(part);
                }
            }
            if (!parts.isEmpty()) {
                parts.sort(java.util.Comparator.comparingInt(part -> part.piece().from()));
                valuesOf[v] = joinPoints(parts);
            } else if (statisticsOf.get(v) == null) {
                valuesOf[v] = new org.vcell.api.dto.data.TimeSeriesValues(names[v], kinds[v], 0, List.of());
            }
        }
        if (!statistics) {
            TimeSeries joined = new TimeSeries(meshId, timeIndexes, times,
                    java.util.Collections.unmodifiableList(java.util.Arrays.asList(valuesOf)));
            return TimeSeriesMapper.toResults(joined, names, indices);
        }
        return spaceStatistics(names, indices, kinds, mesh, times, statisticsOf, valuesOf);
    }

    // ------------------------------------------------------------------ D16 requests over the caps (G5)

    /**
     * The request bytes one query is kept under: half the server's body cap ({@code timeseries-body-max-bytes}, 1 MB),
     * as the indexes and crossings are written in JSON, so the functions and the rest of the body fit beside them.
     */
    static final long QUERY_BODY_BUDGET = 512 * 1024;

    /**
     * One part of a D16 request: variable {@code variable}'s points {@code [from, to)} as a time series, or (with
     * {@code regionStatistics}) its whole region as region statistics.
     */
    record Piece(int variable, int from, int to, boolean regionStatistics) {
    }

    /** The pieces one v2 query carries, all time series or all region statistics. */
    record Query(boolean regionStatistics, List<Piece> pieces) {

        org.vcell.api.dto.data.TimeSeriesQuery timeSeriesQuery(String[] names, int[][] indices, int[][] crossings,
                TimeWindow window, String meshId, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
            List<org.vcell.api.dto.data.TimeSeriesRequest> requests = new ArrayList<>(pieces.size());
            for (Piece p : pieces) {
                int[] c = crossings == null ? null : crossings[p.variable()];
                requests.add(new org.vcell.api.dto.data.TimeSeriesRequest(names[p.variable()],
                        new org.vcell.api.dto.data.IndexPoints(org.vcell.api.dto.data.IndexPoints.KIND,
                                boxed(indices[p.variable()], p.from(), p.to()),
                                c == null ? null : boxed(c, p.from(), p.to()))));
            }
            return new org.vcell.api.dto.data.TimeSeriesQuery(meshId, window,
                    java.util.Collections.unmodifiableList(requests), functions);
        }

        org.vcell.api.dto.data.RegionStatisticsQuery regionStatisticsQuery(String[] names, int[][] indices,
                TimeWindow window, String meshId, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
            List<org.vcell.api.dto.data.RegionStatisticsRequest> requests = new ArrayList<>(pieces.size());
            for (Piece p : pieces) {
                requests.add(new org.vcell.api.dto.data.RegionStatisticsRequest(names[p.variable()],
                        new org.vcell.api.dto.data.ElementRanges(org.vcell.api.dto.data.ElementRanges.KIND,
                                TimeSeriesMapper.ranges(indices[p.variable()]))));
            }
            return new org.vcell.api.dto.data.RegionStatisticsQuery(meshId, window,
                    java.util.Collections.unmodifiableList(requests), functions);
        }
    }

    /** A time-series piece's answer: series {@code index} of a query's joined answer. */
    private record TimeSeriesPart(Piece piece, TimeSeries answer, int index) {
    }

    private static List<Integer> boxed(int[] a, int from, int to) {
        List<Integer> list = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            list.add(a[i]);
        }
        return java.util.Collections.unmodifiableList(list);
    }

    /** The JSON bytes of an index list, about: its digits and a comma each. */
    private static long jsonBytes(int[] a, int from, int to) {
        long n = 0;
        for (int i = from; i < to; i++) {
            n += Integer.toString(a[i]).length() + 1;
        }
        return n;
    }

    /**
     * The v2 queries of a D16 request (G5: RPC answered every size, so none is refused for its size here). Values: each
     * variable's points in pieces of at most {@link TimeSeriesMapper#MAX_POINTS} and {@link #QUERY_BODY_BUDGET} bytes,
     * packed into queries of at most {@link TimeSeriesMapper#MAX_SERIES} series and that many bytes; a piece with
     * crossings goes alone (v2 takes crossings in a query of one series). Space statistics: a region per variable, up
     * to {@link TimeSeriesMapper#MAX_SERIES} per query, except for a volume-region or membrane-region variable, whose
     * statistics v2 does not compute: its values are read as a time series and its statistics computed here, as RPC
     * computes them ({@link #spaceStatistics}).
     */
    static List<Query> queriesOf(org.vcell.util.document.TimeSeriesJobSpec spec, int[][] crossings, int[][] indices,
                                 VariableKind[] kinds, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
        long budget = QUERY_BODY_BUDGET;
        List<Piece> seriesPieces = new ArrayList<>();
        List<Long> seriesBytes = new ArrayList<>();
        List<Piece> statisticsPieces = new ArrayList<>();
        List<Long> statisticsBytes = new ArrayList<>();
        for (int v = 0; v < indices.length; v++) {
            boolean region = kinds[v] == VariableKind.VOLUME_REGION || kinds[v] == VariableKind.MEMBRANE_REGION;
            if (spec.isCalcSpaceStats() && !region) {
                long bytes = 0;
                for (List<Integer> range : TimeSeriesMapper.ranges(indices[v])) {
                    bytes += Integer.toString(range.get(0)).length() + Integer.toString(range.get(1)).length() + 4;
                }
                statisticsPieces.add(new Piece(v, 0, indices[v].length, true));
                statisticsBytes.add(bytes);
                continue;
            }
            int[] c = crossings == null ? null : crossings[v];
            int from = 0;
            while (from < indices[v].length) {   // no piece for no points: v2 takes at least one, RPC's answer is empty
                int to = from;
                long bytes = 0;
                while (to < indices[v].length && to - from < TimeSeriesMapper.MAX_POINTS) {
                    long b = Integer.toString(indices[v][to]).length() + 1
                            + (c == null ? 0 : Integer.toString(c[to]).length() + 1);
                    if (to > from && bytes + b > budget) {
                        break;
                    }
                    bytes += b;
                    to++;
                }
                seriesPieces.add(new Piece(v, from, to, false));
                seriesBytes.add(bytes);
                from = to;
            }
        }
        List<Query> queries = new ArrayList<>();
        pack(seriesPieces, seriesBytes, false, crossings, budget, queries);
        pack(statisticsPieces, statisticsBytes, true, crossings, budget, queries);
        return queries;
    }

    private static void pack(List<Piece> pieces, List<Long> bytes, boolean regionStatistics, int[][] crossings,
                             long budget, List<Query> into) {
        List<Piece> current = new ArrayList<>();
        long currentBytes = 0;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            boolean crossed = !regionStatistics && hasCrossings(crossings, p);
            if (!current.isEmpty() && (crossed || current.size() == TimeSeriesMapper.MAX_SERIES
                    || currentBytes + bytes.get(i) > budget)) {
                into.add(new Query(regionStatistics, List.copyOf(current)));
                current.clear();
                currentBytes = 0;
            }
            current.add(p);
            currentBytes += bytes.get(i);
            if (crossed) {
                into.add(new Query(regionStatistics, List.copyOf(current)));
                current.clear();
                currentBytes = 0;
            }
        }
        if (!current.isEmpty()) {
            into.add(new Query(regionStatistics, List.copyOf(current)));
        }
    }

    private static boolean hasCrossings(int[][] crossings, Piece p) {
        int[] c = crossings == null ? null : crossings[p.variable()];
        for (int i = p.from(); c != null && i < p.to(); i++) {
            if (c[i] >= 0) {
                return true;
            }
        }
        return false;
    }

    /** One variable's time-series pieces, in point order, as one series (values are point-major). */
    private static org.vcell.api.dto.data.TimeSeriesValues joinPoints(List<TimeSeriesPart> parts) {
        org.vcell.api.dto.data.TimeSeriesValues first = parts.get(0).answer().series().get(parts.get(0).index());
        if (parts.size() == 1) {
            return first;
        }
        int points = 0;
        List<Double> values = new ArrayList<>();
        for (TimeSeriesPart part : parts) {
            org.vcell.api.dto.data.TimeSeriesValues s = part.answer().series().get(part.index());
            points += s.pointCount();
            values.addAll(s.values());
        }
        return new org.vcell.api.dto.data.TimeSeriesValues(first.variable(), first.kind(), points,
                java.util.Collections.unmodifiableList(values));
    }

    /**
     * RPC's space statistics ({@code TSJobResultsSpaceStats}) of each variable: v2's region statistics, or, for a
     * volume-region or membrane-region variable, computed here from its values as RPC computes them
     * ({@code VCData.calcSpaceStats}, {@code DataSetControllerImpl.calcSpatialStatsInfo}): every value at the requested
     * indexes counts, with no domain rule; {@code min} and {@code max} by {@code <} and {@code >}, so a NaN is skipped
     * by them while it makes the sum and the means NaN; {@code mean = sum / n}; each value weighed by the volume of the
     * mesh's volume element of the same index (a volume-region variable) or the area of the membrane element of the
     * same index (a membrane-region variable), {@code weightedMean = weightedSum / totalWeight}. As in RPC, one
     * undefined area leaves the whole answer without weighted statistics; so does a v2 region without them.
     */
    static org.vcell.util.document.TSJobResultsSpaceStats spaceStatistics(String[] names, int[][] indices,
            VariableKind[] kinds, CartesianMesh mesh, List<Double> times,
            List<org.vcell.api.dto.data.RegionStatisticsValues> statisticsOf,
            org.vcell.api.dto.data.TimeSeriesValues[] valuesOf) {
        int n = names.length;
        int t = times.size();
        double[][] min = new double[n][], max = new double[n][], mean = new double[n][], sum = new double[n][];
        double[][] wmean = new double[n][], wsum = new double[n][];
        double[] totalSpace = new double[n];
        boolean weighted = true;
        for (int v = 0; v < n; v++) {
            org.vcell.api.dto.data.RegionStatisticsValues r = statisticsOf.get(v);
            if (r != null) {
                min[v] = unboxedValues(r.min());
                max[v] = unboxedValues(r.max());
                mean[v] = unboxedValues(r.mean());
                sum[v] = unboxedValues(r.sum());
                if (r.weightedMean() == null || r.integral() == null || r.regionSize() == null) {
                    weighted = false;
                } else {
                    wmean[v] = unboxedValues(r.weightedMean());
                    wsum[v] = unboxedValues(r.integral());
                    totalSpace[v] = r.regionSize();
                }
                continue;
            }
            int[] ix = indices[v];
            double[] weight = new double[ix.length];
            boolean volume = kinds[v] == VariableKind.VOLUME_REGION;
            for (int j = 0; j < ix.length && weighted; j++) {
                if (volume) {
                    weight[j] = mesh.calculateMeshElementVolumeFromVolumeIndex(ix[j]);
                } else {
                    double area = mesh.getMembraneElements()[ix[j]].getArea();
                    if (area == cbit.vcell.solvers.MembraneElement.AREA_UNDEFINED) {
                        weighted = false;
                        break;
                    }
                    weight[j] = area;
                }
                totalSpace[v] += weight[j];
            }
            List<Double> values = valuesOf[v].values();
            min[v] = new double[t];
            max[v] = new double[t];
            mean[v] = new double[t];
            sum[v] = new double[t];
            wmean[v] = new double[t];
            wsum[v] = new double[t];
            for (int k = 0; k < t; k++) {
                double mn = Double.POSITIVE_INFINITY;
                double mx = Double.NEGATIVE_INFINITY;
                double s = 0;
                double ws = 0;
                for (int j = 0; j < ix.length; j++) {
                    Double boxed = values.get(j * t + k);
                    double val = boxed == null ? Double.NaN : boxed;
                    if (val < mn) {
                        mn = val;
                    }
                    if (val > mx) {
                        mx = val;
                    }
                    s += val;
                    ws += val * weight[j];
                }
                min[v][k] = mn;
                max[v][k] = mx;
                mean[v][k] = s / ix.length;
                sum[v][k] = s;
                wsum[v][k] = ws;
                wmean[v][k] = ws / totalSpace[v];
            }
        }
        double[] timesArray = unboxedValues(times);
        return new org.vcell.util.document.TSJobResultsSpaceStats(names, indices, timesArray, min, max, mean,
                weighted ? wmean : null, sum, weighted ? wsum : null, weighted ? totalSpace : null);
    }

    private static double[] unboxedValues(List<Double> list) {
        double[] a = new double[list.size()];
        for (int i = 0; i < a.length; i++) {
            Double d = list.get(i);
            a[i] = d == null ? Double.NaN : d;
        }
        return a;
    }

    /** RPC's refusal of a job too large ({@code DataSetControllerImpl}), counted in values read instead of bytes held. */
    static String jobTooLargeMessage(boolean functions, long values, long max) {
        return "Job too large" + (functions ? " (function variables)" : "") + ", reads approx. " + values
                + " values from storage (at most " + max + ").  Choose fewer datapoints or times.";
    }

    /** The request's window in {@code info}'s times, or null when its start is not one of them. */
    private static TimeWindow windowOf(org.vcell.util.document.TimeSeriesJobSpec spec, DatasetInfo info) {
        double[] times = info.times() == null ? new double[0]
                : info.times().stream().mapToDouble(Double::doubleValue).toArray();
        try {
            return TimeSeriesMapper.windowOf(spec, times);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** The answer is of the times asked for, as the description has them; otherwise the results changed (a re-run). */
    private static void requireTimes(DatasetInfo info, TimeWindow slice, List<Integer> timeIndexes, List<Double> times,
                                     DatasetKey key) throws DataAccessException {
        int[] asked = TimeSeriesMapper.timeIndexes(slice);
        boolean same = timeIndexes != null && times != null && timeIndexes.size() == asked.length
                && times.size() == asked.length;
        for (int i = 0; same && i < asked.length; i++) {
            same = timeIndexes.get(i) == asked[i] && sameTime(times.get(i), info.times().get(asked[i]));
        }
        if (!same) {
            throw new DataAccessException("Reading the time series of " + describe(key) + " failed: the server answered"
                    + " other times than asked for (the results changed while reading)");
        }
    }

    /** A background job's progress, as the data service sent it (DATA_PROGRESS, percent), delivered locally. */
    private void progress(org.vcell.util.document.TimeSeriesJobSpec spec, VCDataIdentifier id, double percent) {
        java.util.function.Consumer<cbit.rmi.event.DataJobEvent> sink = dataJobEvents;
        org.vcell.util.document.VCDataJobID job = spec.getVcDataJobID();
        if (sink == null || job == null || !job.isBackgroundTask()) {
            return;
        }
        sink.accept(new cbit.rmi.event.DataJobEvent(job, cbit.rmi.event.MessageEvent.DATA_PROGRESS, id.getDataKey(),
                id.getID(), percent));
    }

    /**
     * The {@code OutputContext} functions an export of {@code names} sends (null for none), for {@link ExportsV2Facade},
     * against the dataset {@code id} (the one the server checks them against: the request's first simulation and job),
     * its info read through this facade's cache. With {@code every}: every function {@code SimulationData} appends, as
     * RPC's export receives the whole {@code OutputContext} (a CSV's header lists them all as the dataset's variables),
     * when RPC binds them all in order ({@link #bindsInOrder}) and the server accepts them all
     * ({@link #acceptedByTheServer}). Otherwise, as #8 sends them, only those the exported variables use and the
     * functions they use (exports design §6), so one function the server refuses that the export does not use cannot
     * fail it. A function the export uses that the server refuses fails it, as before.
     */
    List<org.vcell.api.dto.data.FunctionDefinition> exportFunctions(VCSimulationDataIdentifier id,
            OutputContext outputContext, String[] names, boolean every) throws DataAccessException {
        if (outputContext == null || outputContext.getOutputFunctions() == null
                || outputContext.getOutputFunctions().length == 0) {
            return null;
        }
        DatasetKey key = new DatasetKey(Kind.SIMULATION, id.getSimulationKey().toString(), id.getJobIndex());
        Trace trace = new Trace("exportFunctions", key);
        DatasetInfo info = info(key, Revalidate.IF_STALE, trace);
        List<org.vcell.api.dto.data.FunctionDefinition> needed = functionsFor(info, outputContext, names, key);
        Appended appended = appendOutputFunctions(info, outputContext);
        List<org.vcell.api.dto.data.FunctionDefinition> all = !every || appended.failure() != null
                || appended.functions().isEmpty() || !bindsInOrder(appended.functions())
                ? null : TimeSeriesMapper.functionsOf(new OutputContext(appended.functions().toArray(new AnnotatedFunction[0])));
        if (all != null && acceptedByTheServer(info, all)) {
            trace.done(all.size() + " function(s), all of the OutputContext's");
            return all;
        }
        trace.done((needed == null ? 0 : needed.size()) + " function(s), those the export uses");
        return needed;
    }

    /**
     * Whether no function uses one defined after it: {@code SimulationData} binds each function against what precedes
     * it, so RPC fails on such a list where the server (which orders them by use) would accept it.
     */
    static boolean bindsInOrder(List<AnnotatedFunction> functions) {
        Set<String> later = new HashSet<>();
        for (AnnotatedFunction f : functions) {
            later.add(f.getName());
        }
        for (AnnotatedFunction f : functions) {
            later.remove(f.getName());
            String[] symbols = f.getExpression() == null ? null : f.getExpression().getSymbols();
            if (symbols != null) {
                for (String symbol : symbols) {
                    if (later.contains(symbol)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /**
     * Whether an export request carrying {@code functions} passes the server's checks of them: {@code ClientFunctions}'
     * validation and resolution against the dataset (as {@code ExportJobsService} and {@code ExportV2Runner} make
     * them), and, well within the request body's limit, at most {@code ClientFunctions.MAX_BODY_BYTES} of names and
     * expressions.
     */
    static boolean acceptedByTheServer(DatasetInfo info, List<org.vcell.api.dto.data.FunctionDefinition> functions) {
        long bytes = 0;
        for (org.vcell.api.dto.data.FunctionDefinition f : functions) {
            bytes += 64 + length(f.name()) + length(f.expression()) + length(f.domain());
        }
        return bytes <= org.vcell.api.mapping.data.ClientFunctions.MAX_BODY_BYTES
                && org.vcell.api.mapping.data.ClientFunctions.validateFunctions(functions).isEmpty()
                && org.vcell.api.mapping.data.ClientFunctions.resolve(info, functions).errors().isEmpty();
    }

    private static int length(String s) {
        return s == null ? 0 : s.length();
    }

    /**
     * The {@code OutputContext} functions the named variables need (each and those it uses), as
     * {@link #getSimDataBlock} sends them; null for none. A name the {@code OutputContext} defines after a refused one
     * fails as RPC does.
     */
    private List<org.vcell.api.dto.data.FunctionDefinition> functionsFor(DatasetInfo info, OutputContext outputContext,
            String[] names, DatasetKey key) throws DataAccessException {
        Appended appended = appendOutputFunctions(info, outputContext);
        LinkedHashSet<AnnotatedFunction> needed = new LinkedHashSet<>();
        for (String name : names) {
            if (FieldValuesMapper.variableOf(info, name) != null) {
                continue;
            }
            AnnotatedFunction own = null;
            for (AnnotatedFunction f : appended.functions()) {
                if (f.getName().equals(name)) {
                    own = f;
                    break;
                }
            }
            if (own == null && outputContext != null && outputContext.getOutputFunction(name) != null
                    && appended.failure() != null) {
                throw new DataAccessException("Reading " + name + " of " + describe(key) + " failed: " + appended.failure());
            }
            if (own != null) {
                needed.addAll(dependencies(own, appended.functions()));
            }
        }
        if (appended.failure() != null) {
            lg.error(appended.failure());
        }
        if (needed.isEmpty()) {
            return null;
        }
        // in the OutputContext's order, as #8 sends them
        List<AnnotatedFunction> ordered = new ArrayList<>();
        for (AnnotatedFunction f : appended.functions()) {
            if (needed.contains(f)) {
                ordered.add(f);
            }
        }
        return TimeSeriesMapper.functionsOf(new OutputContext(ordered.toArray(new AnnotatedFunction[0])));
    }

    /** The kind of a stored variable or an {@code OutputContext} function; volume when neither (the server says). */
    private static VariableKind kindOf(DatasetInfo info, OutputContext outputContext, String name) {
        DatasetVariable v = FieldValuesMapper.variableOf(info, name);
        if (v != null) {
            return v.kind();
        }
        AnnotatedFunction f = outputContext == null ? null : outputContext.getOutputFunction(name);
        return f == null || f.getFunctionType() == null ? VariableKind.VOLUME
                : org.vcell.api.mapping.data.DatasetVariableMapper.kindOf(f.getFunctionType());
    }

    /** For the work estimate: how many of the dataset's variables a function reads (0 for a stored variable). */
    private static int arguments(DatasetInfo info, OutputContext outputContext, String name) {
        DatasetVariable v = FieldValuesMapper.variableOf(info, name);
        String[] symbols = null;
        try {
            if (v != null && v.function() && v.expression() != null) {
                symbols = new cbit.vcell.parser.Expression(v.expression()).getSymbols();
            } else if (v == null && outputContext != null && outputContext.getOutputFunction(name) != null) {
                symbols = outputContext.getOutputFunction(name).getExpression().getSymbols();
            }
        } catch (ExpressionException e) {
            return 1;
        }
        int n = 0;
        for (int i = 0; symbols != null && i < symbols.length; i++) {
            n += FieldValuesMapper.variableOf(info, symbols[i]) != null ? 1 : 0;
        }
        return n;
    }

    /**
     * D4 {@code getLineScan}: the selection sampled on the dataset's mesh here (a copy: the caller's keeps its own), the
     * samples sent to {@code line-scan/query}, and {@code PlotData(distances, values)} back (TS-4). Refused with no RPC
     * call (lead architect, 2026-12-16): a contour selection ({@link #CONTOUR_SELECTION_REFUSED}), results of another
     * format ({@link #refusedSeriesFormat}), a {@code nonspatial} or {@code undetermined} variable ({@link #refusedKind},
     * as D15 and D16). Crossings on a volume-region variable are not sent: its region values, unadjusted (option A,
     * 2026-12-16; RPC's adjustment there is an index-confusion artefact).
     */
    public cbit.plot.PlotData getLineScan(OutputContext outputContext, VCDataIdentifier id, String variable, double time,
                                          cbit.vcell.simdata.SpatialSelection selection) throws DataAccessException {
        DatasetKey key = timeSeriesDataset(id);
        if (key == null) {
            return rpc.getLineScan(outputContext, id, variable, time, selection);
        }
        if (selection instanceof cbit.vcell.simdata.SpatialSelectionContour) {
            // no desktop code builds one (time-series design §6.3a); the server has no contour selection (§2)
            new Trace("getLineScan " + variable + " t=" + time, key).done("refused: a contour selection");
            throw new DataAccessException(CONTOUR_SELECTION_REFUSED);
        }
        if (selection == null) {
            throw new IllegalArgumentException("null spatialSelection");
        }
        if (selection.isPoint()) {
            throw new RuntimeException("'Point' spatialSelection not expected");
        }
        Trace trace = new Trace("getLineScan " + variable + " t=" + time, key);
        DatasetInfo info = info(key, Revalidate.NEVER, trace);
        if (!TIME_SERIES_FORMATS.contains(info.format())) {
            trace.done("refused: " + info.format().value() + " results");
            throw new DataAccessException(refusedSeriesFormat(info.format(), LINE_SCANS_OF_THESE_RESULTS));
        }
        DatasetVariable stored = FieldValuesMapper.variableOf(info, variable);
        if (stored != null && REFUSED_KINDS.contains(stored.kind())) {
            // the description may predate a re-run that writes the variable with a served kind: refuse on a fresh one
            info = info(key, Revalidate.ALWAYS, trace);
            stored = FieldValuesMapper.variableOf(info, variable);
        }
        if (stored != null && REFUSED_KINDS.contains(stored.kind())) {
            // as D15 and D16 (G2 item 1): no line scan of a nonspatial or undetermined variable
            trace.done("refused: a " + stored.kind().value() + " variable");
            throw new DataAccessException(refusedKind(variable, stored.kind()));
        }
        if (info.times() == null || info.times().isEmpty()) {
            return null;
        }
        CartesianMesh mesh = getMesh(id);
        cbit.vcell.simdata.SpatialSelection copy = copyOf(selection);
        copy.setMesh(mesh);
        boolean volume;
        cbit.vcell.simdata.SpatialSelection.SSHelper helper;
        if (copy instanceof cbit.vcell.simdata.SpatialSelectionVolume v) {
            volume = true;
            helper = v.getIndexSamples(0.0, 1.0);
        } else if (copy instanceof cbit.vcell.simdata.SpatialSelectionMembrane m) {
            volume = false;
            helper = m.getIndexSamples();
        } else {
            throw new RuntimeException("unexpected SpatialSelection type " + selection.getClass().toString());
        }
        List<org.vcell.api.dto.data.FunctionDefinition> functions = functionsFor(info, outputContext,
                new String[]{variable}, key);
        VariableKind kind = kindOf(info, outputContext, variable);
        cbit.vcell.math.VariableType type = org.vcell.api.mapping.data.DatasetVariableMapper.toVariableType(kind);
        if (volume && kind != VariableKind.VOLUME && kind != VariableKind.VOLUME_REGION) {
            throw new RuntimeException(cbit.vcell.simdata.SpatialSelectionVolume.class.getName()
                    + " does not support variableType=" + type);
        }
        LineScanMapper.checkSelection(type, helper.getVariableType());
        if (volume && kind != VariableKind.VOLUME && helper.getMembraneIndexesInOut() != null) {
            // v2 refuses crossings, even all -1, on any kind but a volume variable. A volume-region variable (the
            // only other field kind a volume selection takes here): its region values, unadjusted
            // (lead architect, 2026-12-16, option A). RPC's adjustment compares the membrane's volume indexes with the
            // selection's region indexes, an artefact (time-series design §6.3a); v2 refuses these crossings
            trace.note("crossings on a " + kind.value() + " variable not sent: region values unadjusted");
            helper = new cbit.vcell.simdata.SpatialSelection.SSHelper(helper.getSampleCoordinates(),
                    helper.getSampledIndexes(), helper.getVariableType(), null);
        }
        String meshId = info.meshes().get(0).meshId();
        for (int attempt = 0; ; attempt++) {
            int timeIndex = timeIndex(info, time);
            if (timeIndex < 0 && attempt == 0) {
                info = info(key, Revalidate.ALWAYS, trace);
                continue;
            }
            if (timeIndex < 0) {
                throw new DataAccessException("data at time=" + time + " not found");
            }
            SimulationDataClient.Answer<LineScan> answer;
            try {
                answer = v2.query(key.fieldData(), key.id(), key.jobIndex(), SimulationDataClient.LINE_SCAN,
                        LineScanMapper.toQuery(meshId, timeIndex, variable, volume, helper, functions),
                        "application/json", v2.json(LineScan.class));
            } catch (ApiException e) {
                if (Thread.currentThread().isInterrupted()) {
                    throw org.vcell.util.UserCancelException.CANCEL_GENERIC;   // cancelled during the request
                }
                throw failure("Reading the line scan of " + variable + " of " + describe(key) + " at t=" + time
                        + " failed", e);
            }
            trace.request(answer.wireBytes());
            if (sameTime(answer.body().time(), time)) {
                List<Double> boxed = answer.body().values();
                double[] values = new double[boxed.size()];
                for (int i = 0; i < values.length; i++) {
                    Double d = boxed.get(i);
                    values[i] = d == null ? Double.NaN : d;
                }
                trace.done(values.length + " samples");
                return new cbit.plot.PlotData(helper.getWorldCoordinateLengths(), values);
            }
            if (attempt > 0) {
                throw new DataAccessException("Reading the line scan of " + variable + " of " + describe(key) + " at t="
                        + time + " failed: the server answered another time for its index (the results changed while"
                        + " reading)");
            }
            info = info(key, Revalidate.ALWAYS, trace);
        }
    }

    /** A copy of a selection, as RPC's serialization made one (its mesh is transient). */
    private static cbit.vcell.simdata.SpatialSelection copyOf(cbit.vcell.simdata.SpatialSelection selection) {
        try {
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
                oos.writeObject(selection);
            }
            try (java.io.ObjectInputStream ois = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(bos.toByteArray()))) {
                return (cbit.vcell.simdata.SpatialSelection) ois.readObject();
            }
        } catch (java.io.IOException | ClassNotFoundException e) {
            throw new IllegalStateException("could not copy the selection", e);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** The index of {@code time} in {@code info.times} by exact equality, as {@code SimulationData}'s map; -1 if none. */
    static int timeIndex(DatasetInfo info, double time) {
        List<Double> times = info.times();
        for (int i = 0; times != null && i < times.size(); i++) {
            if (sameTime(times.get(i), time)) {
                return i;
            }
        }
        return -1;
    }

    /** {@code Double.equals}: the equality of {@code SimulationData}'s {@code HashMap<Double, Integer>}. */
    private static boolean sameTime(double a, double b) {
        return Double.doubleToLongBits(a) == Double.doubleToLongBits(b);
    }

    private void requireArrow() throws DataAccessException {
        if (!arrowAvailable.getAsBoolean()) {
            lg.error(ARROW_MISSING);
            throw new DataAccessException(ARROW_MISSING);
        }
    }

    private static String describe(DatasetKey key) {
        return key.fieldData() ? "field data " + key.id() : "simulation " + key.id() + " job " + key.jobIndex();
    }

    /**
     * A v2 failure as the exceptions the viewers handle: {@code 404} an {@link ObjectNotFoundException}
     * ({@code not-found}) or a {@link ResultsNotAvailableYetException} ({@code no-results}, with the server's detail
     * alone: not yet written, or still being written), both final; everything else (a
     * {@code 400}, {@code 401}, {@code 403}, {@code 5xx}, {@code 503}, no answer) a {@link DataAccessException} with
     * the problem's text. A {@code 429} ({@code too-many-requests}, or any {@code 429}: the client already waited its
     * {@code Retry-After} and asked once more, {@code RetryAfterHttpClient}) is {@link ProblemMapper#toDomainException}'s
     * {@link ProblemMapper#SERVER_BUSY}, as the v1 calls report it ({@code ExceptionHandler}; plan D-20). So is a
     * {@code 503} with a {@code Retry-After} the client waits for (the server's anonymous capacity or data share was
     * full): the client already sent it up to three times ({@code RetryAfterHttpClient}, amended 2026-12-04). A
     * {@code 503} without one (a storage stall, a proxy's) keeps the problem's text. Nothing is repeated here, over v2
     * or RPC.
     */
    static DataAccessException failure(String what, ApiException e) {
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        Exception domain = problem == null ? null : ProblemMapper.toDomainException(problem);
        if (e.getCode() == 429 || (domain != null && ProblemMapper.SERVER_BUSY.equals(domain.getMessage()))
                || RetryAfterHttpClient.isRetriedServiceUnavailable(e.getCode(), e.getResponseHeaders())) {
            return new DataAccessException(ProblemMapper.SERVER_BUSY, e);
        }
        String text = SimulationControllerV2Facade.problemText(e, problem);
        if (problem != null) {
            if (domain instanceof ObjectNotFoundException) {
                return new ObjectNotFoundException(what + ": " + text, e);
            }
            if (org.vcell.api.dto.problem.ProblemType.fromType(problem.type()) == org.vcell.api.dto.problem.ProblemType.NO_RESULTS) {
                // not a failure: nothing written yet, or a running solver still writing its results file (the
                // server's detail says which, and to try again); the desktop shows it as a notice, not an error
                return new ResultsNotAvailableYetException(problem.detail() != null ? problem.detail() : text, e);
            }
        } else if (e.getCode() == 404) {
            return new ObjectNotFoundException(what + ": not found (HTTP 404)", e);
        }
        return new DataAccessException(what + ": " + text, e);
    }

    /** One call's requests, bytes and time, logged once (§7.4). */
    private static final class Trace {
        private final String what;
        private final long start = System.nanoTime();
        private int requests;
        private long bytes;
        private String note;

        Trace(String call, DatasetKey key) {
            this.what = call + " " + describe(key);
        }

        void request(long wireBytes) {
            requests++;
            bytes += wireBytes;
        }

        void note(String text) {
            note = text;
        }

        void done(String detail) {
            Level level = Boolean.getBoolean(TIMING_PROPERTY) ? Level.WARN : Level.DEBUG;
            if (lg.isEnabled(level)) {
                lg.log(level, "data v2 {}: {} request(s), {} bytes, {} ms ({}{})", what, requests, bytes,
                        (System.nanoTime() - start) / 1_000_000, detail, note == null ? "" : "; " + note);
            }
        }
    }
}
