package org.vcell.access;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.access.AccessPolicy.ListPredicate;
import org.vcell.access.AccessPolicy.ListScope;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AccessPolicy}'s document rules of docs/api-v2-documents-design.md §5.3 (build step 2) on Oracle and
 * PostgreSQL, for the four document types (BioModel, MathModel, geometry, image):
 * <ul>
 *   <li>{@link AccessPolicy#isOwner}: the owner only, from the row; never an admin or support staff;</li>
 *   <li>{@link AccessPolicy#listPredicate}: own access (own, public, shared through a group), per scope;</li>
 *   <li>Q-12: a caller with the {@code vcellSupport} claim in the database reads (never changes) versions whose group
 *       includes the support account, and, extended to reach (decided 2026-12-09), what an ordinary reader of such a
 *       version reaches: its simulations and their results, its geometries and their images. Never through a
 *       private-group row, a share with another user, or a claim on the {@link User} object; a revoked share stops
 *       reach at once ({@link AccessPolicy#accessChanged});</li>
 *   <li>with every scope, a list holds exactly the versions the single read allows by the version's own row.</li>
 * </ul>
 *
 * <p>Stand-in tables with only the columns the policy reads, under their real names, as {@link AccessPolicySqlTest}.
 * Fixture keys:
 * <pre>
 *   users   SUPPORT_ACCOUNT 4 (userid 'VCellSupport'), OWNER 101, MEMBER 102, OTHER 103,
 *           ADMIN 104 ('admins'), SUPPORT 105 ('vcellSupport'; support staff with a personal login)
 *   groups  0 public, 1 private (void user 0; plus a stray row for the support account in group 1),
 *           500 = {MEMBER}, 600 = {SUPPORT_ACCOUNT}, 700 = {MEMBER, SUPPORT_ACCOUNT}, 900 = {OWNER, MEMBER}
 *   versions, per type at base B (BioModel 2000, MathModel 3000, geometry 6000, image 7000):
 *     B+1  OWNER private          B+6  OTHER private
 *     B+2  OWNER public           B+7  OTHER public
 *     B+3  OWNER group 500        B+8  SUPPORT private (support staff's own)
 *     B+4  OWNER group 600        B+9  OTHER group 600
 *     B+5  OWNER group 700        B+10 OWNER group 900 (a group that includes the owner)
 *   reach   geometry 6011 (OWNER, private) is used by an application of BioModel 2005 (group 700);
 *           image 7011 (OWNER, private) is used by geometry 6004 (group 600);
 *           every object below is OWNER's and private itself, reached only through the document named:
 *           BioModel 2004 (group 600): application → geometry 6012 → image 7012; simulation 9001; simulation 9004, a
 *             child of 9003 (same owner; 9003 itself is linked by no document)
 *           MathModel 3004 (group 600): math → geometry 6013 → image 7013; simulation 9011
 *           BioModel 2001 (private, with the support account's stray group-1 row): geometry 6014; simulation 9021
 *           BioModel 2003 (group 500, MEMBER only): geometry 6015; simulation 9031
 * </pre>
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@link AccessPolicySqlTest}.
 * Negative controls (the rows failing against a deliberately loosened policy) are recorded in the PRs that added this
 * test (#2503) and extended Q-12 to reach.
 */
@Tag("Oracle_IT")
public class DocumentAccessSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	static final User SUPPORT_ACCOUNT = user("VCellSupport", 4);
	static final User OWNER = user("owner", 101);
	static final User MEMBER = user("member", 102);
	static final User OTHER = user("other", 103);
	static final User ADMIN = user("admin", 104);
	static final User SUPPORT = user("support", 105);
	static final User ANONYMOUS = null;
	/** OTHER, presenting claims on the object that the database does not hold: they are ignored. */
	static final User OTHER_CLAIMING = new SpecialUser("other", new KeyValue("103"),
			new SpecialUser.SPECIAL_CLAIM[]{SpecialUser.SPECIAL_CLAIM.vcellSupport, SpecialUser.SPECIAL_CLAIM.admins});

	/** The four document types, with their table and key base. */
	enum Type {
		BIOMODEL(VersionableType.BioModelMetaData, "vc_biomodel", 2000),
		MATHMODEL(VersionableType.MathModelMetaData, "vc_mathmodel", 3000),
		GEOMETRY(VersionableType.Geometry, "vc_geometry", 6000),
		IMAGE(VersionableType.VCImage, "vc_image", 7000);

		final VersionableType versionableType;
		final String table;
		final int base;

		Type(VersionableType versionableType, String table, int base) {
			this.versionableType = versionableType;
			this.table = table;
			this.base = base;
		}
	}

	/** The fixture versions of every type, by offset from the type's base. */
	static final int[] OFFSETS = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10};

	/** The offsets each caller can read by the version's own row (Q-12 included); an admin reads every one. */
	static Set<Integer> ownAccess(User caller) {
		if (caller == OWNER) return Set.of(1, 2, 3, 4, 5, 7, 10);
		if (caller == MEMBER) return Set.of(2, 3, 5, 7, 10);
		if (caller == OTHER || caller == OTHER_CLAIMING) return Set.of(2, 6, 7, 9);
		if (caller == ADMIN) return Set.of(2, 7);                  // its list: a user's own access, owning nothing
		if (caller == SUPPORT) return Set.of(2, 4, 5, 7, 8, 9);    // own, public, and the support account's groups
		if (caller == SUPPORT_ACCOUNT) return Set.of(2, 4, 5, 7, 9); // a member of 600 and 700; never group 1
		if (caller == ANONYMOUS) return Set.of(2, 7);
		throw new IllegalArgumentException(String.valueOf(caller));
	}

	static final User[] CALLERS = {OWNER, MEMBER, OTHER, OTHER_CLAIMING, ADMIN, SUPPORT, SUPPORT_ACCOUNT, ANONYMOUS};

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("accessPolicyTest.only"))) {
			oracle = new GenericContainer<>(ORACLE_IMAGE)
					.withExposedPorts(1521)
					.withEnv("ORACLE_PASSWORD", PASSWORD)
					.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
							.withStartupTimeout(Duration.ofMinutes(10)));
			oracle.start();
		}
		postgres = new PostgreSQLContainer<>(POSTGRES_IMAGE)
				.withUsername("vcell").withPassword(PASSWORD).withDatabaseName("vcelltest");
		postgres.start();
	}

	@AfterAll
	public static void stopDatabases() {
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (accessPolicyTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		checkAll(new AccessPolicySqlTest.TestConnections(url, "system", PASSWORD, DatabaseSyntax.ORACLE));
	}

	@Test
	public void postgres() throws Exception {
		checkAll(new AccessPolicySqlTest.TestConnections(postgres.getJdbcUrl(), "vcell", PASSWORD, DatabaseSyntax.POSTGRES));
	}

	@Test
	public void refusals() {
		AccessPolicy p = new AccessPolicy(new AccessPolicySqlTest.TestConnections("jdbc:none", "x", "x", DatabaseSyntax.POSTGRES));
		assertThrows(IllegalArgumentException.class, () -> p.canReadVersion(OWNER, VersionableType.Simulation, new KeyValue("1")),
				"a simulation is not a document type");
		assertThrows(IllegalArgumentException.class, () -> p.isOwner(OWNER, VersionableType.Simulation, new KeyValue("1")),
				"a simulation is not a document type");
		assertThrows(IllegalArgumentException.class, () -> p.listPredicate(OWNER, VersionableType.MathDescription, "d", EnumSet.allOf(ListScope.class)),
				"a math description is not a document type");
		for (String alias : new String[]{"d; DROP TABLE vc_biomodel", "D", "1d", "", "d.x", "d d", "ap_grp", "ap_sup"}) {
			assertThrows(IllegalArgumentException.class, () -> p.listPredicate(ANONYMOUS, VersionableType.BioModelMetaData, alias, EnumSet.allOf(ListScope.class)),
					"alias '" + alias + "'");
		}
		assertThrows(IllegalArgumentException.class, () -> p.listPredicate(ANONYMOUS, VersionableType.BioModelMetaData, null, EnumSet.allOf(ListScope.class)));
	}

	private static void checkAll(AccessPolicySqlTest.TestConnections db) throws Exception {
		try (Connection con = db.open()) {
			createTables(con, db.syntax);
			insertFixtures(con);
		}
		List<String> failures = new ArrayList<>();
		AccessPolicy policy = new AccessPolicy(db);
		checkClaims(policy, failures);
		for (Type type : Type.values()) {
			checkReads(policy, type, failures);
			checkOwner(policy, type, failures);
			checkListsEqualOwnAccess(db, policy, type, failures);
			checkScopes(db, policy, type, failures);
		}
		checkSupportReach(policy, failures);
		assertTrue(failures.isEmpty(), db.syntax + ": " + failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));
		accessChangedForgetsSupportDecisions(db);
		revokingTheShareEndsSupportReach(db);
	}

	/**
	 * Revoking the share from the support account ends support staff's reach at once once {@link AccessPolicy#accessChanged}
	 * runs for the document, with a frozen clock (the TTL never passes): the simulations, results, geometry and image
	 * reached through BioModel 2004, and a support decision cached before the change is not kept.
	 */
	private static void revokingTheShareEndsSupportReach(AccessPolicySqlTest.TestConnections db) throws Exception {
		AccessPolicy policy = new AccessPolicy(db, Duration.ofSeconds(60), 1000, new com.google.common.base.Ticker() {
			@Override public long read() { return 0; }
		});
		String label = db.syntax + " revoke: ";
		KeyValue bm = key(2004);
		assertTrue(policy.canReadResults(SUPPORT, key(9001)), label + "results while shared");
		assertTrue(policy.canReadResults(SUPPORT, key(9003)), label + "parent's results while shared");
		assertTrue(policy.canReadSimulation(SUPPORT, key(9001)), label + "simulation while shared");
		assertTrue(policy.canReadGeometry(SUPPORT, key(6012)), label + "geometry while shared");
		assertTrue(policy.canReadImage(SUPPORT, key(7012)), label + "image while shared");
		assertTrue(policy.canReadBioModel(SUPPORT, bm), label + "BioModel while shared");
		try {
			try (Connection con = db.open(); Statement s = con.createStatement()) {
				s.executeUpdate("UPDATE vc_biomodel SET privacy = 1 WHERE id = 2004");
			}
			assertTrue(policy.canReadResults(SUPPORT, key(9001)), label + "cached until the change is announced");
			policy.accessChanged(bm);
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadResults(SUPPORT, key(9001)), label + "results forgotten");
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadResults(SUPPORT, key(9003)), label + "parent's results forgotten");
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadSimulation(SUPPORT, key(9001)), label + "simulation forgotten");
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadGeometry(SUPPORT, key(6012)), label + "geometry forgotten");
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadImage(SUPPORT, key(7012)), label + "image forgotten");
			org.junit.jupiter.api.Assertions.assertFalse(policy.canReadBioModel(SUPPORT, bm), label + "BioModel forgotten");
			assertTrue(policy.canReadResults(OWNER, key(9001)), label + "the owner still reads its results");
		} finally {
			try (Connection con = db.open(); Statement s = con.createStatement()) {
				s.executeUpdate("UPDATE vc_biomodel SET privacy = 600 WHERE id = 2004");
			}
			policy.accessChanged(bm);
		}
	}

	/**
	 * A support-staff decision is forgotten by {@link AccessPolicy#accessChanged} like any other: with a frozen clock
	 * (the TTL never passes), unsharing a version from the support account takes effect at once, for each type.
	 */
	private static void accessChangedForgetsSupportDecisions(AccessPolicySqlTest.TestConnections db) throws Exception {
		AccessPolicy policy = new AccessPolicy(db, Duration.ofSeconds(60), 1000, new com.google.common.base.Ticker() {
			@Override public long read() { return 0; }
		});
		for (Type type : Type.values()) {
			KeyValue shared = key(type.base + 4);   // group 600 = {SUPPORT_ACCOUNT}
			String label = db.syntax + " " + type + ": ";
			assertTrue(policy.canReadVersion(SUPPORT, type.versionableType, shared), label + "readable while shared with support");
			try (Connection con = db.open(); Statement s = con.createStatement()) {
				s.executeUpdate("UPDATE " + type.table + " SET privacy = 1 WHERE id = " + shared);
			}
			assertTrue(policy.canReadVersion(SUPPORT, type.versionableType, shared), label + "cached until the change is announced");
			policy.accessChanged(shared);
			try {
				org.junit.jupiter.api.Assertions.assertFalse(policy.canReadVersion(SUPPORT, type.versionableType, shared),
						label + "forgotten once accessChanged runs");
			} finally {
				try (Connection con = db.open(); Statement s = con.createStatement()) {
					s.executeUpdate("UPDATE " + type.table + " SET privacy = 600 WHERE id = " + shared);
				}
				policy.accessChanged(shared);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------------
	// checks
	// ------------------------------------------------------------------------------------------------------

	private static void checkClaims(AccessPolicy p, List<String> f) throws DataAccessException {
		check(f, "isVCellSupport: vcellSupport claim", p.isVCellSupport(SUPPORT), true);
		check(f, "isVCellSupport: the support account itself holds no claim", p.isVCellSupport(SUPPORT_ACCOUNT), false);
		check(f, "isVCellSupport: admin", p.isVCellSupport(ADMIN), false);
		check(f, "isVCellSupport: other claims", p.isVCellSupport(OTHER), false);
		check(f, "isVCellSupport: claims on the User object are ignored", p.isVCellSupport(OTHER_CLAIMING), false);
		check(f, "isVCellSupport: anonymous", p.isVCellSupport(ANONYMOUS), false);
		check(f, "isAdmin: support staff are not admins", p.isAdmin(SUPPORT), false);
	}

	/** canRead{BioModel,MathModel,Geometry,Image} for every caller and every fixture version. */
	private static void checkReads(AccessPolicy p, Type type, List<String> f) throws DataAccessException {
		for (User caller : CALLERS) {
			for (int offset : OFFSETS) {
				boolean expected = caller == ADMIN || ownAccess(caller).contains(offset);
				check(f, type + " read: " + name(caller) + ", version +" + offset, canRead(p, type, caller, type.base + offset), expected);
			}
		}
		// Q-12 extended to reach (2026-12-09): the reach-granting reads include it, so they equal canReadVersion for
		// every caller, support staff's +4, +5 and +9 included
		for (User caller : CALLERS) {
			for (int offset : OFFSETS) {
				check(f, type + " reach-granting read equals canReadVersion: " + name(caller) + ", version +" + offset,
						canReadGrantingReach(p, type, caller, type.base + offset), canRead(p, type, caller, type.base + offset));
			}
		}
		check(f, type + " read: admin, version that does not exist", canRead(p, type, ADMIN, type.base + 99), false);
		check(f, type + " read: support, version that does not exist", canRead(p, type, SUPPORT, type.base + 99), false);
	}

	/** isOwner: the row's owner only. */
	private static void checkOwner(AccessPolicy p, Type type, List<String> f) throws DataAccessException {
		owner(p, f, type, "owner, own private version", OWNER, 1, true);
		owner(p, f, type, "owner, own version shared with support", OWNER, 4, true);
		owner(p, f, type, "owner, own public version", OWNER, 2, true);
		owner(p, f, type, "owner, another user's public version", OWNER, 7, false);
		owner(p, f, type, "group member, version shared with the group", MEMBER, 3, false);
		owner(p, f, type, "group member, version shared with a group that includes the owner", MEMBER, 10, false);
		owner(p, f, type, "admin, another user's version", ADMIN, 1, false);
		owner(p, f, type, "support staff, version shared with support only", SUPPORT, 4, false);
		owner(p, f, type, "support staff, version shared with support and a member", SUPPORT, 5, false);
		owner(p, f, type, "support staff, own version", SUPPORT, 8, true);
		owner(p, f, type, "support account, version shared with it", SUPPORT_ACCOUNT, 4, false);
		owner(p, f, type, "claims on the User object", OTHER_CLAIMING, 1, false);
		owner(p, f, type, "anonymous, public version", ANONYMOUS, 2, false);
		owner(p, f, type, "owner, version that does not exist", OWNER, 99, false);
		// another type's key: the owner of BioModel 2001 owns no MathModel 2001 (and so on)
		Type next = Type.values()[(type.ordinal() + 1) % Type.values().length];
		check(f, type + " isOwner: " + next + "'s key is not a " + type,
				p.isOwner(OWNER, type.versionableType, new KeyValue(Integer.toString(next.base + 1))), false);
	}

	/** With every scope, the list holds exactly the versions the caller can read by the version's own row. */
	private static void checkListsEqualOwnAccess(AccessPolicySqlTest.TestConnections db, AccessPolicy p, Type type, List<String> f) throws Exception {
		for (User caller : CALLERS) {
			Set<Integer> listed = list(db, p, type, caller, EnumSet.allOf(ListScope.class));
			check(f, type + " list, every scope: " + name(caller), listed, ownAccess(caller));
			if (caller != ADMIN) {
				Set<Integer> readable = new TreeSet<>();
				for (int offset : OFFSETS) {
					if (canRead(p, type, caller, type.base + offset)) readable.add(offset);
				}
				check(f, type + " list equals the single read: " + name(caller), listed, readable);
			}
		}
	}

	private static void checkScopes(AccessPolicySqlTest.TestConnections db, AccessPolicy p, Type type, List<String> f) throws Exception {
		EnumSet<ListScope> mine = EnumSet.of(ListScope.MINE);
		EnumSet<ListScope> shared = EnumSet.of(ListScope.SHARED_WITH_ME);
		EnumSet<ListScope> pub = EnumSet.of(ListScope.PUBLIC);
		scope(db, p, f, type, OWNER, mine, Set.of(1, 2, 3, 4, 5, 10));
		scope(db, p, f, type, OWNER, shared, Set.of());               // not its own version in group 900
		scope(db, p, f, type, OWNER, pub, Set.of(2, 7));
		scope(db, p, f, type, OWNER, EnumSet.of(ListScope.MINE, ListScope.PUBLIC), Set.of(1, 2, 3, 4, 5, 7, 10));
		scope(db, p, f, type, OWNER, EnumSet.noneOf(ListScope.class), Set.of());
		scope(db, p, f, type, MEMBER, mine, Set.of());
		scope(db, p, f, type, MEMBER, shared, Set.of(3, 5, 10));
		scope(db, p, f, type, OTHER, shared, Set.of());
		scope(db, p, f, type, OTHER_CLAIMING, shared, Set.of());
		scope(db, p, f, type, SUPPORT, mine, Set.of(8));
		scope(db, p, f, type, SUPPORT, shared, Set.of(4, 5, 9));
		scope(db, p, f, type, SUPPORT, pub, Set.of(2, 7));
		scope(db, p, f, type, SUPPORT_ACCOUNT, shared, Set.of(4, 5, 9));
		scope(db, p, f, type, ADMIN, mine, Set.of());
		scope(db, p, f, type, ADMIN, shared, Set.of());
		scope(db, p, f, type, ANONYMOUS, EnumSet.of(ListScope.MINE, ListScope.SHARED_WITH_ME), Set.of());
		scope(db, p, f, type, ANONYMOUS, pub, Set.of(2, 7));
	}

	/** A reach target: what is read, and the key. */
	enum Target { RESULTS, SIMULATION, GEOMETRY, IMAGE }

	/** One reach row: the target, the key, why, and every caller who may read it (an admin always may). */
	record Reach(Target target, int key, String why, Set<User> readers) { }

	/**
	 * Q-12 extended to reach (decided 2026-12-09): through a BioModel or MathModel version shared with the support
	 * account, support staff read what any reader of that version reaches. Each target has its controls in the same
	 * row: the support account (a group member), the owner, another user, a forged claim on the {@link User} object.
	 * The private group (a stray row for the support account in group 1) and a share with another user grant support
	 * staff nothing; a child's link does not make its parent's definition readable.
	 */
	static final List<Reach> REACH = List.of(
			new Reach(Target.RESULTS, 9001, "linked by BioModel 2004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.SIMULATION, 9001, "linked by BioModel 2004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.RESULTS, 9003, "parent of 9004, linked by BioModel 2004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.SIMULATION, 9003, "parent of 9004: a child's link gives no definition", Set.of(OWNER)),
			new Reach(Target.RESULTS, 9011, "linked by MathModel 3004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.SIMULATION, 9011, "linked by MathModel 3004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.RESULTS, 9021, "linked by private BioModel 2001 (group 1)", Set.of(OWNER)),
			new Reach(Target.SIMULATION, 9021, "linked by private BioModel 2001 (group 1)", Set.of(OWNER)),
			new Reach(Target.RESULTS, 9031, "linked by BioModel 2003 (another user's share)", Set.of(OWNER, MEMBER)),
			new Reach(Target.SIMULATION, 9031, "linked by BioModel 2003 (another user's share)", Set.of(OWNER, MEMBER)),
			new Reach(Target.GEOMETRY, 6011, "in BioModel 2005 (group 700)", Set.of(OWNER, MEMBER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.GEOMETRY, 6012, "in BioModel 2004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.IMAGE, 7012, "of geometry 6012 in BioModel 2004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.GEOMETRY, 6013, "in MathModel 3004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.IMAGE, 7013, "of geometry 6013 in MathModel 3004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.IMAGE, 7011, "of geometry 6004 (support)", Set.of(OWNER, SUPPORT, SUPPORT_ACCOUNT)),
			new Reach(Target.GEOMETRY, 6014, "in private BioModel 2001 (group 1)", Set.of(OWNER)),
			new Reach(Target.GEOMETRY, 6015, "in BioModel 2003 (another user's share)", Set.of(OWNER, MEMBER)));

	private static void checkSupportReach(AccessPolicy p, List<String> f) throws DataAccessException {
		for (Reach r : REACH) {
			for (User caller : CALLERS) {
				boolean expected = caller == ADMIN || (caller != null && r.readers().contains(caller));   // Set.of refuses null
				check(f, r.target() + " " + r.key() + " " + r.why() + ": " + name(caller), reach(p, r.target(), caller, r.key()), expected);
			}
			// canReadVersion of a reached geometry or image is the reach-granting read: one rule for both
			if (r.target() == Target.GEOMETRY || r.target() == Target.IMAGE) {
				VersionableType t = r.target() == Target.GEOMETRY ? VersionableType.Geometry : VersionableType.VCImage;
				check(f, r.target() + " " + r.key() + " by canReadVersion: support staff",
						p.canReadVersion(SUPPORT, t, key(r.key())), r.readers().contains(SUPPORT));
				// reach grants read only: support staff own nothing they reach
				check(f, r.target() + " " + r.key() + " isOwner: support staff", p.isOwner(SUPPORT, t, key(r.key())), false);
			}
		}
		// the documents reached through: read, never owned
		for (int doc : new int[]{2004, 3004}) {
			VersionableType t = doc < 3000 ? VersionableType.BioModelMetaData : VersionableType.MathModelMetaData;
			check(f, "document " + doc + " read: support staff", p.canReadVersion(SUPPORT, t, key(doc)), true);
			check(f, "document " + doc + " isOwner: support staff", p.isOwner(SUPPORT, t, key(doc)), false);
			check(f, "document " + doc + " isOwner: support account", p.isOwner(SUPPORT_ACCOUNT, t, key(doc)), false);
		}
		// reads never make support staff an admin (stop, admin reads)
		check(f, "isAdmin: support staff, still not an admin after reads", p.isAdmin(SUPPORT), false);
	}

	private static boolean reach(AccessPolicy p, Target target, User caller, int key) throws DataAccessException {
		KeyValue k = key(key);
		return switch (target) {
			case RESULTS -> p.canReadResults(caller, k);
			case SIMULATION -> p.canReadSimulation(caller, k);
			case GEOMETRY -> p.canReadGeometry(caller, k);
			case IMAGE -> p.canReadImage(caller, k);
		};
	}

	// ------------------------------------------------------------------------------------------------------
	// helpers
	// ------------------------------------------------------------------------------------------------------

	/** {@link AccessPolicy#canReadVersion}: the single read of the documents area, Q-12 included. */
	private static boolean canRead(AccessPolicy p, Type type, User caller, int key) throws DataAccessException {
		return p.canReadVersion(caller, type.versionableType, key(key));
	}

	/** The reach-granting reads ({@code canReadBioModel} and the others), which include Q-12 since 2026-12-09. */
	private static boolean canReadGrantingReach(AccessPolicy p, Type type, User caller, int key) throws DataAccessException {
		KeyValue k = key(key);
		return switch (type) {
			case BIOMODEL -> p.canReadBioModel(caller, k);
			case MATHMODEL -> p.canReadMathModel(caller, k);
			case GEOMETRY -> p.canReadGeometry(caller, k);
			case IMAGE -> p.canReadImage(caller, k);
		};
	}

	private static void owner(AccessPolicy p, List<String> f, Type type, String row, User caller, int offset, boolean expected) throws DataAccessException {
		check(f, type + " isOwner: " + row, p.isOwner(caller, type.versionableType, key(type.base + offset)), expected);
	}

	private static void scope(AccessPolicySqlTest.TestConnections db, AccessPolicy p, List<String> f, Type type, User caller,
							  Set<ListScope> scopes, Set<Integer> expected) throws Exception {
		check(f, type + " list " + scopes + ": " + name(caller), list(db, p, type, caller, scopes), expected);
	}

	/**
	 * The fixture offsets the list predicate selects, run as a list would run it: the predicate inside a larger
	 * statement, after one bind of the caller's own and before another ({@code id > ?}, {@code id < ?}).
	 */
	static Set<Integer> list(AccessPolicySqlTest.TestConnections db, AccessPolicy p, Type type, User caller, Set<ListScope> scopes) throws Exception {
		ListPredicate predicate = p.listPredicate(caller, type.versionableType, "d", scopes);
		String sql = "SELECT d.id FROM " + type.table + " d WHERE d.id > ? AND " + predicate.sql() + " AND d.id < ? ORDER BY d.id";
		Set<Integer> offsets = new TreeSet<>();
		try (Connection con = db.open(); PreparedStatement ps = con.prepareStatement(sql)) {
			ps.setLong(1, type.base);
			int next = predicate.bind(ps, 2);
			ps.setLong(next, type.base + 11L);   // the reach fixtures (+11) are not list rows here
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) offsets.add(rs.getInt(1) - type.base);
			}
		}
		return offsets;
	}

	private static void check(List<String> f, String row, Object actual, Object expected) {
		if (actual instanceof Set<?> a && expected instanceof Set<?> e) {   // printed in order
			actual = new TreeSet<>(a);
			expected = new TreeSet<>(e);
		}
		if (!actual.equals(expected)) {
			f.add(row + ": expected " + expected + ", got " + actual);
		}
	}

	private static String name(User caller) {
		if (caller == null) return "anonymous";
		return caller == OTHER_CLAIMING ? "other (claims on the object)" : caller.getName();
	}

	private static KeyValue key(int key) {
		return new KeyValue(Integer.toString(key));
	}

	private static User user(String name, int key) {
		return new User(name, new KeyValue(Integer.toString(key)));
	}

	// ------------------------------------------------------------------------------------------------------
	// fixtures
	// ------------------------------------------------------------------------------------------------------

	private static void createTables(Connection con, DatabaseSyntax syntax) throws SQLException {
		// as init.sql: bigint keys on PostgreSQL, NUMBER on Oracle
		String n = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "BIGINT";
		String v = syntax == DatabaseSyntax.ORACLE ? "VARCHAR2(255)" : "VARCHAR(255)";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + n + " PRIMARY KEY, userid " + v + " UNIQUE NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_group (id " + n + " PRIMARY KEY, groupid " + n + " NOT NULL, userRef " + n + " NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate("CREATE TABLE vc_specialusers (id " + n + " PRIMARY KEY, special " + v + " NOT NULL, userRef " + n + " NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate("CREATE TABLE vc_image (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_geometry (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, imageRef " + n + " REFERENCES vc_image(id))");
			stmt.executeUpdate("CREATE TABLE vc_math (id " + n + " PRIMARY KEY, geometryRef " + n + " NOT NULL REFERENCES vc_geometry(id))");
			stmt.executeUpdate("CREATE TABLE vc_simcontext (id " + n + " PRIMARY KEY, geometryRef " + n + " NOT NULL REFERENCES vc_geometry(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_mathmodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, mathRef " + n + " REFERENCES vc_math(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsimcontext (id " + n + " PRIMARY KEY, biomodelRef " + n + " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE, simContextRef " + n + " NOT NULL REFERENCES vc_simcontext(id))");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, parentSimRef " + n + " REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (id " + n + " PRIMARY KEY, biomodelRef " + n + " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelsim (id " + n + " PRIMARY KEY, mathmodelRef " + n + " NOT NULL REFERENCES vc_mathmodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			// as SQLCreateAllTables creates them
			stmt.executeUpdate("CREATE INDEX grp_grpid ON vc_group(groupid)");
			stmt.executeUpdate("CREATE INDEX geom_imageref ON vc_geometry(imageRef)");
			stmt.executeUpdate("CREATE INDEX mathdesc_geomref ON vc_math(geometryRef)");
			stmt.executeUpdate("CREATE INDEX vc_bmsimcont_simcontextref ON vc_biomodelsimcontext(simContextRef)");
			stmt.executeUpdate("CREATE INDEX vc_simcontext_geometryref ON vc_simcontext(geometryRef)");
			stmt.executeUpdate("CREATE INDEX vc_mathmodel_mathref ON vc_mathmodel(mathRef)");
		}
	}

	private static void insertFixtures(Connection con) throws SQLException {
		try (Statement s = con.createStatement()) {
			s.executeUpdate("INSERT INTO vc_userinfo VALUES (0, 'void')");
			for (User u : new User[]{SUPPORT_ACCOUNT, OWNER, MEMBER, OTHER, ADMIN, SUPPORT}) {
				s.executeUpdate("INSERT INTO vc_userinfo VALUES (" + u.getID() + ", '" + u.getName() + "')");
			}
			s.executeUpdate("INSERT INTO vc_group VALUES (50, 0, 0)");     // public group, void user
			s.executeUpdate("INSERT INTO vc_group VALUES (51, 1, 0)");     // private group, void user
			s.executeUpdate("INSERT INTO vc_group VALUES (52, 1, 4)");     // a stray row for the support account in group 1
			s.executeUpdate("INSERT INTO vc_group VALUES (53, 500, 102)"); // 500 = {MEMBER}
			s.executeUpdate("INSERT INTO vc_group VALUES (54, 600, 4)");   // 600 = {SUPPORT_ACCOUNT}
			s.executeUpdate("INSERT INTO vc_group VALUES (55, 700, 102)"); // 700 = {MEMBER, SUPPORT_ACCOUNT}
			s.executeUpdate("INSERT INTO vc_group VALUES (56, 700, 4)");
			s.executeUpdate("INSERT INTO vc_group VALUES (57, 900, 101)"); // 900 = {OWNER, MEMBER}
			s.executeUpdate("INSERT INTO vc_group VALUES (58, 900, 102)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (60, 'admins', 104)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (61, 'vcellSupport', 105)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (62, 'publicationEditors', 103)");

			// images first (geometries refer to them), then geometries, then the documents
			for (Type type : new Type[]{Type.IMAGE, Type.GEOMETRY, Type.BIOMODEL, Type.MATHMODEL}) {
				int b = type.base;
				version(s, type, b + 1, 101, 1);
				version(s, type, b + 2, 101, 0);
				version(s, type, b + 3, 101, 500);
				version(s, type, b + 4, 101, 600);
				version(s, type, b + 5, 101, 700);
				version(s, type, b + 6, 103, 1);
				version(s, type, b + 7, 103, 0);
				version(s, type, b + 8, 105, 1);
				version(s, type, b + 9, 103, 600);
				version(s, type, b + 10, 101, 900);
				if (type == Type.IMAGE) {
					version(s, type, 7011, 101, 1);   // used by geometry 6004 below
				}
				if (type == Type.GEOMETRY) {
					s.executeUpdate("UPDATE vc_geometry SET imageRef = 7011 WHERE id = 6004");
					version(s, type, 6011, 101, 1);   // used by an application of BioModel 2005 below
				}
			}
			s.executeUpdate("INSERT INTO vc_simcontext VALUES (8001, 6011)");
			s.executeUpdate("INSERT INTO vc_biomodelsimcontext VALUES (8501, 2005, 8001)");

			// reach through support-shared, private and other-shared documents (all OWNER's, private themselves)
			version(s, Type.IMAGE, 7012, 101, 1);
			version(s, Type.IMAGE, 7013, 101, 1);
			version(s, Type.GEOMETRY, 6012, 101, 1);
			version(s, Type.GEOMETRY, 6013, 101, 1);
			version(s, Type.GEOMETRY, 6014, 101, 1);
			version(s, Type.GEOMETRY, 6015, 101, 1);
			s.executeUpdate("UPDATE vc_geometry SET imageRef = 7012 WHERE id = 6012");
			s.executeUpdate("UPDATE vc_geometry SET imageRef = 7013 WHERE id = 6013");
			s.executeUpdate("INSERT INTO vc_simcontext VALUES (8002, 6012)");
			s.executeUpdate("INSERT INTO vc_biomodelsimcontext VALUES (8502, 2004, 8002)");
			s.executeUpdate("INSERT INTO vc_math VALUES (8101, 6013)");
			s.executeUpdate("UPDATE vc_mathmodel SET mathRef = 8101 WHERE id = 3004");
			s.executeUpdate("INSERT INTO vc_simcontext VALUES (8004, 6014)");
			s.executeUpdate("INSERT INTO vc_biomodelsimcontext VALUES (8504, 2001, 8004)");
			s.executeUpdate("INSERT INTO vc_simcontext VALUES (8005, 6015)");
			s.executeUpdate("INSERT INTO vc_biomodelsimcontext VALUES (8505, 2003, 8005)");
			// simulations: (id, owner, privacy, parent); privacy is never used
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9001, 101, 1, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9003, 101, 1, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9004, 101, 1, 9003)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9011, 101, 1, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9021, 101, 1, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (9031, 101, 1, NULL)");
			s.executeUpdate("INSERT INTO vc_biomodelsim VALUES (8601, 2004, 9001)");
			s.executeUpdate("INSERT INTO vc_biomodelsim VALUES (8602, 2004, 9004)");
			s.executeUpdate("INSERT INTO vc_mathmodelsim VALUES (8611, 3004, 9011)");
			s.executeUpdate("INSERT INTO vc_biomodelsim VALUES (8621, 2001, 9021)");
			s.executeUpdate("INSERT INTO vc_biomodelsim VALUES (8631, 2003, 9031)");
		}
	}

	private static void version(Statement s, Type type, int id, int owner, int privacy) throws SQLException {
		s.executeUpdate("INSERT INTO " + type.table + " (id, ownerRef, privacy) VALUES (" + id + ", " + owner + ", " + privacy + ")");
	}
}
