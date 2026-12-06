package org.vcell.access;

import cbit.vcell.modeldb.BioModelSimContextLinkTable;
import cbit.vcell.modeldb.BioModelSimulationLinkTable;
import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.ExternalDataTable;
import cbit.vcell.modeldb.GeometryTable;
import cbit.vcell.modeldb.GroupTable;
import cbit.vcell.modeldb.ImageTable;
import cbit.vcell.modeldb.MathDescTable;
import cbit.vcell.modeldb.MathModelSimulationLinkTable;
import cbit.vcell.modeldb.MathModelTable;
import cbit.vcell.modeldb.SimContextTable;
import cbit.vcell.modeldb.SimulationTable;
import cbit.vcell.modeldb.SpecialUsersTable;
import cbit.vcell.modeldb.VersionTable;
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
import java.util.concurrent.atomic.AtomicLong;

/**
 * The object-level authorization policy of {@code /api/v2} (docs/api-style-guide.md §10.2): who may read a
 * simulation's results, a model document, a geometry or an image (§10.3, §10.4), and whether a caller is an admin
 * (§10.7).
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
 *   <li><b>Geometry</b> (style §10.4, Phase 4 design Q-1): readable when the caller can read the geometry itself
 *       (its own owner, {@code privacy} and group, as a document), <b>or</b> a document version that links it: a
 *       BioModel version through one of its applications ({@code vc_biomodelsimcontext} → {@code vc_simcontext.geometryRef})
 *       or a MathModel version through its math description ({@code vc_mathmodel.mathRef} →
 *       {@code vc_math.geometryRef}). These are the links the legacy server follows
 *       ({@code GeometryTable.getParentsPermissionSQL}).</li>
 *   <li><b>Image</b>: no document links an image directly; the chain is document version → geometry
 *       ({@code vc_geometry.imageRef}) → image. An image is readable when the caller can read the image itself,
 *       <b>or</b> a geometry that uses it, by that geometry's own access, <b>or</b> a BioModel or MathModel version
 *       that links such a geometry as above (document version → application or math description → geometry →
 *       image). The geometry-own-access branch follows the legacy server, which loads a readable geometry's image
 *       with no check of its own ({@code GeomDbDriver.getGeometry}).</li>
 *   <li><b>Field data</b> ({@code vc_externaldata}, style §10.3, DM-17): readable by its owner (and admins) only. It has
 *       no privacy column, so there is nothing to share it through; a model that uses it does not make it readable.</li>
 *   <li><b>Owners along the chain don't matter</b> (style §10.4: reach is through the document version): a readable
 *       document makes the geometry it links, and that geometry's image, readable whoever owns them.</li>
 *   <li>A geometry or image is decided in two steps: its own row first (one primary-key lookup), and only if that
 *       does not allow the read, the reach query, so the common case (own and public objects) never runs the joins.</li>
 *   <li>Reaching a geometry or image grants <b>read</b> only; changing one is decided on the object and its owner.</li>
 *   <li>The <b>simulation's owner</b> ({@code vc_simulation.ownerRef}) can always read its results, whichever
 *       documents link it (decided 2026-11-30). So a simulation that no document links is readable by its owner
 *       (and admins) only.</li>
 *   <li>No support-staff read path: the legacy {@code vcellSupport} access to documents shared with the VCellSupport
 *       account is not carried over (decided 2026-11-30).</li>
 *   <li><b>Admins</b> read every existing document, simulation, geometry and image. Admin comes from the database's
 *       special users (the {@code admins} claim in {@code vc_specialusers}), never from a claim on the {@link User}
 *       object or in a token (style §10.7; docs/database-design-patterns.md, "Administrative operations").</li>
 *   <li><b>Anonymous callers</b> ({@code caller == null}) match public documents only. A login with no linked VCell
 *       user is anonymous here.</li>
 *   <li>An unknown simulation, document, geometry or image is not readable ({@code false}, which the endpoint answers as 404).</li>
 * </ul>
 *
 * <p>The {@code caller} must be the VCell user resolved from the database's identity mapping
 * ({@code Callers}); only its key is used.
 *
 * <h2>Cache</h2>
 * Decisions, and whether a caller is an admin, are cached per (caller, object) for {@link #DEFAULT_TTL}, at most
 * {@link #DEFAULT_MAX_ENTRIES} entries, invalidated by time: revoking a share, unpublishing or removing an admin
 * takes effect within the TTL. A change of a version's access made through this process ({@code PUT …/access}) also
 * calls {@link #accessChanged}, so it takes effect at once here; other processes (other vcell-rest pods) keep their
 * cached decisions for up to the TTL. A database failure is thrown, never cached and never turned into a decision.
 */
