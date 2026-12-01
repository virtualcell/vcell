package org.vcell.access;

import com.google.common.base.Ticker;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.sql.Connection;
import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AccessPolicy} on Oracle and PostgreSQL: the access matrix of docs/api-style-guide.md §10.3/§10.4 with
 * dataset-metadata Q-1 answer A (DM-3), the document checks, admin from the database, and the cache.
 *
 * <p>The tables are stand-ins with only the columns the policy reads, under their real names, plus the three
 * indexes {@code SQLCreateAllTables} creates for it. Fixture keys:
 * <pre>
 *   users   OWNER 101, MEMBER 102 (in group 500), OTHER 103 (publicationEditors + an unknown claim),
 *           ADMIN 104 ('admins'), LEGACY_ADMIN 105 ('special0', the old admin value), STRAY 106 (in vc_group 1)
 *   group   500 = {MEMBER}; 0 and 1 belong to the void user, as in production
 * </pre>
 * Documents are owned by OWNER unless noted; privacy 1 = private, 0 = public, 500 = shared with group 500.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like SimRunRequestSqlTest.
 * Negative controls (each row failing against a deliberately broken policy) are recorded in the PR that added
 * this test.
 */
@Tag("Oracle_IT")
public class AccessPolicySqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	static final User OWNER = user("owner", 101);
	static final User MEMBER = user("member", 102);
	static final User OTHER = user("other", 103);
	static final User ADMIN = user("admin", 104);
	static final User LEGACY_ADMIN = user("legacyAdmin", 105);
	static final User STRAY = user("stray", 106);
	static final User ANONYMOUS = null;

	// simulations
	static final int S_PRIVATE = 1001;          // linked by OWNER's private BioModel 2001
	static final int S_SHARED = 1002;           // linked by BioModel 2002, shared with group 500
	static final int S_BOTH_VERSIONS = 1003;    // linked by public v1 (2003) and private v2 (2004)
	static final int S_V2_ONLY = 1004;          // linked by private v2 (2004) only
	static final int S_UNLINKED = 1005;         // owned by OWNER, linked by no document
	static final int S_PARENT = 1006;           // linked by private 2005 only; its child 1007 by public 2006 (DM-3)
	static final int S_CHILD = 1007;            // parentSimRef = 1006
	static final int S_PARENT_HIDDEN = 1008;    // linked by private 2007; its child 1009 by private 2007 too
	static final int S_CHILD_HIDDEN = 1009;
	static final int S_CHILD_OF_PUBLIC = 1010;  // linked by private 2008; its parent 1011 by public 2009
	static final int S_PUBLIC_PARENT = 1011;
	static final int S_MATH_PUBLIC = 1012;      // linked by public MathModel 3001
	static final int S_MATH_SHARED = 1013;      // linked by MathModel 3002, shared with group 500
	static final int S_MATH_PARENT = 1014;      // linked by private MathModel 3003; its child 1015 by public 3004
	static final int S_MATH_CHILD = 1015;
	static final int S_PRIVATE_GROUP_ROW = 1016;// linked by private 2010; STRAY has a vc_group row for group 1
	static final int S_OTHERS_LINKED = 1017;    // owned by OTHER, linked only by OWNER's private BioModel 2001
	static final int S_MATH_OTHERS_LINKED = 1018; // owned by OTHER, linked only by OWNER's private MathModel 3003
	static final int S_PARENT_VIA_SHARED = 1019;  // linked by private 2005 only; its child 1020 by 2002 (group 500)
	static final int S_CHILD_SHARED = 1020;
	static final int S_IN_OTHERS_PUBLIC = 1021;   // owned by OWNER, linked only by OTHER's public BioModel 2011
	static final int S_PARENT_XOWNER = 1022;      // owned by OWNER, linked by private 2005; child 1023 owned by OTHER,
	static final int S_CHILD_XOWNER = 1023;       //   linked by OTHER's public BioModel 2012 (cross-owner: no reach)
	static final int S_MATH_PARENT_XOWNER = 1024; // owned by OWNER, linked by private MathModel 3003; child 1025 owned
	static final int S_MATH_CHILD_XOWNER = 1025;  //   by OTHER, linked by OTHER's public MathModel 3005
	static final int S_UNKNOWN = 9999;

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
		checkAll(new TestConnections(url, "system", PASSWORD, DatabaseSyntax.ORACLE));
	}

	@Test
	public void postgres() throws Exception {
		TestConnections db = new TestConnections(postgres.getJdbcUrl(), "vcell", PASSWORD, DatabaseSyntax.POSTGRES);
		checkAll(db);
		postgresUsesTheIndexesWithLongBinds(db);
	}

	/**
	 * On PostgreSQL the keys are {@code bigint}. Bound with {@code setLong} (as {@link AccessPolicy#bindKeys} does) the
	 * reach query can use all three indexes; bound as {@code numeric} ({@code setBigDecimal}) the column is cast and the
	 * link-table index can't be used (the control). Sequential scans are disabled so the plan shows what is possible,
	 * not what is cheapest on a tiny table.
	 */
	private static void postgresUsesTheIndexesWithLongBinds(TestConnections db) throws Exception {
		long s = S_PARENT;
		long c = Long.parseLong(MEMBER.getID().toString());
		long[] binds = {s, c, c, s, c, c, s, c, c, s, c, c};
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			stmt.execute("SET enable_seqscan = off");
			String longPlan;
			try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + AccessPolicy.REACH)) {
				AccessPolicy.bindKeys(ps, binds);
				longPlan = plan(ps);
			}
			String numericPlan;
			try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + AccessPolicy.REACH)) {
				for (int i = 0; i < binds.length; i++) {
					ps.setBigDecimal(i + 1, BigDecimal.valueOf(binds[i]));
				}
				numericPlan = plan(ps);
			}
			for (String index : new String[]{"vc_biomodelsim_simref", "vc_mathmodelsim_simref", "vc_simulation_prntsimref"}) {
				assertTrue(longPlan.contains(index), "long binds use " + index + ":\n" + longPlan);
			}
			assertFalse(longPlan.contains("Seq Scan") || longPlan.contains("::numeric"), "long binds: no scan, no cast:\n" + longPlan);
			// control: numeric binds cast the bigint columns, and the direct link lookups fall back to scans
			assertTrue(numericPlan.contains("::numeric") && numericPlan.contains("Seq Scan on vc_biomodelsim"),
					"control: numeric binds:\n" + numericPlan);
		}
	}

	private static String plan(PreparedStatement ps) throws SQLException {
		StringBuilder sb = new StringBuilder();
		try (ResultSet rs = ps.executeQuery()) {
			while (rs.next()) {
				sb.append(rs.getString(1)).append('\n');
			}
		}
		return sb.toString();
	}

	private static void checkAll(TestConnections db) throws Exception {
		try (Connection con = db.open()) {
			createTables(con, db.syntax);
			insertFixtures(con);
		}
		String label = db.syntax.toString();
		List<String> failures = new ArrayList<>();
		AccessPolicy policy = new AccessPolicy(db);
		checkResultsMatrix(policy, failures);
		checkDocuments(policy, failures);
		checkAdmin(policy, failures);
		assertTrue(failures.isEmpty(), label + ": " + failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));

		cacheKeepsADecisionForTheTtlOnly(db);
		databaseFailureIsThrownAndNotCached(db);
	}

	// ------------------------------------------------------------------------------------------------------
	// matrix
	// ------------------------------------------------------------------------------------------------------

	private static void checkResultsMatrix(AccessPolicy p, List<String> f) throws DataAccessException {
		// owner
		results(p, f, "owner, own private model", OWNER, S_PRIVATE, true);
		results(p, f, "owner, own model shared with a group", OWNER, S_SHARED, true);
		results(p, f, "owner, simulation linked by no document", OWNER, S_UNLINKED, true);
		results(p, f, "owner, private v2 only", OWNER, S_V2_ONLY, true);
		// group member of a linking version
		results(p, f, "group member, BioModel shared with the group", MEMBER, S_SHARED, true);
		results(p, f, "group member, MathModel shared with the group", MEMBER, S_MATH_SHARED, true);
		results(p, f, "group member, owner's private model", MEMBER, S_PRIVATE, false);
		// public v1 and private v2 share a simulation
		results(p, f, "other user, simulation linked by public v1 and private v2", OTHER, S_BOTH_VERSIONS, true);
		results(p, f, "anonymous, simulation linked by public v1 and private v2", ANONYMOUS, S_BOTH_VERSIONS, true);
		results(p, f, "other user, simulation linked by private v2 only", OTHER, S_V2_ONLY, false);
		results(p, f, "anonymous, simulation linked by private v2 only", ANONYMOUS, S_V2_ONLY, false);
		// linked by no document: owner and admins only
		results(p, f, "other user, simulation linked by no document", OTHER, S_UNLINKED, false);
		results(p, f, "anonymous, simulation linked by no document", ANONYMOUS, S_UNLINKED, false);
		results(p, f, "group member, simulation linked by no document", MEMBER, S_UNLINKED, false);
		results(p, f, "admin, simulation linked by no document", ADMIN, S_UNLINKED, true);
		// the simulation's owner always reads its results (decided 2026-11-30), not anyone else through that rule
		results(p, f, "simulation's owner, linked only by another user's private document", OTHER, S_OTHERS_LINKED, true);
		results(p, f, "that document's owner, through the document", OWNER, S_OTHERS_LINKED, true);
		results(p, f, "neither the simulation's owner nor able to read the linking document", MEMBER, S_OTHERS_LINKED, false);
		results(p, f, "anonymous, simulation linked only by a private document", ANONYMOUS, S_OTHERS_LINKED, false);
		results(p, f, "simulation's owner, linked only by another user's private MathModel", OTHER, S_MATH_OTHERS_LINKED, true);
		results(p, f, "that MathModel's owner, through the document", OWNER, S_MATH_OTHERS_LINKED, true);
		results(p, f, "neither, simulation linked only by another user's private MathModel", MEMBER, S_MATH_OTHERS_LINKED, false);
		// the document's owner differs from the simulation's owner: reach is judged on the document
		results(p, f, "anonymous, simulation linked by another user's public BioModel", ANONYMOUS, S_IN_OTHERS_PUBLIC, true);
		results(p, f, "group member, simulation linked by another user's public BioModel", MEMBER, S_IN_OTHERS_PUBLIC, true);
		// parent and child (Q-1 answer A, DM-3)
		results(p, f, "other user, parent reachable through a public child's document", OTHER, S_PARENT, true);
		results(p, f, "anonymous, parent reachable through a public child's document", ANONYMOUS, S_PARENT, true);
		results(p, f, "anonymous, the public child itself", ANONYMOUS, S_CHILD, true);
		results(p, f, "other user, parent whose child is private too", OTHER, S_PARENT_HIDDEN, false);
		results(p, f, "other user, private child of a public parent (decided on the child)", OTHER, S_CHILD_OF_PUBLIC, false);
		results(p, f, "anonymous, private child of a public parent (decided on the child)", ANONYMOUS, S_CHILD_OF_PUBLIC, false);
		results(p, f, "anonymous, the public parent itself", ANONYMOUS, S_PUBLIC_PARENT, true);
		// parent rule through a group-shared child, a MathModel child, logged-in callers
		results(p, f, "group member, parent reachable through a child in a BioModel shared with them", MEMBER, S_PARENT_VIA_SHARED, true);
		results(p, f, "other user, parent whose child is in a BioModel shared with a group they are not in", OTHER, S_PARENT_VIA_SHARED, false);
		results(p, f, "other user, MathModel parent reachable through a public child's MathModel", OTHER, S_MATH_PARENT, true);
		// a child counts toward its parent only when both have the same owner
		results(p, f, "anonymous, parent whose child has another owner (public child document)", ANONYMOUS, S_PARENT_XOWNER, false);
		results(p, f, "child's owner, parent with another owner, through the child's public document", OTHER, S_PARENT_XOWNER, false);
		results(p, f, "group member, parent whose child has another owner", MEMBER, S_PARENT_XOWNER, false);
		results(p, f, "anonymous, the cross-owner child itself (public document)", ANONYMOUS, S_CHILD_XOWNER, true);
		results(p, f, "anonymous, MathModel parent whose child has another owner", ANONYMOUS, S_MATH_PARENT_XOWNER, false);
		results(p, f, "child's owner, MathModel parent with another owner", OTHER, S_MATH_PARENT_XOWNER, false);
		results(p, f, "parent's owner, own parent with a cross-owner child", OWNER, S_PARENT_XOWNER, true);
		// MathModel links
		results(p, f, "anonymous, public MathModel", ANONYMOUS, S_MATH_PUBLIC, true);
		results(p, f, "other user, MathModel shared with a group they are not in", OTHER, S_MATH_SHARED, false);
		results(p, f, "anonymous, MathModel parent reachable through a public child's MathModel", ANONYMOUS, S_MATH_PARENT, true);
		results(p, f, "other user, MathModel child linked by a public MathModel", OTHER, S_MATH_CHILD, true);
		// another user's private, anonymous
		results(p, f, "other user, another user's private model", OTHER, S_PRIVATE, false);
		results(p, f, "anonymous, private model", ANONYMOUS, S_PRIVATE, false);
		results(p, f, "anonymous, model shared with a group", ANONYMOUS, S_SHARED, false);
		results(p, f, "other user, model shared with a group they are not in", OTHER, S_SHARED, false);
		// a vc_group row for GROUPACCESS_NONE grants nothing
		results(p, f, "user with a vc_group row for group 1 (private)", STRAY, S_PRIVATE_GROUP_ROW, false);
		// admin
		results(p, f, "admin, another user's private model", ADMIN, S_PRIVATE, true);
		results(p, f, "admin (old 'special0' value), another user's private model", LEGACY_ADMIN, S_PRIVATE, true);
		results(p, f, "admin, simulation that does not exist", ADMIN, S_UNKNOWN, false);
		results(p, f, "owner, simulation that does not exist", OWNER, S_UNKNOWN, false);
		results(p, f, "anonymous, simulation that does not exist", ANONYMOUS, S_UNKNOWN, false);
	}

	private static void checkDocuments(AccessPolicy p, List<String> f) throws DataAccessException {
		bioModel(p, f, "owner, own private BioModel", OWNER, 2001, true);
		bioModel(p, f, "group member, owner's private BioModel", MEMBER, 2001, false);
		bioModel(p, f, "other user, owner's private BioModel", OTHER, 2001, false);
		bioModel(p, f, "anonymous, private BioModel", ANONYMOUS, 2001, false);
		bioModel(p, f, "admin, private BioModel", ADMIN, 2001, true);
		bioModel(p, f, "group member, shared BioModel", MEMBER, 2002, true);
		bioModel(p, f, "other user, shared BioModel", OTHER, 2002, false);
		bioModel(p, f, "anonymous, public BioModel v1", ANONYMOUS, 2003, true);
		bioModel(p, f, "anonymous, private BioModel v2", ANONYMOUS, 2004, false);
		bioModel(p, f, "stray vc_group row for group 1", STRAY, 2010, false);
		bioModel(p, f, "admin, BioModel that does not exist", ADMIN, 9999, false);
		mathModel(p, f, "anonymous, public MathModel", ANONYMOUS, 3001, true);
		mathModel(p, f, "group member, shared MathModel", MEMBER, 3002, true);
		mathModel(p, f, "other user, shared MathModel", OTHER, 3002, false);
		mathModel(p, f, "owner, own private MathModel", OWNER, 3003, true);
		mathModel(p, f, "other user, private MathModel", OTHER, 3003, false);
		mathModel(p, f, "admin, private MathModel", ADMIN, 3003, true);
		mathModel(p, f, "a BioModel key is not a MathModel", ANONYMOUS, 2003, false);
	}

	private static void checkAdmin(AccessPolicy p, List<String> f) throws DataAccessException {
		check(f, "isAdmin: admins claim", p.isAdmin(ADMIN), true);
		check(f, "isAdmin: old 'special0' value", p.isAdmin(LEGACY_ADMIN), true);
		check(f, "isAdmin: other claims and an unknown one", p.isAdmin(OTHER), false);
		check(f, "isAdmin: owner", p.isAdmin(OWNER), false);
		check(f, "isAdmin: anonymous", p.isAdmin(ANONYMOUS), false);
		// the claim on the object is not trusted: a User subclass carrying admin claims is still just a key
		check(f, "isAdmin: claims on the User object are ignored",
				p.isAdmin(new org.vcell.util.document.SpecialUser("other", new KeyValue("103"),
						new org.vcell.util.document.SpecialUser.SPECIAL_CLAIM[]{org.vcell.util.document.SpecialUser.SPECIAL_CLAIM.admins})), false);
	}

	private static void results(AccessPolicy p, List<String> f, String row, User caller, int sim, boolean expected) throws DataAccessException {
		check(f, "results: " + row, p.canReadResults(caller, new KeyValue(Integer.toString(sim))), expected);
	}

	private static void bioModel(AccessPolicy p, List<String> f, String row, User caller, int doc, boolean expected) throws DataAccessException {
		check(f, "BioModel: " + row, p.canReadBioModel(caller, new KeyValue(Integer.toString(doc))), expected);
	}

	private static void mathModel(AccessPolicy p, List<String> f, String row, User caller, int doc, boolean expected) throws DataAccessException {
		check(f, "MathModel: " + row, p.canReadMathModel(caller, new KeyValue(Integer.toString(doc))), expected);
	}

	private static void check(List<String> f, String row, boolean actual, boolean expected) {
		if (actual != expected) {
			f.add(row + ": expected " + expected + ", got " + actual);
		}
	}

	// ------------------------------------------------------------------------------------------------------
	// cache
	// ------------------------------------------------------------------------------------------------------

	private static void cacheKeepsADecisionForTheTtlOnly(TestConnections db) throws Exception {
		AtomicLong nanos = new AtomicLong();
		Ticker ticker = new Ticker() {
			@Override public long read() { return nanos.get(); }
		};
		AccessPolicy policy = new AccessPolicy(db, Duration.ofSeconds(60), 100, ticker);
		KeyValue shared = new KeyValue(Integer.toString(S_SHARED));
		KeyValue privateSim = new KeyValue(Integer.toString(S_PRIVATE));
		String label = db.syntax + ": ";

		assertTrue(policy.canReadResults(MEMBER, shared), label + "member reads the shared model");
		assertTrue(policy.canReadResults(ADMIN, privateSim), label + "admin reads a private model");
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			// revoke the share and the admin claim
			stmt.executeUpdate("DELETE FROM vc_group WHERE groupid = 500 AND userRef = 102");
			stmt.executeUpdate("DELETE FROM vc_specialusers WHERE userRef = 104");
		}
		try {
			nanos.set(Duration.ofSeconds(59).toNanos());
			assertTrue(policy.canReadResults(MEMBER, shared), label + "within the TTL the cached decision stands");
			assertTrue(policy.canReadResults(ADMIN, privateSim), label + "within the TTL the cached admin decision stands");
			assertTrue(policy.isAdmin(ADMIN), label + "within the TTL the cached admin status stands");
			assertFalse(new AccessPolicy(db).canReadResults(MEMBER, shared), label + "a fresh policy sees the revocation at once");

			nanos.set(Duration.ofSeconds(61).toNanos());
			assertFalse(policy.canReadResults(MEMBER, shared), label + "after the TTL the revoked share is gone");
			assertFalse(policy.canReadResults(ADMIN, privateSim), label + "after the TTL the revoked admin is gone");
			assertFalse(policy.isAdmin(ADMIN), label + "after the TTL admin status is re-read");
			assertTrue(policy.canReadResults(OWNER, privateSim), label + "the owner is unaffected");
		} finally {
			try (Connection con = db.open(); Statement stmt = con.createStatement()) {
				stmt.executeUpdate("INSERT INTO vc_group VALUES (53, 500, 102)");
				stmt.executeUpdate("INSERT INTO vc_specialusers VALUES (60, 'admins', 104)");
			}
		}

		// the cache is keyed per caller: one caller's decision is never another's
		AccessPolicy fresh = new AccessPolicy(db, Duration.ofSeconds(60), 100, ticker);
		assertTrue(fresh.canReadResults(MEMBER, shared), label + "member");
		assertFalse(fresh.canReadResults(OTHER, shared), label + "another caller, same simulation, not served from the member's entry");
		assertFalse(fresh.canReadResults(ANONYMOUS, shared), label + "anonymous, same simulation");
	}

	private static void databaseFailureIsThrownAndNotCached(TestConnections db) throws Exception {
		AtomicBoolean fail = new AtomicBoolean(true);
		ConnectionFactory flaky = new TestConnections(db.url, db.user, db.password, db.syntax) {
			@Override
			public Connection getConnection(Object lock) throws SQLException {
				if (fail.get()) {
					throw new SQLException("database unavailable (test)");
				}
				return super.getConnection(lock);
			}
		};
		AccessPolicy policy = new AccessPolicy(flaky);
		KeyValue shared = new KeyValue(Integer.toString(S_SHARED));
		assertThrows(DataAccessException.class, () -> policy.canReadResults(MEMBER, shared), db.syntax + ": failure is thrown, not a decision");
		fail.set(false);
		assertTrue(policy.canReadResults(MEMBER, shared), db.syntax + ": the failure was not cached");
	}

	// ------------------------------------------------------------------------------------------------------
	// fixtures
	// ------------------------------------------------------------------------------------------------------

	private static void createTables(Connection con, DatabaseSyntax syntax) throws SQLException {
		// as init.sql: bigint keys on PostgreSQL, NUMBER on Oracle
		String n = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "BIGINT";
		String v = syntax == DatabaseSyntax.ORACLE ? "VARCHAR2(255)" : "VARCHAR(255)";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + n + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_group (id " + n + " PRIMARY KEY, groupid " + n + " NOT NULL, userRef " + n + " NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate("CREATE TABLE vc_specialusers (id " + n + " PRIMARY KEY, special " + v + " NOT NULL, userRef " + n + " NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, parentSimRef " + n + " REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_mathmodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (id " + n + " PRIMARY KEY, biomodelRef " + n + " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelsim (id " + n + " PRIMARY KEY, mathmodelRef " + n + " NOT NULL REFERENCES vc_mathmodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			// as SQLCreateAllTables creates them
			stmt.executeUpdate("CREATE INDEX grp_grpid ON vc_group(groupid)");
			stmt.executeUpdate("CREATE INDEX vc_biomodelsim_simref ON vc_biomodelsim(simRef)");
			stmt.executeUpdate("CREATE INDEX vc_mathmodelsim_simref ON vc_mathmodelsim(simRef)");
			stmt.executeUpdate("CREATE INDEX vc_simulation_prntsimref ON vc_simulation(parentSimRef)");
		}
	}

	private static void insertFixtures(Connection con) throws SQLException {
		try (Statement s = con.createStatement()) {
			for (int u : new int[]{0, 101, 102, 103, 104, 105, 106}) {
				s.executeUpdate("INSERT INTO vc_userinfo VALUES (" + u + ")");
			}
			s.executeUpdate("INSERT INTO vc_group VALUES (50, 0, 0)");     // public group, void user
			s.executeUpdate("INSERT INTO vc_group VALUES (51, 1, 0)");     // private group, void user
			s.executeUpdate("INSERT INTO vc_group VALUES (53, 500, 102)"); // group 500 = {MEMBER}
			s.executeUpdate("INSERT INTO vc_group VALUES (54, 1, 106)");   // a stray row for the private group
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (60, 'admins', 104)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (61, 'special0', 105)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (62, 'publicationEditors', 103)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (63, 'someFutureClaim', 103)");

			// simulations (owner OWNER; privacy deliberately PUBLIC on all of them: the column is not used)
			for (int sim : new int[]{1001, 1002, 1003, 1004, 1005, 1006, 1008, 1011, 1012, 1013, 1014, 1016}) {
				s.executeUpdate("INSERT INTO vc_simulation VALUES (" + sim + ", 101, 0, NULL)");
			}
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1007, 101, 0, 1006)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1009, 101, 0, 1008)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1010, 101, 0, 1011)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1015, 101, 0, 1014)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1017, 103, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1018, 103, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1019, 101, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1020, 101, 0, 1019)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1021, 101, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1022, 101, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1023, 103, 0, 1022)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1024, 101, 0, NULL)");
			s.executeUpdate("INSERT INTO vc_simulation VALUES (1025, 103, 0, 1024)");

			// BioModels: (id, owner, privacy)
			doc(s, "vc_biomodel", 2001, 1);
			doc(s, "vc_biomodel", 2002, 500);
			doc(s, "vc_biomodel", 2003, 0);
			doc(s, "vc_biomodel", 2004, 1);
			doc(s, "vc_biomodel", 2005, 1);
			doc(s, "vc_biomodel", 2006, 0);
			doc(s, "vc_biomodel", 2007, 1);
			doc(s, "vc_biomodel", 2008, 1);
			doc(s, "vc_biomodel", 2009, 0);
			doc(s, "vc_biomodel", 2010, 1);
			doc(s, "vc_biomodel", 2011, 103, 0);   // OTHER's public BioModel
			doc(s, "vc_biomodel", 2012, 103, 0);   // OTHER's public BioModel
			link(s, "vc_biomodelsim", 4001, 2001, S_PRIVATE);
			link(s, "vc_biomodelsim", 4002, 2002, S_SHARED);
			link(s, "vc_biomodelsim", 4003, 2003, S_BOTH_VERSIONS);
			link(s, "vc_biomodelsim", 4004, 2004, S_BOTH_VERSIONS);
			link(s, "vc_biomodelsim", 4005, 2004, S_V2_ONLY);
			link(s, "vc_biomodelsim", 4006, 2005, S_PARENT);
			link(s, "vc_biomodelsim", 4007, 2006, S_CHILD);
			link(s, "vc_biomodelsim", 4008, 2007, S_PARENT_HIDDEN);
			link(s, "vc_biomodelsim", 4009, 2007, S_CHILD_HIDDEN);
			link(s, "vc_biomodelsim", 4010, 2008, S_CHILD_OF_PUBLIC);
			link(s, "vc_biomodelsim", 4011, 2009, S_PUBLIC_PARENT);
			link(s, "vc_biomodelsim", 4012, 2010, S_PRIVATE_GROUP_ROW);
			link(s, "vc_biomodelsim", 4013, 2001, S_OTHERS_LINKED);
			link(s, "vc_biomodelsim", 4014, 2005, S_PARENT_VIA_SHARED);
			link(s, "vc_biomodelsim", 4015, 2002, S_CHILD_SHARED);
			link(s, "vc_biomodelsim", 4016, 2011, S_IN_OTHERS_PUBLIC);
			link(s, "vc_biomodelsim", 4017, 2005, S_PARENT_XOWNER);
			link(s, "vc_biomodelsim", 4018, 2012, S_CHILD_XOWNER);

			// MathModels
			doc(s, "vc_mathmodel", 3001, 0);
			doc(s, "vc_mathmodel", 3002, 500);
			doc(s, "vc_mathmodel", 3003, 1);
			doc(s, "vc_mathmodel", 3004, 0);
			doc(s, "vc_mathmodel", 3005, 103, 0);  // OTHER's public MathModel
			link(s, "vc_mathmodelsim", 5001, 3001, S_MATH_PUBLIC);
			link(s, "vc_mathmodelsim", 5002, 3002, S_MATH_SHARED);
			link(s, "vc_mathmodelsim", 5003, 3003, S_MATH_PARENT);
			link(s, "vc_mathmodelsim", 5004, 3004, S_MATH_CHILD);
			link(s, "vc_mathmodelsim", 5005, 3003, S_MATH_OTHERS_LINKED);
			link(s, "vc_mathmodelsim", 5006, 3003, S_MATH_PARENT_XOWNER);
			link(s, "vc_mathmodelsim", 5007, 3005, S_MATH_CHILD_XOWNER);
		}
	}

	private static void doc(Statement s, String table, int id, int privacy) throws SQLException {
		doc(s, table, id, 101, privacy);
	}

	private static void doc(Statement s, String table, int id, int owner, int privacy) throws SQLException {
		s.executeUpdate("INSERT INTO " + table + " VALUES (" + id + ", " + owner + ", " + privacy + ")");
	}

	private static void link(Statement s, String table, int id, int doc, int sim) throws SQLException {
		s.executeUpdate("INSERT INTO " + table + " VALUES (" + id + ", " + doc + ", " + sim + ")");
	}

	private static User user(String name, int key) {
		return new User(name, new KeyValue(Integer.toString(key)));
	}

	/** A connection per call, auto-commit, closed on release. */
	static class TestConnections implements ConnectionFactory {
		final String url, user, password;
		final DatabaseSyntax syntax;

		TestConnections(String url, String user, String password, DatabaseSyntax syntax) {
			this.url = url; this.user = user; this.password = password; this.syntax = syntax;
		}

		Connection open() throws SQLException {
			Connection con = DriverManager.getConnection(url, user, password);
			con.setAutoCommit(true);
			return con;
		}

		@Override public Connection getConnection(Object lock) throws SQLException { return open(); }
		@Override public void release(Connection con, Object lock) throws SQLException { con.close(); }
		@Override public void failed(Connection con, Object lock) { }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { throw new UnsupportedOperationException(); }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}
}
