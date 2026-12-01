package cbit.vcell.modeldb;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.Set;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;

import cbit.vcell.modeldb.DbDriver.GroupMember;

/**
 * {@link DbDriver#findGroupWithExactMembers} on Oracle and PostgreSQL: the sharing calls reuse a {@code vc_group}
 * group only when its members match exactly. A stand-in {@code vc_group} with the columns of {@code init.sql}
 * (PostgreSQL) and the shared Oracle schema.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code DocumentCurationRowSqlTest}.
 * Set {@code -DgroupExactMembersTest.only=postgres} to skip the Oracle half locally.
 */
@Tag("Oracle_IT")
public class GroupExactMembersSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		if (!"postgres".equals(System.getProperty("groupExactMembersTest.only"))) {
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
		Assumptions.assumeTrue(oracle != null, "Oracle skipped (groupExactMembersTest.only=postgres)");
		String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		try (Connection con = DriverManager.getConnection(url, "system", PASSWORD)) {
			checkAll(con, "NUMBER", "NUMBER");
		}
	}

	@Test
	public void postgres() throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD)) {
			checkAll(con, "BIGINT", "NUMERIC");
		}
	}

	private static final BigDecimal H = new BigDecimal("3000000001");   // a CRC32 value above int range
	private static final BigDecimal OTHER = new BigDecimal("17");
	private static final long BIG_USER = 300000000001L;
	private static final long BIG_GROUP = 300000000002L;

	private static GroupMember normal(long user) { return new GroupMember(user, false); }
	private static GroupMember hidden(long user) { return new GroupMember(user, true); }

	private static void checkAll(Connection con, String keyType, String hashType) throws SQLException {
		con.setAutoCommit(true);
		try (Statement stmt = con.createStatement()) {
			stmt.executeUpdate("CREATE TABLE vc_group (id " + keyType + " PRIMARY KEY, groupid " + keyType + " NOT NULL, userRef "
					+ keyType + " NOT NULL, isHiddenFromOwner " + keyType + " NOT NULL, groupMemberHash " + hashType + " NOT NULL)");
		}
		// the private and public groups (groupid 1 and 0, userRef 0)
		insert(con, 1, 1, 0, false, BigDecimal.ONE);
		insert(con, 2, 0, 0, false, BigDecimal.ZERO);
		// four groups with the same hash and different members; the first one returned by the hash alone is group 10
		insert(con, 100, 10, 101, false, H);
		insert(con, 101, 10, 102, false, H);
		insert(con, 110, 11, 101, false, H);
		insert(con, 120, 12, 101, true, H);
		insert(con, 130, 13, 105, false, H);
		insert(con, 131, 13, 105, false, H);   // a duplicated row: two rows, not the one-member set
		// two groups with exactly the same members: the lower id is reused
		insert(con, 140, 15, 103, false, H);
		insert(con, 141, 15, 104, true, H);
		insert(con, 150, 14, 103, false, H);
		insert(con, 151, 14, 104, true, H);
		// another hash
		insert(con, 200, 20, 106, false, OTHER);
		// ids above int range
		insert(con, 300, BIG_GROUP, BIG_USER, false, H);

		assertEquals(10L, find(con, H, Set.of(normal(101), normal(102))), "an exact match");
		assertEquals(11L, find(con, H, Set.of(normal(101))), "every group with the hash is compared, not only the first");
		assertEquals(12L, find(con, H, Set.of(hidden(101))), "hidden members are part of the comparison");
		assertNull(find(con, H, Set.of(normal(102))), "no group has exactly these members");
		assertNull(find(con, H, Set.of(normal(101), normal(102), normal(107))), "a superset of a group is not a match");
		assertNull(find(con, H, Set.of(normal(102), hidden(101))), "same users, other hidden flags");
		assertNull(find(con, H, Set.of(normal(105))), "a group with a duplicated row is not the one-member set");
		assertEquals(14L, find(con, H, Set.of(normal(103), hidden(104))), "the lowest matching group id");
		assertNull(find(con, H, Set.of(normal(106))), "a group with other members' hash is not found");
		assertEquals(20L, find(con, OTHER, Set.of(normal(106))));
		assertNull(find(con, BigDecimal.ONE, Set.of(normal(101))), "the private group is never a member set");
		assertNull(find(con, BigDecimal.ZERO, Set.of(normal(101))), "the public group is never a member set");
		assertEquals(BIG_GROUP, find(con, H, Set.of(normal(BIG_USER))), "ids above int range");
		assertNull(find(con, new BigDecimal("4294967295"), Set.of(normal(101))), "no group with the hash");
	}

	private static Long find(Connection con, BigDecimal hash, Set<GroupMember> members) throws SQLException {
		BigDecimal groupId = DbDriver.findGroupWithExactMembers(con, hash, members);
		return groupId == null ? null : groupId.longValueExact();
	}

	private static void insert(Connection con, long id, long groupId, long userRef, boolean hidden, BigDecimal hash) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement("INSERT INTO vc_group VALUES (?, ?, ?, ?, ?)")) {
			ps.setLong(1, id);
			ps.setLong(2, groupId);
			ps.setLong(3, userRef);
			ps.setLong(4, hidden ? 1 : 0);
			ps.setBigDecimal(5, hash);
			ps.executeUpdate();
		}
	}
}
