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
import cbit.vcell.modeldb.UserTable;
import cbit.vcell.modeldb.VersionTable;
import cbit.vcell.resource.PropertyLoader;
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
import org.vcell.util.document.VersionableType;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The object-level authorization policy of {@code /api/v2} (docs/api-style-guide.md §10.2): who may read a
 * simulation's results, a model document, a geometry or an image (§10.3, §10.4), who owns a document version and may
 * change it, which document versions a caller's lists may contain (docs/api-v2-documents-design.md §3.3, §5.3), and
 * whether a caller is an admin (§10.7).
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
 *   <li><b>Support staff</b> (documents design Q-12 (B), decided 2026-12-06): a caller holding the {@code vcellSupport}
 *       claim in the database ({@code vc_specialusers}, never a claim on the {@link User} object) may also <b>read</b>
 *       a BioModel, MathModel, geometry or image version whose group ({@code privacy}, not public or private) includes
 *       the support account (the {@code vc_userinfo} row whose {@code userid} is
 *       {@link PropertyLoader#VCELL_SUPPORT_USERID}): the access a user grants with the desktop's support checkbox.
 *       Such a version counts as readable for support staff wherever a readable version counts (extended to reach,
 *       decided 2026-12-09): the version itself ({@link #canReadVersion}, {@link #canReadBioModel},
 *       {@link #canReadMathModel}, {@link #canReadGeometry}, {@link #canReadImage}), and what a reader of it reaches:
 *       the simulations it links and their results ({@link #canReadSimulation}, {@link #canReadResults}), the
 *       geometries it links and their images. Every one is a read. It never grants a change ({@link #isOwner}), and
 *       a private-group (group 1) row never grants anything. Lists ({@link #listPredicate}) include such versions
 *       by their own row, as for any group share. The 2026-11-30 decision stands otherwise: there is no other
 *       support-staff path.</li>
 *   <li><b>Change</b> (save a new version, delete) is for the owner only ({@link #isOwner}): the {@code ownerRef} of
 *       the version's row. Admins and support staff never change another user's version (Phase 4 P4-24, Q-12).</li>
 *   <li><b>Lists</b> ({@link #listPredicate}) contain the versions a caller can read by the version's <b>own</b>
 *       access: their own, public ones, ones shared with them through a group (for support staff also ones whose group
 *       includes the support account). Reach does not add a geometry or image to a list, and an admin's list is a
 *       user's list (documents design §3.3, §5.3, DOC-4).</li>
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

	private enum Kind { RESULTS, SIMULATION, BIOMODEL, MATHMODEL, GEOMETRY, IMAGE, FIELD_DATA, ADMIN, SUPPORT,
		POWER_USER, PUBLICATION_EDITOR,
		SIMULATION_EXISTS, BIOMODEL_EXISTS, MATHMODEL_EXISTS, GEOMETRY_EXISTS, IMAGE_EXISTS, FIELD_DATA_EXISTS;

		/** Decisions that can reach through another object's access: a document version, or a geometry's own. */
		boolean reachesThroughOthers() {
			return this == RESULTS || this == SIMULATION || this == GEOMETRY || this == IMAGE;
		}

		/** Decisions an access change can change: all but admin and support status and the existence checks of admin reads. */
		boolean dependsOnAccess() {
			return this == RESULTS || this == SIMULATION || this == BIOMODEL || this == MATHMODEL || this == GEOMETRY || this == IMAGE;
		}

		/** The claim kind of each {@code vc_specialusers} claim: whether the caller holds it ({@link #rolesOf}). */
		static Kind ofClaim(SpecialUser.SPECIAL_CLAIM claim) {
			return switch (claim) {
				case admins -> ADMIN;
				case vcellSupport -> SUPPORT;
				case powerUsers -> POWER_USER;
				case publicationEditors -> PUBLICATION_EDITOR;
			};
		}

		/** Whether the caller holds a {@code vc_specialusers} claim. */
		boolean isClaim() {
			return this == ADMIN || this == SUPPORT || this == POWER_USER || this == PUBLICATION_EDITOR;
		}

		/**
		 * The read decisions that Q-12 extends for a support-staff caller: each has a support branch in {@code query}.
		 * Listed, not derived, so a new access-dependent kind is not extended by accident.
		 */
		boolean extendedForSupport() {
			return this == RESULTS || this == SIMULATION || this == BIOMODEL || this == MATHMODEL || this == GEOMETRY || this == IMAGE;
		}
	}

	/**
	 * Which part of a caller's own access a list asks for (documents design §3.3 {@code scope}). A list asks for one or
	 * more; their union is listed.
	 */
	public enum ListScope {
		/** The caller's own versions ({@code ownerRef}). Nothing for an anonymous caller. */
		MINE,
		/**
		 * Other users' versions shared with the caller through a group ({@code privacy} names a group, not public or
		 * private, with a {@code vc_group} row for the caller); for a support-staff caller also those whose group
		 * includes the support account (Q-12). Nothing for an anonymous caller.
		 */
		SHARED_WITH_ME,
		/** Public versions ({@code privacy} = {@link GroupAccess#GROUPACCESS_ALL}), the caller's own included. */
		PUBLIC
	}

	/**
	 * A list's access condition: a SQL boolean condition over the version table aliased by the alias given to
	 * {@link #listPredicate}, and its bind values in order ({@code Long} keys, {@code String} names). Built from
	 * {@code Table}/{@code Field} definitions only; every value is in {@link #binds}.
	 */
	public record ListPredicate(String sql, List<Object> binds) {
		public ListPredicate {
			Objects.requireNonNull(sql, "sql");
			binds = List.copyOf(binds);
		}

		/**
		 * Binds {@link #binds} from parameter {@code firstIndex} on: keys with {@code setLong} (see {@link #bindKeys}),
		 * names with {@code setString}.
		 *
		 * @return the index of the next parameter
		 */
		public int bind(PreparedStatement ps, int firstIndex) throws SQLException {
			int i = firstIndex;
			for (Object value : binds) {
				if (value instanceof Long l) {
					ps.setLong(i++, l);
				} else {
					ps.setString(i++, (String) value);
				}
			}
			return i;
		}
	}

	/**
	 * {@code caller} is null for anonymous and for the *_EXISTS kinds (admin reads); {@code object} is null for
	 * {@link Kind#ADMIN} and {@link Kind#SUPPORT}. {@code support} marks a support-staff caller's read decision, which
	 * also counts versions shared with the support account (Q-12); it is set only after {@link #isVCellSupport} said so
	 * from the database, so it is a separate cache entry from the same caller's ordinary decision.
	 */
	private record Key(Kind kind, KeyValue caller, KeyValue object, boolean support) {
		Key(Kind kind, KeyValue caller, KeyValue object) {
			this(kind, caller, object, false);
		}
	}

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
		return decideRead(Kind.RESULTS, caller, simulationKey);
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
		return decideRead(Kind.SIMULATION, caller, simulationKey);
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
		return decideRead(Kind.BIOMODEL, caller, bioModelKey);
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
		return decideRead(Kind.MATHMODEL, caller, mathModelKey);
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
		return decideRead(Kind.GEOMETRY, caller, geometryKey);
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
		return decideRead(Kind.IMAGE, caller, imageKey);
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
	 * May {@code caller} read version {@code key} of document type {@code type} itself: its summary, VCML, preview or
	 * version history (documents design #2, #3, #29, #4)? As {@link #canReadBioModel}, {@link #canReadMathModel},
	 * {@link #canReadGeometry} or {@link #canReadImage}, which, for a caller with the {@code vcellSupport} claim,
	 * include a version whose group includes the support account (Q-12).
	 *
	 * @return false also when the version does not exist
	 */
	public boolean canReadVersion(User caller, VersionableType type, KeyValue key) throws DataAccessException {
		VersionTable table = documentTable(type);
		Objects.requireNonNull(key, "key");
		if (toLong(key) == null) {
			return false; // not a key any row can have
		}
		if (table == bm) return canReadBioModel(caller, key);
		if (table == mm) return canReadMathModel(caller, key);
		if (table == geom) return canReadGeometry(caller, key);
		return canReadImage(caller, key);
	}

	/**
	 * Does {@code caller} own version {@code key} of document type {@code type}? The {@code ownerRef} of the version's
	 * row, read from the database: never the owner named in a submitted document (documents design §4.7). This is the
	 * check for every change of a version (a new version of it, its delete; style §10.2): admins and support staff own
	 * nothing they did not save (P4-24, Q-12). False for an anonymous caller and for a version that does not exist.
	 *
	 * <p>Not cached: a change is rare, and this is one primary-key lookup. A change still decides inside its own
	 * transaction against the row it locks; this answers "may this caller try".
	 *
	 * @param type {@link VersionableType#BioModelMetaData}, {@link VersionableType#MathModelMetaData},
	 *             {@link VersionableType#Geometry} or {@link VersionableType#VCImage}
	 */
	public boolean isOwner(User caller, VersionableType type, KeyValue key) throws DataAccessException {
		VersionTable table = documentTable(type);
		Objects.requireNonNull(key, "key");
		KeyValue callerKey = callerKey(caller);
		Long k = toLong(key);
		if (callerKey == null || k == null) {
			return false; // anonymous callers own nothing; not a key any row can have
		}
		Object lock = new Object();
		Connection con = null;
		try {
			con = connectionFactory.getConnection(lock);
			return exists(con, OWNED.get(table), k, toLong(callerKey));
		} catch (SQLException e) {
			lg.error("owner check failed for " + type + " " + key + ": " + e.getMessage(), e);
			throw new DataAccessException("owner check failed: " + e.getMessage(), e);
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

	/**
	 * May {@code caller} read physiology {@code modelKey} ({@code vc_model}, a BioModel's model: species, structures,
	 * reactions)? By reach only (style §10.4, "any other inner object exposed later"; database-families design §2.9):
	 * when the caller can read a BioModel version that links it ({@code vc_biomodel.modelRef}), by
	 * {@link #canReadBioModel}, which covers owners, groups, public versions, support staff and admins. The model's own
	 * {@code privacy} column is not used: like a simulation's, it is not maintained when a document is shared or
	 * published. A model no BioModel links is readable by nobody here. Read only.
	 *
	 * <p>One query, uncached: an admin needs a linking version to exist; anyone else a linking version that
	 * {@link #listPredicate} with every scope allows, which is {@link #canReadBioModel} by the version's own row.
	 *
	 * @param caller the linked VCell user, or null for an anonymous caller
	 * @return false also when the model does not exist
	 */
	public boolean canReadPhysiology(User caller, KeyValue modelKey) throws DataAccessException {
		Objects.requireNonNull(modelKey, "modelKey");
		Long k = toLong(modelKey);
		if (k == null) {
			return false; // not a key any row can have
		}
		StringBuilder sql = new StringBuilder("SELECT 1 FROM ").append(bm.getTableName()).append(" phys WHERE phys.")
				.append(bm.modelRef.getUnqualifiedColName()).append(" = ?");
		List<Object> binds = new ArrayList<>();
		binds.add(k);
		if (!isAdmin(caller)) {
			ListPredicate readable = listPredicate(caller, VersionableType.BioModelMetaData, "phys",
					EnumSet.allOf(ListScope.class));
			sql.append(" AND ").append(readable.sql());
			binds.addAll(readable.binds());
		}
		Object lock = new Object();
		Connection con = null;
		try {
			con = connectionFactory.getConnection(lock);
			try (PreparedStatement ps = con.prepareStatement(sql.toString())) {
				ps.setMaxRows(1);
				for (int i = 0; i < binds.size(); i++) {
					ps.setObject(i + 1, binds.get(i));
				}
				try (ResultSet rs = ps.executeQuery()) {
					return rs.next();
				}
			}
		} catch (SQLException e) {
			lg.error("physiology reach check failed for model " + modelKey + ": " + e.getMessage(), e);
			throw new DataAccessException("physiology reach check failed: " + e.getMessage(), e);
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

	/**
	 * The condition a list of {@code type}'s versions applies, so the list holds exactly the versions {@code caller}
	 * can read by the version's own access, limited to {@code scopes} (documents design §3.3, §5.3; DOC-4). The
	 * condition is over the version table aliased {@code alias} ({@code SELECT … FROM vc_biomodel d WHERE <sql> …}),
	 * the same SQL on Oracle and PostgreSQL, every value a bind.
	 *
	 * <ul>
	 *   <li>{@link ListScope#MINE}: {@code d.ownerRef = caller}.</li>
	 *   <li>{@link ListScope#PUBLIC}: {@code d.privacy} public.</li>
	 *   <li>{@link ListScope#SHARED_WITH_ME}: another owner's version whose {@code privacy} names a group (neither
	 *       public nor private) with a {@code vc_group} row for the caller, or, for a caller with the
	 *       {@code vcellSupport} claim, for the support account (Q-12). A {@code vc_group} row for the private group
	 *       grants nothing, as in {@link #canReadBioModel}.</li>
	 *   <li>An anonymous caller gets {@link ListScope#PUBLIC} only: the other scopes add nothing (the endpoint refuses
	 *       to ask for them, design §3.3). No scope that applies gives a condition that matches nothing.</li>
	 *   <li>An admin gets a user's list: the admin read of every version is for single reads, not lists (§5.3).</li>
	 * </ul>
	 *
	 * <p>With all three scopes, a version is in the list exactly when {@link #canReadVersion} allows it by its own row:
	 * the two differ only by reach (a geometry or image readable through a document) and by the admin read.
	 *
	 * @param alias the version table's alias in the caller's statement: lower-case letters, digits and {@code _}, not
	 *              starting with {@code ap_} (the condition's own aliases). A reserved word fails in the database.
	 * @throws DataAccessException if the caller's support claim cannot be read
	 */
	public ListPredicate listPredicate(User caller, VersionableType type, String alias, Set<ListScope> scopes)
			throws DataAccessException {
		VersionTable t = documentTable(type);
		Objects.requireNonNull(scopes, "scopes");
		if (alias == null || !alias.matches("[a-z][a-z0-9_]{0,29}") || alias.startsWith("ap_")) {
			throw new IllegalArgumentException("not a table alias: " + alias);
		}
		KeyValue callerKey = callerKey(caller);
		String owner = alias + "." + t.ownerRef.getUnqualifiedColName();
		String privacy = alias + "." + t.privacy.getUnqualifiedColName();
		List<String> branches = new ArrayList<>();
		List<Object> binds = new ArrayList<>();
		if (callerKey != null && scopes.contains(ListScope.MINE)) {
			branches.add(owner + " = ?");
			binds.add(toLong(callerKey));
		}
		if (callerKey != null && scopes.contains(ListScope.SHARED_WITH_ME)) {
			long c = toLong(callerKey);
			String member = "ap_grp." + grp.userRef.getUnqualifiedColName() + " = ?";
			binds.add(c);
			binds.add(c);
			if (isVCellSupport(caller)) {
				member = "(" + member + " OR " + supportAccountIs("ap_grp." + grp.userRef.getUnqualifiedColName()) + ")";
				binds.add(PropertyLoader.VCELL_SUPPORT_USERID);
			}
			branches.add("(" + owner + " <> ? AND " + privacy + " <> " + PUBLIC + " AND " + privacy + " <> " + PRIVATE
					+ " AND EXISTS (SELECT 1 FROM " + grp.getTableName() + " ap_grp WHERE ap_grp." + grp.groupid.getUnqualifiedColName()
					+ " = " + privacy + " AND " + member + "))");
		}
		if (scopes.contains(ListScope.PUBLIC)) {
			branches.add(privacy + " = " + PUBLIC);
		}
		if (branches.isEmpty()) {
			return new ListPredicate("1 = 0", Collections.emptyList());
		}
		return new ListPredicate("(" + String.join(" OR ", branches) + ")", binds);
	}

	/**
	 * Does {@code caller} hold the {@code vcellSupport} claim in the database's special users
	 * ({@code vc_specialusers})? Claims on the {@link User} object or in a token are never used. False for anonymous.
	 * Cached like {@link #isAdmin}. Grants only the read rule of Q-12: the {@code canRead…} methods (never
	 * {@link #canReadFieldData}) and {@link ListScope#SHARED_WITH_ME}; never {@link #isOwner}.
	 */
	public boolean isVCellSupport(User caller) throws DataAccessException {
		KeyValue callerKey = callerKey(caller);
		if (callerKey == null) {
			return false;
		}
		return decide(new Key(Kind.SUPPORT, callerKey, null));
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

	/**
	 * The claims {@code caller} holds in the database's special users ({@code vc_specialusers}): {@code admins},
	 * {@code powerUsers}, {@code publicationEditors}, {@code vcellSupport} (old values read as {@link #isAdmin} reads
	 * them). Claims on the {@link User} object or in a token are never used. Empty for anonymous; a claim value this
	 * software does not know is left out.
	 *
	 * <p><b>For display only</b> ({@code GET /api/v2/users/me}, docs/api-v2-identity-events-design.md ID-8): it never
	 * authorizes anything; {@link #isAdmin} stays the single admin check. It shares {@link #isAdmin}'s and
	 * {@link #isVCellSupport}'s cache entries (one per caller and claim, {@link #DEFAULT_TTL}), so the two always agree
	 * within the TTL; a cold cache costs one query for all four claims.
	 */
	public Set<SpecialUser.SPECIAL_CLAIM> rolesOf(User caller) throws DataAccessException {
		EnumSet<SpecialUser.SPECIAL_CLAIM> roles = EnumSet.noneOf(SpecialUser.SPECIAL_CLAIM.class);
		KeyValue callerKey = callerKey(caller);
		if (callerKey == null) {
			return roles;
		}
		// one query for every claim not cached, shared by the loaders of this call
		AtomicReference<Set<SpecialUser.SPECIAL_CLAIM>> held = new AtomicReference<>();
		for (SpecialUser.SPECIAL_CLAIM claim : SpecialUser.SPECIAL_CLAIM.values()) {
			Callable<Boolean> loader = () -> {
				if (held.get() == null) {
					held.set(queryClaims(callerKey));
				}
				return held.get().contains(claim);
			};
			if (decide(new Key(Kind.ofClaim(claim), callerKey, null), loader)) {
				roles.add(claim);
			}
		}
		return roles;
	}

	/**
	 * Forgets, in this process, the cached claims of {@code user} ({@link #isAdmin}, {@link #isVCellSupport},
	 * {@link #rolesOf}), so a change of their {@code vc_specialusers} rows shows here at once rather than within the
	 * TTL. Nothing in VCell changes those rows through this process today; tests that change them call it. A load of
	 * those claims already running when this is called is not covered (Guava's removal skips an entry still loading,
	 * and claims are not tracked by the access generation), so a writer that relies on this must also make no
	 * concurrent read, or add that tracking.
	 */
	public void rolesChanged(User user) {
		KeyValue key = callerKey(Objects.requireNonNull(user, "user"));
		decisions.asMap().keySet().removeIf(k -> k.kind().isClaim() && key.equals(k.caller()));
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

	/**
	 * A read decision of a non-admin caller: the ordinary rule first; only if it says no, and the database lists the
	 * caller as support staff, the same rule with versions shared with the support account counted as readable (Q-12).
	 * So an ordinary caller's decision, and its query, are unchanged, and a support-staff caller's ordinary {@code true}
	 * costs nothing extra.
	 */
	private boolean decideRead(Kind kind, User caller, KeyValue object) throws DataAccessException {
		KeyValue c = callerKey(caller);
		if (decide(new Key(kind, c, object))) {
			return true;
		}
		return c != null && kind.extendedForSupport() && isVCellSupport(caller) && decide(new Key(kind, c, object, true));
	}

	private boolean decide(Key key) throws DataAccessException {
		return decide(key, () -> query(key));
	}

	private boolean decide(Key key, Callable<Boolean> loader) throws DataAccessException {
		try {
			long generation = accessGeneration.get();
			boolean decision = decisions.get(key, loader);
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
				case ADMIN -> queryHasClaim(con, key.caller(), SpecialUser.SPECIAL_CLAIM.admins);
				case SUPPORT -> queryHasClaim(con, key.caller(), SpecialUser.SPECIAL_CLAIM.vcellSupport);
				case POWER_USER -> queryHasClaim(con, key.caller(), SpecialUser.SPECIAL_CLAIM.powerUsers);
				case PUBLICATION_EDITOR -> queryHasClaim(con, key.caller(), SpecialUser.SPECIAL_CLAIM.publicationEditors);
				case RESULTS -> key.support() ? queryCanReadResultsAsSupport(con, key.caller(), key.object())
						: queryCanReadResults(con, key.caller(), key.object());
				case SIMULATION -> key.support() ? queryCanReadSimulationAsSupport(con, key.caller(), key.object())
						: queryCanReadSimulation(con, key.caller(), key.object());
				case BIOMODEL -> key.support() ? existsAsSupport(con, BIOMODEL_READABLE_SUPPORT, 1, key.object(), key.caller())
						: queryCanReadDocument(con, key.caller(), key.object(), BIOMODEL_READABLE_ANONYMOUS, BIOMODEL_READABLE);
				case MATHMODEL -> key.support() ? existsAsSupport(con, MATHMODEL_READABLE_SUPPORT, 1, key.object(), key.caller())
						: queryCanReadDocument(con, key.caller(), key.object(), MATHMODEL_READABLE_ANONYMOUS, MATHMODEL_READABLE);
				case SIMULATION_EXISTS -> exists(con, SIMULATION_EXISTS, key.object());
				case BIOMODEL_EXISTS -> exists(con, BIOMODEL_EXISTS, key.object());
				case MATHMODEL_EXISTS -> exists(con, MATHMODEL_EXISTS, key.object());
				// a support-staff caller's: its own row first (one primary-key lookup), then the reach union
				case GEOMETRY -> key.support()
						? existsAsSupport(con, GEOMETRY_OWN_SUPPORT, 1, key.object(), key.caller())
						|| existsAsSupport(con, GEOMETRY_REACH_SUPPORT, GEOMETRY_REACH_BRANCHES, key.object(), key.caller())
						: queryCanReadInnerObject(con, key.caller(), key.object(),
						GEOMETRY_OWN_ANONYMOUS, GEOMETRY_OWN, GEOMETRY_REACH_ANONYMOUS, GEOMETRY_REACH, GEOMETRY_REACH_BRANCHES);
				case IMAGE -> key.support()
						? existsAsSupport(con, IMAGE_OWN_SUPPORT, 1, key.object(), key.caller())
						|| existsAsSupport(con, IMAGE_REACH_SUPPORT, IMAGE_REACH_BRANCHES, key.object(), key.caller())
						: queryCanReadInnerObject(con, key.caller(), key.object(),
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
	private static final UserTable userInfo = UserTable.table;

	private static final String PUBLIC = GroupAccess.GROUPACCESS_ALL.toString();
	private static final String PRIVATE = GroupAccess.GROUPACCESS_NONE.toString();

	/**
	 * Document {@code d} is readable by the caller bound as the next two parameters: owner, public, or a member of
	 * the group its privacy names. {@code privacy = GROUPACCESS_NONE} never matches the group branch: its
	 * {@code vc_group} row belongs to the void user, and private means owner only.
	 */
	private static String readableBy(String ownerCol, String privacyCol) {
		return readableBy(ownerCol, privacyCol, false);
	}

	/**
	 * As {@link #readableBy(String, String)}; with {@code support}, for a support-staff caller (Q-12), the group may
	 * include the caller <b>or</b> the support account, bound as a third parameter
	 * ({@link PropertyLoader#VCELL_SUPPORT_USERID}). The private group never matches either.
	 */
	private static String readableBy(String ownerCol, String privacyCol, boolean support) {
		String member = "g." + grp.userRef.getUnqualifiedColName() + " = ?";
		if (support) {
			member = "(" + member + " OR " + supportAccountIs("g." + grp.userRef.getUnqualifiedColName()) + ")";
		}
		return "(d." + ownerCol + " = ? OR d." + privacyCol + " = " + PUBLIC
				+ " OR (d." + privacyCol + " <> " + PRIVATE + " AND EXISTS (SELECT 1 FROM " + grp.getTableName() + " g"
				+ " WHERE g." + grp.groupid.getUnqualifiedColName() + " = d." + privacyCol
				+ " AND " + member + ")))";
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

	/** {@link #REACH} and {@link #DIRECT_REACH} for a support-staff caller (Q-12): each branch binds a third value. */
	static final String REACH_SUPPORT = reachQuery(readableBy(bm, true), readableBy(mm, true));
	static final String DIRECT_REACH_SUPPORT = directReachQuery(readableBy(bm, true), readableBy(mm, true));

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
	private static final String BIOMODEL_READABLE_SUPPORT =
			"SELECT 1 FROM " + bm.getTableName() + " d WHERE d." + bm.id.getUnqualifiedColName() + " = ? AND " + readableBy(bm, true);
	private static final String MATHMODEL_READABLE_SUPPORT =
			"SELECT 1 FROM " + mm.getTableName() + " d WHERE d." + mm.id.getUnqualifiedColName() + " = ? AND " + readableBy(mm, true);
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
		return readableBy(t, false);
	}

	private static String readableBy(VersionTable t, boolean support) {
		return readableBy(t.ownerRef.getUnqualifiedColName(), t.privacy.getUnqualifiedColName(), support);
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

	// for a support-staff caller (Q-12): versions shared with the support account count as readable, along the same links
	static final String GEOMETRY_OWN_SUPPORT = ownRowReadable(geom, readableBy(geom, true));
	static final String IMAGE_OWN_SUPPORT = ownRowReadable(img, readableBy(img, true));
	static final String GEOMETRY_REACH_SUPPORT = geometryReach(readableBy(bm, true), readableBy(mm, true));
	static final String IMAGE_REACH_SUPPORT = imageReach(readableBy(geom, true), readableBy(bm, true), readableBy(mm, true));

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

	// ---- ownership, support staff and lists (documents design §5.3, Q-12) ------------------------------------------

	/** The version table of a document type; anything else is refused. */
	private static VersionTable documentTable(VersionableType type) {
		Objects.requireNonNull(type, "type");
		if (type.equals(VersionableType.BioModelMetaData)) return bm;
		if (type.equals(VersionableType.MathModelMetaData)) return mm;
		if (type.equals(VersionableType.Geometry)) return geom;
		if (type.equals(VersionableType.VCImage)) return img;
		throw new IllegalArgumentException("not a document type: " + type);
	}

	/** Version {@code ?} of table {@code t} has owner {@code ?}: one primary-key lookup. */
	private static String owned(VersionTable t) {
		return "SELECT 1 FROM " + t.getTableName() + " WHERE " + t.id.getUnqualifiedColName() + " = ?"
				+ " AND " + t.ownerRef.getUnqualifiedColName() + " = ?";
	}

	static final java.util.Map<VersionTable, String> OWNED = java.util.Map.of(
			bm, owned(bm), mm, owned(mm), geom, owned(geom), img, owned(img));

	/**
	 * {@code userRefColumn} is the support account: the {@code vc_userinfo} row whose {@code userid} (unique) is the
	 * bound name, {@link PropertyLoader#VCELL_SUPPORT_USERID}. One bind.
	 */
	private static String supportAccountIs(String userRefColumn) {
		return userRefColumn + " IN (SELECT ap_sup." + userInfo.id.getUnqualifiedColName() + " FROM " + userInfo.getTableName()
				+ " ap_sup WHERE ap_sup." + userInfo.userid.getUnqualifiedColName() + " = ?)";
	}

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

	/** {@link #queryCanReadResults} for a support-staff caller (Q-12); never anonymous. */
	private static boolean queryCanReadResultsAsSupport(Connection con, KeyValue callerKey, KeyValue simKey) throws SQLException {
		return existsAsSupport(con, REACH_SUPPORT, 4, simKey, callerKey)
				|| exists(con, OWNER_OF_SIMULATION, toLong(simKey), toLong(callerKey));
	}

	/** {@link #queryCanReadSimulation} for a support-staff caller (Q-12); never anonymous. */
	private static boolean queryCanReadSimulationAsSupport(Connection con, KeyValue callerKey, KeyValue simKey) throws SQLException {
		return existsAsSupport(con, DIRECT_REACH_SUPPORT, 2, simKey, callerKey)
				|| exists(con, OWNER_OF_SIMULATION, toLong(simKey), toLong(callerKey));
	}

	/**
	 * Runs a support-staff statement (Q-12) of {@code branches} branches, each binding the object key, then the support
	 * readable clause's three values: the caller (owner), the caller (group member) and the support account's userid.
	 */
	private static boolean existsAsSupport(Connection con, String sql, int branches, KeyValue objectKey, KeyValue callerKey)
			throws SQLException {
		long o = toLong(objectKey);
		long c = toLong(Objects.requireNonNull(callerKey, "support staff are never anonymous"));
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			int i = 1;
			for (int b = 0; b < branches; b++) {
				ps.setLong(i++, o);
				ps.setLong(i++, c);
				ps.setLong(i++, c);
				ps.setString(i++, PropertyLoader.VCELL_SUPPORT_USERID);
			}
			ps.setMaxRows(1);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next();
			}
		}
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

	/** The claim query for one claim; called only for the claim kinds' cache entries. */
	private static boolean queryHasClaim(Connection con, KeyValue callerKey, SpecialUser.SPECIAL_CLAIM claim) throws SQLException {
		return queryClaims(con, callerKey).contains(claim);
	}

	/** Every claim the caller holds, in one query on its own connection; for {@link #rolesOf}'s cache loads. */
	private Set<SpecialUser.SPECIAL_CLAIM> queryClaims(KeyValue callerKey) throws DataAccessException {
		Object lock = new Object();
		Connection con = null;
		try {
			con = connectionFactory.getConnection(lock);
			return queryClaims(con, callerKey);
		} catch (SQLException e) {
			lg.error("reading the claims of user " + callerKey + " failed: " + e.getMessage(), e);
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

	/** The claims the caller holds; a claim value this software does not know is left out (it grants nothing). */
	private static Set<SpecialUser.SPECIAL_CLAIM> queryClaims(Connection con, KeyValue callerKey) throws SQLException {
		EnumSet<SpecialUser.SPECIAL_CLAIM> claims = EnumSet.noneOf(SpecialUser.SPECIAL_CLAIM.class);
		try (PreparedStatement ps = con.prepareStatement(SPECIAL_CLAIMS)) {
			bindKeys(ps, toLong(callerKey));
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					String value = rs.getString(1);
					try {
						if (value != null) {
							claims.add(SpecialUser.SPECIAL_CLAIM.fromDatabase(value));
						}
					} catch (IllegalArgumentException e) {
						// a claim this software does not know grants nothing
					}
				}
			}
		}
		return claims;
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
