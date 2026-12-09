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
import org.vcell.util.document.SpecialUser.SPECIAL_CLAIM;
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
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link AccessPolicy} on Oracle and PostgreSQL: the access matrix of docs/api-style-guide.md §10.3/§10.4 with
 * dataset-metadata Q-1 answer A (DM-3), the document checks, the geometry and image rules (Phase 4 design Q-1),
 * admin from the database, and the cache. The geometry rule is also compared with the legacy server's
 * ({@code DatabasePolicySQL} plus {@code GeometryTable.getParentsPermissionSQL}).
 *
 * <p>The tables are stand-ins with only the columns the policy reads, under their real names, plus the indexes
 * {@code SQLCreateAllTables} creates for it. Fixture keys:
 * <pre>
 *   users   OWNER 101, MEMBER 102 (in group 500; 'special1', the old powerUsers value), OTHER 103
 *           (publicationEditors + an unknown claim), ADMIN 104 ('admins'), LEGACY_ADMIN 105 ('special0', the old
 *           admin value, and 'publication', the old publicationEditors value), STRAY 106 (in vc_group 1)
 *   group   500 = {MEMBER}; 0 and 1 belong to the void user, as in production
 * </pre>
 * Documents are owned by OWNER unless noted; privacy 1 = private, 0 = public, 500 = shared with group 500.
 * Geometries 6xxx and images 7xxx are described at their constants; applications ({@code vc_simcontext}) are 8xxx,
 * their BioModel links 85xx, math descriptions ({@code vc_math}) 9xxx.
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

	// geometries (owner OWNER, private, unless noted); "in X" = used by an application of BioModel X or the math of MathModel X
	static final int G_PRIVATE = 6001;            // linked by no document
	static final int G_PUBLIC = 6002;             // public, linked by no document
	static final int G_SHARED = 6003;             // shared with group 500, linked by no document
	static final int G_IN_PUBLIC_BM = 6004;       // in public BioModel 2003
	static final int G_IN_SHARED_BM = 6005;       // in BioModel 2002 (group 500)
	static final int G_IN_PRIVATE_BM = 6006;      // in private BioModel 2001
	static final int G_IN_PUBLIC_MM = 6007;       // in public MathModel 3001
	static final int G_IN_SHARED_MM = 6008;       // in MathModel 3002 (group 500)
	static final int G_IN_PRIVATE_MM = 6009;      // in private MathModel 3003
	static final int G_OTHERS_IN_PUBLIC_BM = 6010;  // owned by OTHER, private, in OWNER's public BioModel 2003
	static final int G_OTHERS_IN_PRIVATE_BM = 6011; // owned by OTHER, private, in OWNER's private BioModel 2001
	static final int G_IN_V1_AND_V2 = 6012;       // one application linked by public v1 (2003) and private v2 (2004)
	static final int G_IN_V2_ONLY = 6013;         // in private v2 (2004) only
	static final int G_IN_OTHERS_PUBLIC_MM = 6014;  // OWNER's private geometry, in OTHER's public MathModel 3005
	static final int G_UNLINKED_ROWS = 6015;      // used by an application no BioModel links and a math no MathModel uses
	static final int G_STRAY = 6016;              // in private BioModel 2010; STRAY has a vc_group row for group 1
	static final int[] GEOMETRIES = {6001, 6002, 6003, 6004, 6005, 6006, 6007, 6008, 6009, 6010, 6011, 6012, 6013, 6014, 6015, 6016};

	// images (owner OWNER, private, unless noted); "via G" = vc_geometry G has imageRef = this image
	static final int I_PRIVATE = 7001;            // used by no geometry
	static final int I_PUBLIC = 7002;             // public, used by no geometry
	static final int I_SHARED = 7003;             // shared with group 500, used by no geometry
	static final int I_VIA_PUBLIC_GEOMETRY = 7004;  // via G_PUBLIC (the geometry's own access)
	static final int I_VIA_SHARED_GEOMETRY = 7005;  // via G_SHARED
	static final int I_IN_PUBLIC_BM = 7006;       // via G_IN_PUBLIC_BM
	static final int I_IN_SHARED_BM = 7007;       // via G_IN_SHARED_BM
	static final int I_IN_PRIVATE_BM = 7008;      // via G_IN_PRIVATE_BM
	static final int I_IN_PUBLIC_MM = 7009;       // via G_IN_PUBLIC_MM
	static final int I_IN_SHARED_MM = 7010;       // via G_IN_SHARED_MM
	static final int I_OTHERS_IN_PUBLIC_BM = 7011;  // owned by OTHER, private, via OTHER's G_OTHERS_IN_PUBLIC_BM
	static final int I_VIA_PRIVATE_GEOMETRY = 7012; // via G_PRIVATE
	static final int I_IN_OTHERS_PUBLIC_MM = 7013;  // via G_IN_OTHERS_PUBLIC_MM
	static final int I_IN_PRIVATE_MM = 7014;      // via G_IN_PRIVATE_MM

	// field data (vc_externaldata), owned by OWNER
	static final int FD_OWNERS = 7501;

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
		postgresGeometryAndImagePlans(db);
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

	/**
	 * The geometry and image reach queries on PostgreSQL, with long binds, sequential scans disabled and the stand-in
	 * tables filled with 20,000 unrelated rows each and analyzed, so the plan shows which lookups an index serves.
	 * With the five indexes SQLCreateAllTables declares for them ({@code geom_imageref}, {@code mathdesc_geomref}, and
	 * under prod's names {@code vc_simcontext_geometryref}, {@code vc_bmsimcont_simcontextref} and
	 * {@code vc_mathmodel_mathref}; prod has all five, checked 2026-12-01, docs/database-design-patterns.md DDL log),
	 * every table in both queries is read through an index condition; the own-row queries that run first are
	 * primary-key lookups. The control drops the last three: {@code vc_simcontext}, {@code vc_biomodelsimcontext} and
	 * {@code vc_mathmodel} are then read without one. Runs last: it adds rows and drops indexes.
	 */
	private static void postgresGeometryAndImagePlans(TestConnections db) throws Exception {
		long c = Long.parseLong(MEMBER.getID().toString());
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			// unrelated rows: 20,000 geometries, each with an application linked by BioModel 2001 and a math used by a MathModel
			stmt.executeUpdate("INSERT INTO vc_geometry SELECT 100000 + i, 101, 1, NULL FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_simcontext SELECT 200000 + i, 100000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_biomodelsimcontext SELECT 300000 + i, 2001, 200000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_math SELECT 400000 + i, 100000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_mathmodel (id, ownerRef, privacy, mathRef) SELECT 500000 + i, 101, 1, 400000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_image SELECT 600000 + i, 101, 1 FROM generate_series(1, 20000) i");
			stmt.execute("ANALYZE");
			stmt.execute("SET enable_seqscan = off");

			// the own-row queries, run first: one primary-key lookup each
			String geometryOwn = explain(con, AccessPolicy.GEOMETRY_OWN, new long[]{G_IN_SHARED_BM, c, c});
			String imageOwn = explain(con, AccessPolicy.IMAGE_OWN, new long[]{I_IN_SHARED_BM, c, c});
			assertEquals(Set.of(), readWithoutIndexCondition(geometryOwn), "geometry own row:\n" + geometryOwn);
			assertEquals(Set.of(), readWithoutIndexCondition(imageOwn), "image own row:\n" + imageOwn);
			assertTrue(geometryOwn.contains("vc_geometry_pkey") && imageOwn.contains("vc_image_pkey"), "own rows by primary key:\n" + geometryOwn + imageOwn);

			// the declared indexes: every table read through an index condition
			String geometry = explain(con, AccessPolicy.GEOMETRY_REACH, AccessPolicy.reachBinds(AccessPolicy.GEOMETRY_REACH_BRANCHES, G_IN_SHARED_BM, c));
			String image = explain(con, AccessPolicy.IMAGE_REACH, AccessPolicy.reachBinds(AccessPolicy.IMAGE_REACH_BRANCHES, I_IN_SHARED_BM, c));
			assertEquals(Set.of(), readWithoutIndexCondition(geometry), "geometry, declared indexes:\n" + geometry);
			assertEquals(Set.of(), readWithoutIndexCondition(image), "image, declared indexes:\n" + image);
			for (String index : new String[]{"mathdesc_geomref", "vc_simcontext_geometryref", "vc_bmsimcont_simcontextref", "vc_mathmodel_mathref"}) {
				assertTrue(geometry.contains(index) && image.contains(index), index + " used:\n" + geometry + image);
			}
			assertTrue(image.contains("geom_imageref"), "geom_imageref used by the image reach:\n" + image);
			assertFalse((geometry + image).contains("::numeric"), "no cast:\n" + geometry + image);

			// control: without the three link lookups' indexes, exactly those three tables are read without an index condition
			stmt.executeUpdate("DROP INDEX vc_simcontext_geometryref");
			stmt.executeUpdate("DROP INDEX vc_bmsimcont_simcontextref");
			stmt.executeUpdate("DROP INDEX vc_mathmodel_mathref");
			stmt.execute("ANALYZE");
			Set<String> unindexed = Set.of("vc_simcontext", "vc_biomodelsimcontext", "vc_mathmodel");
			String geometryControl = explain(con, AccessPolicy.GEOMETRY_REACH, AccessPolicy.reachBinds(AccessPolicy.GEOMETRY_REACH_BRANCHES, G_IN_SHARED_BM, c));
			String imageControl = explain(con, AccessPolicy.IMAGE_REACH, AccessPolicy.reachBinds(AccessPolicy.IMAGE_REACH_BRANCHES, I_IN_SHARED_BM, c));
			assertEquals(unindexed, readWithoutIndexCondition(geometryControl), "control, geometry without the three:\n" + geometryControl);
			assertEquals(unindexed, readWithoutIndexCondition(imageControl), "control, image without the three:\n" + imageControl);
		}
	}

	/**
	 * The tables a plan reads without an index condition: a {@code Seq Scan}, or an index scan whose node has no
	 * {@code Index Cond} (a full index scan). Bitmap heap scans are driven by a bitmap index scan with a condition.
	 */
	static Set<String> readWithoutIndexCondition(String plan) {
		Set<String> tables = new TreeSet<>();
		String[] lines = plan.split("\n");
		Pattern scan = Pattern.compile("(Seq Scan|Index Scan using \\S+|Index Only Scan using \\S+) on (\\S+)");
		for (int i = 0; i < lines.length; i++) {
			Matcher m = scan.matcher(lines[i]);
			if (!m.find()) {
				continue;
			}
			if (m.group(1).startsWith("Seq Scan")) {
				tables.add(m.group(2));
				continue;
			}
			boolean hasCondition = false;
			for (int j = i + 1; j < lines.length && !lines[j].contains("->") && !lines[j].trim().startsWith("SubPlan"); j++) {
				if (lines[j].trim().startsWith("Index Cond:")) {
					hasCondition = true;
				}
			}
			if (!hasCondition) {
				tables.add(m.group(2));
			}
		}
		return tables;
	}

	private static String explain(Connection con, String sql, long[] binds) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + sql)) {
			AccessPolicy.bindKeys(ps, binds);
			return plan(ps);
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
		checkSimulationMatrix(policy, failures);
		checkDocuments(policy, failures);
		checkGeometryMatrix(policy, failures);
		checkImageMatrix(policy, failures);
		checkGeometryMatchesLegacy(db, policy, failures);
		checkFieldData(policy, failures);
		checkAdmin(policy, failures);
		checkRoles(policy, failures);
		assertTrue(failures.isEmpty(), label + ": " + failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));

		cacheKeepsADecisionForTheTtlOnly(db);
		accessChangedForgetsTheDecisionsItCanChange(db);
		anAccessChangeDuringALoadDoesNotKeepTheStaleDecision(db);
		databaseFailureIsThrownAndNotCached(db);
		rolesShareTheClaimCacheAndRolesChangedForgetsThem(db);
	}

	// ------------------------------------------------------------------------------------------------------
	// matrix
	// ------------------------------------------------------------------------------------------------------

	/**
	 * {@link AccessPolicy#canReadSimulation}: the results rules without the parent branch. Every case of the results
	 * matrix that does not go through a child gives the same answer; reaching a parent through its child does not.
	 */
	private static void checkSimulationMatrix(AccessPolicy p, List<String> f) throws DataAccessException {
		simulation(p, f, "owner, own private model", OWNER, S_PRIVATE, true);
		simulation(p, f, "owner, simulation linked by no document", OWNER, S_UNLINKED, true);
		simulation(p, f, "group member, BioModel shared with the group", MEMBER, S_SHARED, true);
		simulation(p, f, "group member, MathModel shared with the group", MEMBER, S_MATH_SHARED, true);
		simulation(p, f, "group member, owner's private model", MEMBER, S_PRIVATE, false);
		simulation(p, f, "other user, simulation linked by public v1 and private v2", OTHER, S_BOTH_VERSIONS, true);
		simulation(p, f, "anonymous, simulation linked by public v1 and private v2", ANONYMOUS, S_BOTH_VERSIONS, true);
		simulation(p, f, "other user, simulation linked by private v2 only", OTHER, S_V2_ONLY, false);
		simulation(p, f, "other user, simulation linked by no document", OTHER, S_UNLINKED, false);
		simulation(p, f, "simulation's owner, linked only by another user's private document", OTHER, S_OTHERS_LINKED, true);
		simulation(p, f, "neither the simulation's owner nor able to read the linking document", MEMBER, S_OTHERS_LINKED, false);
		simulation(p, f, "anonymous, simulation linked by another user's public BioModel", ANONYMOUS, S_IN_OTHERS_PUBLIC, true);
		simulation(p, f, "anonymous, public MathModel", ANONYMOUS, S_MATH_PUBLIC, true);
		simulation(p, f, "other user, MathModel shared with a group they are not in", OTHER, S_MATH_SHARED, false);
		simulation(p, f, "anonymous, model shared with a group", ANONYMOUS, S_SHARED, false);
		simulation(p, f, "user with a vc_group row for group 1 (private)", STRAY, S_PRIVATE_GROUP_ROW, false);
		// children: decided on the child's own documents; a parent is not reached through its child
		simulation(p, f, "anonymous, the public child itself", ANONYMOUS, S_CHILD, true);
		simulation(p, f, "other user, parent only reachable through a public child's document", OTHER, S_PARENT, false);
		simulation(p, f, "anonymous, parent only reachable through a public child's document", ANONYMOUS, S_PARENT, false);
		simulation(p, f, "group member, parent only reachable through a child shared with them", MEMBER, S_PARENT_VIA_SHARED, false);
		simulation(p, f, "other user, MathModel parent only reachable through a public child's MathModel", OTHER, S_MATH_PARENT, false);
		simulation(p, f, "other user, MathModel child linked by a public MathModel", OTHER, S_MATH_CHILD, true);
		simulation(p, f, "anonymous, the public parent itself", ANONYMOUS, S_PUBLIC_PARENT, true);
		simulation(p, f, "other user, private child of a public parent", OTHER, S_CHILD_OF_PUBLIC, false);
		// admin
		simulation(p, f, "admin, another user's private model", ADMIN, S_PRIVATE, true);
		simulation(p, f, "admin, parent only reachable through a child", ADMIN, S_PARENT, true);
		simulation(p, f, "admin, simulation that does not exist", ADMIN, S_UNKNOWN, false);
		simulation(p, f, "owner, simulation that does not exist", OWNER, S_UNKNOWN, false);
	}

	private static void simulation(AccessPolicy p, List<String> f, String row, User caller, int sim, boolean expected) throws DataAccessException {
		check(f, "simulation: " + row, p.canReadSimulation(caller, new KeyValue(Integer.toString(sim))), expected);
	}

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

	private static void checkGeometryMatrix(AccessPolicy p, List<String> f) throws DataAccessException {
		// the geometry's own access
		geometry(p, f, "owner, own private geometry", OWNER, G_PRIVATE, true);
		geometry(p, f, "group member, owner's private geometry", MEMBER, G_PRIVATE, false);
		geometry(p, f, "other user, owner's private geometry", OTHER, G_PRIVATE, false);
		geometry(p, f, "anonymous, private geometry", ANONYMOUS, G_PRIVATE, false);
		geometry(p, f, "anonymous, public geometry", ANONYMOUS, G_PUBLIC, true);
		geometry(p, f, "other user, public geometry", OTHER, G_PUBLIC, true);
		geometry(p, f, "group member, geometry shared with the group", MEMBER, G_SHARED, true);
		geometry(p, f, "non-member, geometry shared with a group", OTHER, G_SHARED, false);
		geometry(p, f, "anonymous, geometry shared with a group", ANONYMOUS, G_SHARED, false);
		// reachable through a public document
		geometry(p, f, "other user, private geometry in a public BioModel", OTHER, G_IN_PUBLIC_BM, true);
		geometry(p, f, "anonymous, private geometry in a public BioModel", ANONYMOUS, G_IN_PUBLIC_BM, true);
		geometry(p, f, "other user, private geometry in a public MathModel", OTHER, G_IN_PUBLIC_MM, true);
		geometry(p, f, "anonymous, private geometry in a public MathModel", ANONYMOUS, G_IN_PUBLIC_MM, true);
		// reachable through a group-shared document
		geometry(p, f, "group member, private geometry in a BioModel shared with the group", MEMBER, G_IN_SHARED_BM, true);
		geometry(p, f, "non-member, private geometry in a BioModel shared with a group", OTHER, G_IN_SHARED_BM, false);
		geometry(p, f, "anonymous, private geometry in a group-shared BioModel", ANONYMOUS, G_IN_SHARED_BM, false);
		geometry(p, f, "group member, private geometry in a MathModel shared with the group", MEMBER, G_IN_SHARED_MM, true);
		geometry(p, f, "non-member, private geometry in a MathModel shared with a group", OTHER, G_IN_SHARED_MM, false);
		// reachable only through a private document
		geometry(p, f, "owner, geometry in own private BioModel", OWNER, G_IN_PRIVATE_BM, true);
		geometry(p, f, "group member, geometry in the owner's private BioModel", MEMBER, G_IN_PRIVATE_BM, false);
		geometry(p, f, "other user, geometry in a private BioModel", OTHER, G_IN_PRIVATE_BM, false);
		geometry(p, f, "anonymous, geometry in a private BioModel", ANONYMOUS, G_IN_PRIVATE_BM, false);
		geometry(p, f, "group member, geometry in the owner's private MathModel", MEMBER, G_IN_PRIVATE_MM, false);
		geometry(p, f, "anonymous, geometry in a private MathModel", ANONYMOUS, G_IN_PRIVATE_MM, false);
		// versions: an application shared by public v1 and private v2
		geometry(p, f, "anonymous, geometry in public v1 and private v2", ANONYMOUS, G_IN_V1_AND_V2, true);
		geometry(p, f, "anonymous, geometry in private v2 only", ANONYMOUS, G_IN_V2_ONLY, false);
		geometry(p, f, "other user, geometry in private v2 only", OTHER, G_IN_V2_ONLY, false);
		// cross-owner: the geometry's owner and the document's owner differ
		geometry(p, f, "anonymous, another user's private geometry in a public BioModel", ANONYMOUS, G_OTHERS_IN_PUBLIC_BM, true);
		geometry(p, f, "group member, another user's private geometry in a public BioModel", MEMBER, G_OTHERS_IN_PUBLIC_BM, true);
		geometry(p, f, "document owner, another user's private geometry in own private BioModel", OWNER, G_OTHERS_IN_PRIVATE_BM, true);
		geometry(p, f, "geometry owner, own geometry in another user's private BioModel", OTHER, G_OTHERS_IN_PRIVATE_BM, true);
		geometry(p, f, "group member, another user's geometry in a private BioModel", MEMBER, G_OTHERS_IN_PRIVATE_BM, false);
		geometry(p, f, "anonymous, another user's geometry in a private BioModel", ANONYMOUS, G_OTHERS_IN_PRIVATE_BM, false);
		geometry(p, f, "anonymous, private geometry in another user's public MathModel", ANONYMOUS, G_IN_OTHERS_PUBLIC_MM, true);
		geometry(p, f, "group member, private geometry in another user's public MathModel", MEMBER, G_IN_OTHERS_PUBLIC_MM, true);
		// links from rows no document links
		geometry(p, f, "other user, geometry used only by unlinked application and math rows", OTHER, G_UNLINKED_ROWS, false);
		geometry(p, f, "anonymous, geometry used only by unlinked rows", ANONYMOUS, G_UNLINKED_ROWS, false);
		geometry(p, f, "owner, own geometry used only by unlinked rows", OWNER, G_UNLINKED_ROWS, true);
		// a vc_group row for GROUPACCESS_NONE grants nothing
		geometry(p, f, "user with a vc_group row for group 1, geometry in a private BioModel", STRAY, G_STRAY, false);
		// admin and unknown keys
		geometry(p, f, "admin, another user's private geometry", ADMIN, G_PRIVATE, true);
		geometry(p, f, "admin (old 'special0' value), geometry in a private BioModel", LEGACY_ADMIN, G_IN_PRIVATE_BM, true);
		geometry(p, f, "admin, geometry that does not exist", ADMIN, S_UNKNOWN, false);
		geometry(p, f, "owner, geometry that does not exist", OWNER, S_UNKNOWN, false);
		geometry(p, f, "anonymous, geometry that does not exist", ANONYMOUS, S_UNKNOWN, false);
		geometry(p, f, "a public BioModel's key is not a geometry", ANONYMOUS, 2003, false);
		geometry(p, f, "a public image's key is not a geometry", ANONYMOUS, I_PUBLIC, false);
	}

	private static void checkImageMatrix(AccessPolicy p, List<String> f) throws DataAccessException {
		// the image's own access
		image(p, f, "owner, own private image", OWNER, I_PRIVATE, true);
		image(p, f, "group member, owner's private image", MEMBER, I_PRIVATE, false);
		image(p, f, "other user, owner's private image", OTHER, I_PRIVATE, false);
		image(p, f, "anonymous, private image", ANONYMOUS, I_PRIVATE, false);
		image(p, f, "anonymous, public image", ANONYMOUS, I_PUBLIC, true);
		image(p, f, "other user, public image", OTHER, I_PUBLIC, true);
		image(p, f, "group member, image shared with the group", MEMBER, I_SHARED, true);
		image(p, f, "non-member, image shared with a group", OTHER, I_SHARED, false);
		image(p, f, "anonymous, image shared with a group", ANONYMOUS, I_SHARED, false);
		// through a geometry's own access
		image(p, f, "anonymous, private image of a public geometry", ANONYMOUS, I_VIA_PUBLIC_GEOMETRY, true);
		image(p, f, "group member, private image of a geometry shared with the group", MEMBER, I_VIA_SHARED_GEOMETRY, true);
		image(p, f, "non-member, private image of a group-shared geometry", OTHER, I_VIA_SHARED_GEOMETRY, false);
		image(p, f, "anonymous, private image of a group-shared geometry", ANONYMOUS, I_VIA_SHARED_GEOMETRY, false);
		image(p, f, "owner, own image of own private geometry", OWNER, I_VIA_PRIVATE_GEOMETRY, true);
		image(p, f, "group member, image of the owner's private geometry", MEMBER, I_VIA_PRIVATE_GEOMETRY, false);
		image(p, f, "anonymous, image of a private geometry", ANONYMOUS, I_VIA_PRIVATE_GEOMETRY, false);
		// reachable through a public document
		image(p, f, "anonymous, image of a geometry in a public BioModel", ANONYMOUS, I_IN_PUBLIC_BM, true);
		image(p, f, "other user, image of a geometry in a public BioModel", OTHER, I_IN_PUBLIC_BM, true);
		image(p, f, "anonymous, image of a geometry in a public MathModel", ANONYMOUS, I_IN_PUBLIC_MM, true);
		// reachable through a group-shared document
		image(p, f, "group member, image of a geometry in a BioModel shared with the group", MEMBER, I_IN_SHARED_BM, true);
		image(p, f, "non-member, image of a geometry in a group-shared BioModel", OTHER, I_IN_SHARED_BM, false);
		image(p, f, "group member, image of a geometry in a MathModel shared with the group", MEMBER, I_IN_SHARED_MM, true);
		image(p, f, "non-member, image of a geometry in a group-shared MathModel", OTHER, I_IN_SHARED_MM, false);
		// reachable only through a private document
		image(p, f, "owner, image of a geometry in own private BioModel", OWNER, I_IN_PRIVATE_BM, true);
		image(p, f, "group member, image of a geometry in a private BioModel", MEMBER, I_IN_PRIVATE_BM, false);
		image(p, f, "other user, image of a geometry in a private BioModel", OTHER, I_IN_PRIVATE_BM, false);
		image(p, f, "anonymous, image of a geometry in a private BioModel", ANONYMOUS, I_IN_PRIVATE_BM, false);
		image(p, f, "group member, image of a geometry in a private MathModel", MEMBER, I_IN_PRIVATE_MM, false);
		image(p, f, "anonymous, image of a geometry in a private MathModel", ANONYMOUS, I_IN_PRIVATE_MM, false);
		// cross-owner
		image(p, f, "anonymous, another user's image of their geometry in a public BioModel", ANONYMOUS, I_OTHERS_IN_PUBLIC_BM, true);
		image(p, f, "group member, another user's image in a public BioModel", MEMBER, I_OTHERS_IN_PUBLIC_BM, true);
		image(p, f, "image owner, own private image", OTHER, I_OTHERS_IN_PUBLIC_BM, true);
		image(p, f, "anonymous, image of a geometry in another user's public MathModel", ANONYMOUS, I_IN_OTHERS_PUBLIC_MM, true);
		// admin and unknown keys
		image(p, f, "admin, another user's private image", ADMIN, I_PRIVATE, true);
		image(p, f, "admin (old 'special0' value), image in a private BioModel", LEGACY_ADMIN, I_IN_PRIVATE_BM, true);
		image(p, f, "admin, image that does not exist", ADMIN, S_UNKNOWN, false);
		image(p, f, "anonymous, image that does not exist", ANONYMOUS, S_UNKNOWN, false);
		image(p, f, "a public geometry's key is not an image", ANONYMOUS, G_PUBLIC, false);
	}

	/**
	 * For every logged-in fixture user and geometry, the v2 rule equals the legacy server's: the direct check
	 * ({@code DatabasePolicySQL.enforceOwnershipSelect} on {@code vc_geometry}) or the parent check
	 * ({@code GeometryTable.getParentsPermissionSQL}), as {@code GeomDbDriver.getGeometry} combines them. One deliberate
	 * difference: the legacy direct check lets a {@code vc_group} row for group 1 (private) grant a read of every
	 * private geometry (its parent check does not); v2 does not, as for documents (#2315). Compared for OWNER, MEMBER,
	 * OTHER and STRAY (who has such a row) over every fixture geometry.
	 */
	private static void checkGeometryMatchesLegacy(TestConnections db, AccessPolicy p, List<String> f) throws Exception {
		int compared = 0;
		int strayDifferences = 0;
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			for (User u : new User[]{OWNER, MEMBER, OTHER, STRAY}) {
				for (int g : GEOMETRIES) {
					KeyValue key = new KeyValue(Integer.toString(g));
					String direct = cbit.vcell.modeldb.DatabasePolicySQL.enforceOwnershipSelect(u,
							new cbit.sql.Field[]{cbit.vcell.modeldb.GeometryTable.table.id},
							new cbit.sql.Table[]{cbit.vcell.modeldb.GeometryTable.table}, null,
							cbit.vcell.modeldb.GeometryTable.table.id.getQualifiedColName() + " = " + g, null, true);
					boolean legacyDirect = hasRow(stmt, direct);
					boolean legacyParents = hasRow(stmt, cbit.vcell.modeldb.GeometryTable.getParentsPermissionSQL(key, u));
					// the difference: STRAY's vc_group row for group 1 matches every private geometry in the direct check
					boolean groupOneRow = u == STRAY && legacyDirect && privateGeometryNotOwnedBy(stmt, g, u);
					if (groupOneRow) {
						strayDifferences++;
					}
					boolean expected = legacyParents || (legacyDirect && !groupOneRow);
					check(f, "legacy equivalence: " + u.getName() + ", geometry " + g
									+ " (legacy direct " + legacyDirect + ", parents " + legacyParents + ")",
							p.canReadGeometry(u, key), expected);
					compared++;
				}
			}
		}
		check(f, "legacy equivalence compared every pair", compared == 4 * GEOMETRIES.length, true);
		check(f, "legacy: the group-1 row grants STRAY a private geometry (the documented difference is exercised)",
				strayDifferences > 0, true);
	}

	private static boolean privateGeometryNotOwnedBy(Statement stmt, int geometry, User u) throws SQLException {
		return hasRow(stmt, "SELECT 1 FROM vc_geometry WHERE id = " + geometry + " AND privacy = 1 AND ownerRef <> " + u.getID());
	}

	private static boolean hasRow(Statement stmt, String sql) throws SQLException {
		try (ResultSet rs = stmt.executeQuery(sql)) {
			return rs.next();
		}
	}

	/** Field data: owner and admins only (style §10.3, DM-17); no sharing, no anonymous read. */
	private static void checkFieldData(AccessPolicy p, List<String> f) throws DataAccessException {
		fieldData(p, f, "owner, own field data", OWNER, FD_OWNERS, true);
		fieldData(p, f, "group member of the owner's shared documents", MEMBER, FD_OWNERS, false);
		fieldData(p, f, "other user", OTHER, FD_OWNERS, false);
		fieldData(p, f, "anonymous", ANONYMOUS, FD_OWNERS, false);
		fieldData(p, f, "admin, another user's field data", ADMIN, FD_OWNERS, true);
		fieldData(p, f, "admin (old 'special0' value)", LEGACY_ADMIN, FD_OWNERS, true);
		fieldData(p, f, "admin, field data that does not exist", ADMIN, 9999, false);
		fieldData(p, f, "owner, field data that does not exist", OWNER, 9999, false);
	}

	private static void fieldData(AccessPolicy p, List<String> f, String row, User caller, int fieldData, boolean expected) throws DataAccessException {
		check(f, "field data: " + row, p.canReadFieldData(caller, new KeyValue(Integer.toString(fieldData))), expected);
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

	/** {@link AccessPolicy#rolesOf}: every claim from the database, old values included; never from the User object. */
	private static void checkRoles(AccessPolicy p, List<String> f) throws DataAccessException {
		roles(f, "admins claim", p.rolesOf(ADMIN), EnumSet.of(SPECIAL_CLAIM.admins));
		roles(f, "old 'special0' and 'publication' values", p.rolesOf(LEGACY_ADMIN),
				EnumSet.of(SPECIAL_CLAIM.admins, SPECIAL_CLAIM.publicationEditors));
		roles(f, "old 'special1' value", p.rolesOf(MEMBER), EnumSet.of(SPECIAL_CLAIM.powerUsers));
		roles(f, "a known and an unknown claim: the unknown one is left out", p.rolesOf(OTHER),
				EnumSet.of(SPECIAL_CLAIM.publicationEditors));
		roles(f, "no claim", p.rolesOf(OWNER), EnumSet.noneOf(SPECIAL_CLAIM.class));
		roles(f, "anonymous", p.rolesOf(ANONYMOUS), EnumSet.noneOf(SPECIAL_CLAIM.class));
		roles(f, "claims on the User object are ignored",
				p.rolesOf(new org.vcell.util.document.SpecialUser("owner", new KeyValue("101"),
						new SPECIAL_CLAIM[]{SPECIAL_CLAIM.admins, SPECIAL_CLAIM.powerUsers})), EnumSet.noneOf(SPECIAL_CLAIM.class));
		for (User u : new User[]{OWNER, MEMBER, OTHER, ADMIN, LEGACY_ADMIN, STRAY, ANONYMOUS}) {
			String who = u == null ? "anonymous" : u.getName();
			check(f, "rolesOf agrees with isAdmin: " + who, p.rolesOf(u).contains(SPECIAL_CLAIM.admins), p.isAdmin(u));
			check(f, "rolesOf agrees with isVCellSupport: " + who, p.rolesOf(u).contains(SPECIAL_CLAIM.vcellSupport), p.isVCellSupport(u));
		}
	}

	private static void roles(List<String> f, String row, Set<SPECIAL_CLAIM> actual, Set<SPECIAL_CLAIM> expected) {
		if (!actual.equals(expected)) {
			f.add("rolesOf: " + row + ": expected " + expected + ", got " + actual);
		}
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

	private static void geometry(AccessPolicy p, List<String> f, String row, User caller, int geometry, boolean expected) throws DataAccessException {
		check(f, "geometry: " + row, p.canReadGeometry(caller, new KeyValue(Integer.toString(geometry))), expected);
	}

	private static void image(AccessPolicy p, List<String> f, String row, User caller, int image, boolean expected) throws DataAccessException {
		check(f, "image: " + row, p.canReadImage(caller, new KeyValue(Integer.toString(image))), expected);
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

		KeyValue geometryInShared = new KeyValue(Integer.toString(G_IN_SHARED_BM));
		KeyValue imageInShared = new KeyValue(Integer.toString(I_IN_SHARED_BM));
		KeyValue privateGeometry = new KeyValue(Integer.toString(G_PRIVATE));
		assertTrue(policy.canReadResults(MEMBER, shared), label + "member reads the shared model");
		assertTrue(policy.canReadResults(ADMIN, privateSim), label + "admin reads a private model");
		assertTrue(policy.canReadGeometry(MEMBER, geometryInShared), label + "member reaches the geometry of the shared model");
		assertTrue(policy.canReadImage(MEMBER, imageInShared), label + "member reaches the image of the shared model");
		assertTrue(policy.canReadGeometry(ADMIN, privateGeometry), label + "admin reads a private geometry");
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
			assertTrue(policy.canReadGeometry(MEMBER, geometryInShared), label + "within the TTL the cached geometry decision stands");
			assertTrue(policy.canReadImage(MEMBER, imageInShared), label + "within the TTL the cached image decision stands");
			assertFalse(new AccessPolicy(db).canReadResults(MEMBER, shared), label + "a fresh policy sees the revocation at once");

			nanos.set(Duration.ofSeconds(61).toNanos());
			assertFalse(policy.canReadResults(MEMBER, shared), label + "after the TTL the revoked share is gone");
			assertFalse(policy.canReadResults(ADMIN, privateSim), label + "after the TTL the revoked admin is gone");
			assertFalse(policy.isAdmin(ADMIN), label + "after the TTL admin status is re-read");
			assertFalse(policy.canReadGeometry(MEMBER, geometryInShared), label + "after the TTL the revoked share no longer reaches the geometry");
			assertFalse(policy.canReadImage(MEMBER, imageInShared), label + "after the TTL the revoked share no longer reaches the image");
			assertFalse(policy.canReadGeometry(ADMIN, privateGeometry), label + "after the TTL the revoked admin reads no private geometry");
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
		assertTrue(fresh.canReadGeometry(MEMBER, geometryInShared), label + "member, geometry");
		assertFalse(fresh.canReadGeometry(OTHER, geometryInShared), label + "another caller, same geometry");
		assertFalse(fresh.canReadImage(ANONYMOUS, imageInShared), label + "anonymous, same image");
	}

	/**
	 * Round 8, fix 4: {@link AccessPolicy#accessChanged} (called by vcell-rest after a {@code PUT …/access} commits)
	 * forgets the changed version's decisions and those that reach through it (results, geometry, image), so a revoked
	 * share takes effect at once in this process; admin status stays cached.
	 */
	private static void accessChangedForgetsTheDecisionsItCanChange(TestConnections db) throws Exception {
		Ticker frozen = new Ticker() {
			@Override public long read() { return 0; }
		};
		AccessPolicy policy = new AccessPolicy(db, Duration.ofSeconds(60), 100, frozen);
		KeyValue sharedBioModel = new KeyValue("2002");
		KeyValue shared = new KeyValue(Integer.toString(S_SHARED));
		KeyValue geometryInShared = new KeyValue(Integer.toString(G_IN_SHARED_BM));
		KeyValue imageInShared = new KeyValue(Integer.toString(I_IN_SHARED_BM));
		String label = db.syntax + ": ";

		assertTrue(policy.canReadBioModel(MEMBER, sharedBioModel), label + "member reads the shared BioModel");
		assertTrue(policy.canReadResults(MEMBER, shared), label + "and its simulation's results");
		assertTrue(policy.canReadGeometry(MEMBER, geometryInShared), label + "and its geometry");
		assertTrue(policy.canReadImage(MEMBER, imageInShared), label + "and its image");
		assertTrue(policy.isAdmin(ADMIN), label + "admin");
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			// make the BioModel private, as a PUT …/access does; and remove the admin claim
			stmt.executeUpdate("UPDATE vc_biomodel SET privacy = 1 WHERE id = 2002");
			stmt.executeUpdate("DELETE FROM vc_specialusers WHERE userRef = 104");
		}
		try {
			assertTrue(policy.canReadBioModel(MEMBER, sharedBioModel), label + "before accessChanged the cached decision stands");
			policy.accessChanged(sharedBioModel);
			assertFalse(policy.canReadBioModel(MEMBER, sharedBioModel), label + "after accessChanged the share is revoked at once");
			assertFalse(policy.canReadResults(MEMBER, shared), label + "results reached through it too");
			assertFalse(policy.canReadGeometry(MEMBER, geometryInShared), label + "the geometry reached through it too");
			assertFalse(policy.canReadImage(MEMBER, imageInShared), label + "the image reached through it too");
			assertTrue(policy.canReadBioModel(OWNER, sharedBioModel), label + "the owner still reads it");
			assertTrue(policy.isAdmin(ADMIN), label + "admin status does not depend on a document's access: still cached");
		} finally {
			try (Connection con = db.open(); Statement stmt = con.createStatement()) {
				stmt.executeUpdate("UPDATE vc_biomodel SET privacy = 500 WHERE id = 2002");
				stmt.executeUpdate("INSERT INTO vc_specialusers VALUES (60, 'admins', 104)");
			}
		}
	}

	/**
	 * Review of round 8: a decision loaded from a read made before an access change committed, and stored after
	 * {@link AccessPolicy#accessChanged} ran (Guava's removal skips an entry still loading), is not kept for the TTL.
	 * The interleaving is forced: the load's query has run (old access: allowed) and its connection release blocks
	 * until the change is committed and {@code accessChanged} has run.
	 */
	private static void anAccessChangeDuringALoadDoesNotKeepTheStaleDecision(TestConnections db) throws Exception {
		// [0] counted down when the blocked load has run its query, [1] releases it
		AtomicReference<CountDownLatch[]> latches = new AtomicReference<>();
		ConnectionFactory blocking = new TestConnections(db.url, db.user, db.password, db.syntax) {
			@Override
			public void release(Connection con, Object lock) {
				CountDownLatch[] l = latches.getAndSet(null);   // only the first release after arming blocks
				if (l != null) {
					l[0].countDown();
					try {
						l[1].await(30, TimeUnit.SECONDS);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				}
			}
		};
		Ticker frozen = new Ticker() {
			@Override public long read() { return 0; }
		};
		AccessPolicy policy = new AccessPolicy(blocking, Duration.ofSeconds(60), 100, frozen);
		KeyValue sharedBioModel = new KeyValue("2002");
		KeyValue shared = new KeyValue(Integer.toString(S_SHARED));
		String label = db.syntax + ": ";
		assertFalse(policy.isAdmin(MEMBER), label + "the caller's admin decision is cached first, so the blocked query is the access one");
		assertFalse(policy.isVCellSupport(MEMBER), label + "and its support-staff decision (documents design Q-12)");
		try {
			for (boolean results : new boolean[]{false, true}) {   // the object's own decision, then one reaching through it
				CountDownLatch queried = new CountDownLatch(1);
				CountDownLatch proceed = new CountDownLatch(1);
				latches.set(new CountDownLatch[]{queried, proceed});
				AtomicReference<Object> inFlight = new AtomicReference<>();
				Thread load = new Thread(() -> {
					try {
						inFlight.set(results ? policy.canReadResults(MEMBER, shared) : policy.canReadBioModel(MEMBER, sharedBioModel));
					} catch (DataAccessException | RuntimeException e) {
						inFlight.set(e);
					}
				});
				load.start();
				assertTrue(queried.await(30, TimeUnit.SECONDS), label + "the load ran its query");
				try (Connection con = db.open(); Statement stmt = con.createStatement()) {
					stmt.executeUpdate("UPDATE vc_biomodel SET privacy = 1 WHERE id = 2002");
				}
				policy.accessChanged(sharedBioModel);
				proceed.countDown();
				load.join(30_000);
				String what = results ? "results reached through it" : "the BioModel";
				assertEquals(Boolean.TRUE, inFlight.get(), label + what + ": the request that began before the change gets the old answer");
				assertFalse(results ? policy.canReadResults(MEMBER, shared) : policy.canReadBioModel(MEMBER, sharedBioModel),
						label + what + ": the decision loaded across the change is not kept");
				try (Connection con = db.open(); Statement stmt = con.createStatement()) {
					stmt.executeUpdate("UPDATE vc_biomodel SET privacy = 500 WHERE id = 2002");
				}
				policy.accessChanged(sharedBioModel);
			}
		} finally {
			latches.set(null);
			try (Connection con = db.open(); Statement stmt = con.createStatement()) {
				stmt.executeUpdate("UPDATE vc_biomodel SET privacy = 500 WHERE id = 2002");
			}
		}
	}

	/**
	 * A database failure in the query that decides is thrown, and nothing is cached. The flaky connection fails only the
	 * reach statements (results, geometry, image), so the caller's admin decision (seeded first) and the geometry's and
	 * image's own-row lookups succeed, and the failure comes from the reach query of each rule, after the own row said
	 * no. The counter proves each failing statement was reached.
	 */
	private static void databaseFailureIsThrownAndNotCached(TestConnections db) throws Exception {
		AtomicBoolean fail = new AtomicBoolean(false);
		AtomicInteger failed = new AtomicInteger();
		Set<String> failing = Set.of(AccessPolicy.REACH, AccessPolicy.GEOMETRY_REACH, AccessPolicy.IMAGE_REACH);
		ConnectionFactory flaky = new TestConnections(db.url, db.user, db.password, db.syntax) {
			@Override
			public Connection getConnection(Object lock) throws SQLException {
				Connection real = super.getConnection(lock);
				return (Connection) java.lang.reflect.Proxy.newProxyInstance(Connection.class.getClassLoader(),
						new Class<?>[]{Connection.class}, (proxy, method, args) -> {
							if (fail.get() && method.getName().equals("prepareStatement") && failing.contains(args[0])) {
								failed.incrementAndGet();
								throw new SQLException("database unavailable (test)");
							}
							try {
								return method.invoke(real, args);
							} catch (java.lang.reflect.InvocationTargetException e) {
								throw e.getCause();
							}
						});
			}
		};
		AccessPolicy policy = new AccessPolicy(flaky);
		KeyValue shared = new KeyValue(Integer.toString(S_SHARED));
		KeyValue geometry = new KeyValue(Integer.toString(G_IN_SHARED_BM)); // private itself: decided by the reach query
		KeyValue image = new KeyValue(Integer.toString(I_IN_SHARED_BM));    // private itself: decided by the reach query
		String label = db.syntax + ": ";

		assertFalse(policy.isAdmin(MEMBER), label + "the caller's admin decision is cached before the failure");
		fail.set(true);
		assertThrows(DataAccessException.class, () -> policy.canReadResults(MEMBER, shared), label + "results: failure is thrown, not a decision");
		assertEquals(1, failed.get(), label + "results: the reach query was reached");
		assertThrows(DataAccessException.class, () -> policy.canReadGeometry(MEMBER, geometry), label + "geometry: failure is thrown");
		assertEquals(2, failed.get(), label + "geometry: the reach query was reached (after its own row)");
		assertThrows(DataAccessException.class, () -> policy.canReadImage(MEMBER, image), label + "image: failure is thrown");
		assertEquals(3, failed.get(), label + "image: the reach query was reached (after its own row)");
		fail.set(false);
		assertTrue(policy.canReadResults(MEMBER, shared), label + "results: the failure was not cached");
		assertTrue(policy.canReadGeometry(MEMBER, geometry), label + "geometry: the failure was not cached");
		assertTrue(policy.canReadImage(MEMBER, image), label + "image: the failure was not cached");
	}

	/**
	 * {@link AccessPolicy#rolesOf} uses {@link AccessPolicy#isAdmin}'s cache (ID-8): a cold cache is one query for every
	 * claim, a second read none, and {@code isAdmin} is then answered from the same entry; within the TTL a revoked
	 * claim still shows, and {@link AccessPolicy#rolesChanged} forgets that user's claims (and only theirs) at once.
	 */
	private static void rolesShareTheClaimCacheAndRolesChangedForgetsThem(TestConnections db) throws Exception {
		AtomicInteger connections = new AtomicInteger();
		ConnectionFactory counting = new TestConnections(db.url, db.user, db.password, db.syntax) {
			@Override
			public Connection getConnection(Object lock) throws SQLException {
				connections.incrementAndGet();
				return super.getConnection(lock);
			}
		};
		Ticker frozen = new Ticker() {
			@Override public long read() { return 0; }
		};
		AccessPolicy policy = new AccessPolicy(counting, Duration.ofSeconds(60), 100, frozen);
		String label = db.syntax + ": ";

		assertEquals(EnumSet.of(SPECIAL_CLAIM.admins), policy.rolesOf(ADMIN), label + "admin's roles");
		assertEquals(1, connections.get(), label + "a cold cache reads every claim in one query");
		assertEquals(EnumSet.of(SPECIAL_CLAIM.admins), policy.rolesOf(ADMIN), label + "admin's roles again");
		assertTrue(policy.isAdmin(ADMIN), label + "isAdmin");
		assertEquals(1, connections.get(), label + "the second read and isAdmin are answered from the cache");
		assertEquals(EnumSet.of(SPECIAL_CLAIM.publicationEditors), policy.rolesOf(OTHER), label + "another user's roles");
		try (Connection con = db.open(); Statement stmt = con.createStatement()) {
			stmt.executeUpdate("DELETE FROM vc_specialusers WHERE userRef IN (103, 104)");
		}
		try {
			assertEquals(EnumSet.of(SPECIAL_CLAIM.admins), policy.rolesOf(ADMIN), label + "within the TTL the cached claims stand");
			policy.rolesChanged(ADMIN);
			assertEquals(EnumSet.noneOf(SPECIAL_CLAIM.class), policy.rolesOf(ADMIN), label + "rolesChanged: the claims are re-read");
			assertFalse(policy.isAdmin(ADMIN), label + "rolesChanged: isAdmin is re-read too (the same entry)");
			assertEquals(EnumSet.of(SPECIAL_CLAIM.publicationEditors), policy.rolesOf(OTHER),
					label + "rolesChanged forgets only that user's claims");
		} finally {
			try (Connection con = db.open(); Statement stmt = con.createStatement()) {
				stmt.executeUpdate("INSERT INTO vc_specialusers VALUES (60, 'admins', 104)");
				stmt.executeUpdate("INSERT INTO vc_specialusers VALUES (62, 'publicationEditors', 103)");
				stmt.executeUpdate("INSERT INTO vc_specialusers VALUES (63, 'someFutureClaim', 103)");
			}
		}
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
			stmt.executeUpdate("CREATE TABLE vc_image (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_geometry (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, imageRef " + n + " REFERENCES vc_image(id))");
			stmt.executeUpdate("CREATE TABLE vc_math (id " + n + " PRIMARY KEY, geometryRef " + n + " NOT NULL REFERENCES vc_geometry(id))");
			stmt.executeUpdate("CREATE TABLE vc_simcontext (id " + n + " PRIMARY KEY, geometryRef " + n + " NOT NULL REFERENCES vc_geometry(id))");
			// name: read only by the legacy parent query (GeometryTable.getParentsPermissionSQL); mathRef nullable in the stand-in
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, name " + v + " DEFAULT 'd' NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_mathmodel (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id), privacy " + n + " NOT NULL, name " + v + " DEFAULT 'd' NOT NULL, mathRef " + n + " REFERENCES vc_math(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsimcontext (id " + n + " PRIMARY KEY, biomodelRef " + n + " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE, simContextRef " + n + " NOT NULL REFERENCES vc_simcontext(id))");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (id " + n + " PRIMARY KEY, biomodelRef " + n + " NOT NULL REFERENCES vc_biomodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			stmt.executeUpdate("CREATE TABLE vc_externaldata (id " + n + " PRIMARY KEY, ownerRef " + n + " NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate("CREATE TABLE vc_mathmodelsim (id " + n + " PRIMARY KEY, mathmodelRef " + n + " NOT NULL REFERENCES vc_mathmodel(id) ON DELETE CASCADE, simRef " + n + " NOT NULL REFERENCES vc_simulation(id))");
			// as SQLCreateAllTables creates them
			stmt.executeUpdate("CREATE INDEX grp_grpid ON vc_group(groupid)");
			stmt.executeUpdate("CREATE INDEX vc_biomodelsim_simref ON vc_biomodelsim(simRef)");
			stmt.executeUpdate("CREATE INDEX vc_mathmodelsim_simref ON vc_mathmodelsim(simRef)");
			stmt.executeUpdate("CREATE INDEX vc_simulation_prntsimref ON vc_simulation(parentSimRef)");
			stmt.executeUpdate("CREATE INDEX geom_imageref ON vc_geometry(imageRef)");
			stmt.executeUpdate("CREATE INDEX mathdesc_geomref ON vc_math(geometryRef)");
			stmt.executeUpdate("CREATE INDEX vc_bmsimcont_simcontextref ON vc_biomodelsimcontext(simContextRef)");
			stmt.executeUpdate("CREATE INDEX vc_simcontext_geometryref ON vc_simcontext(geometryRef)");
			stmt.executeUpdate("CREATE INDEX vc_mathmodel_mathref ON vc_mathmodel(mathRef)");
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
			s.executeUpdate("INSERT INTO vc_externaldata VALUES (" + FD_OWNERS + ", 101)");   // field data owned by OWNER
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (61, 'special0', 105)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (62, 'publicationEditors', 103)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (63, 'someFutureClaim', 103)");
			// old claim values: they show in rolesOf, and authorize nothing in this policy
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (64, 'special1', 102)");
			s.executeUpdate("INSERT INTO vc_specialusers VALUES (65, 'publication', 105)");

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

			// images (id, owner, privacy)
			for (int i : new int[]{7001, 7004, 7005, 7006, 7007, 7008, 7009, 7010, 7012, 7013, 7014}) {
				s.executeUpdate("INSERT INTO vc_image VALUES (" + i + ", 101, 1)");
			}
			s.executeUpdate("INSERT INTO vc_image VALUES (7002, 101, 0)");
			s.executeUpdate("INSERT INTO vc_image VALUES (7003, 101, 500)");
			s.executeUpdate("INSERT INTO vc_image VALUES (7011, 103, 1)");
			// geometries (id, owner, privacy, image)
			geometry(s, G_PRIVATE, 101, 1, I_VIA_PRIVATE_GEOMETRY);
			geometry(s, G_PUBLIC, 101, 0, I_VIA_PUBLIC_GEOMETRY);
			geometry(s, G_SHARED, 101, 500, I_VIA_SHARED_GEOMETRY);
			geometry(s, G_IN_PUBLIC_BM, 101, 1, I_IN_PUBLIC_BM);
			geometry(s, G_IN_SHARED_BM, 101, 1, I_IN_SHARED_BM);
			geometry(s, G_IN_PRIVATE_BM, 101, 1, I_IN_PRIVATE_BM);
			geometry(s, G_IN_PUBLIC_MM, 101, 1, I_IN_PUBLIC_MM);
			geometry(s, G_IN_SHARED_MM, 101, 1, I_IN_SHARED_MM);
			geometry(s, G_IN_PRIVATE_MM, 101, 1, I_IN_PRIVATE_MM);
			geometry(s, G_OTHERS_IN_PUBLIC_BM, 103, 1, I_OTHERS_IN_PUBLIC_BM);
			geometry(s, G_OTHERS_IN_PRIVATE_BM, 103, 1, null);
			geometry(s, G_IN_V1_AND_V2, 101, 1, null);
			geometry(s, G_IN_V2_ONLY, 101, 1, null);
			geometry(s, G_IN_OTHERS_PUBLIC_MM, 101, 1, I_IN_OTHERS_PUBLIC_MM);
			geometry(s, G_UNLINKED_ROWS, 101, 1, null);
			geometry(s, G_STRAY, 101, 1, null);
			// applications (vc_simcontext, key = geometry + 2000) and math descriptions (vc_math, key = geometry + 3000)
			for (int g : new int[]{G_IN_PUBLIC_BM, G_IN_SHARED_BM, G_IN_PRIVATE_BM, G_OTHERS_IN_PUBLIC_BM, G_OTHERS_IN_PRIVATE_BM,
					G_IN_V1_AND_V2, G_IN_V2_ONLY, G_UNLINKED_ROWS, G_STRAY}) {
				s.executeUpdate("INSERT INTO vc_simcontext VALUES (" + (g + 2000) + ", " + g + ")");
			}
			for (int g : new int[]{G_IN_PUBLIC_MM, G_IN_SHARED_MM, G_IN_PRIVATE_MM, G_IN_OTHERS_PUBLIC_MM, G_UNLINKED_ROWS}) {
				s.executeUpdate("INSERT INTO vc_math VALUES (" + (g + 3000) + ", " + g + ")");
			}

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
			// BioModel applications (vc_biomodelsimcontext 85xx): BioModel -> application (geometry + 2000)
			link(s, "vc_biomodelsimcontext", 8501, 2003, G_IN_PUBLIC_BM + 2000);
			link(s, "vc_biomodelsimcontext", 8502, 2002, G_IN_SHARED_BM + 2000);
			link(s, "vc_biomodelsimcontext", 8503, 2001, G_IN_PRIVATE_BM + 2000);
			link(s, "vc_biomodelsimcontext", 8504, 2003, G_OTHERS_IN_PUBLIC_BM + 2000);
			link(s, "vc_biomodelsimcontext", 8505, 2001, G_OTHERS_IN_PRIVATE_BM + 2000);
			link(s, "vc_biomodelsimcontext", 8506, 2003, G_IN_V1_AND_V2 + 2000);
			link(s, "vc_biomodelsimcontext", 8507, 2004, G_IN_V1_AND_V2 + 2000);
			link(s, "vc_biomodelsimcontext", 8508, 2004, G_IN_V2_ONLY + 2000);
			link(s, "vc_biomodelsimcontext", 8509, 2010, G_STRAY + 2000);

			// MathModels
			doc(s, "vc_mathmodel", 3001, 0);
			doc(s, "vc_mathmodel", 3002, 500);
			doc(s, "vc_mathmodel", 3003, 1);
			doc(s, "vc_mathmodel", 3004, 0);
			doc(s, "vc_mathmodel", 3005, 103, 0);  // OTHER's public MathModel
			// MathModel -> math description (geometry + 3000)
			mathOf(s, 3001, G_IN_PUBLIC_MM + 3000);
			mathOf(s, 3002, G_IN_SHARED_MM + 3000);
			mathOf(s, 3003, G_IN_PRIVATE_MM + 3000);
			mathOf(s, 3005, G_IN_OTHERS_PUBLIC_MM + 3000);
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
		s.executeUpdate("INSERT INTO " + table + " (id, ownerRef, privacy) VALUES (" + id + ", " + owner + ", " + privacy + ")");
	}

	private static void mathOf(Statement s, int mathModel, int math) throws SQLException {
		s.executeUpdate("UPDATE vc_mathmodel SET mathRef = " + math + " WHERE id = " + mathModel);
	}

	private static void geometry(Statement s, int id, int owner, int privacy, Integer image) throws SQLException {
		s.executeUpdate("INSERT INTO vc_geometry VALUES (" + id + ", " + owner + ", " + privacy + ", " + (image == null ? "NULL" : image.toString()) + ")");
	}

	private static void link(Statement s, String table, int id, int doc, int sim) throws SQLException {
		s.executeUpdate("INSERT INTO " + table + " VALUES (" + id + ", " + doc + ", " + sim + ")");
	}

	private static User user(String name, int key) {
		return new User(name, new KeyValue(Integer.toString(key)));
	}

	/**
	 * One shared auto-commit connection for the policy, kept open across calls (opening one per check exhausts Oracle
	 * Free's listener with the full matrix: ORA-12516). {@link #open()} still gives a separate connection for fixtures.
	 */
	static class TestConnections implements ConnectionFactory {
		final String url, user, password;
		final DatabaseSyntax syntax;
		private Connection shared;

		TestConnections(String url, String user, String password, DatabaseSyntax syntax) {
			this.url = url; this.user = user; this.password = password; this.syntax = syntax;
		}

		Connection open() throws SQLException {
			Connection con = DriverManager.getConnection(url, user, password);
			con.setAutoCommit(true);
			return con;
		}

		@Override public synchronized Connection getConnection(Object lock) throws SQLException {
			if (shared == null || shared.isClosed()) {
				shared = open();
			}
			return shared;
		}
		@Override public void release(Connection con, Object lock) { }
		@Override public void failed(Connection con, Object lock) { }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { throw new UnsupportedOperationException(); }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}
}
