package cbit.vcell.modeldb;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The two dev-database counts of docs/api-v2-dataset-metadata-design.md §6.4 (§8 step 1):
 * <ol>
 *   <li><b>cross-owner parents</b>: simulations whose {@code parentSimRef} belongs to another user (DM-3, §2.7: such a
 *   parent is not followed), how many of those children never ran on their own key (no {@code vc_simulationjob} row),
 *   and how many of those also have no {@code vc_simrunrequest} row (run-control design §2.9 rule 3);</li>
 *   <li><b>results without a job row</b>: datasets (simulation key, job index) with results files in simulation storage
 *   ({@code SimID_<key>_<job>_.log}, old-style {@code SimID_<key>.log}, FEniCSx {@code SimID_<key>_<job>_.fenics}) but no
 *   {@code vc_simulationjob} row, or whose latest row has no {@code hasData} (DM-7 would answer {@code no-results});
 *   then <b>count 2b</b>, the datasets of the last kind by the latest row's scheduler state, by user directory (console
 *   only: docs record totals), by year of its {@code latestUpdateDate}, and up to {@value #EXAMPLES} examples per
 *   state.</li>
 * </ol>
 * <b>Gated, never in CI.</b> {@link #countOnTheDevDatabase} runs only when {@code VCELL_DEVDB_COUNTS=1} (or
 * {@code -Dvcell.devdb.counts=true}); otherwise it is skipped. <b>Read-only</b>: a read-only connection and transaction,
 * {@code SELECT}s only, rolled back at the end; storage is only listed. Settings come from the operator, as environment
 * variables or system properties, never from files or secrets:
 * <pre>
 *   VCELL_DEVDB_URL        jdbc:oracle:thin:@//host:1521/service       (-Dvcell.devdb.url)
 *   VCELL_DEVDB_USER       vcell_dev                                    (-Dvcell.devdb.user)
 *   VCELL_DEVDB_PASSWORD   the password the lead architect gives        (-Dvcell.devdb.password)
 *   VCELL_DEVDB_SCHEMA     optional, default VCELL                      (-Dvcell.devdb.schema)
 *   VCELL_DEVDB_SIMDATA    optional: a storage root of user directories (-Dvcell.devdb.simdata); without it count 2 is skipped
 *   VCELL_DEVDB_SIMDATA_USERS  optional: only these user directories, comma-separated (-Dvcell.devdb.simdataUsers)
 * </pre>
 * <b>Account.</b> The intended account is {@code vcell_dev}, used <b>once</b> with the password the lead architect gives:
 * one connection attempt, no retry, because repeated failed logins lock an Oracle account. The test refuses the schema
 * owner {@code vcell} and the services' {@code vcell_service} before connecting. For example:
 * <pre>
 *   VCELL_DEVDB_COUNTS=1 VCELL_DEVDB_URL=... VCELL_DEVDB_USER=vcell_dev VCELL_DEVDB_PASSWORD='...' \
 *   VCELL_DEVDB_SIMDATA=/simdata mvn test -pl vcell-server -am -Dtest=DevDatabaseCountsTest \
 *       -Dsurefire.failIfNoSpecifiedTests=false
 * </pre>
 * The counts are printed; nothing is asserted about them.
 */
public class DevDatabaseCountsTest {

	static final Set<String> REFUSED_ACCOUNTS = Set.of("vcell", "vcell_service");
	private static final Pattern NEW_STYLE = Pattern.compile("SimID_(\\d+)_(\\d+)_\\.(log|fenics)");
	private static final Pattern OLD_STYLE = Pattern.compile("SimID_(\\d+)\\.log");
	private static final int BATCH = 500;

	record Dataset(long simKey, int jobIndex) implements Comparable<Dataset> {
		@Override public int compareTo(Dataset o) {
			return simKey != o.simKey ? Long.compare(simKey, o.simKey) : Integer.compare(jobIndex, o.jobIndex);
		}
	}

	/** The dataset a results-file name belongs to, or null when the name is not a results file. */
	static Dataset datasetOf(String fileName) {
		Matcher m = NEW_STYLE.matcher(fileName);
		if (m.matches()) return new Dataset(Long.parseLong(m.group(1)), Integer.parseInt(m.group(2)));
		m = OLD_STYLE.matcher(fileName);
		return m.matches() ? new Dataset(Long.parseLong(m.group(1)), 0) : null;
	}

	/** The operator's account, or an exception for the accounts this test must never use. */
	static String account(String user) {
		if (user == null || user.isBlank()) throw new IllegalArgumentException("set VCELL_DEVDB_USER (intended: vcell_dev)");
		String u = user.trim();
		if (u.contains("[") || u.contains("]")) {
			// Oracle proxy authentication, name[other], logs in as "other": refuse it whatever the names
			throw new IllegalArgumentException("refusing proxy account '" + user + "': use vcell_dev directly");
		}
		if (REFUSED_ACCOUNTS.contains(u.toLowerCase(Locale.ROOT))) {
			throw new IllegalArgumentException("refusing account '" + user + "': use vcell_dev (a failed login locks the account)");
		}
		return u;
	}

	/**
	 * The operator's JDBC URL, or an exception when it carries credentials (an Oracle {@code thin:user/pass@},
	 * a {@code //user:pass@host}, or {@code user=}/{@code password=} parameters): the account must come from
	 * {@code VCELL_DEVDB_USER} alone, where {@link #account} checks it.
	 */
	static String url(String url) {
		if (url == null || url.isBlank()) throw new IllegalArgumentException("set VCELL_DEVDB_URL");
		String u = url.trim();
		String lower = u.toLowerCase(Locale.ROOT);
		boolean credentials = lower.matches(".*[?&;:(\\s](user|password)\\s*=.*")
				|| lower.matches("^jdbc:oracle:thin:[^@]+@.*")
				|| lower.matches("^jdbc:[a-z0-9]+://[^/?]*@.*");
		if (credentials) throw new IllegalArgumentException("refusing a JDBC URL with embedded credentials: set VCELL_DEVDB_USER and VCELL_DEVDB_PASSWORD");
		return u;
	}

	static String setting(String name) {
		String value = System.getProperty("vcell.devdb." + name);
		if (value == null || value.isBlank()) {
			value = System.getenv("VCELL_DEVDB_" + name.replaceAll("([a-z])([A-Z])", "$1_$2").toUpperCase());
		}
		return value == null || value.isBlank() ? null : value.trim();
	}

	@Test
	@Tag("Fast")
	public void refusesTheOwnerAndServiceAccounts() {
		assertThrows(IllegalArgumentException.class, () -> account("vcell"));
		assertThrows(IllegalArgumentException.class, () -> account(" VCELL_SERVICE "));
		assertThrows(IllegalArgumentException.class, () -> account(""));
		assertEquals("vcell_dev", account("vcell_dev"));
		assertThrows(IllegalArgumentException.class, () -> account("vcell_dev[vcell]"), "Oracle proxy syntax");
		assertThrows(IllegalArgumentException.class, () -> account("VCELL"));
	}

	@Test
	@Tag("Fast")
	public void refusesUrlsWithCredentials() {
		assertEquals("jdbc:oracle:thin:@//host:1521/svc", url(" jdbc:oracle:thin:@//host:1521/svc "));
		assertEquals("jdbc:postgresql://localhost:5432/vcell", url("jdbc:postgresql://localhost:5432/vcell"));
		assertEquals("jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(HOST=h)(PORT=1521))(CONNECT_DATA=(SERVICE_NAME=s)))",
				url("jdbc:oracle:thin:@(DESCRIPTION=(ADDRESS=(HOST=h)(PORT=1521))(CONNECT_DATA=(SERVICE_NAME=s)))"));
		assertThrows(IllegalArgumentException.class, () -> url("jdbc:oracle:thin:vcell/secret@//host:1521/svc"));
		assertThrows(IllegalArgumentException.class, () -> url("jdbc:postgresql://vcell:secret@localhost/vcell"));
		assertThrows(IllegalArgumentException.class, () -> url("jdbc:postgresql://localhost/vcell?user=vcell&password=x"));
		assertThrows(IllegalArgumentException.class, () -> url("jdbc:postgresql://localhost/vcell?PASSWORD=x"));
		assertThrows(IllegalArgumentException.class, () -> url(""));
	}

	@Test
	@Tag("Fast")
	public void namesResultsFiles() {
		assertEquals(new Dataset(274514696L, 2), datasetOf("SimID_274514696_2_.log"));
		assertEquals(new Dataset(274514696L, 0), datasetOf("SimID_274514696_0_.fenics"));
		assertEquals(new Dataset(1000L, 0), datasetOf("SimID_1000.log"));
		assertNull(datasetOf("SimID_274514696_0_0.log"), "a Langevin trial log is not a dataset");
		assertNull(datasetOf("SimID_274514696_0_.functions"));
		assertNull(datasetOf("SimID_274514696_0__0.simtask.xml"));
	}

	@Test
	@Tag("live-database")
	public void countOnTheDevDatabase() throws Exception {
		Assumptions.assumeTrue("1".equals(System.getenv("VCELL_DEVDB_COUNTS")) || Boolean.getBoolean("vcell.devdb.counts"),
				"dev-database counts skipped: set VCELL_DEVDB_COUNTS=1 (read-only, vcell_dev)");
		String url = url(setting("url"));
		String user = account(setting("user"));
		String password = setting("password");
		assertTrue(url != null && password != null, "set VCELL_DEVDB_URL and VCELL_DEVDB_PASSWORD");
		String schema = setting("schema") == null ? "VCELL" : setting("schema");
		assertTrue(schema.matches("[A-Za-z_][A-Za-z0-9_$]*"), "schema must be a plain identifier");
		UnaryOperator<String> t = table -> schema + "." + table;

		DriverManager.setLoginTimeout(30);
		try (Connection c = DriverManager.getConnection(url, user, password)) {  // one attempt, no retry
			c.setAutoCommit(false);
			c.setReadOnly(true);
			if (c.getMetaData().getDatabaseProductName().toLowerCase().contains("oracle")) {
				try (Statement s = c.createStatement()) { s.execute("SET TRANSACTION READ ONLY"); }
			}
			try {
				crossOwnerParents(c, t);
				String simdata = setting("simdata");
				if (simdata == null) {
					System.out.println("count 2 skipped: set VCELL_DEVDB_SIMDATA to a storage root");
				} else {
					resultsWithoutJobRow(c, t, Paths.get(simdata), setting("simdataUsers"));
				}
			} finally {
				c.rollback();
			}
		}
	}

	private static void crossOwnerParents(Connection c, UnaryOperator<String> t) throws Exception {
		String sql = "SELECT COUNT(*),"
				+ " SUM(CASE WHEN ch.ownerRef <> p.ownerRef THEN 1 ELSE 0 END),"
				+ " SUM(CASE WHEN ch.ownerRef <> p.ownerRef AND NOT EXISTS (SELECT 1 FROM " + t.apply("vc_simulationjob")
				+ " j WHERE j.simRef = ch.id) THEN 1 ELSE 0 END),"
				+ " SUM(CASE WHEN ch.ownerRef <> p.ownerRef AND NOT EXISTS (SELECT 1 FROM " + t.apply("vc_simulationjob")
				+ " j WHERE j.simRef = ch.id) AND NOT EXISTS (SELECT 1 FROM " + t.apply("vc_simrunrequest")
				+ " r WHERE r.simRef = ch.id) THEN 1 ELSE 0 END)"
				+ " FROM " + t.apply("vc_simulation") + " ch JOIN " + t.apply("vc_simulation") + " p ON p.id = ch.parentSimRef";
		try (Statement s = c.createStatement(); ResultSet rs = s.executeQuery(sql)) {
			rs.next();
			System.out.println("count 1: simulations with a parent row: " + rs.getLong(1)
					+ "; parent owned by another user: " + rs.getLong(2)
					+ "; of those, never run on their own key: " + rs.getLong(3)
					+ "; of those, also no vc_simrunrequest row: " + rs.getLong(4));
		}
	}

	private static void resultsWithoutJobRow(Connection c, UnaryOperator<String> t, Path root, String users) throws Exception {
		Set<Dataset> datasets = new TreeSet<>();
		Map<Dataset, String> dirOf = new HashMap<>();   // the user directory a dataset was found in (console only)
		List<Path> userDirs = new ArrayList<>();
		if (users != null) {
			for (String u : users.split(",")) userDirs.add(root.resolve(u.trim()));
		} else {
			try (DirectoryStream<Path> dirs = Files.newDirectoryStream(root, Files::isDirectory)) { dirs.forEach(userDirs::add); }
		}
		for (Path dir : userDirs) {
			try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "SimID_*")) {
				for (Path f : files) {
					Dataset d = datasetOf(f.getFileName().toString());
					if (d != null) {
						datasets.add(d);
						dirOf.putIfAbsent(d, dir.getFileName().toString());
					}
				}
			} catch (IOException e) {
				System.out.println("cannot list " + dir + ": " + e);
			}
		}

		Set<Long> keys = new TreeSet<>();
		datasets.forEach(d -> keys.add(d.simKey()));
		Set<Long> simulations = new HashSet<>();
		Map<Dataset, Boolean> latestHasData = new HashMap<>();   // (key, job) -> hasData of the row with the largest taskID
		Map<Dataset, Integer> latestTask = new HashMap<>();
		Map<Dataset, String> latestStatus = new HashMap<>();     // scheduler status of that row
		Map<Dataset, Integer> latestYear = new HashMap<>();      // year of that row's latestUpdateDate
		List<Long> all = new ArrayList<>(keys);
		for (int i = 0; i < all.size(); i += BATCH) {
			List<Long> batch = all.subList(i, Math.min(all.size(), i + BATCH));
			String in = String.join(",", Collections.nCopies(batch.size(), "?"));
			try (PreparedStatement ps = c.prepareStatement("SELECT id FROM " + t.apply("vc_simulation") + " WHERE id IN (" + in + ")")) {
				for (int k = 0; k < batch.size(); k++) ps.setLong(k + 1, batch.get(k));
				try (ResultSet rs = ps.executeQuery()) { while (rs.next()) simulations.add(rs.getLong(1)); }
			}
			try (PreparedStatement ps = c.prepareStatement("SELECT simRef, jobIndex, taskID, hasData, schedulerStatus, latestUpdateDate FROM "
					+ t.apply("vc_simulationjob") + " WHERE simRef IN (" + in + ")")) {
				for (int k = 0; k < batch.size(); k++) ps.setLong(k + 1, batch.get(k));
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						Dataset d = new Dataset(rs.getLong(1), rs.getInt(2));
						int task = rs.getInt(3);
						if (!latestTask.containsKey(d) || task > latestTask.get(d)) {
							latestTask.put(d, task);
							latestHasData.put(d, "Y".equals(rs.getString(4)));
							latestStatus.put(d, statusName(rs.getInt(5)));
							java.sql.Timestamp updated = rs.getTimestamp(6);
							latestYear.put(d, updated == null ? 0 : updated.toLocalDateTime().getYear());
						}
					}
				}
			}
		}

		long noSimulation = 0, noJobRow = 0, noHasData = 0;
		Map<String, Integer> byStatus = new TreeMap<>();
		Map<String, Integer> byDirectory = new TreeMap<>();
		Map<Integer, Integer> byYear = new TreeMap<>();
		Map<String, List<Dataset>> examples = new TreeMap<>();
		for (Dataset d : datasets) {
			if (!simulations.contains(d.simKey())) noSimulation++;
			else if (!latestTask.containsKey(d)) noJobRow++;
			else if (!latestHasData.get(d)) {
				noHasData++;
				String status = latestStatus.get(d);
				byStatus.merge(status, 1, Integer::sum);
				byDirectory.merge(dirOf.get(d), 1, Integer::sum);
				byYear.merge(latestYear.get(d), 1, Integer::sum);
				List<Dataset> ex = examples.computeIfAbsent(status, k -> new ArrayList<>());
				if (ex.size() < EXAMPLES) ex.add(d);
			}
		}
		System.out.println("count 2: user directories " + userDirs.size() + ", datasets with results files " + datasets.size()
				+ "; no vc_simulation row: " + noSimulation + "; no vc_simulationjob row: " + noJobRow
				+ "; latest job row without hasData: " + noHasData);
		// count 2b: the indexed datasets whose latest job row lacks hasData (DM-7 answers no-results for them). The user
		// directory names are for the console only; docs record totals.
		System.out.println("count 2b (latest job row without hasData), by latest state: " + byStatus);
		System.out.println("count 2b by user directory: " + byDirectory);
		System.out.println("count 2b by year of latest update: " + byYear);
		System.out.println("count 2b examples (simulation key, job index), up to " + EXAMPLES + " per state: " + examples);
	}

	/** Up to this many example datasets per state in count 2b. */
	static final int EXAMPLES = 5;

	/** The scheduler status of a database number, as its description ("failed", ...). */
	static String statusName(int databaseNumber) {
		try {
			return cbit.vcell.server.SimulationJobStatus.SchedulerStatus.fromDatabaseNumber(databaseNumber).getDescription();
		} catch (RuntimeException e) {
			return "status " + databaseNumber;   // a number this build does not know: count it, do not stop the run
		}
	}
}
