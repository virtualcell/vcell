package org.vcell.access;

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
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import java.sql.Connection;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link RpcDictionaryReadAccess} on Oracle and PostgreSQL, with the real {@link AccessPolicy}, on
 * {@code AccessPolicySqlTest}'s fixture plus stand-ins for the model content the dictionary reads ({@code vc_biomodel.modelRef},
 * {@code vc_reactstep}, {@code vc_modelsc}) and a support-staff share: a reaction's model and the species-name search
 * for the owner, a group member, a public version, an unrelated user, anonymous, admins and support staff.
 *
 * <p>Tagged Oracle_IT (regression group) because it needs the Oracle image, like {@code AccessPolicySqlTest}.
 */
@Tag("Oracle_IT")
public class RpcDictionaryReadAccessSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";

	static final User OWNER = AccessPolicySqlTest.OWNER;               // 101
	static final User MEMBER = AccessPolicySqlTest.MEMBER;             // 102, in group 500
	static final User OTHER = AccessPolicySqlTest.OTHER;               // 103
	static final User ADMIN = AccessPolicySqlTest.ADMIN;               // 104, admins
	static final User LEGACY_ADMIN = AccessPolicySqlTest.LEGACY_ADMIN; // 105, special0 (read as admins)
	static final User STRAY = AccessPolicySqlTest.STRAY;               // 106, a vc_group row for the private group
	static final User SUPPORT = new User("support", new KeyValue("107"));   // vcellSupport claim
	static final int SUPPORT_ACCOUNT = 108;                                  // the VCellSupport account
	static final int SUPPORT_GROUP = 600;                                    // = {VCellSupport}

	// models (vc_model keys, stand-ins) and the BioModel versions that link them (AccessPolicySqlTest's, plus 2013)
	static final int M_PRIVATE = 8001;      // linked by OWNER's private 2001
	static final int M_SHARED = 8002;       // linked by OWNER's 2002, shared with group 500 (MEMBER)
	static final int M_PUBLIC = 8003;       // linked by OWNER's public 2003 and private 2004
	static final int M_STRAY = 8004;        // linked by OWNER's private 2010; STRAY has a row for the private group
	static final int M_SUPPORT = 8005;      // linked by OWNER's 2013, shared with the support account only
	static final int M_UNLINKED = 8006;     // linked by no BioModel
	// one reaction in each model: reaction key = model key + 1000
	static final int R_PRIVATE = 9001, R_SHARED = 9002, R_PUBLIC = 9003, R_STRAY = 9004, R_SUPPORT = 9005, R_UNLINKED = 9006;
	static final int R_UNKNOWN = 9999;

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

	private static void checkAll(AccessPolicySqlTest.TestConnections db) throws Exception {
		String n = db.syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "BIGINT";
		String v = db.syntax == DatabaseSyntax.ORACLE ? "VARCHAR2(255)" : "VARCHAR(255)";
		try (Connection con = db.open()) {
			AccessPolicySqlTest.createTables(con, db.syntax);
			AccessPolicySqlTest.insertFixtures(con);
			try (Statement s = con.createStatement()) {
				// the model content the dictionary reads, which AccessPolicySqlTest's stand-in tables leave out
				s.executeUpdate("ALTER TABLE vc_biomodel ADD modelRef " + n);
				s.executeUpdate("CREATE TABLE vc_reactstep (id " + n + " PRIMARY KEY, modelRef " + n + " NOT NULL)");
				s.executeUpdate("CREATE TABLE vc_modelsc (id " + n + " PRIMARY KEY, modelRef " + n + " NOT NULL, name " + v + " NOT NULL)");
				// support staff (Q-12): a claim holder, the support account, and a BioModel shared with it only
				s.executeUpdate("INSERT INTO vc_userinfo (id) VALUES (" + SUPPORT.getID() + ")");
				s.executeUpdate("INSERT INTO vc_userinfo (id) VALUES (" + SUPPORT_ACCOUNT + ")");
				s.executeUpdate("INSERT INTO vc_specialusers VALUES (70, 'vcellSupport', " + SUPPORT.getID() + ")");
				s.executeUpdate("INSERT INTO vc_group VALUES (55, " + SUPPORT_GROUP + ", " + SUPPORT_ACCOUNT + ")");
				s.executeUpdate("INSERT INTO vc_biomodel (id, ownerRef, privacy) VALUES (2013, 101, " + SUPPORT_GROUP + ")");
				s.executeUpdate("ALTER TABLE vc_userinfo ADD userid " + v);
				s.executeUpdate("UPDATE vc_userinfo SET userid = 'VCellSupport' WHERE id = " + SUPPORT_ACCOUNT);
				int[][] links = {{2001, M_PRIVATE}, {2002, M_SHARED}, {2003, M_PUBLIC}, {2004, M_PUBLIC}, {2010, M_STRAY}, {2013, M_SUPPORT}};
				for (int[] l : links) {
					s.executeUpdate("UPDATE vc_biomodel SET modelRef = " + l[1] + " WHERE id = " + l[0]);
				}
				int sc = 9500;
				for (int m : new int[]{M_PRIVATE, M_SHARED, M_PUBLIC, M_STRAY, M_SUPPORT, M_UNLINKED}) {
					s.executeUpdate("INSERT INTO vc_reactstep VALUES (" + (m + 1000) + ", " + m + ")");
					s.executeUpdate("INSERT INTO vc_modelsc VALUES (" + (sc++) + ", " + m + ", 'RanC_cyt')");
				}
				// a second species in two models, for searches with two patterns
				s.executeUpdate("INSERT INTO vc_modelsc VALUES (" + (sc++) + ", " + M_PRIVATE + ", 'Ran_nuc')");
				s.executeUpdate("INSERT INTO vc_modelsc VALUES (" + (sc++) + ", " + M_PUBLIC + ", 'Ran_nuc')");
				// a name that a '_' wildcard would match but the escaped pattern must not
				s.executeUpdate("INSERT INTO vc_modelsc VALUES (" + (sc++) + ", " + M_SHARED + ", 'RanXnuc')");
			}
		}
		AccessPolicy policy = new AccessPolicy(db);
		RpcDictionaryReadAccess access = new RpcDictionaryReadAccess(policy, db);
		List<String> failures = new ArrayList<>();

		// a reaction's model: by the BioModel versions that link it
		model(access, failures, OWNER, R_PRIVATE, true);
		model(access, failures, OWNER, R_STRAY, true);
		model(access, failures, OWNER, R_SUPPORT, true);
		model(access, failures, MEMBER, R_SHARED, true);
		model(access, failures, MEMBER, R_PRIVATE, false);
		model(access, failures, OTHER, R_PUBLIC, true);           // a public version links it (a private one too)
		model(access, failures, null, R_PUBLIC, true);            // anonymous: public only
		model(access, failures, null, R_PRIVATE, false);
		model(access, failures, OTHER, R_PRIVATE, false);         // an unrelated user
		model(access, failures, OTHER, R_SHARED, false);
		model(access, failures, STRAY, R_STRAY, false);           // a private-group row grants nothing
		model(access, failures, OWNER, R_UNLINKED, false);        // no BioModel links the model
		model(access, failures, OWNER, R_UNKNOWN, false);
		model(access, failures, ADMIN, R_PRIVATE, true);          // admins: any linked model
		model(access, failures, ADMIN, R_SUPPORT, true);
		model(access, failures, LEGACY_ADMIN, R_PRIVATE, true);
		model(access, failures, ADMIN, R_UNLINKED, false);
		model(access, failures, ADMIN, R_UNKNOWN, false);
		model(access, failures, SUPPORT, R_SUPPORT, true);        // shared with the support account (Q-12)
		model(access, failures, SUPPORT, R_PRIVATE, false);
		model(access, failures, SUPPORT, R_PUBLIC, true);
		model(access, failures, OTHER, R_SUPPORT, false);

		// species-name matches: only versions the caller can read by their own row; an admin's list is a user's
		matches(access, failures, OWNER, new String[]{"%ranc_cyt%"}, 2001, 2002, 2003, 2004, 2010, 2013);
		matches(access, failures, MEMBER, new String[]{"%ranc_cyt%"}, 2002, 2003);
		matches(access, failures, OTHER, new String[]{"%ranc_cyt%"}, 2003);
		matches(access, failures, null, new String[]{"%ranc_cyt%"}, 2003);
		matches(access, failures, STRAY, new String[]{"%ranc_cyt%"}, 2003);
		matches(access, failures, ADMIN, new String[]{"%ranc_cyt%"}, 2003);
		matches(access, failures, SUPPORT, new String[]{"%ranc_cyt%"}, 2003, 2013);
		// every pattern must match; '/' escapes; the names are lowered, the patterns are used as given
		matches(access, failures, OWNER, new String[]{"%ranc_cyt%", "ran/_nuc"}, 2001, 2003, 2004);
		matches(access, failures, MEMBER, new String[]{"%ranc_cyt%", "ran/_nuc"}, 2003);
		matches(access, failures, OWNER, new String[]{"%RANC_CYT%"});
		matches(access, failures, OWNER, new String[]{"%nosuchspecies%"});

		assertTrue(failures.isEmpty(), db.syntax + ": " + failures.size() + " rows wrong:\n  " + String.join("\n  ", failures));
	}

	private static void model(RpcDictionaryReadAccess access, List<String> failures, User caller, int reaction, boolean allowed)
			throws DataAccessException {
		boolean actual = access.canReadReactionModel(caller, new KeyValue(Integer.toString(reaction)));
		if (actual != allowed) {
			failures.add("reaction " + reaction + " for " + name(caller) + ": expected " + allowed + ", got " + actual);
		}
	}

	private static void matches(RpcDictionaryReadAccess access, List<String> failures, User caller, String[] patterns,
								int... expected) throws DataAccessException {
		List<String> actual = access.speciesNameMatches(caller, patterns).stream().map(KeyValue::toString).toList();
		List<String> want = java.util.Arrays.stream(expected).mapToObj(Integer::toString).toList();
		if (!actual.equals(want)) {
			failures.add("matches " + String.join(",", patterns) + " for " + name(caller) + ": expected " + want + ", got " + actual);
		}
	}

	private static String name(User caller) {
		return caller == null ? "anonymous" : caller.getName();
	}
}