public class AccessPolicy {
	private static final Logger lg = LogManager.getLogger(AccessPolicy.class);

	public static final Duration DEFAULT_TTL = Duration.ofSeconds(60);
	public static final long DEFAULT_MAX_ENTRIES = 10_000;

	private enum Kind { RESULTS, SIMULATION, BIOMODEL, MATHMODEL, GEOMETRY, IMAGE, FIELD_DATA, ADMIN,
		SIMULATION_EXISTS, BIOMODEL_EXISTS, MATHMODEL_EXISTS, GEOMETRY_EXISTS, IMAGE_EXISTS, FIELD_DATA_EXISTS;

		/** Decisions that can reach through another object's access: a document version, or a geometry's own. */
		boolean reachesThroughOthers() {
			return this == RESULTS || this == SIMULATION || this == GEOMETRY || this == IMAGE;
		}

		/** Decisions an access change can change: all but admin status and the existence checks of admin reads. */
		boolean dependsOnAccess() {
			return this == RESULTS || this == SIMULATION || this == BIOMODEL || this == MATHMODEL || this == GEOMETRY || this == IMAGE;
		}
	}

	/** {@code caller} is null for anonymous and for the *_EXISTS kinds (admin reads); {@code object} is null for {@link Kind#ADMIN}. */
	private record Key(Kind kind, KeyValue caller, KeyValue object) { }

