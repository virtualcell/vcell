package cbit.vcell.modeldb;

import cbit.vcell.modeldb.ExportJobDBTopLevel.CreateResult;
import cbit.vcell.modeldb.ExportJobDBTopLevel.NewJob;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code vc_exportjob} (docs/api-v2-exports-postprocessing-design.md §4.4, EX-3/4/5/9) on Oracle and PostgreSQL: the
 * real {@link ExportJobTable} DDL and indexes, the real {@link ExportJobDbDriver} SQL, and {@link ExportJobDBTopLevel}'s
 * transactions.
 *
 * <ul>
 *   <li>requests without an idempotency key never collide, on Oracle too (the negative control shows why the key is
 *   never NULL: Oracle refuses a second {@code (owner, NULL)} under a composite unique index);</li>
 *   <li>a key within its window answers the same job; another user's same key is independent; a key past its window
 *   names a new job, and the old job keeps its row;</li>
 *   <li>a taken id is drawn again; a missing simulation or user is {@code ReferenceGone}, never an error;</li>
 *   <li>the active limit counts only this user's, this site's, active and recently changed jobs;</li>
 *   <li>a final job stays final; a request of 256 KB, with multi-byte text, round-trips through the CLOB; a long problem
 *   is truncated to 1,024 bytes of UTF-8 without splitting a character;</li>
 *   <li>the row cleanup deletes only its own site's old rows; deleting a user or a simulation removes their jobs;</li>
 *   <li>a state this software does not know reads as {@code UNKNOWN}.</li>
 * </ul>
 *
 * <p>{@code vc_userinfo} and {@code vc_simulation} are stand-ins with only their keys. Tagged Oracle_IT (regression
 * group) because it needs the Oracle image, like {@code EventLogSqlTest}.
 */
