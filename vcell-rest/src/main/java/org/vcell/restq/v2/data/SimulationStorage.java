package org.vcell.restq.v2.data;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;

import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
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
 */
public final class SimulationStorage implements DatasetStorage {

    /** The data service's expiry ({@code SimDataServer}). */
    static final long CACHE_EXPIRY_MS = 20 * Cachetable.minute;

    /** What the {@code Cachetable} counts for one dataset ({@code SimulationData}'s "a guess"). */
    public static final long BYTES_PER_DATASET = 2_000;

    private static final OutputContext STORED_FUNCTIONS_ONLY = new OutputContext(new AnnotatedFunction[0]);

    private final File primaryRoot;
    private final File secondaryRoot;
    private final DataSetControllerImpl dataSetController;

    /**
     * @param primaryRoot   {@code vcell.primarySimdatadir.internal}
     * @param secondaryRoot {@code vcell.secondarySimdatadir.internal}; null is the primary
     * @param cacheBytes    {@code vcell.simdataCacheSize}
     */
    public SimulationStorage(File primaryRoot, File secondaryRoot, long cacheBytes) throws FileNotFoundException {
        this.primaryRoot = primaryRoot;
        this.secondaryRoot = secondaryRoot == null ? primaryRoot : secondaryRoot;
        this.dataSetController = new DataSetControllerImpl(new Cachetable(CACHE_EXPIRY_MS, cacheBytes), this.primaryRoot, this.secondaryRoot);
    }

    public File primaryRoot() {
        return primaryRoot;
    }

    @Override
    public String fingerprint(VCSimulationDataIdentifier id) throws DataAccessException {
        SimulationData.SimDataFileLocator locator = locate(id);
        if (locator == null) {
            return null;
        }
        return stamp(locator.getLogFile()) + "|" + stamp(locator.getFunctionsFile(false));
    }

    @Override
    public StoredMetadata read(VCSimulationDataIdentifier id) throws DataAccessException {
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

    /** The dataset's files, located as {@code SimulationData} locates them; null when there are none. */
    private SimulationData.SimDataFileLocator locate(VCSimulationDataIdentifier id) {
        File primaryUserDir = new File(primaryRoot, id.getOwner().getName());
        File secondaryUserDir = new File(secondaryRoot, id.getOwner().getName());
        try {
            return new SimulationData.SimDataFileLocator(id, primaryUserDir, secondaryUserDir);
        } catch (FileNotFoundException e) {
            return null;
        }
    }

    private static String stamp(File file) {
        // File.length() and lastModified() answer 0 for a missing file: one stat each, no exception
        return file.getName() + ":" + file.length() + ":" + file.lastModified();
    }
}
