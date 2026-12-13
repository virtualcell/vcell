package org.vcell.restq.v2.data;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.StringTokenizer;

import cbit.vcell.field.FieldDataIdentifierSpec;
import cbit.vcell.field.FieldFunctionArguments;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.MembraneElement;
import org.vcell.util.document.ExternalDataIdentifier;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.LangevinBatchResultSet;
import cbit.vcell.math.MathException;
import cbit.vcell.math.RowColumnResultSet;
import cbit.vcell.math.VariableType;
import org.vcell.util.document.TimeSeriesJobResults;
import org.vcell.util.document.TimeSeriesJobSpec;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.ParticleDataBlock;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.simdata.SimDataConstants;
import cbit.vcell.simdata.SimulationData;
import cbit.vcell.simdata.VCData;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.ode.ODESimData;
import org.vcell.util.document.SimResampleInfoProvider;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.api.mapping.data.DatasetVariableMapper;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.solver.fenics.FenicsBundle;
import org.vcell.solver.fenics.FenicsLocatedSamples;
import org.vcell.solver.fenics.FenicsSamples;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.api.mapping.data.VtuMapper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;
import org.vcell.vis.io.VtuFileContainer;
import org.vcell.vis.io.VtuVarInfo;

/**
 * {@link DatasetStorage} over {@link DataSetControllerImpl}, in the pod (DM-10), as the exporter and {@code FieldDataService}
 * already read storage, but with a {@link Cachetable} (design §4.1): the data service's 20-minute expiry and a byte budget
 * that the {@code Cachetable} spends at 2,000 bytes per dataset, whatever its mesh holds (§1.1), so the budget is really
 * an entry count (DM-19).
 *
 * <p>The functions are those stored with the results: an empty {@link OutputContext} (DM-4).
 *
 * <p><b>Users whose results are only on secondary storage.</b> {@code DataSetControllerImpl} creates a user's primary
 * directory when it is missing, and {@code SimulationData} needs one to exist before it looks on secondary storage. A
 * read-only data pod must not create directories, so when the user has no primary directory the dataset is read through
 * a second controller rooted at secondary storage (same {@code Cachetable}; the cache key is the dataset), exactly where
 * the RPC path would find it after creating the empty primary directory.
 *
 * <p><b>Fields</b> (docs/api-v2-field-values-mesh-design.md §5.1, FM-13). The controllers never put blocks into the
 * {@code Cachetable} ({@code DataSetControllerImpl}'s block caching is off), which so holds datasets only; the data
 * store caches fields in a cache of its own. A stored variable's block is read through the dataset's {@link VCData}
 * (which reads the file each time), never through {@code DataSetControllerImpl.getSimDataBlock}, which writes NaN over
 * the Chombo sentinel in the array it returns (row 3 (b)).
 */
public final class SimulationStorage implements DatasetStorage {

    private static final Logger lg = LogManager.getLogger(SimulationStorage.class);

    /** The data service's expiry ({@code SimDataServer}). */
    static final long CACHE_EXPIRY_MS = 20 * Cachetable.minute;

    /** What the {@code Cachetable} counts for one dataset ({@code SimulationData}'s "a guess"). */
    public static final long BYTES_PER_DATASET = 2_000;

    /** The longest {@code .log} header read to find a non-spatial data file's name; the name is on its first lines. */
    static final int LOG_HEADER_BYTES = 4_096;

    private static final OutputContext STORED_FUNCTIONS_ONLY = new OutputContext(new AnnotatedFunction[0]);

    private final File primaryRoot;
    private final File secondaryRoot;
    private final DataSetControllerImpl primaryFirst;
    private final DataSetControllerImpl secondaryOnly;

    /**
     * @param primaryRoot   {@code vcell.primarySimdatadir.internal}
     * @param secondaryRoot {@code vcell.secondarySimdatadir.internal}; null is the primary
     * @param cacheBytes    {@code vcell.api.data.cacheBytes}
     */
    public SimulationStorage(File primaryRoot, File secondaryRoot, long cacheBytes) throws FileNotFoundException {
        this(primaryRoot, secondaryRoot, new Cachetable(CACHE_EXPIRY_MS, cacheBytes));
    }

    /** Over a given {@code Cachetable}: tests share one with an RPC {@code DataSetControllerImpl}, as a pod could. */
    SimulationStorage(File primaryRoot, File secondaryRoot, Cachetable cache) throws FileNotFoundException {
        this.primaryRoot = primaryRoot;
        this.secondaryRoot = secondaryRoot == null ? primaryRoot : secondaryRoot;
        this.primaryFirst = new DataSetControllerImpl(cache, this.primaryRoot, this.secondaryRoot, false);
        this.secondaryOnly = new DataSetControllerImpl(cache, this.secondaryRoot, null, false);
    }

