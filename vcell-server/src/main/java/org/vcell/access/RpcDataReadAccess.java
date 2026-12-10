package org.vcell.access;

import cbit.vcell.export.server.ASCIISpecs;
import cbit.vcell.export.server.ExportSpecs;
import cbit.vcell.export.server.SimNameSimDataID;
import cbit.vcell.modeldb.FieldDataDbDriver;
import cbit.vcell.modeldb.SimulationTable;
import cbit.vcell.modeldb.UserTable;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.MergedDataInfo;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationDataIdentifierOldStyle;
import cbit.vcell.solver.VCSimulationIdentifier;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Read access for the RPC methods of the data service ({@code DataServerImpl}, reached through vcell-api's
 * {@code RpcRestlet}), by the same rules as {@code /api/v2}: {@link AccessPolicy#canReadResults} for a simulation's
 * results, {@link AccessPolicy#canReadFieldData} for field data (docs/api-style-guide.md §10.3, §10.4).
 *
 * <p>Applied once per call, at the RPC entry, where the caller is the user the access token belongs to (as
 * {@code RpcRestlet.bindUserArguments} resolves it from the database). The data service itself, and every in-process
 * caller of {@code DataServerImpl} (the export service's own reads, the desktop's local data, tests), reads without a
 * check.
 *
 * <p>Every data set a call names is checked:
 * <ul>
 *   <li>a {@link VCDataIdentifier} argument: {@link VCSimulationDataIdentifier} and
 *       {@link VCSimulationDataIdentifierOldStyle} (a simulation's results; the simulation key is the one checked, so
 *       every job of it, a parameter scan's included), {@link ExternalDataIdentifier} (field data), and
 *       {@link MergedDataInfo} (each data set it merges, and the merged set must be the caller's own);</li>
 *   <li>a {@link DataOperation}'s data set;</li>
 *   <li>an {@link ExportSpecs}' data set, and for a CSV export ({@link ASCIISpecs}) every further simulation it names
 *       ({@link ASCIISpecs#getSimNameSimDataIDs}), with all of its jobs.</li>
 * </ul>
 * The owner a data set names locates its files (the owner's directory), so it must be the owner the database has for
 * that simulation or field data set. A call to a method not in {@link #CHECKED_METHODS}, a call that names no data set,
 * and a data set of a kind not listed above are refused. A refusal is an {@link ObjectNotFoundException} whose message
 * is the same whether the data set does not exist or is not readable.
 *
 * <p>Cost: the access decisions are {@link AccessPolicy}'s, cached per (caller, object); owners never change and are
 * cached here. Repeated calls on one data set (each time step, a time series) query the database only when a cache
 * entry has expired.
 */
public class RpcDataReadAccess {
	private static final Logger lg = LogManager.getLogger(RpcDataReadAccess.class);

	/**
	 * The data service's RPC methods ({@code RpcMethodAllowlist.DATA} that {@code DataServerImpl} implements). Each
	 * names its data set through its arguments. The allowlist's other names are not implemented by the data service.
	 */
	public static final Set<String> CHECKED_METHODS = Set.of(
			"doDataOperation",
			"getDataIdentifiers",
			"getDataSetMetadata",
			"getDataSetTimeSeries",
			"getDataSetTimes",
			"getEmptyVtuMeshFiles",
			"getFenicsBundleFile",
			"getFenicsBundleFiles",
			"getFenicsBundleLocatedSamples",
			"getFenicsBundleSamples",
			"getFunctions",
			"getLangevinBatchResultSet",
			"getLangevinTrajectory",
			"getLineScan",
			"getMesh",
			"getNFSimMolecularConfigurations",
			"getODEData",
			"getParticleDataBlock",
			"getParticleDataExists",
			"getSimDataBlock",
			"getTimeSeriesValues",
			"getVtuMeshData",
			"getVtuTimes",
			"getVtuVarInfos",
			"makeRemoteFile");

	static final Duration OWNER_TTL = Duration.ofMinutes(10);
	static final long OWNER_MAX_ENTRIES = 10_000;

	/** The owner the database has for a simulation or a field data set; null when there is no such row. */
	public interface Owners {
		User simulationOwner(KeyValue simulationKey) throws DataAccessException;

		User fieldDataOwner(KeyValue fieldDataKey) throws DataAccessException;
	}

	private final AccessPolicy accessPolicy;
	private final Owners owners;
	private final Cache<KeyValue, User> simulationOwners;
	private final Cache<KeyValue, User> fieldDataOwners;

	public RpcDataReadAccess(AccessPolicy accessPolicy, ConnectionFactory connectionFactory) {
		this(accessPolicy, new DatabaseOwners(connectionFactory));
	}

	/** For tests: owners from elsewhere (still cached here). */
	public RpcDataReadAccess(AccessPolicy accessPolicy, Owners owners) {
		this.accessPolicy = Objects.requireNonNull(accessPolicy);
		this.owners = Objects.requireNonNull(owners);
		this.simulationOwners = CacheBuilder.newBuilder()
				.expireAfterWrite(OWNER_TTL.toNanos(), TimeUnit.NANOSECONDS).maximumSize(OWNER_MAX_ENTRIES).build();
		this.fieldDataOwners = CacheBuilder.newBuilder()
				.expireAfterWrite(OWNER_TTL.toNanos(), TimeUnit.NANOSECONDS).maximumSize(OWNER_MAX_ENTRIES).build();
	}

	/**
	 * Refuses the call unless {@code caller} may read every data set it names.
	 *
	 * @param caller the database's user for the access token (never a user the client sent)
	 * @param method the RPC method
	 * @param args   the call's arguments, as the data service will receive them
	 * @throws ObjectNotFoundException when refused
	 * @throws DataAccessException     when the database cannot answer (never turned into a decision)
	 */
	public void requireReadable(User caller, String method, Object[] args) throws DataAccessException {
		if (caller == null || caller.getID() == null) {
			throw refused(caller, method, "data", "no caller");
		}
		if (method == null || !CHECKED_METHODS.contains(method)) {
			throw refused(caller, method, "data", "not a data service method");
		}
		List<Object> named = new ArrayList<>();
		if (args != null) {
			for (Object arg : args) {
				collect(arg, named);
			}
		}
		if (named.isEmpty()) {
			throw refused(caller, method, "data", "names no data set");
		}
		for (Object dataSet : named) {
			check(caller, method, dataSet, true);
		}
	}

	/** The data sets an argument names: identifiers, and simulations named by a CSV export. */
	private static void collect(Object arg, List<Object> named) {
		if (arg instanceof VCDataIdentifier vcdID) {
			named.add(vcdID);
		} else if (arg instanceof DataOperation dataOperation) {
			if (dataOperation.getVCDataIdentifier() != null) {
				named.add(dataOperation.getVCDataIdentifier());
			}
		} else if (arg instanceof ExportSpecs exportSpecs) {
			if (exportSpecs.getVCDataIdentifier() != null) {
				named.add(exportSpecs.getVCDataIdentifier());
			}
			if (exportSpecs.getFormatSpecificSpecs() instanceof ASCIISpecs asciiSpecs && asciiSpecs.getSimNameSimDataIDs() != null) {
				for (SimNameSimDataID extra : asciiSpecs.getSimNameSimDataIDs()) {
					if (extra == null) {
						continue;
					}
					VCSimulationIdentifier sim = extra.getVCSimulationIdentifier();
					if (sim != null && exportSpecs.getVCDataIdentifier() instanceof ExternalDataIdentifier edi
							&& edi.getKey() != null && edi.getKey().equals(sim.getSimulationKey()) && sameUser(edi.getOwner(), sim.getOwner())) {
						// the field data viewer's CSV export names the field data set itself as its one simulation
						// (FieldDataWindowManager): the same files, checked as field data
						named.add(edi);
					} else {
						// a null is named too: the exporter cannot read it, and it is refused rather than skipped
						named.add(sim == null ? (Object) extra : sim);
					}
				}
			}
		}
	}

	private void check(User caller, String method, Object dataSet, boolean mayMerge) throws DataAccessException {
		if (dataSet instanceof VCSimulationDataIdentifier id) {
			checkResults(caller, method, id.getID(), id.getSimulationKey(), id.getOwner());
		} else if (dataSet instanceof VCSimulationDataIdentifierOldStyle id) {
			checkResults(caller, method, id.getID(), id.getSimulationKey(), id.getOwner());
		} else if (dataSet instanceof VCSimulationIdentifier id) {
			checkResults(caller, method, id.getID(), id.getSimulationKey(), id.getOwner());
		} else if (dataSet instanceof ExternalDataIdentifier id) {
			checkFieldData(caller, method, id);
		} else if (dataSet instanceof MergedDataInfo merged && mayMerge) {
			// the merged set's own files (its functions) are in its owner's directory: the caller's own only
			if (!sameUser(caller, merged.getOwner()) || merged.getDataIDs() == null || merged.getDataIDs().length == 0) {
				throw refused(caller, method, merged.getID(), "merged data set not the caller's, or empty");
			}
			for (VCDataIdentifier part : merged.getDataIDs()) {
				check(caller, method, part, false);
			}
		} else {
			throw refused(caller, method, dataSet == null ? "null" : dataSet.getClass().getSimpleName(), "not a data set it can check");
		}
	}

	private void checkResults(User caller, String method, String id, KeyValue simulationKey, User claimedOwner) throws DataAccessException {
		if (simulationKey == null || claimedOwner == null) {
			throw refused(caller, method, id, "incomplete");
		}
		if (!accessPolicy.canReadResults(caller, simulationKey)) {
			throw refused(caller, method, id, "results not readable");
		}
		User owner = owner(simulationOwners, simulationKey, owners::simulationOwner);
		if (!sameUser(owner, claimedOwner)) {
			throw refused(caller, method, id, "owner differs from the database's");
		}
	}

	private void checkFieldData(User caller, String method, ExternalDataIdentifier id) throws DataAccessException {
		if (id.getKey() == null || id.getOwner() == null) {
			throw refused(caller, method, id.getID(), "incomplete");
		}
		if (!accessPolicy.canReadFieldData(caller, id.getKey())) {
			throw refused(caller, method, id.getID(), "field data not readable");
		}
		User owner = owner(fieldDataOwners, id.getKey(), owners::fieldDataOwner);
		if (!sameUser(owner, id.getOwner())) {
			throw refused(caller, method, id.getID(), "owner differs from the database's");
		}
	}

	@FunctionalInterface
	private interface Lookup {
		User owner(KeyValue key) throws DataAccessException;
	}

	/** A row's owner, cached; a missing row (null) is not cached. */
	private static User owner(Cache<KeyValue, User> cache, KeyValue key, Lookup lookup) throws DataAccessException {
		User cached = cache.getIfPresent(key);
		if (cached != null) {
			return cached;
		}
		User owner = lookup.owner(key);
		if (owner != null) {
			cache.put(key, owner);
		}
		return owner;
	}

	/** Same name (the directory) and same key; a user the request sent without a key is compared by name. */
	static boolean sameUser(User a, User b) {
		if (a == null || b == null || a.getName() == null || !a.getName().equals(b.getName())) {
			return false;
		}
		return a.getID() == null || b.getID() == null || a.getID().equals(b.getID());
	}

	private static ObjectNotFoundException refused(User caller, String method, String dataSet, String why) {
		lg.info("rpc data read refused: caller=" + (caller == null ? null : caller.getName()) + ", method=" + method
				+ ", data=" + dataSet + " (" + why + ")");
		return new ObjectNotFoundException("data set " + dataSet + " not found");
	}

	/** Owners from the database: one primary-key lookup each, joined to the owner's user row. */
	static final class DatabaseOwners implements Owners {
		private static final SimulationTable sim = SimulationTable.table;
		private static final UserTable users = UserTable.table;

		static final String SIMULATION_OWNER =
				"SELECT s." + sim.ownerRef.getUnqualifiedColName() + ", u." + users.userid.getUnqualifiedColName()
						+ " FROM " + sim.getTableName() + " s JOIN " + users.getTableName() + " u"
						+ " ON u." + users.id.getUnqualifiedColName() + " = s." + sim.ownerRef.getUnqualifiedColName()
						+ " WHERE s." + sim.id.getUnqualifiedColName() + " = ?";

		private final ConnectionFactory connectionFactory;

		DatabaseOwners(ConnectionFactory connectionFactory) {
			this.connectionFactory = Objects.requireNonNull(connectionFactory);
		}

		@Override
		public User simulationOwner(KeyValue simulationKey) throws DataAccessException {
			return read(simulationKey, con -> simulationOwner(con, simulationKey));
		}

		@Override
		public User fieldDataOwner(KeyValue fieldDataKey) throws DataAccessException {
			return read(fieldDataKey, con -> {
				ExternalDataIdentifier row = FieldDataDbDriver.fieldData(con, fieldDataKey);
				return row == null ? null : row.getOwner();
			});
		}

		static User simulationOwner(Connection con, KeyValue simulationKey) throws SQLException {
			long id;
			try {
				id = new BigDecimal(simulationKey.toString()).longValueExact();
			} catch (ArithmeticException | NumberFormatException e) {
				return null;
			}
			try (PreparedStatement ps = con.prepareStatement(SIMULATION_OWNER)) {
				ps.setLong(1, id);
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) {
						return null;
					}
					return new User(rs.getString(2), new KeyValue(rs.getBigDecimal(1)));
				}
			}
		}

		@FunctionalInterface
		private interface Query {
			User run(Connection con) throws SQLException;
		}

		private User read(KeyValue key, Query query) throws DataAccessException {
			Object lock = new Object();
			Connection con = null;
			try {
				con = connectionFactory.getConnection(lock);
				return query.run(con);
			} catch (SQLException e) {
				throw new DataAccessException("reading the owner of " + key + " failed: " + e.getMessage(), e);
			} finally {
				if (con != null) {
					try {
						connectionFactory.release(con, lock);
					} catch (SQLException e) {
						lg.warn("releasing a connection failed: " + e.getMessage(), e);
					}
				}
			}
		}
	}
}