	private final ConnectionFactory connectionFactory;
	private final Cache<Key, Boolean> decisions;
	/**
	 * Counts {@link #accessChanged} calls. A decision whose load straddled one (read before, stored after) is dropped
	 * from the cache after it is stored: Guava's removal skips an entry still loading, so {@code accessChanged} alone
	 * would leave that stale decision cached for the whole TTL.
	 */
	private final AtomicLong accessGeneration = new AtomicLong();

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
	 * Forgets, in this process, the cached decisions that a change of the access of version {@code objectKey} (a
	 * BioModel, MathModel, geometry or image) can change, so the change takes effect here at once rather than within
	 * the TTL. Called after the change commits. That is every decision about the object itself, for any caller, and
	 * every decision that can reach through another object's access (results through the documents that link the
	 * simulation, a geometry through those documents, an image through those and its geometries): which of those reach
	 * through {@code objectKey} is not known here, and an access change is rare, so they are all forgotten. Admin
	 * status and the existence checks of admin reads do not depend on access and stay.
	 *
	 * <p>Other processes keep their decisions until the TTL. A decision being computed concurrently, from a read made
	 * before the change committed, is still answered to the request that asked for it, but is not kept: the access
	 * generation it was read under is no longer current, so it is dropped once stored ({@link #decide}). (Any access
	 * change drops such straddling loads of every access decision, not only those about {@code objectKey}.)
	 */
	public void accessChanged(KeyValue objectKey) {
		Objects.requireNonNull(objectKey, "objectKey");
		accessGeneration.incrementAndGet();   // first: a load that reads the generation after this reads the committed change
		decisions.asMap().keySet().removeIf(k -> objectKey.equals(k.object()) || k.kind().reachesThroughOthers());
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
	 * May {@code caller} read the definition of simulation {@code simulationKey}? As {@link #canReadResults}, but only
	 * through a document version that links the simulation itself: a document that links one of its children does not
	 * count (children reuse their parent's results, not its definition). So: the simulation's owner, a reader of a
	 * BioModel or MathModel version that links it, and admins.
	 *
	 * @param caller the linked VCell user, or null for an anonymous caller
	 * @return false also when the simulation does not exist
	 */
	public boolean canReadSimulation(User caller, KeyValue simulationKey) throws DataAccessException {
		Objects.requireNonNull(simulationKey, "simulationKey");
		if (toLong(simulationKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.SIMULATION_EXISTS, null, simulationKey));
		}
		return decide(new Key(Kind.SIMULATION, callerKey(caller), simulationKey));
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
	 * May {@code caller} read geometry {@code geometryKey}? Its own access, or a readable BioModel or MathModel version
	 * that links it (style §10.4). Read only: changing a geometry is decided on the geometry and its owner.
	 *
	 * @return false also when the geometry does not exist
	 */
	public boolean canReadGeometry(User caller, KeyValue geometryKey) throws DataAccessException {
		Objects.requireNonNull(geometryKey, "geometryKey");
		if (toLong(geometryKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.GEOMETRY_EXISTS, null, geometryKey));
		}
		return decide(new Key(Kind.GEOMETRY, callerKey(caller), geometryKey));
	}

	/**
	 * May {@code caller} read image {@code imageKey}? Its own access, a geometry that uses it and is readable by its own
	 * access, or a readable BioModel or MathModel version that reaches such a geometry (style §10.4).
	 *
	 * @return false also when the image does not exist
	 */
	public boolean canReadImage(User caller, KeyValue imageKey) throws DataAccessException {
		Objects.requireNonNull(imageKey, "imageKey");
		if (toLong(imageKey) == null) {
			return false; // not a key any row can have
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.IMAGE_EXISTS, null, imageKey));
		}
		return decide(new Key(Kind.IMAGE, callerKey(caller), imageKey));
	}

	/**
	 * May {@code caller} read field data {@code fieldDataKey} ({@code vc_externaldata})? Its owner and admins only
	 * (style §10.3, DM-17: field data has no sharing in storage). Anonymous callers never.
	 *
	 * @return false also when the field data does not exist
	 */
	public boolean canReadFieldData(User caller, KeyValue fieldDataKey) throws DataAccessException {
		Objects.requireNonNull(fieldDataKey, "fieldDataKey");
		if (toLong(fieldDataKey) == null || caller == null) {
			return false; // not a key any row can have; anonymous callers own nothing
		}
		if (isAdmin(caller)) {
			return decide(new Key(Kind.FIELD_DATA_EXISTS, null, fieldDataKey));
		}
		return decide(new Key(Kind.FIELD_DATA, callerKey(caller), fieldDataKey));
	}

	/**
	 * Is {@code caller} an admin? Admin means the caller's VCell user is listed in the database's {@code admins}
	 * special users ({@code vc_specialusers}; the old value {@code special0} is read as {@code admins}). Claims on
	 * the {@link User} object or in a token are never used. False for anonymous.
	 *
	 * <p><b>This is the single admin check</b> of the {@code /api/v2} authorization code: every admin decision,
	 * including the admin branches of {@link #canReadResults}, {@link #canReadBioModel}, {@link #canReadMathModel},
	 * {@link #canReadGeometry}, {@link #canReadImage} and {@link #canReadFieldData}, goes through this method. There is no separate elevation
	 * (step-up) for now (decided 2026-11-30, docs/api-style-guide.md §10.7); if one is required later ("eligible AND
	 * elevated"), it is added here, in one place. Cached like every decision ({@link #DEFAULT_TTL}).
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
			long generation = accessGeneration.get();
			boolean decision = decisions.get(key, () -> query(key));
			if (key.kind().dependsOnAccess() && accessGeneration.get() != generation) {
				// an access change happened while this was loaded (or before it was found): it may be stale, so it is
				// not kept; this caller, whose request began before the change, still gets it
				decisions.invalidate(key);
			}
			return decision;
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
				case SIMULATION -> queryCanReadSimulation(con, key.caller(), key.object());
				case BIOMODEL -> queryCanReadDocument(con, key.caller(), key.object(), BIOMODEL_READABLE_ANONYMOUS, BIOMODEL_READABLE);
				case MATHMODEL -> queryCanReadDocument(con, key.caller(), key.object(), MATHMODEL_READABLE_ANONYMOUS, MATHMODEL_READABLE);
				case SIMULATION_EXISTS -> exists(con, SIMULATION_EXISTS, key.object());
				case BIOMODEL_EXISTS -> exists(con, BIOMODEL_EXISTS, key.object());
				case MATHMODEL_EXISTS -> exists(con, MATHMODEL_EXISTS, key.object());
				case GEOMETRY -> queryCanReadInnerObject(con, key.caller(), key.object(),
						GEOMETRY_OWN_ANONYMOUS, GEOMETRY_OWN, GEOMETRY_REACH_ANONYMOUS, GEOMETRY_REACH, GEOMETRY_REACH_BRANCHES);
				case IMAGE -> queryCanReadInnerObject(con, key.caller(), key.object(),
						IMAGE_OWN_ANONYMOUS, IMAGE_OWN, IMAGE_REACH_ANONYMOUS, IMAGE_REACH, IMAGE_REACH_BRANCHES);
				case FIELD_DATA -> exists(con, FIELD_DATA_OWNED, toLong(key.object()), toLong(key.caller()));
				case FIELD_DATA_EXISTS -> exists(con, FIELD_DATA_EXISTS, key.object());
				case GEOMETRY_EXISTS -> exists(con, GEOMETRY_EXISTS, key.object());
				case IMAGE_EXISTS -> exists(con, IMAGE_EXISTS, key.object());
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
	private static final GeometryTable geom = GeometryTable.table;
	private static final ExternalDataTable extData = ExternalDataTable.table;
	private static final ImageTable img = ImageTable.table;
	private static final MathDescTable math = MathDescTable.table;
	private static final SimContextTable sc = SimContextTable.table;
	private static final BioModelSimContextLinkTable bmsc = BioModelSimContextLinkTable.table;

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

	/** The two branches of {@link #reachQuery} that link S itself: BioModel versions, then MathModel versions. */
	private static String directReachQuery(String bmReadable, String mmReadable) {
		String bmJoin = " JOIN " + bm.getTableName() + " d ON d." + bm.id.getUnqualifiedColName() + " = l." + bmsim.bioModelRef.getUnqualifiedColName();
		String mmJoin = " JOIN " + mm.getTableName() + " d ON d." + mm.id.getUnqualifiedColName() + " = l." + mmsim.mathModelRef.getUnqualifiedColName();
		return "SELECT 1 FROM " + bmsim.getTableName() + " l" + bmJoin
				+ " WHERE l." + bmsim.simRef.getUnqualifiedColName() + " = ? AND " + bmReadable
				+ " UNION ALL SELECT 1 FROM " + mmsim.getTableName() + " l" + mmJoin
				+ " WHERE l." + mmsim.simRef.getUnqualifiedColName() + " = ? AND " + mmReadable;
	}

	static final String DIRECT_REACH =
			directReachQuery(readableBy(bm.ownerRef.getUnqualifiedColName(), bm.privacy.getUnqualifiedColName()),
					readableBy(mm.ownerRef.getUnqualifiedColName(), mm.privacy.getUnqualifiedColName()));

	static final String DIRECT_REACH_ANONYMOUS =
			directReachQuery(readableByAnonymous(bm.privacy.getUnqualifiedColName()),
					readableByAnonymous(mm.privacy.getUnqualifiedColName()));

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

	// ---- geometries and images (style §10.4, Phase 4 design Q-1) ------------------------------------------------

	/**
	 * Object {@code t} itself, by primary key, readable by its own owner, privacy and group. Checked first, on its own:
	 * the common case (the caller's own geometries and images, public ones) never runs the reach query.
	 */
	private static String ownRowReadable(VersionTable t, String readable) {
		return "SELECT 1 FROM " + t.getTableName() + " d WHERE d." + t.id.getUnqualifiedColName() + " = ? AND " + readable;
	}

	/**
	 * Reach to geometry G (run only when G's own row is not readable): the BioModel and MathModel versions that link G,
	 * as the legacy server walks them ({@code GeometryTable.getParentsPermissionSQL}): a BioModel version through an
	 * application ({@code vc_simcontext.geometryRef}, then {@code vc_biomodelsimcontext}), a MathModel version through
	 * its math description ({@code vc_math.geometryRef}, then {@code vc_mathmodel.mathRef}). Each branch binds G, then
	 * the readable clause's binds.
	 */
	private static String geometryReach(String bmReadable, String mmReadable) {
		// the link branches compare G with the link column; they need no geometry row
		String scGeom = "a." + sc.geometryRef.getUnqualifiedColName();
		String mGeom = "m." + math.geometryRef.getUnqualifiedColName();
		String viaBioModel = "SELECT 1 FROM " + sc.getTableName() + " a"
				+ " JOIN " + bmsc.getTableName() + " l ON l." + bmsc.simContextRef.getUnqualifiedColName() + " = a." + sc.id.getUnqualifiedColName()
				+ " JOIN " + bm.getTableName() + " d ON d." + bm.id.getUnqualifiedColName() + " = l." + bmsc.bioModelRef.getUnqualifiedColName()
				+ " WHERE " + scGeom + " = ? AND " + bmReadable;
		String viaMathModel = "SELECT 1 FROM " + math.getTableName() + " m"
				+ " JOIN " + mm.getTableName() + " d ON d." + mm.mathRef.getUnqualifiedColName() + " = m." + math.id.getUnqualifiedColName()
				+ " WHERE " + mGeom + " = ? AND " + mmReadable;
		return viaBioModel + " UNION ALL " + viaMathModel;
	}

	/**
	 * Reach to image I (run only when I's own row is not readable). No document links an image directly, so every reach
	 * goes through a geometry {@code gm} with {@code gm.imageRef = I}. Branches: such a geometry readable by its own
	 * access; a BioModel version → {@code vc_biomodelsimcontext} → {@code vc_simcontext} → gm → I; a MathModel version
	 * → {@code vc_math} → gm → I. Each branch binds I, then the readable clause's binds. ({@code gm}, not {@code g}:
	 * the readable clause's {@code EXISTS} uses {@code g} for {@code vc_group}.)
	 */
	private static String imageReach(String geomReadable, String bmReadable, String mmReadable) {
		String gImage = "gm." + geom.imageRef.getUnqualifiedColName();
		String gId = "gm." + geom.id.getUnqualifiedColName();
		String viaGeometry = "SELECT 1 FROM " + geom.getTableName() + " d WHERE d." + geom.imageRef.getUnqualifiedColName() + " = ? AND " + geomReadable;
		String viaBioModel = "SELECT 1 FROM " + geom.getTableName() + " gm"
				+ " JOIN " + sc.getTableName() + " a ON a." + sc.geometryRef.getUnqualifiedColName() + " = " + gId
				+ " JOIN " + bmsc.getTableName() + " l ON l." + bmsc.simContextRef.getUnqualifiedColName() + " = a." + sc.id.getUnqualifiedColName()
				+ " JOIN " + bm.getTableName() + " d ON d." + bm.id.getUnqualifiedColName() + " = l." + bmsc.bioModelRef.getUnqualifiedColName()
				+ " WHERE " + gImage + " = ? AND " + bmReadable;
		String viaMathModel = "SELECT 1 FROM " + geom.getTableName() + " gm"
				+ " JOIN " + math.getTableName() + " m ON m." + math.geometryRef.getUnqualifiedColName() + " = " + gId
				+ " JOIN " + mm.getTableName() + " d ON d." + mm.mathRef.getUnqualifiedColName() + " = m." + math.id.getUnqualifiedColName()
				+ " WHERE " + gImage + " = ? AND " + mmReadable;
		return viaGeometry + " UNION ALL " + viaBioModel + " UNION ALL " + viaMathModel;
	}

	private static String readableBy(VersionTable t) {
		return readableBy(t.ownerRef.getUnqualifiedColName(), t.privacy.getUnqualifiedColName());
	}

	private static String readableByAnonymous(VersionTable t) {
		return readableByAnonymous(t.privacy.getUnqualifiedColName());
	}

	static final int GEOMETRY_REACH_BRANCHES = 2;
	static final int IMAGE_REACH_BRANCHES = 3;

	static final String GEOMETRY_OWN = ownRowReadable(geom, readableBy(geom));
	static final String GEOMETRY_OWN_ANONYMOUS = ownRowReadable(geom, readableByAnonymous(geom));
	static final String IMAGE_OWN = ownRowReadable(img, readableBy(img));
	static final String IMAGE_OWN_ANONYMOUS = ownRowReadable(img, readableByAnonymous(img));

	static final String GEOMETRY_REACH = geometryReach(readableBy(bm), readableBy(mm));
	static final String GEOMETRY_REACH_ANONYMOUS = geometryReach(readableByAnonymous(bm), readableByAnonymous(mm));
	static final String IMAGE_REACH = imageReach(readableBy(geom), readableBy(bm), readableBy(mm));
	static final String IMAGE_REACH_ANONYMOUS = imageReach(readableByAnonymous(geom), readableByAnonymous(bm), readableByAnonymous(mm));

	private static final String GEOMETRY_EXISTS =
			"SELECT 1 FROM " + geom.getTableName() + " WHERE " + geom.id.getUnqualifiedColName() + " = ?";
	private static final String IMAGE_EXISTS =
			"SELECT 1 FROM " + img.getTableName() + " WHERE " + img.id.getUnqualifiedColName() + " = ?";

	/** Field data {@code ?} exists and is owned by caller {@code ?}: one primary-key lookup. */
	static final String FIELD_DATA_OWNED =
			"SELECT 1 FROM " + extData.getTableName() + " WHERE " + extData.id.getUnqualifiedColName() + " = ?"
					+ " AND " + extData.ownerRef.getUnqualifiedColName() + " = ?";
	private static final String FIELD_DATA_EXISTS =
			"SELECT 1 FROM " + extData.getTableName() + " WHERE " + extData.id.getUnqualifiedColName() + " = ?";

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

	private static boolean queryCanReadSimulation(Connection con, KeyValue callerKey, KeyValue simKey) throws SQLException {
		long s = toLong(simKey);
		if (callerKey == null) {
			return exists(con, DIRECT_REACH_ANONYMOUS, s, s);
		}
		long c = toLong(callerKey);
		// each branch binds: the simulation key, then the readable clause's owner and group-member keys
		if (exists(con, DIRECT_REACH, s, c, c, s, c, c)) {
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

	/**
	 * A geometry or image: first its own row (one primary-key lookup), and only if that does not allow the read, the
	 * reach union of {@code branches} branches, each binding the object key and then (logged in) the readable clause's
	 * owner and group-member keys.
	 */
	private static boolean queryCanReadInnerObject(Connection con, KeyValue callerKey, KeyValue objectKey,
												   String ownAnonymousSql, String ownSql,
												   String reachAnonymousSql, String reachSql, int branches) throws SQLException {
		long o = toLong(objectKey);
		if (callerKey == null) {
			return exists(con, ownAnonymousSql, o) || exists(con, reachAnonymousSql, reachBinds(branches, o, null));
		}
		long c = toLong(callerKey);
		return exists(con, ownSql, o, c, c) || exists(con, reachSql, reachBinds(branches, o, c));
	}

	/** The binds of a reach union: per branch the object key, then (if {@code caller} is not null) the caller twice. */
	static long[] reachBinds(int branches, long object, Long caller) {
		int per = caller == null ? 1 : 3;
		long[] binds = new long[branches * per];
		for (int b = 0; b < branches; b++) {
			binds[b * per] = object;
			if (caller != null) {
				binds[b * per + 1] = caller;
				binds[b * per + 2] = caller;
			}
		}
		return binds;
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