    public File primaryRoot() {
        return primaryRoot;
    }

    @Override
    public boolean onPrimary(SimResampleInfoProvider id) {
        File userDir = primaryUserDir(id);
        return new File(userDir, SimulationData.createCanonicalSimLogFileName(id.getSimulationKey(), id.getJobIndex(), false)).exists()
                || new File(userDir, SimulationData.createCanonicalSimLogFileName(id.getSimulationKey(), 0, true)).exists();
    }

    @Override
    public String fingerprint(SimResampleInfoProvider id) throws DataAccessException {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        File log = locator.getLogFile();
        // and the post-processing file info.outputs.postProcessing reports: its appearing or going changes the version
        String stamp = stamp(log) + "|" + stamp(locator.getFunctionsFile(false)) + "|" + stamp(locator.getPostProcessFile());
        String dataFile = nonSpatialDataFile(log);
        if (dataFile == null) {
            return stamp;
        }
        StringBuilder s = new StringBuilder(stamp).append('|').append(stamp(locator.getFile(dataFile)));
        // the Langevin batch tables and trajectory files info.outputs lists (non-spatial design §3.4): a batch run writes
        // them after its data file, so their appearing changes the results' version
        String base = baseName(dataFile);
        if (base != null) {
            for (LangevinBatchResultSet.LangevinFileType type : LangevinBatchResultSet.LangevinFileType.values()) {
                s.append('|').append(stamp(locator.getFile(base + type.suffix() + type.extension())));
            }
            // and the run folder's copies SimulationData falls back to when the flat ones are missing (local runs)
            s.append('|').append(stamp(locator.getFile(base + "_FOLDER" + File.separator + "viewer_files"
                    + File.separator + base + "_VIEW_Run0.txt")));
            s.append('|').append(stamp(locator.getFile(base + "_FOLDER" + File.separator + "data" + File.separator
                    + "Run0" + File.separator + "SiteIDs.csv")));
        }
        return s.toString();
    }

