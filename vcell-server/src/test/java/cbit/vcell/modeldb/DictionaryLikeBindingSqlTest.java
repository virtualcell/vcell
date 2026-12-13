package cbit.vcell.modeldb;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The dictionary searches' LIKE conditions match the same rows with the pattern bound as a parameter as they did with
 * it written into the query as a quoted literal ({@link DbDriver#sqlLiteral}), on Oracle and PostgreSQL, for names and
 * patterns with {@code '}, {@code %}, {@code _}, {@code \} and {@code /}. The two condition shapes are the ones the
 * searches build: the reaction search's {@code upper(name) LIKE upper(?)} (no escape character, so PostgreSQL's
 * default, the backslash, applies and Oracle has none) and the dictionary search's {@code UPPER(name) LIKE ? ESCAPE '/'}
 * with the pattern upper-cased first.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image.
 */
@Tag("Oracle_IT")
public class DictionaryLikeBindingSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final String[] NAMES = {
			"q'u%o_t\\e",   // 1: every special character
			"q'uXo_t\\e",   // 2: no '%' where 1 has one
			"q'u%oXt\\e",   // 3: no '_' where 1 has one
			"q'u%o_te",     // 4: no backslash
			"Q'U%O_T\\E",   // 5: 1 in capitals
			"a/b",          // 6: a slash
			"ab",           // 7
	};

	/** Patterns of the reaction search (no escape character). */
	private static final String[] REACTION_PATTERNS = {
			"%q'u%", "q'u%", "q'u\\%o%", "%o\\_t%", "%o_t%", "%t\\e", "%t\\\\e", "q'u/%o%", "a/b", "%/%", "%'%",
	};

	/** Patterns of the dictionary search: '/' escapes '%', '_' or '/', the only escapes the service lets through. */
	private static final String[] DICTIONARY_PATTERNS = {
			"%q'u%", "q'u/%o%", "%o/_t%", "%o_t%", "%t\\e", "%t\\\\e", "q'u\\%o%", "a//b", "%//%", "%'%",
	};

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
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "ORACLE");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "POSTGRES");
		}
	}

	private static void checkAll(Connection con, String db) throws SQLException {
		try (Statement s = con.createStatement()) {
			s.executeUpdate("CREATE TABLE like_names (id INTEGER PRIMARY KEY, name VARCHAR(255) NOT NULL)");
		}
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO like_names VALUES (?, ?)")) {
			for (int i = 0; i < NAMES.length; i++) {
				ps.setInt(1, i + 1);
				ps.setString(2, NAMES[i]);
				ps.executeUpdate();
			}
		}
		List<String> failures = new ArrayList<>();
		int matched = 0;
		for (String pattern : REACTION_PATTERNS) {
			List<Integer> literal = ids(con, "upper(name) LIKE upper(" + DbDriver.sqlLiteral(pattern) + ")", null);
			List<Integer> bound = ids(con, "upper(name) LIKE upper(?)", pattern);
			if (!literal.equals(bound)) {
				failures.add("reaction " + pattern + ": literal " + literal + ", bound " + bound);
			}
			matched += bound.size();
		}
		for (String pattern : DICTIONARY_PATTERNS) {
			String upper = pattern.toUpperCase();
			List<Integer> literal = ids(con, "UPPER(name) LIKE " + DbDriver.sqlLiteral(upper) + " ESCAPE '/'", null);
			List<Integer> bound = ids(con, "UPPER(name) LIKE ? ESCAPE '/'", upper);
			if (!literal.equals(bound)) {
				failures.add("dictionary " + pattern + ": literal " + literal + ", bound " + bound);
			}
			matched += bound.size();
		}
		assertTrue(failures.isEmpty(), db + ": " + String.join("\n  ", failures));
		assertTrue(matched > 0, db + ": no pattern matched anything");

		// the matches both forms agree on, where the databases agree
		assertEquals(List.of(1, 2, 3, 4, 5), ids(con, "upper(name) LIKE upper(?)", "%q'u%"), db);
		assertEquals(List.of(1, 4, 5), ids(con, "UPPER(name) LIKE ? ESCAPE '/'", "Q'U/%O/_T%"), db);
		assertEquals(List.of(1, 2, 3, 5), ids(con, "UPPER(name) LIKE ? ESCAPE '/'", "%T\\E"), db);
		assertEquals(List.of(6), ids(con, "UPPER(name) LIKE ? ESCAPE '/'", "A//B"), db);
		// the reaction search's backslash: PostgreSQL's default escape character; a plain character on Oracle
		assertEquals(db.equals("POSTGRES") ? List.of(1, 2, 3, 5) : List.of(),
				ids(con, "upper(name) LIKE upper(?)", "%t\\\\e"), db);
		assertEquals(db.equals("POSTGRES") ? List.of(4) : List.of(1, 2, 3, 5),
				ids(con, "upper(name) LIKE upper(?)", "%t\\e"), db);
	}

	private static List<Integer> ids(Connection con, String condition, String parameter) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("SELECT id FROM like_names WHERE " + condition + " ORDER BY id")) {
			if (parameter != null) {
				ps.setString(1, parameter);
			}
			List<Integer> out = new ArrayList<>();
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					out.add(rs.getInt(1));
				}
			}
			return out;
		}
	}
}
