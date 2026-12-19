package org.vcell.rest.server;

import java.io.File;
import java.io.FileNotFoundException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.VCDataIdentifier;

import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.simdata.Cachetable;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.DataSetMetadata;
import cbit.vcell.simdata.DataSetTimeSeries;

/**
 * Reads simulation results in the api pod, with {@link DataSetControllerImpl}, as the {@code /api/v2/data} pods
 * (rest-data, {@code SimulationStorage}) read them, instead of asking the data service over RPC ({@code dataReq}).
 * Plan §5.1.2 item 2 (D-26).
 *
 * <p>As in rest-data: one {@link Cachetable} with the data service's 20-minute expiry; block caching off; and a user
 * whose results are only on secondary storage is read through a second controller rooted at secondary storage, because
 * {@code DataSetControllerImpl} creates a missing primary user directory and this pod must not create directories.
 * A user with no results directory on either is answered as the data service answered a missing data set, with a
 * {@link DataAccessException}.
 *
 * <p>Nothing here checks access: the caller ({@link RestDatabaseService}) has already decided that the caller may read
 * these results ({@code requireResultsReadable}), as before.
 */
public class SimResultsReader {
	private static final Logger lg = LogManager.getLogger(SimResultsReader.class);

	/** The data service's expiry ({@code SimDataServer}). */
	static final long CACHE_EXPIRY_MS = 20 * Cachetable.minute;

	private final File primaryRoot;
	private final File secondaryRoot;
	private final DataSetControllerImpl primaryFirst;
	private final DataSetControllerImpl secondaryOnly;

	/**
	 * @param primaryRoot   {@code vcell.primarySimdatadir.internal}
	 * @param secondaryRoot {@code vcell.secondarySimdatadir.internal}; null is the primary
	 * @param cacheBytes    the {@code Cachetable}'s budget ({@code vcell.simdataCacheSize})
	 */
	public SimResultsReader(File primaryRoot, File secondaryRoot, long cacheBytes) throws FileNotFoundException {
		this.primaryRoot = primaryRoot;
		this.secondaryRoot = secondaryRoot == null ? primaryRoot : secondaryRoot;
		Cachetable cache = new Cachetable(CACHE_EXPIRY_MS, cacheBytes);
		this.primaryFirst = new DataSetControllerImpl(cache, this.primaryRoot, this.secondaryRoot, false);
		this.secondaryOnly = new DataSetControllerImpl(cache, this.secondaryRoot, null, false);
	}

	/** From the service's settings: the simulation data directories and {@code vcell.simdataCacheSize}. */
	public static SimResultsReader fromProperties() throws FileNotFoundException {
		File primary = new File(PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty));
		String secondary = PropertyLoader.getProperty(PropertyLoader.secondarySimDataDirInternalProperty, null);
		long cacheBytes = Long.parseLong(PropertyLoader.getRequiredProperty(PropertyLoader.simdataCacheSizeProperty));
		lg.info("simulation results read in-process from {} (secondary {}), cache {} bytes", primary,
				secondary == null ? "the primary" : secondary, cacheBytes);
		return new SimResultsReader(primary, secondary == null ? null : new File(secondary), cacheBytes);
	}

	/** As the data service's {@code getDataSetMetadata}: any failure is a {@link DataAccessException}. */
	public DataSetMetadata getDataSetMetadata(VCDataIdentifier vcdID) throws DataAccessException {
		DataSetControllerImpl controller = controllerFor(vcdID);
		try {
			return controller.getDataSetMetadata(vcdID);
		} catch (DataAccessException e) {
			throw e;
		} catch (Throwable e) {
			lg.error(e.getMessage(), e);
			throw new DataAccessException(e.getMessage(), e);
		}
	}

	/** As the data service's {@code getDataSetTimeSeries}: any failure is a {@link DataAccessException}. */
	public DataSetTimeSeries getDataSetTimeSeries(VCDataIdentifier vcdID, String[] variableNames) throws DataAccessException {
		DataSetControllerImpl controller = controllerFor(vcdID);
		try {
			return controller.getDataSetTimeSeries(vcdID, variableNames);
		} catch (DataAccessException e) {
			throw e;
		} catch (Throwable e) {
			lg.error(e.getMessage(), e);
			throw new DataAccessException(e.getMessage(), e);
		}
	}

	private DataSetControllerImpl controllerFor(VCDataIdentifier vcdID) throws DataAccessException {
		String userName = vcdID.getOwner().getName();
		if (new File(primaryRoot, userName).isDirectory()) {
			return primaryFirst;
		}
		if (new File(secondaryRoot, userName).isDirectory()) {
			return secondaryOnly;
		}
		throw new DataAccessException("no results directory for " + vcdID.getID());
	}
}
