package org.vcell.access;

import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;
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
import org.vcell.util.DataAccessException;
import org.vcell.util.ObjectNotFoundException;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataIdentifier;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RpcDataReadAccess} on Oracle and PostgreSQL, with the real {@link AccessPolicy} and owner lookups, on
 * {@code AccessPolicySqlTest}'s fixture (plus user names, field data names and a support-staff share): owner, shared,
 * public, an unrelated user, admin, support staff; the owner a request names checked against the database's; and the
 * hot path (one data set read again and again) answered from the caches without a query.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code AccessPolicySqlTest}.
 */
@Tag("Oracle_IT")
public class RpcDataReadAccessSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	static final User OWNER = AccessPolicySqlTest.OWNER;     // 101
	static final User MEMBER = AccessPolicySqlTest.MEMBER;   // 102, in group 500
	static final User OTHER = AccessPolicySqlTest.OTHER;     // 103
	static final User ADMIN = AccessPolicySqlTest.ADMIN;     // 104
	static final User SUPPORT = new User("support", new KeyValue("107"));   // vcellSupport claim
	static final int SUPPORT_ACCOUNT = 108;                                  // the VCellSupport account
	static final int SUPPORT_GROUP = 600;                                    // = {VCellSupport}
	static final int S_SUPPORT_SHARED = 1026;   // OWNER's, linked only by private-to-support BioModel 2013 (Q-12)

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
		checkAll(new AccessPolicySqlTest.TestConnections(url, "system", PASSWORD, DatabaseSyntax.ORACLE));
	}

	@Test
	public void postgres() throws Exception {
		checkAll(new AccessPolicySqlTest.TestConnections(postgres.getJdbcUrl(), "vcell", PASSWORD, DatabaseSyntax.POSTGRES));
	}

	/** Counts the connections the checks take: a query takes one. */
	static final class CountingConnections extends AccessPolicySqlTest.TestConnections {
		final AtomicInteger taken = new AtomicInteger();

		CountingConnections(AccessPolicySqlTest.TestConnections db) {
			super(db.url, db.user, db.password, db.syntax);
		}

		@Override
		public synchronized Connection getConnection(Object lock) throws SQLException {
			taken.incrementAndGet();
			return super.getConnection(lock);
		}
	}

	private static void checkAll(AccessPolicySqlTest.TestConnections db) throws Exception {
		String v = db.syntax == DatabaseSyntax.ORACLE ? "VARCHAR2(255)" : "VARCHAR(255)";
		try (Connection con = db.open()) {
			AccessPolicySqlTest.createTables(con, db.syntax);
			AccessPolicySqlTest.insertFixtures(con);
			try (Statement s = con.createStatement()) {
				// the columns the owner lookups read, which AccessPolicySqlTest's stand-in tables leave out
				s.executeUpdate("ALTER TABLE vc_userinfo ADD userid " + v);
				s.executeUpdate("ALTER TABLE vc_externaldata ADD externaldataname " + v);
				for (User u : new User[]{OWNER, MEMBER, OTHER, ADMIN}) {
					s.executeUpdate("UPDATE vc_userinfo SET userid = '" + u.getName() + "' WHERE id = " + u.getID());
				}
				s.executeUpdate("UPDATE vc_externaldata SET externaldataname = 'fd'");
				// support staff (Q-12): a claim holder, the support account, and a document shared with it only
				s.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (" + SUPPORT.getID() + ", '" + SUPPORT.getName() + "')");
				s.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (" + SUPPORT_ACCOUNT + ", 'VCellSupport')");
				s.executeUpdate("INSERT INTO vc_specialusers VALUES (70, 'vcellSupport', " + SUPPORT.getID() + ")");
				s.executeUpdate("INSERT INTO vc_group VALUES (55, " + SUPPORT_GROUP + ", " + SUPPORT_ACCOUNT + ")");
				s.executeUpdate("INSERT INTO vc_simulation VALUES (" + S_SUPPORT_SHARED + ", 101, 0, NULL)");
				s.executeUpdate("INSERT INTO vc_biomodel (id, ownerRef, privacy) VALUES (2013, 101, " + SUPPORT_GROUP + ")");
				s.executeUpdate("INSERT INTO vc_biomodelsim VALUES (4019, 2013, " + S_SUPPORT_SHARED + ")");
			}
		}
		CountingConnections counting = new CountingConnections(db);
		AccessPolicy policy = new AccessPolicy(counting);
		RpcDataReadAccess access = new RpcDataReadAccess(policy, counting);
		List<String> failures = new ArrayList<>();

		// owner, shared, public
		expect(access, failures, OWNER, results(AccessPolicySqlTest.S_PRIVATE), true);
		expect(access, failures, OWNER, results(AccessPolicySqlTest.S_UNLINKED), true);
		expect(access, failures, MEMBER, results(AccessPolicySqlTest.S_SHARED), true);
		expect(access, failures, MEMBER, results(AccessPolicySqlTest.S_MATH_SHARED), true);
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_BOTH_VERSIONS), true);    // a public version links it
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_MATH_PUBLIC), true);
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_PARENT), true);           // through its public child (DM-3)
		// an unrelated user
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_PRIVATE), false);
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_SHARED), false);
		expect(access, failures, MEMBER, results(AccessPolicySqlTest.S_V2_ONLY), false);
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_PARENT_XOWNER), false);   // cross-owner child: no reach
		expect(access, failures, AccessPolicySqlTest.STRAY, results(AccessPolicySqlTest.S_PRIVATE_GROUP_ROW), false);
		expect(access, failures, OTHER, results(AccessPolicySqlTest.S_UNKNOWN), false);
		// admin: every existing simulation, nothing else
		expect(access, failures, ADMIN, results(AccessPolicySqlTest.S_PRIVATE), true);
		expect(access, failures, ADMIN, results(AccessPolicySqlTest.S_OTHERS_LINKED), true);
		expect(access, failures, ADMIN, results(AccessPolicySqlTest.S_UNKNOWN), false);
		// support staff: no path of their own; what the policy's results rule reaches (Q-12), nothing private
		expect(access, failures, SUPPORT, results(AccessPolicySqlTest.S_PRIVATE), false);
		expect(access, failures, SUPPORT, results(AccessPolicySqlTest.S_SHARED), false);
		expect(access, failures, SUPPORT, results(AccessPolicySqlTest.S_BOTH_VERSIONS), true);
		// a document shared with the support account: its results only by the reach of that document, so exactly when
		// support staff can read the BioModel that links them (canReadBioModel grants reach; Q-12 reach is #2510)
		expect(access, failures, SUPPORT, results(S_SUPPORT_SHARED), policy.canReadBioModel(SUPPORT, key(2013)));
		// the owner a request names must be the database's
		expect(access, failures, OTHER, new VCSimulationDataIdentifier(
				new VCSimulationIdentifier(key(AccessPolicySqlTest.S_BOTH_VERSIONS), OTHER), 0), false);
		expect(access, failures, OTHER, new VCSimulationDataIdentifier(
				new VCSimulationIdentifier(key(AccessPolicySqlTest.S_BOTH_VERSIONS), new User(OWNER.getName(), new KeyValue("999"))), 0), false);
		// field data: its owner and admins
		ExternalDataIdentifier fd = new ExternalDataIdentifier(key(AccessPolicySqlTest.FD_OWNERS), OWNER, "fd");
		expect(access, failures, OWNER, fd, true);
		expect(access, failures, ADMIN, fd, true);
		expect(access, failures, MEMBER, fd, false);
		expect(access, failures, SUPPORT, fd, false);
		expect(access, failures, OWNER, new ExternalDataIdentifier(key(AccessPolicySqlTest.FD_OWNERS), OTHER, "fd"), false);
		expect(access, failures, ADMIN, new ExternalDataIdentifier(key(7599), OWNER, "none"), false);
		assertTrue(failures.isEmpty(), db.syntax + ": " + failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));

		// the hot path: once a data set has been checked, more reads of it take no connection
		VCDataIdentifier hot = results(AccessPolicySqlTest.S_SHARED);
		access.requireReadable(MEMBER, "getSimDataBlock", new Object[]{null, MEMBER, hot, "v", 0.0});
		int before = counting.taken.get();
		for (int i = 0; i < 200; i++) {
			access.requireReadable(MEMBER, i % 2 == 0 ? "getSimDataBlock" : "getTimeSeriesValues", new Object[]{null, MEMBER, hot, "v", (double) i});
		}
		assertEquals(before, counting.taken.get(), db.syntax + ": repeated reads of one data set queried the database");
	}

	private static KeyValue key(int k) {
		return new KeyValue(Integer.toString(k));
	}

	private static VCSimulationDataIdentifier results(int sim) {
		User owner = sim == AccessPolicySqlTest.S_OTHERS_LINKED || sim == AccessPolicySqlTest.S_MATH_OTHERS_LINKED
				|| sim == AccessPolicySqlTest.S_CHILD_XOWNER || sim == AccessPolicySqlTest.S_MATH_CHILD_XOWNER ? OTHER : OWNER;
		return new VCSimulationDataIdentifier(new VCSimulationIdentifier(key(sim), owner), 0);
	}

	private static void expect(RpcDataReadAccess access, List<String> failures, User caller, VCDataIdentifier id, boolean allowed)
			throws DataAccessException {
		boolean actual;
		try {
			access.requireReadable(caller, "getMesh", new Object[]{caller, id});
			actual = true;
		} catch (ObjectNotFoundException e) {
			actual = false;
		}
		if (actual != allowed) {
			failures.add(caller.getName() + " " + id + ": expected " + (allowed ? "allowed" : "refused") + ", was " + (actual ? "allowed" : "refused"));
		}
	}
}
