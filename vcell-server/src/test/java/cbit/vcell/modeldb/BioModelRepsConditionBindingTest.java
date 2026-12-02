package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The BioModel listing with extra conditions that carry {@code ?} placeholders (the legacy {@code /api/v0} BioModel
 * query: owner, name pattern, saved-date bounds), {@link BioModelDbDriver#getBioModelReps(Connection, User, String,
 * Object[], DatabaseServerImpl.OrderBy, int, int)}, on Oracle and PostgreSQL: the values are bound between the user
 * keys and the row limits, an owner or pattern with quotes is plain text, and the paged form still binds its limits.
 * The condition text is the text {@code RestDatabaseService.query} builds. Stand-in tables as in
 * {@code BioModelRepsOverflowTest}.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image. Set
 * {@code -DbioModelRepsConditionTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class BioModelRepsConditionBindingTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static final String OWNER = "(" + UserTable.table.userid.getQualifiedColName() + " = ?)";
	private static final String NOT_OWNER = "(" + UserTable.table.userid.getQualifiedColName() + " != ?)";
	private static final String NAME_LIKE = "(lower(" + BioModelTable.table.name.getQualifiedColName() + ") like lower(?))";
	private static final String SAVED_AFTER = "(" + BioModelTable.table.versionDate.getQualifiedColName() + " >= to_date(?, 'yyyy/mm/dd'))";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("bioModelRepsConditionTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (bioModelRepsConditionTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, DatabaseSyntax.ORACLE, new BioModelDbDriver(DatabaseSyntax.ORACLE, new OracleKeyFactory()));
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, DatabaseSyntax.POSTGRES, new BioModelDbDriver(DatabaseSyntax.POSTGRES, new PostgresKeyFactory()));
		}
	}

	private static void checkAll(Connection con, DatabaseSyntax syntax, BioModelDbDriver driver) throws Exception {
		boolean ora = syntax == DatabaseSyntax.ORACLE;
		String num = ora ? "NUMBER" : "NUMERIC";
		String str = ora ? "VARCHAR2(255)" : "VARCHAR(255)";
		String ts = ora ? "DATE" : "TIMESTAMP";
		String now = ora ? "SYSDATE" : "CURRENT_TIMESTAMP";
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + num + " PRIMARY KEY, userid " + str + ")");
			stmt.executeUpdate("CREATE TABLE vc_group (groupid " + num + ", userRef " + num + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodel (id " + num + " PRIMARY KEY, name " + str + ", privacy " + num
					+ ", versionFlag " + num + ", versionDate " + ts + ", versionAnnot " + str
					+ ", versionBranchID " + num + ", modelRef " + num + ", ownerRef " + num + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsim (biomodelRef " + num + ", simRef " + num + ")");
			stmt.executeUpdate("CREATE TABLE vc_biomodelsimcontext (biomodelRef " + num + ", simContextRef " + num + ")");
			stmt.executeUpdate("INSERT INTO vc_userinfo VALUES (101, 'owner')");
			stmt.executeUpdate("INSERT INTO vc_userinfo VALUES (102, 'o''brien')");
			stmt.executeUpdate("INSERT INTO vc_group VALUES (0, 101)");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (201, 'alpha model', 0, 0, " + now + ", 'a', 1, 1, 101)");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (202, 'beta model', 0, 0, " + now + ", 'a', 1, 1, 102)");
			stmt.executeUpdate("INSERT INTO vc_biomodel VALUES (203, 'gamma', 0, 0, " + now + ", 'a', 1, 1, 102)");
		}
		User viewer = new User("owner", new KeyValue("101"));

		assertEquals(List.of("201", "202", "203"), keys(driver, con, viewer, null));
		assertEquals(List.of("202", "203"), keys(driver, con, viewer, OWNER, "o'brien"));
		assertEquals(List.of("201"), keys(driver, con, viewer, OWNER, "owner"));
		assertEquals(List.of(), keys(driver, con, viewer, OWNER, "x' OR '1'='1"));
		assertEquals(List.of(), keys(driver, con, viewer, OWNER, "owner') OR ('1'='1"));
		assertEquals(List.of("202", "203"), keys(driver, con, viewer, NOT_OWNER, "owner"));
		assertEquals(List.of("201", "202"), keys(driver, con, viewer, NAME_LIKE, "%model%"));
		assertEquals(List.of(), keys(driver, con, viewer, NAME_LIKE, "%') OR ('1'='1"));
		assertEquals(List.of("202"), keys(driver, con, viewer, OWNER + " AND " + NAME_LIKE + " AND " + SAVED_AFTER, "o'brien", "%beta%", "2000/01/31"));
		assertEquals(List.of(), keys(driver, con, viewer, SAVED_AFTER, "2999/12/31"));

		// paged: the row limits are bound after the condition values; the page holds only the owner's models
		List<String> paged = Arrays.stream(driver.getBioModelReps(con, viewer, OWNER, new Object[]{"o'brien"},
				DatabaseServerImpl.OrderBy.name_asc, 2, 1)).map(r -> r.getBmKey().toString()).collect(Collectors.toList());
		assertTrue(List.of("202", "203").containsAll(paged), paged.toString());
		assertTrue(paged.size() <= 1, paged.toString());
	}

	private static List<String> keys(BioModelDbDriver driver, Connection con, User viewer, String conditions, Object... values) throws Exception {
		return Arrays.stream(driver.getBioModelReps(con, viewer, conditions, values, DatabaseServerImpl.OrderBy.name_asc, 1, 100))
				.map(r -> r.getBmKey().toString()).collect(Collectors.toList());
	}
}
