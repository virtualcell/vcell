package org.vcell.access;

import cbit.vcell.modeldb.BioModelSimulationLinkTable;
import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.GroupTable;
import cbit.vcell.modeldb.MathModelSimulationLinkTable;
import cbit.vcell.modeldb.MathModelTable;
import cbit.vcell.modeldb.SimulationTable;
import cbit.vcell.modeldb.SpecialUsersTable;
import com.google.common.base.Ticker;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.db.ConnectionFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.GroupAccess;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * The object-level authorization policy of {@code /api/v2} (docs/api-style-guide.md §10.2), first part: who may
 * read a simulation's results, and who may read a model document (§10.3, §10.4).
 *
 * <p>A shared library, not a service: it queries the database directly, so an area never calls another to decide
 * access (plan §3.5, condition 2). Every value reaches SQL as a bind parameter.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><b>Document</b> (BioModel or MathModel version): readable by its owner; by anyone if its {@code privacy} is
 *       {@link GroupAccess#GROUPACCESS_ALL} (public); by members of the group its {@code privacy} names
 *       ({@code vc_group}). Group sharing is read-only, so it never grants more than read.</li>
 *   <li><b>Results of simulation S</b> (style §10.4, with dataset-metadata Q-1 answer A, DM-3): readable when the
 *       caller can read at least one document version, BioModel or MathModel, that links S
 *       ({@code vc_biomodelsim}, {@code vc_mathmodelsim}) or links a simulation whose {@code parentSimRef} is S
 *       (S's children, which reuse S's results) and has the same owner as S: results are stored under the owner,
 *       so a cross-owner parent link has no usable data. The simulation's own {@code privacy} column is not used: it is
 *       not maintained when a document is shared or published.</li>
 *   <li>The <b>simulation's owner</b> ({@code vc_simulation.ownerRef}) can always read its results, whichever
 *       documents link it (decided 2026-11-30). So a simulation that no document links is readable by its owner
 *       (and admins) only.</li>
 *   <li>No support-staff read path: the legacy {@code vcellSupport} access to documents shared with the VCellSupport
 *       account is not carried over (decided 2026-11-30).</li>
 *   <li><b>Admins</b> read every existing document and simulation. Admin comes from the database's special users
 *       (the {@code admins} claim in {@code vc_specialusers}), never from a claim on the {@link User} object or in a
 *       token (style §10.7; docs/database-design-patterns.md, "Administrative operations").</li>
 *   <li><b>Anonymous callers</b> ({@code caller == null}) match public documents only. A login with no linked VCell
 *       user is anonymous here.</li>
 *   <li>An unknown simulation or document is not readable ({@code false}, which the endpoint answers as 404).</li>
 * </ul>
 *
 * <p>The {@code caller} must be the VCell user resolved from the database's identity mapping
 * ({@code Callers}); only its key is used.
 *
 * <h2>Cache</h2>
 * Decisions, and whether a caller is an admin, are cached per (caller, object) for {@link #DEFAULT_TTL}, at most
 * {@link #DEFAULT_MAX_ENTRIES} entries, invalidated by time only: revoking a share, unpublishing or removing an admin
 * takes effect within the TTL. A database failure is thrown, never cached and never turned into a decision.
 */
public class AccessPolicy {
	private static final Logger lg = LogManager.getLogger(AccessPolicy.class);

	public static final Duration DEFAULT_TTL = Duration.ofSeconds(60);
	public static final long DEFAULT_MAX_ENTRIES = 10_000;

	private enum Kind { RESULTS, BIOMODEL, MATHMODEL, ADMIN, SIMULATION_EXISTS, BIOMODEL_EXISTS, MATHMODEL_EXISTS }

	/** {@code caller} is null for anonymous and for the *_EXISTS kinds (admin reads); {@code object} is null for {@link Kind#ADMIN}. */
	private record Key(Kind kind, KeyValue caller, KeyValue object) { }

	private final ConnectionFactory connectionFactory;
	private final Cache<Key, Boolean> decisions;

	public AccessPolicy(ConnectionFactory connectionFactory) {
		this(connectionFactory, DEFAULT_TTL, DEFAULT_MAX_ENTRIES, Ticker.systemTicker());
	}

	/** For tests: a controllable clock. */
	public AccessPolicy(ConnectionFactory connectionFactory, Duration ttl, long maxEntries, Ticker ticker) {
		this.connectionFactory = Objects.requireNonNull(connectionFactory);
		this.decisions = CacheBuilder.newBuilder()
				.expireAfterWrite(ttl.toNanos(), TimeUnit.NANOSECONDS)
				.maximumSize(maxEntries)
				.ticker(ticker)
				.build();
	}

	/**
	 * May {@code caller} read the results of simulation {@code simulationKey}? (style §10.4, DM-3)
	 *
	 * @param caller the linked VCell user, or null for an anonymous caller
	 * @return false also when the simulation does not exist
	 */
	public boolean canReadResults(User caller, KeyValue simulationKey) throws DataAccessException {
		Objects.requireNonNull(simulationKey, "simulationKey");
		if (toLong(simulationKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.SIMULATION_EXISTS, null, simulationKey));
		}
		return decide(new Key(Kind.RESULTS, callerKey(caller), simulationKey));
	}

	/**
	 * May {@code caller} read BioModel version {@code bioModelKey}? Reading a document version grants reach to every
	 * simulation it links (style §10.4), so a view over a document's simulations checks the document once.
	 *
	 * @return false also when the BioModel does not exist
	 */
	public boolean canReadBioModel(User caller, KeyValue bioModelKey) throws DataAccessException {
		Objects.requireNonNull(bioModelKey, "bioModelKey");
		if (toLong(bioModelKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.BIOMODEL_EXISTS, null, bioModelKey));
		}
		return decide(new Key(Kind.BIOMODEL, callerKey(caller), bioModelKey));
	}

	/** As {@link #canReadBioModel}, for a MathModel version. */
	public boolean canReadMathModel(User caller, KeyValue mathModelKey) throws DataAccessException {
		Objects.requireNonNull(mathModelKey, "mathModelKey");
		if (toLong(mathModelKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.MATHMODEL_EXISTS, null, mathModelKey));
		}
		return decide(new Key(Kind.MATHMODEL, callerKey(caller), mathModelKey));
	}

	/**
	 * Is {@code caller} an admin? Admin means the caller's VCell user is listed in the database's {@code admins}
	 * special users ({@code vc_specialusers}; the old value {@code special0} is read as {@code admins}). Claims on
	 * the {@link User} object or in a token are never used. False for anonymous.
	 *
	 * <p><b>This is the single admin check</b> of the {@code /api/v2} authorization code: every admin decision,
	 * including the admin branches of {@link #canReadResults}, {@link #canReadBioModel} and
	 * {@link #canReadMathModel}, goes through this method. There is no separate elevation (step-up) for now
	 * (decided 2026-11-30, docs/api-style-guide.md §10.7); if one is required later ("eligible AND elevated"), it
	 * is added here, in one place. Cached like every decision ({@link #DEFAULT_TTL}).
	 */
	public boolean isAdmin(User caller) throws DataAccessException {
		KeyValue callerKey = callerKey(caller);
		if (callerKey == null) {
			return false;
		}
		return decide(new Key(Kind.ADMIN, callerKey, null));
	}

	private static KeyValue callerKey(User caller) {
		if (caller == null) {
			return null;
		}
		KeyValue key = Objects.requireNonNull(caller.getID(), "a caller without a key; pass null for an anonymous caller");
		if (toLong(key) == null) {
			throw new IllegalArgumentException("not a user key: " + key);
		}
		return key;
	}

	private boolean decide(Key key) throws DataAccessException {
		try {
			return decisions.get(key, () -> query(key));
		} catch (ExecutionException | com.google.common.util.concurrent.UncheckedExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof DataAccessException dae) {
				throw dae;
			}
			throw new DataAccessException("access check failed: " + cause.getMessage(), cause);
		}
	}

	private boolean query(Key key) throws DataAccessException {
		Object lock = new Object();
		Connection con = null;
		try {
			con = connectionFactory.getConnection(lock);
			return switch (key.kind()) {
				case ADMIN -> queryIsAdmin(con, key.caller());
				case RESULTS -> queryCanReadResults(con, key.caller(), key.object());
				case BIOMODEL -> queryCanReadDocument(con, key.caller(), key.object(), BIOMODEL_READABLE_ANONYMOUS, BIOMODEL_READABLE);
				case MATHMODEL -> queryCanReadDocument(con, key.caller(), key.object(), MATHMODEL_READABLE_ANONYMOUS, MATHMODEL_READABLE);
				case SIMULATION_EXISTS -> exists(con, SIMULATION_EXISTS, key.object());
				case BIOMODEL_EXISTS -> exists(con, BIOMODEL_EXISTS, key.object());
				case MATHMODEL_EXISTS -> exists(con, MATHMODEL_EXISTS, key.object());
			};
		} catch (SQLException e) {
			lg.error("access check failed for " + key.kind() + " " + key.object() + ": " + e.getMessage(), e);
			throw new DataAccessException("access check failed: " + e.getMessage(), e);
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

	// ---------------------------------------------------------------------------------------------------------
	// SQL. Names come from the Table/Field definitions; every value is a bind parameter.
	// ---------------------------------------------------------------------------------------------------------

	private static final SimulationTable sim = SimulationTable.table;
	private static final BioModelTable bm = BioModelTable.table;
	private static final MathModelTable mm = MathModelTable.table;
	private static final BioModelSimulationLinkTable bmsim = BioModelSimulationLinkTable.table;
	private static final MathModelSimulationLinkTable mmsim = MathModelSimulationLinkTable.table;
	private static final GroupTable grp = GroupTable.table;
	private static final SpecialUsersTable special = SpecialUsersTable.table;

	private static final String PUBLIC = GroupAccess.GROUPACCESS_ALL.toString();
	private static final String PRIVATE = GroupAccess.GROUPACCESS_NONE.toString();

	/**
	 * Document {@code d} is readable by the caller bound as the next two parameters: owner, public, or a member of
	 * the group its privacy names. {@code privacy = GROUPACCESS_NONE} never matches the group branch: its
	 * {@code vc_group} row belongs to the void user, and private means owner only.
	 */
	private static String readableBy(String ownerCol, String privacyCol) {
		return "(d." + ownerCol + " = ? OR d." + privacyCol + " = " + PUBLIC
				+ " OR (d." + privacyCol + " <> " + PRIVATE + " AND EXISTS (SELECT 1 FROM " + grp.getTableName() + " g"
				+ " WHERE g." + grp.groupid.getUnqualifiedColName() + " = d." + privacyCol
				+ " AND g." + grp.userRef.getUnqualifiedColName() + " = ?)))";
	}

	private static String readableByAnonymous(String privacyCol) {
		return "d." + privacyCol + " = " + PUBLIC;
	}

	/**
	 * Four branches, each an indexed lookup: BioModel versions linking S, BioModel versions linking a child of S,
	 * and the same for MathModels. {@code readable} is bound once per branch.
	 *
	 * <p>A child counts toward its parent only when both have the same owner: results are stored under the owner, so
	 * a cross-owner parent link has no usable data. The join to the parent row ({@code p}, by primary key) checks it.
	 */
	private static String reachQuery(String bmReadable, String mmReadable) {
		String bmJoin = " JOIN " + bm.getTableName() + " d ON d." + bm.id.getUnqualifiedColName() + " = l." + bmsim.bioModelRef.getUnqualifiedColName();
		String mmJoin = " JOIN " + mm.getTableName() + " d ON d." + mm.id.getUnqualifiedColName() + " = l." + mmsim.mathModelRef.getUnqualifiedColName();
		String children = sim.getTableName() + " c JOIN " + sim.getTableName() + " p ON p." + sim.id.getUnqualifiedColName()
				+ " = c." + sim.versionParentSimRef.getUnqualifiedColName()
				+ " AND p." + sim.ownerRef.getUnqualifiedColName() + " = c." + sim.ownerRef.getUnqualifiedColName()
				+ " JOIN %s l ON l.%s = c." + sim.id.getUnqualifiedColName();
		String childCondition = " WHERE c." + sim.versionParentSimRef.getUnqualifiedColName() + " = ? AND ";
		return "SELECT 1 FROM " + bmsim.getTableName() + " l" + bmJoin
				+ " WHERE l." + bmsim.simRef.getUnqualifiedColName() + " = ? AND " + bmReadable
				+ " UNION ALL SELECT 1 FROM " + String.format(children, bmsim.getTableName(), bmsim.simRef.getUnqualifiedColName()) + bmJoin
				+ childCondition + bmReadable
				+ " UNION ALL SELECT 1 FROM " + mmsim.getTableName() + " l" + mmJoin
				+ " WHERE l." + mmsim.simRef.getUnqualifiedColName() + " = ? AND " + mmReadable
				+ " UNION ALL SELECT 1 FROM " + String.format(children, mmsim.getTableName(), mmsim.simRef.getUnqualifiedColName()) + mmJoin
				+ childCondition + mmReadable;
	}

	static final String REACH =
			reachQuery(readableBy(bm.ownerRef.getUnqualifiedColName(), bm.privacy.getUnqualifiedColName()),
					readableBy(mm.ownerRef.getUnqualifiedColName(), mm.privacy.getUnqualifiedColName()));

	static final String REACH_ANONYMOUS =
			reachQuery(readableByAnonymous(bm.privacy.getUnqualifiedColName()),
					readableByAnonymous(mm.privacy.getUnqualifiedColName()));

	/** S exists and is owned by the caller, whichever documents link it (decided 2026-11-30). */
	static final String OWNER_OF_SIMULATION =
			"SELECT 1 FROM " + sim.getTableName() + " s WHERE s." + sim.id.getUnqualifiedColName() + " = ?"
					+ " AND s." + sim.ownerRef.getUnqualifiedColName() + " = ?";

	private static final String BIOMODEL_READABLE =
			"SELECT 1 FROM " + bm.getTableName() + " d WHERE d." + bm.id.getUnqualifiedColName() + " = ? AND "
					+ readableBy(bm.ownerRef.getUnqualifiedColName(), bm.privacy.getUnqualifiedColName());
	private static final String BIOMODEL_READABLE_ANONYMOUS =
			"SELECT 1 FROM " + bm.getTableName() + " d WHERE d." + bm.id.getUnqualifiedColName() + " = ? AND "
					+ readableByAnonymous(bm.privacy.getUnqualifiedColName());
	private static final String MATHMODEL_READABLE =
			"SELECT 1 FROM " + mm.getTableName() + " d WHERE d." + mm.id.getUnqualifiedColName() + " = ? AND "
					+ readableBy(mm.ownerRef.getUnqualifiedColName(), mm.privacy.getUnqualifiedColName());
	private static final String MATHMODEL_READABLE_ANONYMOUS =
			"SELECT 1 FROM " + mm.getTableName() + " d WHERE d." + mm.id.getUnqualifiedColName() + " = ? AND "
					+ readableByAnonymous(mm.privacy.getUnqualifiedColName());

	private static final String SIMULATION_EXISTS =
			"SELECT 1 FROM " + sim.getTableName() + " WHERE " + sim.id.getUnqualifiedColName() + " = ?";
	private static final String BIOMODEL_EXISTS =
			"SELECT 1 FROM " + bm.getTableName() + " WHERE " + bm.id.getUnqualifiedColName() + " = ?";
	private static final String MATHMODEL_EXISTS =
			"SELECT 1 FROM " + mm.getTableName() + " WHERE " + mm.id.getUnqualifiedColName() + " = ?";

	private static final String SPECIAL_CLAIMS =
			"SELECT " + special.special.getUnqualifiedColName() + " FROM " + special.getTableName()
					+ " WHERE " + special.userRef.getUnqualifiedColName() + " = ?";

	private static boolean queryCanReadResults(Connection con, KeyValue callerKey, KeyValue simKey) throws SQLException {
		long s = toLong(simKey);
		if (callerKey == null) {
			return exists(con, REACH_ANONYMOUS, s, s, s, s);
		}
		long c = toLong(callerKey);
		// each branch binds: its simulation key, then the readable clause's owner and group-member keys
		if (exists(con, REACH, s, c, c, s, c, c, s, c, c, s, c, c)) {
			return true;
		}
		return exists(con, OWNER_OF_SIMULATION, s, c);
	}

	private static boolean queryCanReadDocument(Connection con, KeyValue callerKey, KeyValue docKey,
												String anonymousSql, String sql) throws SQLException {
		long d = toLong(docKey);
		if (callerKey == null) {
			return exists(con, anonymousSql, d);
		}
		long c = toLong(callerKey);
		return exists(con, sql, d, c, c);
	}

	/** The admin query; called only for {@link #isAdmin}'s cache entry. */
	private static boolean queryIsAdmin(Connection con, KeyValue callerKey) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(SPECIAL_CLAIMS)) {
			bindKeys(ps, toLong(callerKey));
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					String value = rs.getString(1);
					try {
						if (value != null && SpecialUser.SPECIAL_CLAIM.fromDatabase(value) == SpecialUser.SPECIAL_CLAIM.admins) {
							return true;
						}
					} catch (IllegalArgumentException e) {
						// a claim this software does not know grants nothing
					}
				}
			}
		}
		return false;
	}

	private static boolean exists(Connection con, String sql, KeyValue key) throws SQLException {
		return exists(con, sql, toLong(key));
	}

	private static boolean exists(Connection con, String sql, long... keys) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bindKeys(ps, keys);
			ps.setMaxRows(1);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
	}

	/**
	 * Keys are bound as {@code long} ({@code setLong}): on PostgreSQL a {@code numeric} bind against a {@code bigint}
	 * column casts the column and can't use its index; on Oracle both are {@code NUMBER}.
	 */
	static void bindKeys(PreparedStatement ps, long... keys) throws SQLException {
		for (int i = 0; i < keys.length; i++) {
			ps.setLong(i + 1, keys[i]);
		}
	}

	/** The key as a long, or null if it is not a whole number in long range (then no row has it). */
	private static Long toLong(KeyValue key) {
		try {
			return new BigDecimal(key.toString()).longValueExact();
		} catch (ArithmeticException | NumberFormatException e) {
			return null;
		}
	}
}
