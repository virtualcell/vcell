package org.vcell.restq.v0;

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
 * Reads the results the ported {@code /api/v0/simdata} routes return (#2658; copied from vcell-api's SimResultsReader), with {@link DataSetControllerImpl}, as the {@code /api/v2/data} pods
 * (rest-data, {@code SimulationStorage}) read them, instead of asking the data service over RPC ({@code dataReq}).
 * Plan §5.1.2 item 2 (D-26).
 *
 * <p>As in rest-data: one {@link Cachetable} with the data service's 20-minute expiry; block caching off; and a user
 * whose results are only on secondary storage is read through a second controller rooted at secondary storage, because
 * {@code DataSetControllerImpl} creates a missing primary user directory and this pod must not create directories.
 * A user with no results directory on either is answered as the data service answered a missing data set, with a
 * {@link DataAccessException}.
 *
 * <p>Nothing here checks access: the caller ({@link V0DatabaseService}) has already decided that the caller may read
 * these results ({@code requireResultsReadable}), as before.
 */
public class V0SimResultsReader {
	private static final Logger lg = LogManager.getLogger(V0SimResultsReader.class);

	/** The data service's expiry ({@code SimDataServer}). */
	static final long CACHE_EXPIRY_MS = 20 * Cachetable.minute;

	private final File primaryRoot;
	private final File secondaryRoot;
	private final DataSetControllerImpl primaryFirst;
	private final DataSetControllerImpl secondaryOnly;

	/**
	 * @param primaryRoot   {@code vcell.primarySimdatadir.internal}
	 * @param secondaryRoot {@code vcell.secondarySimdatadir.internal}; null is the primary
	 * @param cacheBytes    the {@code Cachetable}'s budget
	 */
	public V0SimResultsReader(File primaryRoot, File secondaryRoot, long cacheBytes) throws FileNotFoundException {
		this.primaryRoot = primaryRoot;
		this.secondaryRoot = secondaryRoot == null ? primaryRoot : secondaryRoot;
		Cachetable cache = new Cachetable(CACHE_EXPIRY_MS, cacheBytes);
		this.primaryFirst = new DataSetControllerImpl(cache, this.primaryRoot, this.secondaryRoot, false);
		this.secondaryOnly = new DataSetControllerImpl(cache, this.secondaryRoot, null, false);
	}

	/**
	 * The results cache's budget. The {@code Cachetable} counts every dataset as 2,000 bytes whatever it holds, so this
	 * is an entry budget: 500,000 = 250 datasets, as rest-data's {@code vcell.api.data.cacheBytes}. Deliberately not
	 * {@code vcell.simdataCacheSize}: the sites set that to 10,000,000 (5,000 datasets) for the legacy data service,
	 * and {@code /simdata} is public and crawled, on the pod of the 2026-11-08 out-of-memory outage. A constant, not a
	 * setting: the v0 routes retire by telemetry.
	 */
	static final long CACHE_BYTES = 500_000L;

	/** From the service's settings: the simulation data directories; the cache is {@link #CACHE_BYTES}. */
	public static V0SimResultsReader fromProperties() throws FileNotFoundException {
		File primary = new File(PropertyLoader.getRequiredProperty(PropertyLoader.primarySimDataDirInternalProperty));
		String secondary = PropertyLoader.getProperty(PropertyLoader.secondarySimDataDirInternalProperty, null);
		long cacheBytes = CACHE_BYTES;
		lg.info("simulation results read in-process from {} (secondary {}), cache {} bytes", primary,
				secondary == null ? "the primary" : secondary, cacheBytes);
		return new V0SimResultsReader(primary, secondary == null ? null : new File(secondary), cacheBytes);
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
