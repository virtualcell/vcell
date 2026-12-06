package cbit.vcell.modeldb;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;

import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * docs/api-v2-documents-design.md build step 1: the read-only measurements of {@code tools/devdb/documents-measurements.sql}
 * on the shared Oracle database (largest cached VCML, image sizes, the public scope, the heaviest owners, prod's indexes
 * on the version tables, the key-versus-date order along branches, publication links).
 *
 * <p><b>Gated, never in CI.</b> {@link #measureOnTheSharedDatabase} runs only when {@code VCELL_DEVDB_DOCUMENTS=1} (or
 * {@code -Dvcell.devdb.documents=true}), with the settings and account rules of {@link DevDatabaseCountsTest}
 * ({@code VCELL_DEVDB_URL}, {@code VCELL_DEVDB_USER=vcell_dev}, {@code VCELL_DEVDB_PASSWORD}, optional
 * {@code VCELL_DEVDB_SCHEMA}). Every statement is checked to be a single {@code SELECT} before the one connection
 * attempt; the connection and transaction are read-only, each query has a timeout and a row cap, and the transaction is
 * rolled back at the end. Run it with {@code tools/devdb/run-documents-measurements.sh}, which prompts for the password.
 *
 * <p>{@link #theFileIsReadOnlySelects} checks the file without a database (Fast); {@link #theQueriesRunOnOracle} runs
 * every statement on a throwaway Oracle container holding the full schema of {@link SQLCreateAllTables} (regression
 * group), so a mistyped column fails there and not on the shared database.
 */
public class DocumentsMeasurementsTest {

	static final String PREFIX = "[documents] ";
	static final int QUERY_TIMEOUT_SECONDS = 600;
	static final int MAX_ROWS = 200;
	static final String SQL_FILE = "tools/devdb/documents-measurements.sql";

	private static final Pattern MEASUREMENT = Pattern.compile("^-- measurement: ([a-z0-9-]+)\\s*$");
	private static final Pattern FORBIDDEN = Pattern.compile(
			"\\b(INSERT|UPDATE|DELETE|MERGE|DROP|ALTER|CREATE|TRUNCATE|GRANT|REVOKE|LOCK|BEGIN|DECLARE|EXECUTE|EXEC|CALL|COMMIT|ROLLBACK|SAVEPOINT|RENAME|COMMENT|PURGE|FLASHBACK)\\b");

	/** The statements of the file, by measurement name, in file order. */
	static Map<String, String> parse(String text) {
		Map<String, String> statements = new LinkedHashMap<>();
		String name = null;
		StringBuilder sql = new StringBuilder();
		for (String line : text.split("\\R")) {
			Matcher m = MEASUREMENT.matcher(line);
			if (m.matches()) {
				if (name != null) throw new IllegalArgumentException("measurement " + name + " has no statement ending in ';'");
				name = m.group(1);
				if (statements.containsKey(name)) throw new IllegalArgumentException("measurement " + name + " appears twice");
				continue;
			}
			String trimmed = line.strip();
			if (trimmed.isEmpty() || trimmed.startsWith("--")) continue;
			if (name == null) throw new IllegalArgumentException("SQL outside a measurement: " + trimmed);
			sql.append(line).append('\n');
			if (trimmed.endsWith(";")) {
				String statement = sql.toString().strip();
				statements.put(name, requireSelect(name, statement.substring(0, statement.length() - 1)));
				name = null;
				sql.setLength(0);
			}
		}
		if (name != null || sql.length() > 0) throw new IllegalArgumentException("the last statement does not end in ';'");
		return statements;
	}

	/** The statement, if it is one SELECT (or WITH ... SELECT) that writes, locks and calls nothing; otherwise an exception. */
	static String requireSelect(String name, String sql) {
		String upper = sql.replaceAll("'[^']*'", "''").toUpperCase(Locale.ROOT);
		if (!(upper.startsWith("SELECT") || upper.startsWith("WITH"))) throw new IllegalArgumentException(name + ": not a SELECT");
		if (upper.contains(";")) throw new IllegalArgumentException(name + ": more than one statement");
		Matcher m = FORBIDDEN.matcher(upper);
		if (m.find()) throw new IllegalArgumentException(name + ": contains " + m.group(1));
		if (upper.matches("(?s).*\\bFOR\\s+UPDATE\\b.*")) throw new IllegalArgumentException(name + ": locks rows");
		return sql;
	}

	/** The statement with its {@code VCELL} qualifier and owner literal replaced by another schema. */
	static String inSchema(String sql, String schema) {
		if (!schema.matches("[A-Za-z_][A-Za-z0-9_$]*")) throw new IllegalArgumentException("schema must be a plain identifier");
		return sql.replaceAll("\\bVCELL\\b", schema.toUpperCase(Locale.ROOT));
	}

	static Map<String, String> load() throws Exception {
		String location = System.getProperty("vcell.devdb.documentsSql");
		Path path = location != null ? Paths.get(location)
				: Files.exists(Paths.get(SQL_FILE)) ? Paths.get(SQL_FILE) : Paths.get("..", SQL_FILE);
		return parse(Files.readString(path));
	}

	/** Runs every statement and returns the printed lines: a header per measurement, then one line per row. */
	static List<String> run(Connection c, Map<String, String> statements, String schema) throws Exception {
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, String> e : statements.entrySet()) {
			long start = System.nanoTime();
			try (Statement s = c.createStatement()) {
				s.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
				s.setMaxRows(MAX_ROWS);
				try (ResultSet rs = s.executeQuery(inSchema(e.getValue(), schema))) {
					ResultSetMetaData md = rs.getMetaData();
					List<String> header = new ArrayList<>();
					for (int i = 1; i <= md.getColumnCount(); i++) header.add(md.getColumnLabel(i).toLowerCase(Locale.ROOT));
					List<String> rows = new ArrayList<>();
					while (rs.next()) {
						List<String> values = new ArrayList<>();
						for (int i = 1; i <= md.getColumnCount(); i++) values.add(String.valueOf(rs.getObject(i)));
						rows.add(String.join(" | ", values));
					}
					out.add(PREFIX + "== " + e.getKey() + " (" + (System.nanoTime() - start) / 1_000_000 + " ms): " + String.join(" | ", header));
					rows.forEach(r -> out.add(PREFIX + e.getKey() + ": " + r));
				}
			}
		}
		return out;
	}

	// ---- the gated measurement ----

	@Test
	@Tag("live-database")
	public void measureOnTheSharedDatabase() throws Exception {
		Assumptions.assumeTrue("1".equals(System.getenv("VCELL_DEVDB_DOCUMENTS")) || Boolean.getBoolean("vcell.devdb.documents"),
				"documents measurement skipped: set VCELL_DEVDB_DOCUMENTS=1 (read-only, vcell_dev)");
		Map<String, String> statements = load();   // checked before connecting
		String url = DevDatabaseCountsTest.url(DevDatabaseCountsTest.setting("url"));
		String user = DevDatabaseCountsTest.account(DevDatabaseCountsTest.setting("user"));
		String password = DevDatabaseCountsTest.setting("password");
		assertTrue(password != null, "set VCELL_DEVDB_PASSWORD");
		String schema = DevDatabaseCountsTest.setting("schema") == null ? "VCELL" : DevDatabaseCountsTest.setting("schema");

		DriverManager.setLoginTimeout(30);
		try (Connection c = DriverManager.getConnection(url, user, password)) {  // one attempt, no retry
			c.setAutoCommit(false);
			c.setReadOnly(true);
			if (c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("oracle")) {
				try (Statement s = c.createStatement()) { s.execute("SET TRANSACTION READ ONLY"); }
			}
			try {
				run(c, statements, schema).forEach(System.out::println);
			} finally {
				c.rollback();
			}
		}
	}

	// ---- checks without the shared database ----

	@Test
	@Tag("Fast")
	public void theFileIsReadOnlySelects() throws Exception {
		Map<String, String> statements = load();
		assertEquals(List.of("version-tables", "version-flags", "branch-order", "vcml-size", "vcml-largest", "image-size",
				"image-largest", "public-vcml-bytes", "heavy-owners", "indexes", "publication-links"), List.copyOf(statements.keySet()));
		statements.forEach((name, sql) -> assertTrue(sql.contains("VCELL"), name + " names the VCELL schema"));
	}

	@Test
	@Tag("Fast")
	public void writesAndLocksAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> requireSelect("x", "UPDATE vc_biomodel SET privacy = 0"));
		assertThrows(IllegalArgumentException.class, () -> requireSelect("x", "SELECT 1 FROM dual; DELETE FROM vc_biomodel"));
		assertThrows(IllegalArgumentException.class, () -> requireSelect("x", "SELECT id FROM vc_biomodel FOR UPDATE"));
		assertThrows(IllegalArgumentException.class, () -> requireSelect("x", "WITH t AS (SELECT 1 FROM dual) SELECT * FROM t\nFOR\n UPDATE"));
		assertThrows(IllegalArgumentException.class, () -> requireSelect("x", "SELECT 1 FROM dual WHERE 1 = (CALL f())"));
		assertThrows(IllegalArgumentException.class, () -> parse("-- measurement: a\nSELECT 1 FROM dual"));
		assertThrows(IllegalArgumentException.class, () -> parse("SELECT 1 FROM dual;"));
		assertEquals("SELECT 'UPDATE' FROM dual", requireSelect("x", "SELECT 'UPDATE' FROM dual"), "a string literal is not a statement");
		assertEquals("SELECT a FROM SYSTEM.vc_biomodel WHERE owner = 'SYSTEM' AND x = VCELLX.y",
				inSchema("SELECT a FROM VCELL.vc_biomodel WHERE owner = 'VCELL' AND x = VCELLX.y", "system"));
		assertThrows(IllegalArgumentException.class, () -> inSchema("SELECT 1 FROM dual", "x; DROP"));
	}

	// ---- the SQL on a throwaway Oracle container ----

	/** One owner, and three versions of one image (2 x 3 x 4 voxels) whose third is dated before its second. */
	private static void insertImageBranch(Connection c) throws Exception {
		try (Statement s = c.createStatement()) {
			s.executeUpdate("INSERT INTO vc_userinfo (id, userid, password, email, firstname, notify, insertDate, digestpw)"
					+ " VALUES (10, 'owner', 'x', 'x', 'x', 'x', SYSDATE, 'x')");
			s.executeUpdate("INSERT INTO vc_geomextent (id, extentX, extentY, extentZ) VALUES (20, 1, 1, 1)");
			String[][] versions = {{"31", "1", "DATE '2020-01-01'"}, {"32", "1", "DATE '2020-01-03'"}, {"33", "0", "DATE '2020-01-02'"}};
			int bytes = 10;
			for (String[] v : versions) {
				s.executeUpdate("INSERT INTO vc_image (id, name, ownerRef, privacy, versionDate, versionFlag, versionBranchID, numX, numY, numZ, extentRef)"
						+ " VALUES (" + v[0] + ", 'img', 10, " + v[1] + ", " + v[2] + ", 0, 30, 2, 3, 4, 20)");
				s.executeUpdate("INSERT INTO vc_imagedata (id, imageRef, data) VALUES (" + (Integer.parseInt(v[0]) + 10) + ", " + v[0]
						+ ", UTL_RAW.CAST_TO_RAW(RPAD('x', " + bytes + ", 'x')))");
				bytes += 10;
			}
		}
	}

	@Test
	@Tag("Oracle_IT")
	public void theQueriesRunOnOracle() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		Map<String, String> statements = load();
		String password = "vcelltest";
		try (GenericContainer<?> oracle = new GenericContainer<>("gvenzl/oracle-free:23-slim-faststart")
				.withExposedPorts(1521).withEnv("ORACLE_PASSWORD", password)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1).withStartupTimeout(Duration.ofMinutes(10)))) {
			oracle.start();
			String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
			try (Connection c = DriverManager.getConnection(url, "system", password)) {
				StringWriter script = new StringWriter();
				SQLCreateAllTables.writeScript(DatabaseSyntax.ORACLE, false, script);
				try (Statement s = c.createStatement()) {
					for (String ddl : script.toString().split(";\\s*\\n")) {
						if (!ddl.isBlank()) s.execute(ddl.strip());
					}
				}
				insertImageBranch(c);
				c.setReadOnly(true);
				List<String> out = run(c, statements, "SYSTEM");
				out.forEach(System.out::println);
				for (String name : statements.keySet()) {
					assertTrue(out.stream().anyMatch(l -> l.startsWith(PREFIX + "== " + name + " ")), name + " ran");
				}
				assertTrue(out.stream().anyMatch(l -> l.startsWith(PREFIX + "indexes: VC_IMAGE")),
						"the index query sees the schema's indexes (vc_image has its primary key)");
				// three image versions on one branch, the third dated before the second, one public
				assertTrue(out.contains(PREFIX + "version-tables: vc_image | 3 | 1 | 1 | 1 | 0 | 3"), String.join("\n", out));
				assertTrue(out.contains(PREFIX + "branch-order: vc_image | 2 | 1 | 0 | 0 | 0"), String.join("\n", out));
				assertTrue(out.contains(PREFIX + "image-size: 3 | 24 | 24 | 30 | 30 | 60"), String.join("\n", out));
			}
		}
	}
}
