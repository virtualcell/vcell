package cbit.vcell.message.server.dispatcher;

import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.db.SimRunRequest.Kind;
import cbit.vcell.messaging.db.SimRunRequest.State;
import cbit.vcell.messaging.db.SimRunRequestTable;
import cbit.vcell.messaging.db.SimulationJobTable;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.SimulationInfo;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BrokenBarrierException;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The run-request processor on the real database layer of step 2a: {@link SimRunRequestTable} and
 * {@code SimRunRequestDbDriver} through {@link AdminDBTopLevel}, and the real {@code vc_simulationjob} DDL and SQL
 * (including {@code sim_job_task_unique}) through {@link SimulationDatabaseDirect}, on PostgreSQL
 * (docs/sched-run-request-proposal.md §3.2 "Two scheds on one site during a rolling restart", §3.4).
 *
 * <ul>
 *   <li>Two processors (two scheds: separate engines, separate {@link SimulationDatabaseDirect}s) carry out one
 *       PENDING START at the same moment. Both get past their own checks and into the engine; the database refuses
 *       the second insert, and the loser ends ACCEPTED with the winner's run. One run is created.</li>
 *   <li>A second sched that read the PENDING row before the first one decided it ends ACCEPTED with the same run
 *       (the conditional complete reports success for an identical decision) and creates nothing.</li>
 *   <li>A START whose simulation is deleted is gone with it (cascade); the processor finds nothing.</li>
 * </ul>
 *
 * <p>{@code vc_userinfo} and {@code vc_simulation} are stand-ins with the columns the job SQL joins on, so the
 * simulation summary ({@link SimulationDatabase#getSimulationRep}) and info are read from the stand-ins here
 * rather than through {@code DatabaseServerImpl}, which needs the full schema.
 *
 * <p>Tagged Oracle_IT like the other container tests of vcell-server ({@code SimRunRequestSqlTest},
 * {@code SimulationJobDoneIsFinalSqlTest}): it runs in the regression workflow's Oracle_IT group, not in the fast lane.
 */
@Tag("Oracle_IT")
@ResourceLock("vcellGlobalConfig")
public class RunRequestProcessorPostgresTest {

	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final User OWNER = new User("runRequestOwner", new KeyValue("11"));

	private static PostgreSQLContainer<?> postgres;
	private static ConnectionFactory conFactory;

	@BeforeAll
	public static void startDatabase() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		DispatcherTestUtils.setRequiredProperties(); // this site is "test"
		postgres = new PostgreSQLContainer<>(POSTGRES_IMAGE).withUsername("vcell").withPassword(PASSWORD).withDatabaseName("vcelltest");
		postgres.start();
		conFactory = new SimpleConnectionFactory(postgres.getJdbcUrl());
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD); Statement stmt = con.createStatement()) {
			stmt.executeUpdate(new PostgresKeyFactory().getCreateSQL());
			stmt.executeUpdate("CREATE TABLE vc_userinfo (id NUMERIC PRIMARY KEY, userid VARCHAR(255) NOT NULL)");
			stmt.executeUpdate("CREATE TABLE vc_simulation (id NUMERIC PRIMARY KEY, ownerRef NUMERIC NOT NULL REFERENCES vc_userinfo(id))");
			stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(DatabaseSyntax.POSTGRES));
			stmt.executeUpdate(SimRunRequestTable.table.getCreateSQL(DatabaseSyntax.POSTGRES));
			for (String indexSql : SimRunRequestTable.table.getCreateIndexSQL()) {
				stmt.executeUpdate(indexSql);
			}
			stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (" + OWNER.getID() + ",'" + OWNER.getName() + "')");
		}
	}

	@AfterAll
	public static void stopDatabase() {
		if (postgres != null) postgres.stop();
		DispatcherTestUtils.restoreRequiredProperties();
	}

	@Test
	public void twoProcessorsCarryingOutOnePendingStartAtOnceCreateOneRun() throws Exception {
		KeyValue simKey = simulation(1001);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		SimRunRequest request = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);

		// both scheds have read the job table and are about to insert job 0's first task when they meet here
		CyclicBarrier bothInserting = new CyclicBarrier(2);
		AtomicInteger arrivedAtInsert = new AtomicInteger();
		RecordingStore storeA = new RecordingStore(null);
		RecordingStore storeB = new RecordingStore(null);
		RunRequestProcessor schedA = processor(new SchedDB(bothInserting, arrivedAtInsert), storeA);
		RunRequestProcessor schedB = processor(new SchedDB(bothInserting, arrivedAtInsert), storeB);

		List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
		Thread a = new Thread(() -> run(schedA, failures), "sched A");
		Thread b = new Thread(() -> run(schedB, failures), "sched B");
		a.start();
		b.start();
		a.join(60_000);
		b.join(60_000);

		assertEquals(List.of(), failures);
		assertEquals(2, arrivedAtInsert.get(), "both scheds got into the engine and tried to insert");
		assertEquals(1, countJobRows(simKey), "one run");
		SimRunRequest decided = adminDb.getSimRunRequest(request.id(), false);
		assertEquals(State.ACCEPTED, decided.state(), decided.toString());
		assertEquals(0, decided.runID(), decided.toString());
		// the loser is refused by the database and then decides the request from the stored run: both record the same
		assertEquals(List.of("ACCEPTED run 0 problem null -> true"), storeA.completions, "sched A");
		assertEquals(List.of("ACCEPTED run 0 problem null -> true"), storeB.completions, "sched B");
	}

	@Test
	public void aSecondSchedThatReadTheRowBeforeTheFirstDecidedItEndsAcceptedWithTheSameRun() throws Exception {
		KeyValue simKey = simulation(1002);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		SimRunRequest request = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);
		List<SimRunRequest> readBySchedB = RunRequestProcessor.RunRequestStore.of(adminDb).getPendingSimRunRequests(VCellServerID.getSystemServerID(), 50)
				.stream().filter(r -> r.id().equals(request.id())).toList();
		assertEquals(1, readBySchedB.size());

		processor(new SchedDB(null, null), new RecordingStore(null)).processPendingRequests(); // sched A carries it out
		SimRunRequest afterA = adminDb.getSimRunRequest(request.id(), false);
		assertEquals(State.ACCEPTED, afterA.state());

		// sched B carries out the row it read while it was still PENDING
		RecordingStore storeB = new RecordingStore(readBySchedB);
		processor(new SchedDB(null, null), storeB).processPendingRequests();

		assertEquals(1, countJobRows(simKey), "no second run");
		SimRunRequest afterB = adminDb.getSimRunRequest(request.id(), false);
		assertEquals(State.ACCEPTED, afterB.state());
		assertEquals(afterA.runID(), afterB.runID());
		assertEquals(List.of("ACCEPTED run " + afterA.runID() + " problem null -> true"), storeB.completions,
				"sched B decides the same, so its conditional complete reports success");
	}

	/**
	 * Two scheds, a two-job scan. Sched B checks job 0 before sched A inserts anything, then sched A carries the request
	 * out completely, then B reads job 1: it finds A's new run active. B must take that as this request's run (ACCEPTED
	 * with it), not as a running simulation that blocks the start.
	 */
	@Test
	public void twoSchedsOnAScanTheOneThatSeesTheOthersRunMidCheckAcceptsIt() throws Exception {
		KeyValue simKey = simulation(1004);
		SCAN_COUNTS.put(simKey.toString(), 2);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		SimRunRequest request = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);

		RecordingStore storeA = new RecordingStore(null);
		RecordingStore storeB = new RecordingStore(null);
		RunRequestProcessor schedA = processor(new SchedDB(null, null), storeA);
		SchedDB dbB = new SchedDB(null, null);
		List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
		dbB.beforeReadingJob1 = () -> run(schedA, failures);
		processor(dbB, storeB).processPendingRequests();

		assertEquals(List.of(), failures);
		assertEquals(2, countJobRows(simKey), "one run of two jobs");
		assertEquals(List.of("ACCEPTED run 0 problem null -> true"), storeA.completions, "sched A");
		assertEquals(List.of("ACCEPTED run 0 problem null -> true"), storeB.completions, "sched B");
	}

	/** A row a newer writer produced (an unknown kind) neither breaks the poll nor stays PENDING. */
	@Test
	public void aRowOfAnUnknownKindIsRejectedAndDoesNotBlockTheOthers() throws Exception {
		KeyValue simKey = simulation(1005);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		update("INSERT INTO vc_simrunrequest (id, simRef, serverID, kind, ownerRef, requesterRef, state, createDate)"
				+ " VALUES (nextval('newSeq'), " + simKey + ", '" + VCellServerID.getSystemServerID() + "', 'RESTART', "
				+ OWNER.getID() + ", " + OWNER.getID() + ", 'PENDING', current_timestamp)");
		SimRunRequest start = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);

		processor(new SchedDB(null, null), new RecordingStore(null)).processPendingRequests();

		assertEquals(State.ACCEPTED, adminDb.getSimRunRequest(start.id(), false).state(), "the next request is carried out");
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD);
			 Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT id, state, problem FROM vc_simrunrequest WHERE kind = 'RESTART'")) {
			assertTrue(rs.next());
			assertEquals("REJECTED", rs.getString(2));
			assertEquals(RunRequestProcessor.PROBLEM_INTERNAL_ERROR, rs.getString(3));
			assertEquals(SimRunRequest.Kind.UNKNOWN, adminDb.getSimRunRequest(new KeyValue(rs.getBigDecimal(1)), false).kind());
		}
	}

	/**
	 * Round 3, on the real tables: a partial start of a three-job scan (job 0 inserted, job 1 fails) is stopped and
	 * REJECTED. Job 0 is then one run ahead of jobs 1 and 2, so the next start creates job 0 at run 1 and the others at
	 * run 0. That start must be ACCEPTED with all three jobs active.
	 */
	@Test
	public void aStartAfterAPartialStartOfAScanIsAcceptedWithAllJobs() throws Exception {
		KeyValue simKey = simulation(1006);
		SCAN_COUNTS.put(simKey.toString(), 3);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		SimRunRequest partial = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);
		SchedDB failing = new SchedDB(null, null);
		failing.insertsBeforeFailure = 1;
		processor(failing, new RecordingStore(null)).processPendingRequests();

		SimRunRequest rejected = adminDb.getSimRunRequest(partial.id(), false);
		assertEquals(State.REJECTED, rejected.state(), rejected.toString());
		assertEquals(RunRequestProcessor.PROBLEM_INTERNAL_ERROR, rejected.problem());
		SchedDB db = new SchedDB(null, null);
		assertEquals(cbit.vcell.server.SimulationJobStatus.SchedulerStatus.STOPPED, db.getLatestSimulationJobStatus(simKey, 0).getSchedulerStatus());
		assertEquals(null, db.getLatestSimulationJobStatus(simKey, 1));

		SimRunRequest next = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);
		RecordingStore store = new RecordingStore(null);
		processor(db, store).processPendingRequests();

		assertEquals(List.of("ACCEPTED run 1 problem null -> true"), store.completions);
		assertEquals(16, db.getLatestSimulationJobStatus(simKey, 0).getTaskID(), "job 0 at run 1");
		for (int job = 0; job < 3; job++) {
			assertTrue(db.getLatestSimulationJobStatus(simKey, job).getSchedulerStatus().isActive(), "job " + job + " active");
		}
		assertEquals(0, db.getLatestSimulationJobStatus(simKey, 1).getTaskID(), "job 1 at run 0: its first task");
		assertEquals(State.ACCEPTED, adminDb.getSimRunRequest(next.id(), false).state());
	}

	@Test
	public void aStartOfADeletedSimulationIsGoneAndCreatesNothing() throws Exception {
		KeyValue simKey = simulation(1003);
		AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
		SimRunRequest request = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), Kind.START, OWNER.getID(), null);
		update("DELETE FROM vc_simulation WHERE id = " + simKey);

		processor(new SchedDB(null, null), new RecordingStore(null)).processPendingRequests();

		assertEquals(null, adminDb.getSimRunRequest(request.id(), false), "the request went with the simulation");
		assertEquals(0, countJobRows(simKey));
	}

	/** The processor as sched builds it ({@link RunRequestProcessor#create}), with a Slurm stand-in that kills nothing. */
	private static RunRequestProcessor processor(SchedDB db, RecordingStore store) {
		return RunRequestProcessor.create(store, db, new SimulationDispatcherEngine(), new MockVCMessageSession(),
				new MockHtcProxy(null, "htcUser", null));
	}

	/** The real request table (its own AdminDBTopLevel, as one sched has), recording each decision and its result. */
	private static final class RecordingStore implements RunRequestProcessor.RunRequestStore {
		private final RunRequestProcessor.RunRequestStore real;
		/** if set, what this sched's poll read earlier, while the row was still PENDING */
		private final List<SimRunRequest> earlierPoll;
		final List<String> completions = Collections.synchronizedList(new ArrayList<>());

		RecordingStore(List<SimRunRequest> earlierPoll) throws SQLException {
			this.real = RunRequestProcessor.RunRequestStore.of(new AdminDBTopLevel(conFactory));
			this.earlierPoll = earlierPoll;
		}

		@Override
		public List<SimRunRequest> getPendingSimRunRequests(VCellServerID serverID, int limit) throws SQLException, DataAccessException {
			return earlierPoll != null ? earlierPoll : real.getPendingSimRunRequests(serverID, limit);
		}

		@Override
		public boolean completeSimRunRequest(KeyValue requestKey, State state, Integer runID, String problem, String detail)
				throws SQLException, DataAccessException {
			boolean result = real.completeSimRunRequest(requestKey, state, runID, problem, detail);
			completions.add(state + " run " + runID + " problem " + problem + " -> " + result);
			return result;
		}

		@Override
		public SimRunRequest getSimRunRequest(KeyValue requestKey) throws SQLException, DataAccessException {
			return real.getSimRunRequest(requestKey);
		}
	}

	private static void run(RunRequestProcessor processor, List<Throwable> failures) {
		try {
			processor.processPendingRequests();
		} catch (Throwable t) {
			failures.add(t);
		}
	}

	/**
	 * sched's database access: the real job SQL of {@link SimulationDatabaseDirect} (uncached, as one process each),
	 * with the simulation summary from the stand-in tables. An optional barrier holds each insert until both scheds
	 * are inserting.
	 */
	private static final class SchedDB extends SimulationDatabaseDirect {
		private final CyclicBarrier barrier;
		private final AtomicInteger arrived;
		/** runs once, just before this sched reads job 1's latest task */
		volatile Runnable beforeReadingJob1;

		@Override
		public SimulationJobStatus getLatestSimulationJobStatus(KeyValue simKey, int jobIndex) throws DataAccessException, SQLException {
			Runnable hook = beforeReadingJob1;
			if (jobIndex == 1 && hook != null) {
				beforeReadingJob1 = null;
				hook.run();
			}
			return super.getLatestSimulationJobStatus(simKey, jobIndex);
		}

		SchedDB(CyclicBarrier barrier, AtomicInteger arrived) throws SQLException {
			super(new AdminDBTopLevel(conFactory), null, false);
			this.barrier = barrier;
			this.arrived = arrived;
		}

		/** inserts that succeed before every further insert fails; negative: never fail */
		volatile int insertsBeforeFailure = -1;

		@Override
		public void insertSimulationJobStatus(SimulationJobStatus status) throws DataAccessException, SQLException {
			if (insertsBeforeFailure == 0) {
				throw new SQLException("connection lost while inserting job " + status.getJobIndex());
			}
			if (insertsBeforeFailure > 0) {
				insertsBeforeFailure--;
			}
			if (barrier != null) {
				arrived.incrementAndGet();
				try {
					barrier.await(20, TimeUnit.SECONDS);
				} catch (InterruptedException | BrokenBarrierException | TimeoutException e) {
					throw new IllegalStateException("the other sched never reached the insert", e);
				}
			}
			super.insertSimulationJobStatus(status);
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue simKey) throws SQLException {
			try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD);
				 PreparedStatement ps = con.prepareStatement("SELECT u.id, u.userid FROM vc_simulation s, vc_userinfo u WHERE s.ownerRef = u.id AND s.id = ?")) {
				ps.setBigDecimal(1, new BigDecimal(simKey.toString()));
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) return null;
					User owner = new User(rs.getString(2), new KeyValue(rs.getBigDecimal(1)));
					int scanCount = SCAN_COUNTS.getOrDefault(simKey.toString(), 1);
					return new SimulationRep(simKey, BigDecimal.ONE, "sim" + simKey, owner, new KeyValue("3"), null, new MathOverrides.Element[0]) {
						@Override
						public int getScanCount() {
							return scanCount;
						}
					};
				}
			}
		}

		@Override
		public SimulationInfo getSimulationInfo(User user, KeyValue simKey) throws DataAccessException {
			try {
				return getSimulationRep(simKey) == null ? null : new MockSimulationDB().getSimulationInfo(user, simKey);
			} catch (SQLException e) {
				throw new DataAccessException(e.getMessage(), e);
			}
		}

		@Override
		public SpecialUser getUser(String username) {
			return new SpecialUser(OWNER.getName(), OWNER.getID(), new SpecialUser.SPECIAL_CLAIM[0]);
		}
	}

	/** scan count per simulation key (1 if absent) */
	private static final java.util.Map<String, Integer> SCAN_COUNTS = new java.util.concurrent.ConcurrentHashMap<>();

	private static KeyValue simulation(long id) throws Exception {
		update("INSERT INTO vc_simulation (id, ownerRef) VALUES (" + id + "," + OWNER.getID() + ")");
		return new KeyValue(Long.toString(id));
	}

	private static int countJobRows(KeyValue simKey) throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD);
			 Statement stmt = con.createStatement();
			 ResultSet rs = stmt.executeQuery("SELECT COUNT(*) FROM vc_simulationjob WHERE simRef = " + simKey)) {
			rs.next();
			return rs.getInt(1);
		}
	}

	private static void update(String sql) throws Exception {
		try (Connection con = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", PASSWORD); Statement stmt = con.createStatement()) {
			stmt.executeUpdate(sql);
		}
	}

	/** One fresh JDBC connection per call, as the pooled factory hands out. */
	private static final class SimpleConnectionFactory implements ConnectionFactory {
		private final String url;
		private final KeyFactory keyFactory = new PostgresKeyFactory();

		SimpleConnectionFactory(String url) {
			this.url = url;
		}

		@Override public Connection getConnection(Object lock) throws SQLException {
			Connection con = DriverManager.getConnection(url, "vcell", PASSWORD);
			con.setAutoCommit(false);
			return con;
		}
		@Override public void failed(Connection con, Object lock) throws SQLException { release(con, lock); }
		@Override public void release(Connection con, Object lock) throws SQLException { if (!con.isClosed()) con.close(); }
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { return keyFactory; }
		@Override public DatabaseSyntax getDatabaseSyntax() { return DatabaseSyntax.POSTGRES; }
	}
}