@Tag("Oracle_IT")
public class ExportJobSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final String SITE_A = "SITEA";
	private static final String SITE_B = "SITEB";
	private static final Duration DAY = Duration.ofHours(24);
	private static final Duration STALE = Duration.ofHours(5);

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		oracle = new GenericContainer<>(ORACLE_IMAGE)
				.withExposedPorts(1521)
				.withEnv("ORACLE_PASSWORD", PASSWORD)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
						.withStartupTimeout(Duration.ofMinutes(10)));
		oracle.start();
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
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		checkAll(new TestConnectionFactory(url, "system", DatabaseSyntax.ORACLE, new OracleKeyFactory()));
	}

	@Test
	public void postgres() throws Exception {
		checkAll(new TestConnectionFactory(postgres.getJdbcUrl(), "vcell", DatabaseSyntax.POSTGRES, new PostgresKeyFactory()));
	}

	private static void checkAll(TestConnectionFactory f) throws Exception {
		try (Connection con = f.open()) {
			con.setAutoCommit(true);
			createTables(con, f.getDatabaseSyntax());
			ExportJobDBTopLevel db = new ExportJobDBTopLevel(f);
			ExportJobDbDriver driver = new ExportJobDbDriver(f.getDatabaseSyntax());
			String s = f.getDatabaseSyntax().toString();
			user(con, 1); user(con, 2);
			sim(con, 10); sim(con, 11); sim(con, 12);

			nullableKeyNegativeControl(con, f.getDatabaseSyntax());
			keylessRequestsNeverCollide(con, db, s);
			idempotencyKey(con, db, s);
			takenIdIsDrawnAgain(con, db, s);
			concurrentSameKeyIsReplayed(con, db, s);
			referenceGone(con, db, s);
			activeLimit(con, db, s);
			finalIsFinal(con, db, s);
			claimOnce(con, db, s);
			staleJobsFail(con, db, s);
			largeRequestAndProblem(con, db, driver, s);
			unknownState(con, db, driver, s);
			cleanupAndCascades(con, db, s);
		}
	}

	private static void createTables(Connection con, DatabaseSyntax syntax) throws SQLException {
		String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + number + " PRIMARY KEY)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY)");
			stmt.executeUpdate(ExportJobTable.table.getCreateSQL(syntax));
			for (String indexSql : ExportJobTable.table.getCreateIndexSQL()) {
				stmt.executeUpdate(indexSql);
			}
		}
	}

	/** Why the key column is NOT NULL: a composite unique index with a NULL member behaves differently per database. */
	private static void nullableKeyNegativeControl(Connection con, DatabaseSyntax syntax) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE nullkey_probe (ownerRef integer, k varchar(10))");
			stmt.executeUpdate("CREATE UNIQUE INDEX nullkey_probe_u ON nullkey_probe(ownerRef, k)");
			stmt.executeUpdate("INSERT INTO nullkey_probe VALUES (1, NULL)");
			if (syntax == DatabaseSyntax.ORACLE) {
				assertThrows(SQLException.class, () -> stmt.executeUpdate("INSERT INTO nullkey_probe VALUES (1, NULL)"),
						"Oracle treats (1, NULL) twice as a duplicate");
			} else {
				assertEquals(1, stmt.executeUpdate("INSERT INTO nullkey_probe VALUES (1, NULL)"), "PostgreSQL: NULLs are distinct");
			}
			stmt.executeUpdate("DROP TABLE nullkey_probe");
		}
	}

	private static void keylessRequestsNeverCollide(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		ExportJobRecord a = created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(101)), s);
		ExportJobRecord b = created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(102)), s);
		assertEquals(ExportJobTable.noKey(101), a.idempotencyKey(), s);
		assertEquals(ExportJobTable.noKey(102), b.idempotencyKey(), s);
		assertFalse(a.hasClientKey(), s);
		assertEquals(ExportJobRecord.State.ASSEMBLING, a.state(), s);
		assertNotNull(a.createDate(), s);
		assertEquals(a.createDate(), a.updateDate(), s);
		assertNull(a.expireDate(), s);
		assertEquals(SITE_A, a.serverID(), s);
		deleteAll(con);
	}

	private static void idempotencyKey(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		ExportJobRecord first = created(db.create(job(1, 10, "key-1", "{\"a\":1}"), 100, STALE, DAY, ids(201)), s);
		// the same key within the window: the same job, whatever the body (the caller compares the hash)
		CreateResult again = db.create(job(1, 10, "key-1", "{\"a\":2}"), 100, STALE, DAY, ids(202));
		assertEquals(201, assertInstanceOf(CreateResult.Replayed.class, again, s).job().id(), s);
		assertEquals(1, count(con, "SELECT COUNT(*) FROM vc_exportjob"), s + ": nothing written");
		// another user, the same key: independent
		created(db.create(job(2, 10, "key-1", "{\"a\":1}"), 100, STALE, DAY, ids(203)), s);
		// the same user and key on another site: independent
		created(db.create(new NewJob(SITE_B, 1, 10, 10, 0, "csv", "{}", "key-1"), 100, STALE, DAY, ids(204)), s);
		// past the window: a new job; the old one keeps its row and loses the key
		exec(con, "UPDATE vc_exportjob SET createDate = createDate - " + (isOracle(s) ? "2" : "INTERVAL '2 days'") + " WHERE id = 201");
		ExportJobRecord fresh = created(db.create(job(1, 10, "key-1", "{\"a\":3}"), 100, STALE, DAY, ids(205)), s);
		assertEquals("key-1", fresh.idempotencyKey(), s);
		ExportJobRecord old = db.get(first.id(), SITE_A);
		assertEquals(ExportJobTable.noKey(201), old.idempotencyKey(), s + ": released");
		assertEquals(4, count(con, "SELECT COUNT(*) FROM vc_exportjob"), s);
		// a key with a space, or too long, is refused before any SQL
		assertThrows(IllegalArgumentException.class, () -> job(1, 10, "none 5", "{}"), s);
		assertThrows(IllegalArgumentException.class, () -> job(1, 10, "k".repeat(ExportJobTable.CLIENT_KEY_MAX_LENGTH + 1), "{}"), s);
		deleteAll(con);
	}

	private static void takenIdIsDrawnAgain(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(301)), s);
		// another site's id counts as taken too: the id names the output file
		created(db.create(new NewJob(SITE_B, 1, 10, 10, 0, "csv", "{}", null), 100, STALE, DAY, ids(302)), s);
		ExportJobRecord third = created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(301, 302, 0, 303)), s);
		assertEquals(303, third.id(), s);
		Exception noId = assertThrows(Exception.class, () -> db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(301, 301, 301, 301, 301, 301)), s);
		assertTrue(String.valueOf(noId.getMessage()).contains("no free export job id"), s + ": " + noId);
		deleteAll(con);
	}

	/**
	 * A create with the same key that commits between this create's key lookup and its insert: the insert collides on
	 * the unique key, and the create answers the other job. Reaches the savepoint path: on PostgreSQL the lookup after
	 * the failed insert fails unless the transaction was rolled back to the savepoint.
	 */
	private static void concurrentSameKeyIsReplayed(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		LongSupplier racingIds = () -> {
			try {
				// another request with the same owner, site and key commits first (con is in autocommit)
				exec(con, "INSERT INTO vc_exportjob (id, serverID, ownerRef, simRef, dataSimRef, jobIndex, format, state, request,"
						+ " requestHash, idempotencyKey, createDate, updateDate) VALUES (351, '" + SITE_A + "', 1, 10, 10, 0, 'csv',"
						+ " 'assembling', '{}', 'h', 'race-key', current_timestamp, current_timestamp)");
			} catch (SQLException e) {
				throw new IllegalStateException(e);
			}
			return 352;
		};
		CreateResult result = db.create(job(1, 10, "race-key", "{}"), 100, STALE, DAY, racingIds);
		assertEquals(351, assertInstanceOf(CreateResult.Replayed.class, result, s).job().id(), s);
		assertEquals(List.of(351L), ids(con), s + ": no second row");
		deleteAll(con);
	}

	private static void referenceGone(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		assertInstanceOf(CreateResult.ReferenceGone.class, db.create(job(1, 999, null, "{}"), 100, STALE, DAY, ids(401)), s);
		assertInstanceOf(CreateResult.ReferenceGone.class, db.create(job(999, 10, null, "{}"), 100, STALE, DAY, ids(402)), s);
		assertEquals(0, count(con, "SELECT COUNT(*) FROM vc_exportjob"), s);
	}

	private static void activeLimit(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		for (long id = 501; id <= 504; id++) {
			created(db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(id)), s);
		}
		assertEquals(4, assertInstanceOf(CreateResult.TooManyActive.class, db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(505)), s).active(), s);
		// another user, another site: their own count
		created(db.create(job(2, 10, null, "{}"), 4, STALE, DAY, ids(506)), s);
		created(db.create(new NewJob(SITE_B, 1, 10, 10, 0, "csv", "{}", null), 4, STALE, DAY, ids(507)), s);
		// started and progress count; completed and failed do not
		assertTrue(db.updateProgress(501, ExportJobRecord.State.STARTED, null), s);
		assertTrue(db.updateProgress(502, ExportJobRecord.State.PROGRESS, 0.5), s);
		assertInstanceOf(CreateResult.TooManyActive.class, db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(508)), s);
		assertTrue(db.complete(503, "503.zip", 10, Duration.ofDays(30)), s);
		created(db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(509)), s);
		assertTrue(db.fail(504, "x"), s);
		created(db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(510)), s);
		assertInstanceOf(CreateResult.TooManyActive.class, db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(511)), s);
		// a job unchanged for longer than the stale time no longer holds a slot
		exec(con, "UPDATE vc_exportjob SET updateDate = updateDate - " + (isOracle(s) ? "1" : "INTERVAL '1 day'") + " WHERE id = 501");
		created(db.create(job(1, 10, null, "{}"), 4, STALE, DAY, ids(512)), s);
		// a rejected create releases nothing: an expired key stays on its old job
		exec(con, "UPDATE vc_exportjob SET idempotencyKey = 'old-key', createDate = createDate - "
				+ (isOracle(s) ? "2" : "INTERVAL '2 days'") + " WHERE id = 503");
		assertInstanceOf(CreateResult.TooManyActive.class, db.create(job(1, 10, "old-key", "{}"), 4, STALE, DAY, ids(513)), s);
		assertEquals("old-key", db.get(503, SITE_A).idempotencyKey(), s);
		deleteAll(con);
	}

	private static void finalIsFinal(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(601)), s);
		assertTrue(db.updateProgress(601, ExportJobRecord.State.PROGRESS, 0.25), s);
		assertTrue(db.updateProgress(601, ExportJobRecord.State.PROGRESS, null), s);
		assertEquals(0.25, db.get(601, SITE_A).progress(), 0.0, s + ": a null progress keeps the last");
		assertTrue(db.complete(601, "601.hdf5", 5_000_000_000L, Duration.ofDays(30)), s);
		ExportJobRecord done = db.get(601, SITE_A);
		assertEquals(ExportJobRecord.State.COMPLETED, done.state(), s);
		assertEquals(1.0, done.progress(), 0.0, s);
		assertEquals("601.hdf5", done.fileName(), s);
		assertEquals(5_000_000_000L, done.fileBytes(), s + ": over 2^31");
		assertNotNull(done.expireDate(), s);
		long days = Duration.between(done.updateDate(), done.expireDate()).toDays();
		assertTrue(days >= 29 && days <= 30, s + ": expires 30 days after completion, " + days);
		assertEquals(List.of(), db.getExpired(SITE_A, "n5", 10), s + ": not expired yet");
		exec(con, "UPDATE vc_exportjob SET expireDate = expireDate - " + (isOracle(s) ? "31" : "INTERVAL '31 days'") + " WHERE id = 601");
		assertEquals(601, db.getExpired(SITE_A, "n5", 10).get(0).id(), s);
		assertEquals(List.of(), db.getExpired(SITE_B, "n5", 10), s + ": another site's");
		assertEquals(List.of(), db.getExpired(SITE_A, "csv", 10), s + ": the skipped format's");
		assertThrows(IllegalArgumentException.class, () -> db.getExpired(SITE_A, "n5", 0), s);
		assertFalse(db.markFileRemoved(601, "other.hdf5"), s + ": another file name");
		assertTrue(db.markFileRemoved(601, "601.hdf5"), s);
		assertNull(db.get(601, SITE_A).fileName(), s);
		assertNotNull(db.get(601, SITE_A).expireDate(), s + ": kept, for the 410");
		assertEquals(List.of(), db.getExpired(SITE_A, "n5", 10), s + ": the sweep moves on");
		exec(con, "UPDATE vc_exportjob SET fileName = '601.hdf5' WHERE id = 601");
		assertFalse(db.updateProgress(601, ExportJobRecord.State.PROGRESS, 0.9), s + ": a late progress");
		assertFalse(db.fail(601, "late"), s);
		assertFalse(db.complete(601, "other", 1, Duration.ofDays(1)), s);
		assertEquals(ExportJobRecord.State.COMPLETED, db.get(601, SITE_A).state(), s);
		assertEquals("601.hdf5", db.get(601, SITE_A).fileName(), s);
		assertNull(db.get(601, SITE_B), s + ": another site's read");
		assertFalse(db.updateProgress(999, ExportJobRecord.State.STARTED, null), s + ": no such job");
		assertThrows(IllegalArgumentException.class, () -> db.updateProgress(601, ExportJobRecord.State.COMPLETED, null), s);
		deleteAll(con);
	}

	private static void claimOnce(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(701)), s);
		assertTrue(db.claim(701), s + ": an assembling job is claimed");
		assertEquals(ExportJobRecord.State.STARTED, db.get(701, SITE_A).state(), s);
		assertFalse(db.claim(701), s + ": a second delivery does not claim it again");
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(702)), s);
		assertTrue(db.fail(702, "The export could not be queued."), s);
		assertFalse(db.claim(702), s + ": a job failed before delivery is never run");
		assertEquals(ExportJobRecord.State.FAILED, db.get(702, SITE_A).state(), s);
		assertFalse(db.claim(999), s + ": no such job");
		// rest-data's publish timed out: it fails the job only if the pod has not claimed it
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(703)), s);
		assertTrue(db.claim(703), s);
		assertFalse(db.failIfUnclaimed(703, "not queued"), s + ": the pod has it");
		assertEquals(ExportJobRecord.State.STARTED, db.get(703, SITE_A).state(), s);
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(704)), s);
		assertTrue(db.failIfUnclaimed(704, "not queued"), s + ": unclaimed");
		assertFalse(db.claim(704), s + ": and then never run");
		deleteAll(con);
	}

	private static void staleJobsFail(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(801)), s);   // assembling, old
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(802)), s);   // progress, old
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(803)), s);   // progress, recent
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(804)), s);   // completed, old
		created(db.create(new NewJob(SITE_B, 1, 10, 10, 0, "csv", "{}", null), 100, STALE, DAY, ids(805)), s);   // other site, old
		assertTrue(db.updateProgress(802, ExportJobRecord.State.PROGRESS, 0.5), s);
		assertTrue(db.updateProgress(803, ExportJobRecord.State.PROGRESS, 0.5), s);
		assertTrue(db.complete(804, "804.zip", 1, Duration.ofDays(30)), s);
		String sixHoursAgo = isOracle(s) ? "updateDate - 6/24" : "updateDate - INTERVAL '6 hours'";
		exec(con, "UPDATE vc_exportjob SET updateDate = " + sixHoursAgo + " WHERE id IN (801, 802, 804, 805)");
		assertEquals(2, db.failStale(SITE_A, Duration.ofHours(5), "The export did not finish."), s);
		assertEquals(ExportJobRecord.State.FAILED, db.get(801, SITE_A).state(), s);
		assertEquals("The export did not finish.", db.get(801, SITE_A).problem(), s);
		assertEquals(ExportJobRecord.State.FAILED, db.get(802, SITE_A).state(), s);
		assertEquals(ExportJobRecord.State.PROGRESS, db.get(803, SITE_A).state(), s + ": recent");
		assertEquals(ExportJobRecord.State.COMPLETED, db.get(804, SITE_A).state(), s + ": final stays final");
		assertEquals(ExportJobRecord.State.ASSEMBLING, db.get(805, SITE_B).state(), s + ": another site's");
		deleteAll(con);
	}

	private static void largeRequestAndProblem(Connection con, ExportJobDBTopLevel db, ExportJobDbDriver driver, String s) throws Exception {
		// prod's NLS_CHARACTERSET is WE8MSWIN1252 (lead architect 2026-12-11): request and problem are stored as ASCII.
		// The test containers are AL32UTF8 and would round-trip any text, so the ASCII assertions are what prove it.
		ObjectMapper json = new ObjectMapper();
		String mixed = AsciiStoredTextTest.MIXED;      // Greek, CJK, a superscript, an emoji, backslashes
		StringBuilder sb = new StringBuilder("{\"x\":\"");
		while (sb.length() < 256 * 1024 - 100) {
			sb.append(mixed).append(' ');
		}
		String value = sb.substring(6);
		String request = json.writeValueAsString(Map.of("x", value));
		NewJob job = job(1, 10, null, request);
		ExportJobRecord row = created(db.create(job, 100, STALE, DAY, ids(701)), s);
		String stored = db.get(row.id(), SITE_A).request();
		assertTrue(AsciiStoredText.isAscii(stored), s + ": the stored request is pure ASCII");
		assertEquals(value, json.readTree(stored).get("x").asText(), s + ": parsing it gives back the original string");
		assertEquals(AsciiStoredText.sha256Hex(stored), db.get(row.id(), SITE_A).requestHash(), s + ": hash of the stored form");
		assertEquals(job.requestHash(), db.get(row.id(), SITE_A).requestHash(), s);

		// negative control: the same text written without the escaping is not ASCII (in WE8MSWIN1252 it would be lost),
		// and the driver refuses such a row
		try (PreparedStatement ps = con.prepareStatement("UPDATE vc_exportjob SET problem = ? WHERE id = 701")) {
			ps.setString(1, mixed);
			ps.executeUpdate();
		}
		try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT problem FROM vc_exportjob WHERE id = 701")) {
			rs.next();
			assertFalse(AsciiStoredText.isAscii(rs.getString(1)), s + ": unescaped text is stored as non-ASCII");
		}
		ExportJobRecord raw = new ExportJobRecord(702, SITE_A, 1, 10, 10, 0, "csv", ExportJobRecord.State.ASSEMBLING, null, null, null,
				null, "{\"x\":\"" + mixed + "\"}", "0".repeat(64), ExportJobTable.noKey(702), null, null, null);
		assertThrows(IllegalArgumentException.class, () -> driver.insert(con, raw), s);

		assertThrows(IllegalArgumentException.class, () -> driver.complete(con, 701, "细胞.zip", 1, java.time.LocalDateTime.now()), s + ": non-ASCII file name");
		// a NUL first: PostgreSQL refuses U+0000 in text, so it must be escaped too
		String problem = "nul \u0000 " + mixed.repeat(100);
		assertTrue(db.fail(701, problem), s);
		try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT problem FROM vc_exportjob WHERE id = 701")) {
			rs.next();
			String storedProblem = rs.getString(1);
			assertTrue(AsciiStoredText.isAscii(storedProblem), s + ": the stored problem is pure ASCII");
			assertTrue(storedProblem.length() <= ExportJobTable.PROBLEM_MAX_BYTES, s);
			assertTrue(storedProblem.length() > ExportJobTable.PROBLEM_MAX_BYTES - 12, s + ": cut at most one character short");
		}
		String read = db.get(701, SITE_A).problem();
		assertTrue(problem.startsWith(read), s + ": the decoded problem is a prefix of the original, whole characters: " + read);
		assertFalse(Character.isHighSurrogate(read.charAt(read.length() - 1)), s);
		deleteAll(con);
	}

	private static void unknownState(Connection con, ExportJobDBTopLevel db, ExportJobDbDriver driver, String s) throws Exception {
		created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(801)), s);
		exec(con, "UPDATE vc_exportjob SET state = 'paused' WHERE id = 801");
		assertEquals(ExportJobRecord.State.UNKNOWN, db.get(801, SITE_A).state(), s);
		deleteAll(con);
	}

	private static void cleanupAndCascades(Connection con, ExportJobDBTopLevel db, String s) throws Exception {
		for (long id = 901; id <= 905; id++) {
			created(db.create(job(1, 10, null, "{}"), 100, STALE, DAY, ids(id)), s);
		}
		created(db.create(new NewJob(SITE_B, 1, 10, 10, 0, "csv", "{}", null), 100, STALE, DAY, ids(906)), s);
		exec(con, "UPDATE vc_exportjob SET createDate = createDate - " + (isOracle(s) ? "91" : "INTERVAL '91 days'")
				+ " WHERE id IN (901, 902, 903, 906)");
		assertEquals(3, db.deleteCreatedBefore(SITE_A, Duration.ofDays(90), 2), s + ": two batches");
		assertEquals(List.of(904L, 905L, 906L), ids(con), s + ": the new rows, and the other site's old row");
		assertThrows(IllegalArgumentException.class, () -> db.deleteCreatedBefore(SITE_A, Duration.ofDays(90), 0), s);

		created(db.create(job(2, 11, null, "{}"), 100, STALE, DAY, ids(907)), s);
		created(db.create(new NewJob(SITE_A, 2, 12, 11, 0, "csv", "{}", null), 100, STALE, DAY, ids(908)), s);
		created(db.create(new NewJob(SITE_A, 2, 12, 12, 0, "csv", "{}", null), 100, STALE, DAY, ids(909)), s);
		exec(con, "DELETE FROM vc_simulation WHERE id = 11");   // the named simulation of 907, the data simulation of 908
		assertEquals(List.of(904L, 905L, 906L, 909L), ids(con), s);
		exec(con, "DELETE FROM vc_userinfo WHERE id = 1");
		assertEquals(List.of(909L), ids(con), s + ": user 1's jobs, of both sites");
		deleteAll(con);
	}

	// ---- helpers

	private static ExportJobRecord created(CreateResult result, String s) {
		return assertInstanceOf(CreateResult.Created.class, result, s).job();
	}

	private static NewJob job(long owner, long sim, String key, String request) {
		return new NewJob(SITE_A, owner, sim, sim, 0, "csv", request, key);
	}

	private static LongSupplier ids(long... values) {
		Deque<Long> q = new ArrayDeque<>();
		for (long v : values) q.add(v);
		return () -> {
			Long v = q.poll();
			if (v == null) throw new IllegalStateException("no more ids");
			return v;
		};
	}

	private static boolean isOracle(String s) {
		return s.equals(DatabaseSyntax.ORACLE.toString());
	}

	private static void user(Connection con, long id) throws SQLException {
		exec(con, "INSERT INTO vc_userinfo (id) VALUES (" + id + ")");
	}

	private static void sim(Connection con, long id) throws SQLException {
		exec(con, "INSERT INTO vc_simulation (id) VALUES (" + id + ")");
	}

	private static void exec(Connection con, String sql) throws SQLException {
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(sql);
		}
	}

	private static void deleteAll(Connection con) throws SQLException {
		exec(con, "DELETE FROM vc_exportjob");
	}

	private static int count(Connection con, String sql) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
			rs.next();
			return rs.getInt(1);
		}
	}

	private static List<Long> ids(Connection con) throws SQLException {
		List<Long> ids = new java.util.ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement("SELECT id FROM vc_exportjob ORDER BY id"); ResultSet rs = ps.executeQuery()) {
			while (rs.next()) ids.add(rs.getLong(1));
		}
		return ids;
	}

	private static final class TestConnectionFactory implements ConnectionFactory {
		private final String url;
		private final String dbUser;
		private final DatabaseSyntax syntax;
		private final KeyFactory keyFactory;

		TestConnectionFactory(String url, String dbUser, DatabaseSyntax syntax, KeyFactory keyFactory) {
			this.url = url;
			this.dbUser = dbUser;
			this.syntax = syntax;
			this.keyFactory = keyFactory;
		}

		Connection open() throws SQLException {
			return DriverManager.getConnection(url, dbUser, PASSWORD);
		}

		@Override public Connection getConnection(Object lock) throws SQLException {
			Connection con = open();
			con.setAutoCommit(false);
			return con;
		}
		@Override public void failed(Connection con, Object lock) throws SQLException { release(con, lock); }
		@Override public void release(Connection con, Object lock) throws SQLException { if (!con.isClosed()) con.close(); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { return keyFactory; }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}
}
