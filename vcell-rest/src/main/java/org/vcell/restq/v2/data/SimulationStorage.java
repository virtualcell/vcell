package org.vcell.restq.v2.data;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.StringTokenizer;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataConstants;
import cbit.vcell.simdata.SimulationData;
import cbit.vcell.simdata.VCData;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import org.vcell.api.mapping.data.DatasetInfoMapper;
import org.vcell.util.DataAccessException;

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
 */
public final class SimulationStorage implements DatasetStorage {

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
        this.primaryRoot = primaryRoot;
        this.secondaryRoot = secondaryRoot == null ? primaryRoot : secondaryRoot;
        Cachetable cache = new Cachetable(CACHE_EXPIRY_MS, cacheBytes);
        this.primaryFirst = new DataSetControllerImpl(cache, this.primaryRoot, this.secondaryRoot);
        this.secondaryOnly = new DataSetControllerImpl(cache, this.secondaryRoot, null);
    }

    public File primaryRoot() {
        return primaryRoot;
    }

    @Override
    public boolean onPrimary(VCSimulationDataIdentifier id) {
        File userDir = primaryUserDir(id);
        return new File(userDir, SimulationData.createCanonicalSimLogFileName(id.getSimulationKey(), id.getJobIndex(), false)).exists()
                || new File(userDir, SimulationData.createCanonicalSimLogFileName(id.getSimulationKey(), 0, true)).exists();
    }

    @Override
    public String fingerprint(VCSimulationDataIdentifier id) throws DataAccessException {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        File log = locator.getLogFile();
        String stamp = stamp(log) + "|" + stamp(locator.getFunctionsFile(false));
        String dataFile = nonSpatialDataFile(log);
        return dataFile == null ? stamp : stamp + "|" + stamp(locator.getFile(dataFile));
    }

    @Override
    public StoredMetadata read(VCSimulationDataIdentifier id) throws DataAccessException {
        DataSetControllerImpl dataSetController = controllerFor(id);
        try {
            DataIdentifier[] identifiers = dataSetController.getDataIdentifiers(STORED_FUNCTIONS_ONLY, id);
            AnnotatedFunction[] functions = dataSetController.getFunctions(STORED_FUNCTIONS_ONLY, id);
            boolean comsol = dataSetController.getIsComsol(id);
            boolean chombo = dataSetController.getIsChombo(id);
            boolean movingBoundary = dataSetController.getIsMovingBoundary(id);
            VCData vcData = dataSetController.getVCData(id);
            boolean nonSpatial = vcData instanceof SimulationData sd && sd.getIsODEData();
            // D24's rule (DataServerImpl.getVtuTimes): COMSOL's times come from its VTU source, every other format's are D2
            double[] times = comsol
                    ? dataSetController.getVtuTimes(dataSetController.getComsolSimFiles(id), id)
                    : dataSetController.getDataSetTimes(id);
            boolean particles = dataSetController.getParticleDataExists(id);
            SimulationData.SimDataFileLocator locator = locate(id);
            boolean nfsim = locator != null && locator.getNFSimOutputFile().exists();
            return new StoredMetadata(DatasetInfoMapper.formatOf(nonSpatial, chombo, movingBoundary, comsol), times,
                    identifiers, functions, particles, nfsim);
        } catch (DataAccessException e) {
            throw e;
        } catch (IOException | RuntimeException | cbit.vcell.parser.ExpressionBindingException e) {
            throw new DataAccessException("could not read the metadata of " + id.getID() + ": " + e.getMessage(), e);
        }
    }

    /**
     * The controller that reads the dataset without creating a directory: the primary-first one when the user has a
     * primary directory, else the one rooted at secondary storage.
     */
    private DataSetControllerImpl controllerFor(VCSimulationDataIdentifier id) throws DataAccessException {
        if (primaryUserDir(id).isDirectory()) {
            return primaryFirst;
        }
        if (secondaryUserDir(id).isDirectory()) {
            return secondaryOnly;
        }
        throw new DataAccessException("no results directory for " + id.getID());
    }

    /** The dataset's files, located as {@code SimulationData} locates them, creating nothing; null when there are none. */
    private SimulationData.SimDataFileLocator locate(VCSimulationDataIdentifier id) {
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

    private File primaryUserDir(VCSimulationDataIdentifier id) {
        return new File(primaryRoot, id.getOwner().getName());
    }

    private File secondaryUserDir(VCSimulationDataIdentifier id) {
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
        String header;
        try (InputStream in = Files.newInputStream(log.toPath())) {
            header = new String(in.readNBytes(LOG_HEADER_BYTES), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("could not read " + log.getName() + ": " + e.getMessage(), e);
        }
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
