package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.api.dto.documents.ReferencingDocument;
import org.vcell.api.mapping.documents.ReferencingDocumentMapper;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VersionableFamily;
import org.vcell.util.document.VersionableRelationship;
import org.vcell.util.document.VersionableType;

import cbit.sql.Table;
import cbit.vcell.modeldb.ReferencingDocumentsQuery.Position;
import cbit.vcell.modeldb.ReferencingDocumentsQuery.Row;
import cbit.vcell.modeldb.ReferencingDocumentsQuery.Target;

/**
 * The flattened reference query ({@link ReferencingDocumentsQuery}, docs/api-v2-database-families-design.md §2.8,
 * build step 5) on Oracle and PostgreSQL, on the real tables ({@link Table#getCreateSQL}):
 * <ul>
 *   <li><b>Equivalence with the RPC walk.</b> For every geometry and field data of the fixture, the rows and
 *       {@code hasUnlinkedReferences} equal what RPC's walk gives ({@link DbDriver#getAllReferences}, merged per math
 *       description for field data as {@code DBTopLevel.findReferences} does, flattened by
 *       {@link ReferencingDocumentMapper}, the desktop dialogs' rule). Cases: several applications of one version,
 *       an application that reaches the geometry only through its math (not listed), branch descendants two levels
 *       deep, a math branched from one that uses the geometry (not listed), cross-owner and shared versions, an
 *       application no BioModel links, field data used through a branched math.</li>
 *   <li><b>Keyset paging</b> with the expanded comparison: reading every page with 1, 2 and 3 rows per page gives the
 *       full list, in key order, with no row skipped or repeated, where three applications share one
 *       {@code (savedAt, documentId)} and two versions share one {@code savedAt}.</li>
 *   <li><b>Plans</b> (PostgreSQL): which lookups an index serves.</li>
 * </ul>
 * <p>On PostgreSQL the walk's {@code Version.getDate()} keeps only the day ({@code VersionTable.getDate} reads a
 * {@code timestamp} with {@code getDate}), so dates are compared by day there and exactly on Oracle.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image. Set
 * {@code -DreferencingDocumentsTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
@ResourceLock("jvmDefaultTimeZone") // daylightSavingGap sets the JVM's default zone; tests that do take this lock
public class ReferencingDocumentsSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	static final long OWNER = 101, MEMBER = 102, OTHER = 103;
	static final User OWNER_USER = new User("owner", new KeyValue("101"));
	static final long PUBLIC = 0, PRIVATE = 1, GROUP = 500;

	// geometries
	static final long T = 6001;              // the geometry most cases ask about
	static final long T_BRANCH = 6002;       // versionPRef = T (owner OTHER)
	static final long T_BRANCH2 = 6003;      // versionPRef = T_BRANCH
	static final long G_OTHER = 6004;        // unrelated to T; field data's math uses it
	static final long G_ORPHAN = 6005;       // used only by an application no BioModel links
	static final long G_NONE = 6006;         // nothing refers to it
	static final long G_MATH_ONLY = 6007;    // used only by a math no MathModel or application uses
	static final long G_DST = 6008;          // used by versions saved around New York's 2026 spring-forward gap
	static final long[] GEOMETRIES = {T, T_BRANCH, T_BRANCH2, G_OTHER, G_ORPHAN, G_NONE, G_MATH_ONLY};
	// field data
	static final long X = 401;               // used through math 9101 and its branch 9102
	static final long X_UNLINKED = 402;      // linked by math 9103, which nothing uses
	static final long X_NONE = 403;          // no math links it
	static final long[] FIELD_DATA = {X, X_UNLINKED, X_NONE};

	static final LocalDateTime D0 = LocalDateTime.of(2026, 1, 9, 8, 30, 0);
	static final LocalDateTime D1 = LocalDateTime.of(2026, 1, 10, 10, 0, 0);
	static final LocalDateTime D2 = LocalDateTime.of(2026, 1, 11, 11, 15, 30);
	static final LocalDateTime D3 = LocalDateTime.of(2026, 1, 12, 12, 0, 1);

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("referencingDocumentsTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (referencingDocumentsTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE);
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES);
			postgresPlans(con);
		}
	}

	/** The engine the fixture helpers write to (dates are bound per engine, as the query binds them). */
	private static DatabaseSyntax fixtureSyntax;

	private static void checkAll(Connection con, DatabaseSyntax syntax) throws Exception {
		fixtureSyntax = syntax;
		con.setAutoCommit(true);
		createTables(con, syntax);
		insertFixtures(con);
		List<String> failures = new ArrayList<>();
		for (long g : GEOMETRIES) {
			equivalent(con, syntax, Target.GEOMETRY, g, failures);
		}
		for (long x : FIELD_DATA) {
			equivalent(con, syntax, Target.FIELD_DATA, x, failures);
		}
		assertTrue(failures.isEmpty(), syntax + ": " + failures.size() + " differences from the walk:\n  " + String.join("\n  ", failures));

		// the cases spelled out, so a wrong walk cannot make a wrong query pass
		assertEquals(List.of(
						"biomodel 2005 other app=branch2 app",
						"mathmodel 3002 other app=null",
						"mathmodel 3001 owner app=null",
						"biomodel 2006 owner app=app A",
						"biomodel 2002 owner app=same-time app",
						"biomodel 2001 owner app=app C",
						"biomodel 2001 owner app=app B",
						"biomodel 2001 owner app=app A",
						"biomodel 2004 other app=other's app",
						"biomodel 2004 other app=branch app"),
				describe(ReferencingDocumentsQuery.page(con, syntax, Target.GEOMETRY, T, null, 100).rows()),
				syntax + ": rows for T, in key order");
		assertEquals(List.of("biomodel 2102 other app=branched app", "mathmodel 3102 owner app=null",
						"mathmodel 3101 owner app=null", "biomodel 2101 owner app=fd app"),
				describe(ReferencingDocumentsQuery.page(con, syntax, Target.FIELD_DATA, X, null, 100).rows()),
				syntax + ": rows for field data X, in key order");

		duplicateLinkRow(con, syntax);
		paging(con, syntax, Target.GEOMETRY, T);
		paging(con, syntax, Target.GEOMETRY, G_OTHER);
		paging(con, syntax, Target.FIELD_DATA, X);

		assertEquals(new KeyValue(String.valueOf(OWNER)), ReferencingDocumentsQuery.ownerOf(con, Target.GEOMETRY, T));
		assertEquals(new KeyValue(String.valueOf(OTHER)), ReferencingDocumentsQuery.ownerOf(con, Target.GEOMETRY, T_BRANCH));
		assertEquals(new KeyValue(String.valueOf(OWNER)), ReferencingDocumentsQuery.ownerOf(con, Target.FIELD_DATA, X));
		assertEquals(null, ReferencingDocumentsQuery.ownerOf(con, Target.GEOMETRY, 99999));

		daylightSavingGap(con, syntax);
	}

	/**
	 * vc_biomodelsimcontext has no unique constraint on (biomodelRef, simContextRef): the fixture links application
	 * 8007 to BioModel 2002 twice. The row comes back once, but the database's count includes both, so a reader that
	 * asked for two rows does not mistake the read for the last one.
	 */
	private static void duplicateLinkRow(Connection con, DatabaseSyntax syntax) throws SQLException {
		Position before2002 = new Position(D1, 2006, 8001);   // the row just before 2002's in key order
		ReferencingDocumentsQuery.Batch batch = ReferencingDocumentsQuery.page(con, syntax, Target.GEOMETRY, T, before2002, 2);
		assertEquals(List.of("biomodel 2002 owner app=same-time app"), describe(batch.rows()), syntax + ": the duplicate comes back once");
		assertEquals(2, batch.rawCount(), syntax + ": the database's count includes the duplicate");
	}

	/**
	 * Pods run with -Duser.timezone=America/New_York (#2335). A version saved at 02:30 on 2026-03-08, in New York's
	 * spring-forward gap, keeps its stored wall-clock time: read and bound as LocalDateTime, never through
	 * java.sql.Timestamp, which moves it to 03:30 and makes paging repeat the row saved at 03:15.
	 */
	private static void daylightSavingGap(Connection con, DatabaseSyntax syntax) throws SQLException {
		java.util.TimeZone saved = java.util.TimeZone.getDefault();
		java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("America/New_York"));
		try {
			LocalDateTime gap = LocalDateTime.of(2026, 3, 8, 2, 30, 0);
			geometry(con, G_DST, "dst", OWNER, null);
			math(con, 9201, G_DST, null);
			app(con, 8201, "after", G_DST, 9201);
			app(con, 8202, "in the gap", G_DST, 9201);
			app(con, 8203, "before", G_DST, 9201);
			bioModel(con, 2201, "after the gap", OWNER, PRIVATE, LocalDateTime.of(2026, 3, 8, 3, 15, 0), 8201);
			bioModel(con, 2202, "in the gap", OWNER, PRIVATE, gap, 8202);
			bioModel(con, 2203, "before the gap", OWNER, PRIVATE, LocalDateTime.of(2026, 3, 8, 1, 45, 0), 8203);
			List<Row> all = ReferencingDocumentsQuery.page(con, syntax, Target.GEOMETRY, G_DST, null, 100).rows();
			assertEquals(List.of(2201L, 2202L, 2203L), all.stream().map(r -> r.position().documentId()).toList(), syntax + ": order " + all);
			assertEquals(gap, all.get(1).position().savedAt(), syntax + ": the wall-clock time in the gap is kept");
			paging(con, syntax, Target.GEOMETRY, G_DST);
		} finally {
			java.util.TimeZone.setDefault(saved);
		}
	}

	// ------------------------------------------------------------------------------------------------------
	// equivalence with the walk
	// ------------------------------------------------------------------------------------------------------

	private static void equivalent(Connection con, DatabaseSyntax syntax, Target target, long key, List<String> failures) throws Exception {
		VersionableFamily family = walk(con, syntax, target, key);
		List<ReferencingDocument> walkRows = new ArrayList<>(ReferencingDocumentMapper.toDto(family));
		boolean walkUnlinked = ReferencingDocumentMapper.hasUnlinkedReferences(family, walkRows, target == Target.FIELD_DATA);

		List<Row> rows = ReferencingDocumentsQuery.page(con, syntax, target, key, null, 1000).rows();
		boolean sqlUnlinked = rows.isEmpty() && ReferencingDocumentsQuery.hasDependants(con, target, key);

		String what = target + " " + key;
		List<String> expected = walkRows.stream().map(d -> tuple(d, syntax)).sorted().toList();
		List<String> actual = rows.stream().map(r -> tuple(r, syntax)).sorted().toList();
		if (!expected.equals(actual)) {
			failures.add(what + ": walk " + expected + " but SQL " + actual);
		}
		if (walkUnlinked != sqlUnlinked) {
			failures.add(what + ": hasUnlinkedReferences walk " + walkUnlinked + " but SQL " + sqlUnlinked);
		}
	}

	/** RPC's walk, as {@code DBTopLevel.findReferences} runs it, without its sweep and its all-or-nothing permission check. */
	private static VersionableFamily walk(Connection con, DatabaseSyntax syntax, Target target, long key) throws Exception {
		if (target == Target.GEOMETRY) {
			return DbDriver.getAllReferences(con, syntax, VersionableType.Geometry, new KeyValue(String.valueOf(key)));
		}
		KeyValue[] mathKeys = DbDriver.getMathDescKeysForExternalData(con, OWNER_USER, new KeyValue(String.valueOf(key)));
		VersionableFamily merged = null;
		for (KeyValue mathKey : mathKeys) {
			VersionableFamily vf = DbDriver.getAllReferences(con, syntax, VersionableType.MathDescription, mathKey);
			if (merged == null) {
				merged = vf;
			} else {
				for (VersionableRelationship r : vf.getDependantRelationships()) {
					merged.addDependantRelationship(r);
				}
			}
		}
		return merged; // null when no math links it, as findReferences answers null
	}

	private static String tuple(ReferencingDocument d, DatabaseSyntax syntax) {
		LocalDateTime local = LocalDateTime.ofInstant(d.savedAt().toInstant(), ZoneId.systemDefault());
		return d.kind().value() + " " + d.documentId() + " " + d.name() + " " + d.ownerName() + " app=" + d.applicationName()
				+ " at=" + (syntax == DatabaseSyntax.POSTGRES ? local.toLocalDate().toString() : local.toString());
	}

	private static String tuple(Row r, DatabaseSyntax syntax) {
		LocalDateTime local = r.position().savedAt();
		return (r.bioModel() ? "biomodel" : "mathmodel") + " " + r.position().documentId() + " " + r.name() + " " + r.ownerName()
				+ " app=" + r.applicationName()
				+ " at=" + (syntax == DatabaseSyntax.POSTGRES ? local.toLocalDate().toString() : local.toString());
	}

	private static List<String> describe(List<Row> rows) {
		return rows.stream().map(r -> (r.bioModel() ? "biomodel " : "mathmodel ") + r.position().documentId() + " "
				+ r.ownerName() + " app=" + r.applicationName()).toList();
	}

	// ------------------------------------------------------------------------------------------------------
	// keyset paging
	// ------------------------------------------------------------------------------------------------------

	private static final Comparator<Position> KEY_ORDER = Comparator.comparing(Position::savedAt)
			.thenComparingLong(Position::documentId).thenComparingLong(Position::applicationId).reversed();

	private static void paging(Connection con, DatabaseSyntax syntax, Target target, long key) throws SQLException {
		List<Row> all = ReferencingDocumentsQuery.page(con, syntax, target, key, null, 1000).rows();
		assertTrue(all.size() >= 3, "fixture: several rows for " + target + " " + key);
		for (int i = 1; i < all.size(); i++) {
			assertTrue(KEY_ORDER.compare(all.get(i - 1).position(), all.get(i).position()) < 0,
					syntax + ": strictly descending keys at " + i + ": " + all);
		}
		for (int perPage = 1; perPage <= 3; perPage++) {   // the DST fixture has 3 rows
			List<Row> read = new ArrayList<>();
			Position after = null;
			for (int pages = 0; pages < 100; pages++) {
				ReferencingDocumentsQuery.Batch batch = ReferencingDocumentsQuery.page(con, syntax, target, key, after, perPage);
				read.addAll(batch.rows());
				// the end is the database's count: a duplicated link row is one row in rows() but two in rawCount()
				if (batch.rawCount() < perPage) {
					break;
				}
				after = batch.rows().get(batch.rows().size() - 1).position();
			}
			assertEquals(all, read, syntax + ": " + target + " " + key + " read " + perPage + " per page: no row skipped or repeated");
		}
	}

	// ------------------------------------------------------------------------------------------------------
	// plans (PostgreSQL)
	// ------------------------------------------------------------------------------------------------------

	/**
	 * The page queries on PostgreSQL with 20,000 unrelated rows per table, analyzed, and sequential scans disabled, so
	 * the plan shows which lookups an index can serve. With the indexes {@code SQLCreateAllTables} declares plus the three
	 * that prod has (checked 2026-12-01) and a parallel PR declares, created here for the test only
	 * ({@code vc_simcontext(geometryRef)}, {@code vc_biomodelsimcontext(simContextRef)}, {@code vc_mathmodel(mathRef)}):
	 * <ul>
	 *   <li>geometry: every table is read through an index condition except {@code vc_geometry} in the recursive branch
	 *       ({@code versionPRef} has no index anywhere: the walk scans it the same way, once per node it visits);</li>
	 *   <li>field data: the same for {@code vc_math} ({@code versionPRef}), plus {@code vc_mathdescextdata} (its unique
	 *       constraint leads with {@code mathDescRef}) and {@code vc_simcontext} (no index on {@code mathRef}; the walk
	 *       scans it too).</li>
	 * </ul>
	 * Without the three indexes, {@code vc_simcontext}, {@code vc_biomodelsimcontext} and {@code vc_mathmodel} are read
	 * without one (the control).
	 */
	private static void postgresPlans(Connection con) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE INDEX mathdesc_geomref ON vc_math(geometryRef)");   // declared in SQLCreateAllTables
			stmt.executeUpdate("INSERT INTO vc_geometry (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, dimension, originX, originY, originZ, extentRef)"
					+ " SELECT 100000 + i, 'g' || i, 101, 1, now(), 0, 100000 + i, 3, 0, 0, 0, 1 FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_math (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, geometryRef, language)"
					+ " SELECT 200000 + i, 'm' || i, 101, 1, now(), 0, 200000 + i, 100000 + i, 'x' FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_simcontext (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef, modelRef, geometryRef)"
					+ " SELECT 300000 + i, 'a' || i, 101, 1, now(), 0, 300000 + i, 200000 + i, 11, 100000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_biomodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, modelRef)"
					+ " SELECT 400000 + i, 'b' || i, 101, 1, now(), 0, 400000 + i, 11 FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef)"
					+ " SELECT 500000 + i, 400000 + i, 300000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_mathmodel (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, mathRef)"
					+ " SELECT 600000 + i, 'mm' || i, 101, 1, now(), 0, 600000 + i, 200000 + i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_externaldata (id, ownerRef, externaldataname) SELECT 700000 + i, 101, 'x' || i FROM generate_series(1, 20000) i");
			stmt.executeUpdate("INSERT INTO vc_mathdescextdata (id, mathDescRef, extDataRef) SELECT 800000 + i, 200000 + i, 700000 + i FROM generate_series(1, 20000) i");
			stmt.execute("ANALYZE");
			stmt.execute("SET enable_seqscan = off");

			Set<String> unindexedLinks = Set.of("vc_simcontext", "vc_biomodelsimcontext", "vc_mathmodel");
			String geometryBefore = explain(con, Target.GEOMETRY, T);
			assertTrue(readWithoutIndexCondition(geometryBefore).containsAll(unindexedLinks),
					"control, declared indexes only: the three link lookups have no index:\n" + geometryBefore);
			try {
				stmt.executeUpdate("CREATE INDEX test_simcontext_geomref ON vc_simcontext(geometryRef)");
				stmt.executeUpdate("CREATE INDEX test_bmsimcontext_scref ON vc_biomodelsimcontext(simContextRef)");
				stmt.executeUpdate("CREATE INDEX test_mathmodel_mathref ON vc_mathmodel(mathRef)");
				stmt.execute("ANALYZE");
				String geometryAfter = explain(con, Target.GEOMETRY, T);
				assertEquals(Set.of("vc_geometry"), readWithoutIndexCondition(geometryAfter),
						"geometry: only the versionPRef recursion reads without an index:\n" + geometryAfter);
				for (String index : new String[]{"test_simcontext_geomref", "test_bmsimcontext_scref", "test_mathmodel_mathref",
						"mathdesc_geomref", "vc_geometry_pkey", "vc_biomodel_pkey", "vc_userinfo_pkey"}) {
					assertTrue(geometryAfter.contains(index), index + " used:\n" + geometryAfter);
				}
				assertFalse(geometryAfter.contains("::numeric"), "no cast:\n" + geometryAfter);
				String fieldData = explain(con, Target.FIELD_DATA, X);
				assertEquals(Set.of("vc_math", "vc_simcontext"), readWithoutIndexCondition(fieldData),
						"field data: versionPRef and simcontext.mathRef have no index:\n" + fieldData);
				// extDataRef is the second column of md_ed_unq (mathDescRef, extDataRef): the plan shows an Index Cond, but
				// on a non-leading column, so the whole index is read (a small table: one row per math and field data link)
				assertTrue(fieldData.contains("Index Only Scan using md_ed_unq"), "field data: md_ed_unq read in full:\n" + fieldData);
				assertTrue(fieldData.contains("test_bmsimcontext_scref") && fieldData.contains("test_mathmodel_mathref"),
						"field data uses the link indexes:\n" + fieldData);
			} finally {
				stmt.executeUpdate("DROP INDEX IF EXISTS test_simcontext_geomref");
				stmt.executeUpdate("DROP INDEX IF EXISTS test_bmsimcontext_scref");
				stmt.executeUpdate("DROP INDEX IF EXISTS test_mathmodel_mathref");
				stmt.execute("SET enable_seqscan = on");
			}
		}
	}

	private static String explain(Connection con, Target target, long key) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("EXPLAIN " + ReferencingDocumentsQuery.pageSql(DatabaseSyntax.POSTGRES, target, true))) {
			Timestamp at = Timestamp.valueOf(D3);
			ps.setLong(1, key);
			ps.setTimestamp(2, at);
			ps.setTimestamp(3, at);
			ps.setLong(4, 99999);
			ps.setTimestamp(5, at);
			ps.setLong(6, 99999);
			ps.setLong(7, 99999);
			ps.setInt(8, 101);
			StringBuilder sb = new StringBuilder();
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					sb.append(rs.getString(1)).append('\n');
				}
			}
			return sb.toString();
		}
	}

	/** Tables read by a {@code Seq Scan}, or by an index scan without an {@code Index Cond} (as AccessPolicySqlTest). */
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

	// ------------------------------------------------------------------------------------------------------
	// tables and fixtures
	// ------------------------------------------------------------------------------------------------------

	private static void createTables(Connection con, DatabaseSyntax syntax) throws SQLException {
		Table[] tables = {UserTable.table, GroupTable.table, ExtentTable.table, ImageTable.table, GeometryTable.table,
				MathDescTable.table, ModelTable.table, SimContextTable.table, BioModelTable.table,
				BioModelSimContextLinkTable.table, MathModelTable.table, ExternalDataTable.table,
				MathDescExternalDataLinkTable.table};
		try (Statement stmt = con.createStatement()) {
			for (Table t : tables) {
				stmt.executeUpdate(t.getCreateSQL(syntax));
			}
		}
	}

	private static void insertFixtures(Connection con) throws SQLException {
		for (long[] u : new long[][]{{OWNER}, {MEMBER}, {OTHER}}) {
			String name = u[0] == OWNER ? "owner" : u[0] == MEMBER ? "member" : "other";
			exec(con, "INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
					+ " VALUES (?, ?, 'x', 'x', 'x', 'x', ?, 'x')", u[0], name, Timestamp.valueOf(D0));
		}
		exec(con, "INSERT INTO vc_group (id, groupid, userRef, isHiddenFromOwner, groupMemberHash) VALUES (1, ?, ?, 0, ?)", GROUP, MEMBER,
				org.vcell.util.document.GroupAccess.calculateHash(new KeyValue[]{new KeyValue(String.valueOf(MEMBER))}, new boolean[]{false}));
		exec(con, "INSERT INTO vc_geomextent (id, extentX, extentY, extentZ) VALUES (1, 1, 1, 1)");
		version(con, "vc_model", 11, "model", OWNER, PRIVATE, null, D0, "", new Object[0]);

		geometry(con, T, "T", OWNER, null);
		geometry(con, T_BRANCH, "T branch", OTHER, T);
		geometry(con, T_BRANCH2, "T branch 2", OWNER, T_BRANCH);
		geometry(con, G_OTHER, "other", OWNER, null);
		geometry(con, G_ORPHAN, "orphan", OWNER, null);
		geometry(con, G_NONE, "none", OWNER, null);
		geometry(con, G_MATH_ONLY, "math only", OWNER, null);

		math(con, 9001, T, null);
		math(con, 9002, G_OTHER, null);
		math(con, 9003, T_BRANCH2, null);
		math(con, 9004, G_MATH_ONLY, null);
		math(con, 9005, G_OTHER, 9001L);         // branched from a math that uses T; its own geometry is G_OTHER

		app(con, 8001, "app A", T, 9001);
		app(con, 8002, "app B", T, 9002);
		app(con, 8003, "app C", T, 9001);
		app(con, 8004, "only via math", G_OTHER, 9001);   // reaches T only through its math: not listed for T
		app(con, 8005, "branch app", T_BRANCH, 9002);
		app(con, 8006, "branch2 app", T_BRANCH2, 9003);
		app(con, 8007, "same-time app", T, 9001);
		app(con, 8008, "other's app", T, 9001);
		app(con, 8009, "unlinked app", G_ORPHAN, 9002);   // no BioModel links it

		bioModel(con, 2001, "three apps", OWNER, PRIVATE, D1, 8001, 8002, 8003);
		bioModel(con, 2002, "same time", OWNER, PRIVATE, D1, 8007);            // same savedAt as 2001
		exec(con, "INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef) VALUES (999001, 2002, 8007)");   // a duplicate link
		bioModel(con, 2003, "via math", OWNER, PRIVATE, D2, 8004);
		bioModel(con, 2004, "others", OTHER, PRIVATE, D0, 8005, 8008);
		bioModel(con, 2005, "others public", OTHER, PUBLIC, D3, 8006);
		bioModel(con, 2006, "shared", OWNER, GROUP, D1, 8001);                 // shares application 8001 with 2001

		mathModel(con, 3001, "mm T", OWNER, PRIVATE, D1, 9001);
		mathModel(con, 3002, "mm branch2", OTHER, PRIVATE, D2, 9003);
		mathModel(con, 3003, "mm branched math", OWNER, PRIVATE, D2, 9005);

		// field data X: math 9101 links it, 9102 is branched from 9101
		exec(con, "INSERT INTO vc_externaldata (id, ownerRef, externaldataname) VALUES (?, ?, 'x')", X, OWNER);
		exec(con, "INSERT INTO vc_externaldata (id, ownerRef, externaldataname) VALUES (?, ?, 'x unlinked')", X_UNLINKED, OWNER);
		exec(con, "INSERT INTO vc_externaldata (id, ownerRef, externaldataname) VALUES (?, ?, 'x none')", X_NONE, OWNER);
		math(con, 9101, G_OTHER, null);
		math(con, 9102, G_OTHER, 9101L);
		math(con, 9103, G_OTHER, null);
		exec(con, "INSERT INTO vc_mathdescextdata (id, mathDescRef, extDataRef) VALUES (1, 9101, ?)", X);
		exec(con, "INSERT INTO vc_mathdescextdata (id, mathDescRef, extDataRef) VALUES (2, 9103, ?)", X_UNLINKED);
		app(con, 8101, "fd app", G_OTHER, 9101);
		app(con, 8102, "branched app", G_OTHER, 9102);
		bioModel(con, 2101, "fd", OWNER, PRIVATE, D0, 8101);
		bioModel(con, 2102, "fd branched", OTHER, PRIVATE, D3, 8102);
		mathModel(con, 3101, "mm fd", OWNER, PRIVATE, D1, 9101);
		mathModel(con, 3102, "mm fd branched", OWNER, PRIVATE, D1, 9102);    // same savedAt as 3101
	}

	private static void geometry(Connection con, long id, String name, long owner, Long branchOf) throws SQLException {
		version(con, "vc_geometry", id, name, owner, PRIVATE, branchOf, D0,
				", dimension, originX, originY, originZ, extentRef", new Object[]{3, 0, 0, 0, 1});
	}

	private static void math(Connection con, long id, long geometry, Long branchOf) throws SQLException {
		version(con, "vc_math", id, "math " + id, OWNER, PRIVATE, branchOf, D0, ", geometryRef, language", new Object[]{geometry, "x"});
	}

	private static void app(Connection con, long id, String name, long geometry, long mathDesc) throws SQLException {
		version(con, "vc_simcontext", id, name, OWNER, PRIVATE, null, D0, ", mathRef, modelRef, geometryRef",
				new Object[]{mathDesc, 11, geometry});
	}

	private static void bioModel(Connection con, long id, String name, long owner, long privacy, LocalDateTime date,
								 long... apps) throws SQLException {
		version(con, "vc_biomodel", id, name, owner, privacy, null, date, ", modelRef", new Object[]{11});
		for (long app : apps) {
			exec(con, "INSERT INTO vc_biomodelsimcontext (id, biomodelRef, simContextRef) VALUES (?, ?, ?)", id * 100 + app % 100, id, app);
		}
	}

	private static void mathModel(Connection con, long id, String name, long owner, long privacy, LocalDateTime date,
								  long mathDesc) throws SQLException {
		version(con, "vc_mathmodel", id, name, owner, privacy, null, date, ", mathRef", new Object[]{mathDesc});
	}

	private static void version(Connection con, String table, long id, String name, long owner, long privacy, Long branchOf,
								LocalDateTime date, String extraColumns, Object[] extraValues) throws SQLException {
		StringBuilder sql = new StringBuilder("INSERT INTO " + table
				+ " (id, name, ownerRef, privacy, versionPRef, versionDate, versionFlag, versionBranchID" + extraColumns
				+ ") VALUES (?, ?, ?, ?, ?, " + (fixtureSyntax == DatabaseSyntax.POSTGRES ? "CAST(? AS TIMESTAMP)" : "?") + ", 0, ?");
		sql.append(", ?".repeat(extraValues.length)).append(")");
		Object[] values = new Object[7 + extraValues.length];
		values[0] = id;
		values[1] = name;
		values[2] = owner;
		values[3] = privacy;
		values[4] = branchOf;
		values[5] = date;   // bound with setObject: no conversion through the JVM's zone
		values[6] = id;
		System.arraycopy(extraValues, 0, values, 7, extraValues.length);
		exec(con, sql.toString(), values);
	}

	private static void exec(Connection con, String sql, Object... values) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			for (int i = 0; i < values.length; i++) {
				Object v = values[i];
				if (v == null) {
					ps.setNull(i + 1, java.sql.Types.NUMERIC);
				} else if (v instanceof Long l) {
					ps.setLong(i + 1, l);
				} else if (v instanceof Integer n) {
					ps.setInt(i + 1, n);
				} else if (v instanceof BigDecimal b) {
					ps.setBigDecimal(i + 1, b);
				} else if (v instanceof Timestamp t) {
					ps.setTimestamp(i + 1, t);
				} else if (v instanceof LocalDateTime t) {
					ReferencingDocumentsQuery.bindDate(ps, i + 1, t, fixtureSyntax);
				} else {
					ps.setString(i + 1, v.toString());
				}
			}
			ps.executeUpdate();
		}
	}
}
