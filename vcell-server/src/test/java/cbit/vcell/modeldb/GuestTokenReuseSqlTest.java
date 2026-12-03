package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.auth.JWTUtils;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * {@link UserDbDriver#getReusableApiAccessTokens}, the read behind the shared guest token (vcell-rest
 * {@code GuestTokenService}), on Oracle and PostgreSQL: it finds the newest tokens (newest expiry first, at most the
 * number asked for) of the given user and API client that are not invalidated and expires inside the window, and nothing else; it writes nothing. Tokens are written by the
 * real {@link UserDbDriver#generateApiAccessToken}, so their dates are stored as production stores them (on PostgreSQL
 * without the time of day). Stand-in tables under their real names, with only the columns these statements use.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code CallerValueBindingSqlTest}. Set
 * {@code -DguestTokenReuseTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class GuestTokenReuseSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final long DAY = Duration.ofDays(1).toMillis();

	private static final User GUEST = new User(User.VCELL_GUEST_NAME, new KeyValue("140220477"));
	private static final User ALICE = new User("alice", new KeyValue("102"));
	private static final KeyValue CLIENT = new KeyValue("501");
	private static final KeyValue OTHER_CLIENT = new KeyValue("502");

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		JWTUtils.setRsaJsonWebKey(JWTUtils.createNewJsonWebKey("guest-token-reuse-test"));
		if (!"postgres".equals(System.getProperty("guestTokenReuseTest.only"))) {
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
		JWTUtils.setRsaJsonWebKey(null);
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
	}

	@Test
	public void oracle() throws Exception {
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (guestTokenReuseTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE, new OracleKeyFactory(), "NUMBER", "VARCHAR2(4000)", "DATE");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES, new PostgresKeyFactory(), "BIGINT", "VARCHAR(4000)", "DATE");
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax syntax, KeyFactory keys, String keyType, String textType, String dateType) throws Exception {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate(keys.getCreateSQL());
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + keyType + " PRIMARY KEY, userid " + textType + " NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_apiaccesstoken (id " + keyType + " PRIMARY KEY, accesstoken " + textType + " NOT NULL, clientRef "
					+ keyType + " NOT NULL, userRef " + keyType + " NOT NULL, creationDate " + dateType + " NOT NULL, expireDate " + dateType
					+ " NOT NULL, status VARCHAR(20))");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (140220477, 'vcellguest')");
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (102, 'alice')");
		}
		con.setAutoCommit(false);
		UserDbDriver driver = new UserDbDriver();
		long now = System.currentTimeMillis();
		Date after = new Date(now + 3 * DAY);
		Date noLaterThan = new Date(now + 7 * DAY + Duration.ofHours(1).toMillis());

		assertEquals(List.of(), keys(driver.getReusableApiAccessTokens(con, syntax, CLIENT, GUEST, after, noLaterThan, 10)), "no tokens yet");

		// none of these may be reused
		driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 30 * DAY));              // beyond the 7-day cap
		driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 2 * DAY));               // under 3 days left
		ApiAccessToken expired = driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 2 * DAY));
		try (java.sql.PreparedStatement ps = con.prepareStatement("UPDATE vc_apiaccesstoken SET expireDate = ? WHERE id = ?")) {
			ps.setTimestamp(1, new java.sql.Timestamp(now - DAY));                                       // expired
			ps.setLong(2, Long.parseLong(expired.getKey().toString()));
			assertEquals(1, ps.executeUpdate());
		}
		driver.generateApiAccessToken(con, keys, CLIENT, ALICE, new Date(now + 6 * DAY));               // another user
		driver.generateApiAccessToken(con, keys, OTHER_CLIENT, GUEST, new Date(now + 6 * DAY));         // another client
		ApiAccessToken invalidated = driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 6 * DAY));
		driver.setApiAccessTokenStatus(con, invalidated.getKey(), ApiAccessToken.AccessTokenStatus.invalidated);
		con.commit();
		assertEquals(List.of(), keys(driver.getReusableApiAccessTokens(con, syntax, CLIENT, GUEST, after, noLaterThan, 10)), "nothing fits the rule");

		// three that fit: newest expiry first, at most maxRows of them
		ApiAccessToken fourDays = driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 4 * DAY));
		ApiAccessToken sixDays = driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 6 * DAY));
		ApiAccessToken fiveDays = driver.generateApiAccessToken(con, keys, CLIENT, GUEST, new Date(now + 5 * DAY));
		con.commit();
		List<ApiAccessToken> found = driver.getReusableApiAccessTokens(con, syntax, CLIENT, GUEST, after, noLaterThan, 10);
		assertEquals(keys(List.of(sixDays, fiveDays, fourDays)), keys(found));
		assertEquals(sixDays.getToken(), found.get(0).getToken());
		assertEquals(User.VCELL_GUEST_NAME, found.get(0).getUser().getName());
		assertEquals(GUEST.getID(), found.get(0).getUser().getID());
		assertEquals(ApiAccessToken.AccessTokenStatus.created, found.get(0).getStatus());
		assertEquals(keys(List.of(sixDays, fiveDays)), keys(driver.getReusableApiAccessTokens(con, syntax, CLIENT, GUEST, after, noLaterThan, 2)));

		// a row written before the status column was filled (status NULL) counts as created
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("UPDATE vc_apiaccesstoken SET status = NULL WHERE id = " + fourDays.getKey());
			stmt.executeUpdate("DELETE FROM vc_apiaccesstoken WHERE id IN (" + sixDays.getKey() + ", " + fiveDays.getKey() + ")");
		}
		con.commit();
		assertEquals(keys(List.of(fourDays)), keys(driver.getReusableApiAccessTokens(con, syntax, CLIENT, GUEST, after, noLaterThan, 10)));

		// a read only
		assertEquals(7, count(con));
		con.rollback();
	}

	private static List<KeyValue> keys(List<ApiAccessToken> tokens) {
		return tokens.stream().map(ApiAccessToken::getKey).toList();
	}

	private static long count(Connection con) throws SQLException {
		try (Statement stmt = con.createStatement(); ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM vc_apiaccesstoken")) {
			rs.next();
			return rs.getLong(1);
		}
	}
}