    @Override
    public StoredMetadata read(SimResampleInfoProvider id) throws DataAccessException {
        DataSetControllerImpl dataSetController = controllerFor(id);
        try {
            DataIdentifier[] identifiers = dataSetController.getDataIdentifiers(STORED_FUNCTIONS_ONLY, id);
            AnnotatedFunction[] functions = dataSetController.getFunctions(STORED_FUNCTIONS_ONLY, id);
            boolean comsol = dataSetController.getIsComsol(id);
            boolean chombo = dataSetController.getIsChombo(id);
            boolean movingBoundary = dataSetController.getIsMovingBoundary(id);
            VCData vcData = dataSetController.getVCData(id);
            SimulationData.SimDataFileLocator locator = locate(id);
            // non-spatial: ODE, IDA, stochastic and Langevin batch results, which SimulationData reports as ODE data,
            // and NFSim's (rule-based) results, which it does not but which have no mesh either (decision 2026-12-03,
            // dataset-metadata design §2.2)
            boolean nonSpatial = vcData instanceof SimulationData sd
                    && (sd.getIsODEData() || (locator != null && isNFSimLog(locator.getLogFile())));
            // D24's rule (DataServerImpl.getVtuTimes): COMSOL's times come from its VTU source, every other format's are D2
            double[] times = comsol
                    ? dataSetController.getVtuTimes(dataSetController.getComsolSimFiles(id), id)
                    : dataSetController.getDataSetTimes(id);
            boolean particles = dataSetController.getParticleDataExists(id);
            boolean nfsim = locator != null && locator.getNFSimOutputFile().exists();
            // non-spatial outputs (non-spatial design §3.4): the batch tables RPC D7 reads (IDA results only), and the
            // trajectory files D8 reads
            Set<NonSpatialTableId> batchTables = EnumSet.noneOf(NonSpatialTableId.class);
            boolean trajectory = false;
            boolean siteIds = false;
            if (nonSpatial) {
                SimulationData sd = (SimulationData) vcData;
                trajectory = langevinFile(sd, OutputFile.LANGEVIN_TRAJECTORY) != null;
                siteIds = langevinFile(sd, OutputFile.LANGEVIN_SITE_IDS) != null;
                if (sd.getIsIDAData()) {
                    for (NonSpatialTableId t : NonSpatialTableMapper.BATCH_TABLES) {
                        if (sd.getLangevinFile(NonSpatialTableMapper.batchFileOf(t)) != null) {
                            batchTables.add(t);
                        }
                    }
                }
            }
            ResultsFormat format = DatasetInfoMapper.formatOf(nonSpatial, chombo, movingBoundary, comsol);
            // the file RPC D18 reads (DataSetControllerImpl.doDataOperation): a simulation's own data only
            boolean postProcessing = vcData instanceof SimulationData sd
                    && sd.getDataProcessingOutputSourceFileHDF5().isFile();
            return new StoredMetadata(format, times, identifiers, functions, particles, nfsim, batchTables, trajectory,
                    siteIds, hasVtu(id, format, vcData), postProcessing);
        } catch (DataAccessException e) {
            throw e;
        } catch (IOException | RuntimeException | cbit.vcell.parser.ExpressionBindingException e) {
            throw new DataAccessException("could not read the metadata of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    /**
     * Whether the results have VTU meshes (3D viewer design §7): moving boundary results, and Chombo results saved in
     * Chombo's format, which the VTU paths read ({@code SimulationData.getChomboFiles}). A Chombo run saved only in
     * VCell's format has none, as its {@code .simtask.xml} says. When that file cannot be read the answer is true, so the
     * VTU endpoints report the read's own failure, as before.
     */
    static boolean hasVtu(SimResampleInfoProvider id, ResultsFormat format, VCData vcData) {
        if (!VtuMapper.VTU_FORMATS.contains(format)) {
            return false;
        }
        if (format != ResultsFormat.CHOMBO || !(vcData instanceof SimulationData sd)) {
            return true;
        }
        try {
            return sd.hasChomboFormatOutput();
        } catch (IOException | cbit.vcell.xml.XmlParseException | cbit.vcell.parser.ExpressionException | RuntimeException e) {
            // no or an unreadable .simtask.xml
            lg.warn("{}: could not tell whether its Chombo results were saved in Chombo's format: {}", id.getID(),
                    e.getMessage());
            return true;
        }
    }

    @Override
    public CartesianMesh mesh(SimResampleInfoProvider id) throws DataAccessException {
        try {
            return controllerFor(id).getMesh(id);
        } catch (IOException | MathException | RuntimeException e) {
            throw new DataAccessException("could not read the mesh of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public String meshFingerprint(SimResampleInfoProvider id) {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        // the files SimulationData reads the mesh from (getMeshFile tries .mesh, then .mesh.hdf5; a moving boundary
        // run's locator names its .h5 for both), with its metrics and subdomain names
        return stamp(locator.getMeshFile(false)) + "|" + stamp(locator.getMeshFile(true)) + "|"
                + stamp(locator.getMeshMetricsFile()) + "|" + stamp(locator.getSubdomainFile());
    }

    @Override
    public String timeFingerprint(SimResampleInfoProvider id, double time, boolean function) throws DataAccessException {
        VCData vcData;
        try {
            vcData = controllerFor(id).getVCData(id);
        } catch (IOException e) {
            throw new DataAccessException("could not read " + id.getID() + ": " + e.getMessage(), e);
        }
        if (!(vcData instanceof SimulationData sd)) {
            throw new DataAccessException("no field versions for " + id.getID());
        }
        StringBuilder stamp = new StringBuilder();
        for (File f : sd.getPDEDataFilesOf(time)) {
            stamp.append(f == null ? "-" : stamp(f)).append('|');
        }
        if (function) {
            SimulationData.SimDataFileLocator locator = locate(id);
            stamp.append(locator == null ? "-" : stamp(locator.getFunctionsFile(false)));
        }
        return stamp.toString();
    }

    @Override
    public FieldDataInputs fieldDataInputs(SimResampleInfoProvider id, List<FieldFunctionArguments> calls)
            throws DataAccessException {
        if (calls.isEmpty()) {
            return FieldDataInputs.NONE;
        }
        DataSetControllerImpl controller = controllerFor(id);
        try {
            if (!(controller.getVCData(id) instanceof SimulationData data)) {
                throw new DataAccessException("no field data versions for " + id.getID());
            }
            FieldDataIdentifierSpec[] specs;
            try {
                // looked up as evaluation looks it up, first thing (fieldFunctionSubstitution): by name among the
                // results' owner's field data, so a set replaced under the same name is another key
                specs = controller.getFieldDataIdentifierSpecs(calls.toArray(new FieldFunctionArguments[0]), id.getOwner());
            } catch (org.vcell.util.ObjectNotFoundException e) {
                // no set of that name: evaluation fails the same way and reports it. Any other failure (no lookup
                // installed, the database) is the read's failure, as evaluation's would be
                return new FieldDataInputs("unresolved", 0);
            }
            StringBuilder stamp = new StringBuilder();
            long values = 0;
            for (FieldDataIdentifierSpec spec : specs) {
                ExternalDataIdentifier set = spec.getExternalDataIdentifier();
                double time = spec.getFieldFuncArgs().getTime().evaluateConstant();
                // the set's identity and its files at the call's time: what a resampled file is made from. Not the
                // resampled file itself, which the first read writes (its version would change under that read)
                stamp.append(set.getKey()).append(' ');
                try {
                    if (controller.getVCData(set) instanceof SimulationData setData) {
                        for (File f : setData.getPDEDataFilesOf(time)) {
                            stamp.append(f == null ? "-" : stamp(f)).append(' ');
                        }
                    }
                } catch (DataAccessException | IOException e) {
                    // the set's files cannot be read (moved, or no data at that time): its key still versions it, and
                    // evaluation, which may only read an existing resampled file, decides whether the read fails
                    stamp.append("unreadable ");
                }
                stamp.append('|');
                if (!data.getFieldDataFile(id, spec.getFieldFuncArgs()).exists()) {
                    // evaluation resamples it (writeFieldFunctionData keeps an existing resampled file): the block it
                    // reads, a volume block (any domain) or a membrane one (the same domain only)
                    CartesianMesh mesh = controller.getMesh(set);
                    MembraneElement[] membrane = CartesianMeshFactory.membraneElements(mesh);
                    values += Math.max(mesh.getISize().getXYZ(), membrane == null ? 0 : membrane.length);
                }
            }
            return new FieldDataInputs(stamp.toString(), values);
        } catch (DataAccessException e) {
            throw e;
        } catch (IOException | ExpressionException | MathException | RuntimeException e) {
            throw new DataAccessException("could not read the field data of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public StoredField readField(SimResampleInfoProvider id, String variable, double time, boolean function)
            throws DataAccessException {
        DataSetControllerImpl controller = controllerFor(id);
        try {
            SimDataBlock block = function
                    // evaluated into a new array each time (functions are never cached); the arguments' blocks are read
                    // from storage too, block caching being off
                    ? controller.getSimDataBlock(STORED_FUNCTIONS_ONLY, id, variable, time)
                    // as stored: VCData reads the file into a new array and keeps nothing
                    : controller.getVCData(id).getSimDataBlock(STORED_FUNCTIONS_ONLY, variable, time);
            return fieldOf(block, variable, time, id);
        } catch (DataAccessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DataAccessException("could not read " + variable + " of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public ParticleFile particleFile(SimResampleInfoProvider id, double time) throws DataAccessException {
        File file = particleFileOf(id, time);
        return new ParticleFile(stamp(file), file.length());
    }

    @Override
    public void readParticles(SimResampleInfoProvider id, double time, ParticleDataBlock.ParticleSink sink)
            throws DataAccessException {
        File file = particleFileOf(id, time);
        // decoded as RPC's ParticleDataBlock reads it (FileUtils.readLines: the platform charset, malformed bytes
        // replaced), one line at a time; nothing goes through the Cachetable, which RPC's getParticleDataBlock fills
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), Charset.defaultCharset()))) {
            ParticleDataBlock.readParticles(reader, sink);
        } catch (IOException e) {
            throw new DataAccessException("could not read the particles of " + id.getID() + " at time " + time + ": "
                    + e.getMessage(), e);
        }
    }

    /** The particle file of {@code time}, as RPC's {@code getParticleDataBlock} finds it. */
    private File particleFileOf(SimResampleInfoProvider id, double time) throws DataAccessException {
        VCData vcData;
        try {
            vcData = controllerFor(id).getVCData(id);
        } catch (IOException e) {
            throw new DataAccessException("could not read " + id.getID() + ": " + e.getMessage(), e);
        }
        File file = vcData instanceof SimulationData sd ? sd.getParticleDataFileOf(time) : null;
        if (file == null) {
            throw new DataAccessException("particle data doesn't exist for time = " + time + " in " + id.getID());
        }
        return file;
    }

    /**
     * Evaluates the client's function {@code variable} with the functions stored with the results and the request's
     * own ({@code clientFunctions}, an {@code OutputContext} as the desktop sends RPC) through
     * {@code DataSetControllerImpl.getSimDataBlock}, as RPC D15 does: into a new array each time, the arguments' blocks
     * read from storage (block caching is off). The dataset rebuilds its function list for this context, under its own
     * lock, and the next read for another context rebuilds it again (as RPC does for every desktop's context).
     */
    @Override
    public StoredField readField(SimResampleInfoProvider id, String variable, double time,
                                 AnnotatedFunction[] clientFunctions) throws DataAccessException {
        if (clientFunctions == null || clientFunctions.length == 0) {
            return readField(id, variable, time, true);
        }
        DataSetControllerImpl controller = controllerFor(id);
        try {
            SimDataBlock block = controller.getSimDataBlock(new OutputContext(clientFunctions), id, variable, time);
            return fieldOf(block, variable, time, id);
        } catch (DataAccessException | RuntimeException e) {
            cbit.vcell.parser.ExpressionException expression = expressionCause(e);
            if (expression != null) {
                throw new ClientFunctionException(expression.getMessage(), e);
            }
            if (e instanceof DataAccessException dae) {
                throw dae;
            }
            throw new DataAccessException("could not evaluate " + variable + " of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ time series and line scans (D16, D4)

    @Override
    public TimeSeriesPlan timeSeriesPlan(SimResampleInfoProvider id, TimeSeriesJobSpec spec, int numTimes,
                                         AnnotatedFunction[] clientFunctions) throws DataAccessException {
        DataSetControllerImpl controller = controllerFor(id);
        OutputContext context = contextOf(clientFunctions);
        try {
            return new TimeSeriesPlan(controller.isSpecialTimeSeriesPath(context, id, spec, DataSetControllerImpl.TimeSeriesRule.V2),
                    controller.timeSeriesMemory(context, id, spec, numTimes));
        } catch (Exception e) {
            throw functionOr(e, "could not plan the time series of " + id.getID());
        }
    }

    @Override
    public TimeSeriesJobResults timeSeries(SimResampleInfoProvider id, TimeSeriesJobSpec spec,
                                           AnnotatedFunction[] clientFunctions,
                                           DataSetControllerImpl.TimeSeriesRule rule) throws DataAccessException {
        DataSetControllerImpl controller = controllerFor(id);
        try {
            return controller.getTimeSeriesValues(contextOf(clientFunctions), id, spec, rule);
        } catch (DataAccessException | RuntimeException e) {
            throw functionOr(e, "could not read the time series of " + id.getID());
        }
    }

    @Override
    public double[] lineScan(SimResampleInfoProvider id, String variable, double time, boolean volumeSelection,
                             VariableType selectionType, int[] sampledIndexes, int[] crossings,
                             AnnotatedFunction[] clientFunctions) throws DataAccessException {
        DataSetControllerImpl controller = controllerFor(id);
        try {
            return controller.getLineScanValues(contextOf(clientFunctions), id, variable, time, volumeSelection,
                    selectionType, sampledIndexes, crossings);
        } catch (DataAccessException | RuntimeException e) {
            throw functionOr(e, "could not read the line scan of " + variable + " of " + id.getID());
        } catch (cbit.vcell.math.MathException e) {
            throw functionOr(e, "could not read the line scan of " + variable + " of " + id.getID());
        }
    }

    private static OutputContext contextOf(AnnotatedFunction[] clientFunctions) {
        return clientFunctions == null || clientFunctions.length == 0 ? STORED_FUNCTIONS_ONLY
                : new OutputContext(clientFunctions);
    }

    /** {@link ClientFunctionException} when an expression failed, else the storage failure as it is. */
    private static DataAccessException functionOr(Exception e, String message) {
        cbit.vcell.parser.ExpressionException expression = expressionCause(e);
        if (expression != null) {
            return new ClientFunctionException(expression.getMessage(), e);
        }
        if (e instanceof DataAccessException dae) {
            return dae;
        }
        return new DataAccessException(message + ": " + e.getMessage(), e);
    }

    // ------------------------------------------------------------------ the 3D viewer's data (docs/api-v2-3d-viewer-data-design.md)

    @Override
    public VtuVarInfo[] vtuVariables(SimResampleInfoProvider id, ResultsFormat format) throws DataAccessException {
        DataSetControllerImpl c = controllerFor(id);
        try {
            return switch (format) {
                case CHOMBO -> c.getVtuVarInfos(c.getChomboFiles(id), STORED_FUNCTIONS_ONLY, id);
                case MOVING_BOUNDARY -> c.getVtuVarInfos(c.getMovingBoundarySimFiles(id), STORED_FUNCTIONS_ONLY, id);
                default -> throw new IllegalArgumentException("no VTU meshes of " + format.value() + " results");
            };
        } catch (DataAccessException | IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DataAccessException("could not list the VTU variables of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public VtuFileContainer vtuMeshes(SimResampleInfoProvider id, ResultsFormat format, int timeIndex, File directory)
            throws DataAccessException {
        DataSetControllerImpl c = controllerFor(id);
        try {
            return switch (format) {
                case CHOMBO -> c.getEmptyVtuMeshFiles(c.getChomboFiles(id), id, timeIndex, directory);
                case MOVING_BOUNDARY -> c.getEmptyVtuMeshFiles(c.getMovingBoundarySimFiles(id), id, timeIndex, directory);
                default -> throw new IllegalArgumentException("no VTU meshes of " + format.value() + " results");
            };
        } catch (DataAccessException | IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DataAccessException("could not write the VTU meshes of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public double[] vtuFieldValues(SimResampleInfoProvider id, ResultsFormat format, VtuVarInfo variable, double time,
                                   File directory) throws DataAccessException {
        DataSetControllerImpl c = controllerFor(id);
        try {
            return switch (format) {
                case CHOMBO -> c.getVtuMeshData(c.getChomboFiles(id), STORED_FUNCTIONS_ONLY, id, variable, time, directory);
                case MOVING_BOUNDARY -> c.getVtuMeshData(c.getMovingBoundarySimFiles(id), STORED_FUNCTIONS_ONLY, id,
                        variable, time, directory);
                default -> throw new IllegalArgumentException("no VTU meshes of " + format.value() + " results");
            };
        } catch (DataAccessException | IllegalArgumentException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DataAccessException("could not read " + variable.name + " of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    @Override
    public File chomboMeshFile(SimResampleInfoProvider id) {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        File file = locator.getMeshFile(true);   // SimID_<key>_<job>_.mesh.hdf5, as SimulationData.getChomboFiles names it
        return file.isFile() ? file : null;
    }

    @Override
    public boolean hasFenicsBundle(SimResampleInfoProvider id) {
        return isBundle(new File(primaryUserDir(id), fenicsBundleName(id))) || isBundle(new File(secondaryUserDir(id), fenicsBundleName(id)));
    }

    @Override
    public boolean fenicsBundleOnPrimary(SimResampleInfoProvider id) {
        return isBundle(new File(primaryUserDir(id), fenicsBundleName(id)));
    }

    private static boolean isBundle(File dir) {
        return Files.isDirectory(dir.toPath(), LinkOption.NOFOLLOW_LINKS);
    }

    /** {@code SimID_<key>_<job>_.fenics}, as {@code DataSetControllerImpl.resolveFenicsBundleFile} names it. */
    private static String fenicsBundleName(SimResampleInfoProvider id) {
        return SimulationData.createSimIDWithJobIndex(id.getSimulationKey(), id.getJobIndex(), false)
                + SimDataConstants.FENICS_BUNDLE_EXTENSION;
    }

    @Override
    public Path fenicsBundleFile(SimResampleInfoProvider id, String relativePath) throws DataAccessException {
        // the primary-first controller looks in both roots, as RPC does, and creates no directory
        return primaryFirst.resolveFenicsBundleFile(id, relativePath);
    }

    @Override
    public FenicsSamples fenicsBundleSamples(SimResampleInfoProvider id, String[] arrays, int[] indices, int[] rows,
                                             long maxValues) throws DataAccessException {
        return primaryFirst.getFenicsBundleSamples(id, arrays, indices, rows, maxValues);
    }

    @Override
    public FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id, String meshPath, String coordsPath,
                                                           String[] arrays, double[] points, boolean snap, int[] rows,
                                                           long maxValues, long maxWork) throws DataAccessException {
        return fenicsBundleLocatedSamples(id, FenicsBundle::readMesh, meshPath, coordsPath, arrays, points, snap, rows,
                maxValues, maxWork);
    }

    @Override
    public FenicsLocatedSamples fenicsBundleLocatedSamples(SimResampleInfoProvider id, FenicsBundle.MeshLoader meshes,
                                                           String meshPath, String coordsPath, String[] arrays,
                                                           double[] points, boolean snap, int[] rows, long maxValues,
                                                           long maxWork) throws DataAccessException {
        return primaryFirst.getFenicsBundleLocatedSamples(id, meshes, meshPath, coordsPath, arrays, points, snap, rows,
                maxValues, maxWork);
    }

    @Override
    public cbit.vcell.simdata.DataOperationResults postProcessing(SimResampleInfoProvider id,
                                                                  cbit.vcell.simdata.DataOperation operation)
            throws DataAccessException {
        if (operation instanceof cbit.vcell.simdata.DataOperation.DataProcessingOutputInfoOP info
                && !info.shouldIncludeStatValuesInInfo()) {
            // the catalogue alone: RPC reads every statistic whatever the flag, which a run of many times cannot afford
            return controllerFor(id).getDataProcessingOutputInfo(info, false);
        }
        return controllerFor(id).doDataOperation(operation);
    }

    @Override
    public String postProcessingFingerprint(SimResampleInfoProvider id) {
        SimulationData.SimDataFileLocator locator = locate(id);
        return locator == null ? "-" : stamp(locator.getPostProcessFile());
    }

    /**
     * A block's values with the kind it is labelled with: for a function, the kind its evaluation produced
     * ({@link StoredField#kind}), as RPC answers it.
     */
    private static StoredField fieldOf(SimDataBlock block, String variable, double time, SimResampleInfoProvider id)
            throws DataAccessException {
        if (block == null || block.getData() == null) {
            throw new DataAccessException("no values of " + variable + " at time " + time + " in " + id.getID());
        }
        VariableKind kind = block.getVariableType() == null ? null : DatasetVariableMapper.kindOf(block.getVariableType());
        // post-processing variables are served as stored, on their own grid (docs/api-v2-3d-viewer-data-design.md VD-5),
        // and a point variable as its one value (FM-20)
        if (kind == null || !(FieldValuesMapper.FIELD_KINDS.contains(kind) || kind == VariableKind.POST_PROCESSING
                || kind == VariableKind.POINT)) {
            throw new DataAccessException("the values of " + variable + " at time " + time + " in " + id.getID()
                    + " are of type " + block.getVariableType() + ", which has no field values");
        }
        return new StoredField(block.getData(), kind);
    }

    /** The expression error that caused {@code e}, if one did. */
    private static cbit.vcell.parser.ExpressionException expressionCause(Throwable e) {
        for (Throwable c = e; c != null; c = c.getCause() == c ? null : c.getCause()) {
            if (c instanceof cbit.vcell.parser.ExpressionException ee) {
                return ee;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ non-spatial results (non-spatial design)

    @Override
    public TableFile tableFile(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        String dataFileName = nonSpatialDataFile(locator.getLogFile());
        if (dataFileName == null) {
            return null;
        }
        File dataFile = locator.getFile(dataFileName);
        File file = dataFile;
        if (table != NonSpatialTableId.VALUES) {
            // as SimulationData.getLangevinFile names it: the data file's base name, the type's suffix and extension
            String base = baseName(dataFileName);
            LangevinBatchResultSet.LangevinFileType type = NonSpatialTableMapper.batchFileOf(table);
            if (base == null || type == null) {
                return null;
            }
            file = locator.getFile(base + type.suffix() + type.extension());
        }
        if (!file.isFile()) {
            return null;
        }
        return new TableFile(stamp(file) + "|" + stamp(locator.getFunctionsFile(false)) + "|" + stamp(dataFile),
                file.length(), dataFile.lastModified());
    }

    /**
     * Reads the table as RPC does, through the dataset the {@code Cachetable} holds ({@code SimulationData}, which
     * holds no table) but without putting the table there: {@code values} by {@code SimulationData.readODESimData}
     * ({@code getODEDataBlock} without its multi-trial statistics file and without {@code DataSetControllerImpl}'s
     * cache of the block), a batch table by {@code DataSetControllerImpl.readLangevinBatchTable}.
     */
    @Override
    public RowColumnResultSet readTable(SimResampleInfoProvider id, NonSpatialTableId table) throws DataAccessException {
        SimulationData sd = simulationData(id);
        try {
            if (table == NonSpatialTableId.VALUES) {
                ODESimData data = sd.readODESimData();
                if (data == null) {
                    throw new DataAccessException("the results table of " + id.getID() + " cannot be parsed");
                }
                return data;
            }
            LangevinBatchResultSet.LangevinFileType type = NonSpatialTableMapper.batchFileOf(table);
            if (type == null) {
                return null;
            }
            ODESimData data = DataSetControllerImpl.readLangevinBatchTable(id, sd, type);
            if (data == null) {
                if (sd.getLangevinFile(type) != null) {
                    throw new DataAccessException("the " + table.value() + " table of " + id.getID() + " cannot be parsed");
                }
                return null;
            }
            return data;
        } catch (DataAccessException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new DataAccessException("could not read the " + table.value() + " table of " + id.getID() + ": "
                    + e.getMessage(), e);
        }
    }

    @Override
    public StoredFile outputFile(SimResampleInfoProvider id, OutputFile which) throws DataAccessException {
        File file;
        if (which == OutputFile.NFSIM_SPECIES) {
            SimulationData.SimDataFileLocator locator = locate(id);
            file = locator == null ? null : locator.getNFSimOutputFile();
        } else {
            file = langevinFile(simulationData(id), which);
        }
        if (file == null || !file.isFile()) {
            return null;
        }
        return new StoredFile(file, stamp(file), file.length());
    }

    /**
     * The trajectory's viewer file or {@code SiteIDs.csv}, as RPC D8 finds them ({@code SimulationData}: the flat
     * canonical name, then the solver's run folder); null when there is none, or the results name no data file (their
     * log is not a non-spatial one), where RPC would fail.
     */
    private static File langevinFile(SimulationData sd, OutputFile which) {
        try {
            File f = which == OutputFile.LANGEVIN_TRAJECTORY ? sd.getLangevinViewerFile() : sd.getLangevinSiteIdsFile();
            return f != null && f.exists() ? f : null;
        } catch (DataAccessException e) {
            return null;
        }
    }

    /** The dataset as the {@code Cachetable} holds it; never a table. */
    private SimulationData simulationData(SimResampleInfoProvider id) throws DataAccessException {
        VCData vcData;
        try {
            vcData = controllerFor(id).getVCData(id);
        } catch (IOException e) {
            throw new DataAccessException("could not read " + id.getID() + ": " + e.getMessage(), e);
        }
        if (!(vcData instanceof SimulationData sd)) {
            throw new DataAccessException(id.getID() + " is not a simulation's results");
        }
        return sd;
    }

    /** A data file's name without its extension, as {@code SimulationData.getLangevinFile} takes it; null if none. */
    static String baseName(String dataFileName) {
        int dot = dataFileName.lastIndexOf('.');
        return dot <= 0 ? null : dataFileName.substring(0, dot);
    }

    /**
     * The controller that reads the dataset without creating a directory: the primary-first one when the user has a
     * primary directory, else the one rooted at secondary storage.
     */
    private DataSetControllerImpl controllerFor(SimResampleInfoProvider id) throws DataAccessException {
        if (primaryUserDir(id).isDirectory()) {
            return primaryFirst;
        }
        if (secondaryUserDir(id).isDirectory()) {
            return secondaryOnly;
        }
        throw new DataAccessException("no results directory for " + id.getID());
    }

    /** The dataset's files, located as {@code SimulationData} locates them, creating nothing; null when there are none. */
    private SimulationData.SimDataFileLocator locate(SimResampleInfoProvider id) {
        File primaryUserDir = primaryUserDir(id);
        File secondaryUserDir = secondaryUserDir(id);
        try {
            if (primaryUserDir.isDirectory()) {
                return new SimulationData.SimDataFileLocator(id, primaryUserDir, secondaryUserDir);
            }
            if (secondaryUserDir.isDirectory()) {
                // the locator needs its first directory to exist; with none on primary, secondary is the only place to look
                return new SimulationData.SimDataFileLocator(id, secondaryUserDir, null);
            }
            return null;
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    private File primaryUserDir(SimResampleInfoProvider id) {
        return new File(primaryRoot, id.getOwner().getName());
    }

    private File secondaryUserDir(SimResampleInfoProvider id) {
        return new File(secondaryRoot, id.getOwner().getName());
    }

    /**
     * The data file a non-spatial {@code .log} names, as {@code SimulationData.readLog} parses it, or null for spatial
     * results (their saved times are listed in {@code .log} itself, which grows with them):
     * <ul>
     *   <li>{@code IDAData}, {@code ODEData}, {@code NetCDFData} (ODE, IDA, stochastic, and Langevin batch, whose
     *       {@code .log} is an {@code IDAData} log naming {@code <base>.ida}): the third line, such as
     *       {@code SimID_123_0_.ida};</li>
     *   <li>{@code NFSimData}: the third word, the {@code .gdat} file.</li>
     * </ul>
     */
    static String nonSpatialDataFile(File log) throws DataAccessException {
        String header = logHeader(log);
        if (header.startsWith(SimDataConstants.IDA_DATA_IDENTIFIER) || header.startsWith(SimDataConstants.ODE_DATA_IDENTIFIER)
                || header.startsWith(SimDataConstants.NETCDF_DATA_IDENTIFIER)) {
            StringTokenizer lines = new StringTokenizer(header, "\n\r");
            return nth(lines, 3);
        }
        if (header.startsWith(SimDataConstants.NFSIM_DATA_IDENTIFIER)) {
            String name = nth(new StringTokenizer(header), 3);
            return name == null ? null : new File(name).getName();
        }
        return null;
    }

    /**
     * True when {@code log} is an NFSim results {@code .log} ({@code SimulationData.readLog}'s {@code NFSimData});
     * false when there is no such file.
     */
    static boolean isNFSimLog(File log) throws DataAccessException {
        return log.isFile() && logHeader(log).startsWith(SimDataConstants.NFSIM_DATA_IDENTIFIER);
    }

    private static String logHeader(File log) throws DataAccessException {
        try (InputStream in = Files.newInputStream(log.toPath())) {
            return new String(in.readNBytes(LOG_HEADER_BYTES), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("could not read " + log.getName() + ": " + e.getMessage(), e);
        }
    }

    private static String nth(StringTokenizer tokens, int n) {
        String token = null;
        for (int i = 0; i < n; i++) {
            if (!tokens.hasMoreTokens()) {
                return null;
            }
            token = tokens.nextToken();
        }
        return token.trim();
    }

    private static String stamp(File file) {
        // File.length() and lastModified() answer 0 for a missing file: one stat each, no exception
        return file.getName() + ":" + file.length() + ":" + file.lastModified();
    }
}
