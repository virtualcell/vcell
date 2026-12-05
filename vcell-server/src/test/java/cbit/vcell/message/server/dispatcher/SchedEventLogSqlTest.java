package cbit.vcell.message.server.dispatcher;

import cbit.rmi.event.WorkerEvent;
import cbit.vcell.message.VCMessage;
import cbit.vcell.message.VCMessagingConstants;
import cbit.vcell.message.VCellTopic;
import cbit.vcell.message.messages.MessageConstants;
import cbit.vcell.messaging.db.SimRunRequest;
import cbit.vcell.messaging.db.SimRunRequestTable;
import cbit.vcell.messaging.db.SimulationJobTable;
import cbit.vcell.modeldb.AdminDBTopLevel;
import cbit.vcell.modeldb.EventLogDbDriver;
import cbit.vcell.modeldb.EventLogTable;
import cbit.vcell.modeldb.EventLossLogs;
import cbit.vcell.modeldb.JobEvent;
import cbit.vcell.modeldb.SimulationRep;
import cbit.vcell.server.HtcJobID;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatus.SchedulerStatus;
import cbit.vcell.server.UpdateSynchronizationException;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationInfo;
import cbit.vcell.solver.VCSimulationIdentifier;
import cbit.vcell.solver.server.SimulationMessage;
import cbit.vcell.solver.server.SimulationMessage.DetailedState;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.WriterAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.api.dto.simulations.JobState;
import org.vcell.api.dto.simulations.SimulationJob;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.db.ConnectionFactory;
import org.vcell.db.DatabaseSyntax;
import org.vcell.db.KeyFactory;
import org.vcell.db.oracle.OracleKeyFactory;
import org.vcell.db.postgres.PostgresKeyFactory;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.SpecialUser;
import org.vcell.util.document.User;
import org.vcell.util.document.VCellServerID;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Sched writes {@code simulation-job} events with its job-row writes (docs/sched-event-log-proposal.md §3.2-§3.5,
 * §3.7, §5 "Sched"), on Oracle and on PostgreSQL: the real {@link SimulationStateMachine} (unchanged), the real
 * {@link SimulationDatabaseDirect} with its cache on, the real {@code vc_simulationjob} and {@code vc_eventlog} DDL and
 * SQL, a mocked message session and an injected clock for the coalescing interval.
 *
 * <ul>
 *   <li>a whole lifecycle: one event per transition, in id order, with the owner, subject, run and state; progress
 *   reported every 5 s for 2 minutes gets at most one event per 30 s; a transition 1 s after an event is not lost;</li>
 *   <li>the JMS messages to clients are the same, message for message, with events on and off; off writes no event
 *   and the same job rows (the kill switch);</li>
 *   <li>a system abort's event reaches the owner while its JMS message is still addressed to {@code All};</li>
 *   <li>a stop writes one {@code stopped} event; a stop that loses the race to a completion writes none;</li>
 *   <li>a 3-job scan started through the run-request processor (and its insert-counting wrapper) writes three
 *   {@code waiting} events, with job 0's run;</li>
 *   <li>after a restart (a new {@link SimulationDatabaseDirect}) the first progress write gets an event;</li>
 *   <li>a long message, ASCII or multi-byte, is cut in the event, never in the job row;</li>
 *   <li>with the event table missing, start, dispatch, worker events and stop all write their statuses, nothing
 *   throws, and the losses are reported in one ERROR line;</li>
 *   <li>a slow event insert (another session holds the table's lock) times out after 2 s: the status commits, the
 *   event is lost and counted.</li>
 * </ul>
 *
 * <p>{@code vc_userinfo} and {@code vc_simulation} are stand-ins with the columns the SQL reads. Tagged Oracle_IT
 * (regression group) because it needs the Oracle image, like {@code EventLogSqlTest}.
 */
@Tag("Oracle_IT")
@ResourceLock("vcellGlobalConfig")
public class SchedEventLogSqlTest {

	private static final String ORACLE_IMAGE = "gvenzl/oracle-free:23-slim-faststart";
	private static final String POSTGRES_IMAGE = "postgres:15";
	private static final String PASSWORD = "vcelltest";
	private static final User OWNER = new User("eventOwner", new KeyValue("11"));
	private static final User OTHER = new User("someoneElse", new KeyValue("12"));
	private static final long T0 = 1_780_000_000_000L;
	private static final HtcJobID HTC = new HtcJobID("4242", HtcJobID.BatchSystemType.SLURM);

	/** a status write that is still blocked after this long fails the slow-insert check (the negative control) */
	private static final long GUARD_MILLIS = 10_000;
	/** the slow-insert check's margin over the 2 s timeout: Oracle's timeout thread polls about once a second */
	private static final long PG_MARGIN_MILLIS = 3_000;
	private static final long ORACLE_MARGIN_MILLIS = 6_000;
	/** status writes per race check; raise it for a longer stress run ({@code -DschedEventLogSqlTest.raceWrites=300}) */
	private static final int RACE_WRITES = Integer.getInteger("schedEventLogSqlTest.raceWrites", 30);
	private static final String TIMEOUT_PROPERTY = "vcell.eventlog.insertTimeoutSeconds";
	/** the client's switch for out-of-band breaks */
	private static final String DISABLE_OOB = "oracle.net.disableOob";

	private static GenericContainer<?> oracle;
	private static PostgreSQLContainer<?> postgres;

	@BeforeAll
	public static void startDatabases() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		DispatcherTestUtils.setRequiredProperties(); // this site is "test"
		oracle = new GenericContainer<>(ORACLE_IMAGE)
				.withExposedPorts(1521)
				.withEnv("ORACLE_PASSWORD", PASSWORD)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1)
						.withStartupTimeout(Duration.ofMinutes(10)));
		oracle.start();
		postgres =new PostgreSQLContainer<>(POSTGRES_IMAGE)
				.withUsername("vcell").withPassword(PASSWORD).withDatabaseName("vcelltest");
		postgres.start();
	}

	/**
	 * Turns the Oracle server's out-of-band breaks on or off for new connections (the server process of each new
	 * connection reads {@code sqlnet.ora}). The image ships {@code DISABLE_OOB=ON} and {@code BREAK_POLL_SKIP=1000}
	 * (gvenzl/oci-oracle-xe#43): with them the server never sees a JDBC cancel while it waits for a lock. An Oracle
	 * server's default is on. Each file gets exactly one {@code DISABLE_OOB} line, whatever it had before (none, or
	 * either value); {@code BREAK_POLL_SKIP} is removed.
	 */
	private static void setOracleOutOfBandBreaks(boolean on) throws Exception {
		String value = on ? "OFF" : "ON";
		var result = oracle.execInContainer("bash", "-c",
				"files=$(find / -name sqlnet.ora 2>/dev/null); [ -n \"$files\" ] || exit 3; for f in $files; do"
						+ " sed -i -e '/^DISABLE_OOB/d' -e '/^BREAK_POLL_SKIP/d' \"$f\"; echo 'DISABLE_OOB=" + value + "' >> \"$f\"; done;"
						+ " cat $files");
		assertEquals(0, result.getExitCode(), "sqlnet.ora: " + result.getStdout() + result.getStderr());
		String other = on ? "DISABLE_OOB=ON" : "DISABLE_OOB=OFF";
		assertTrue(result.getStdout().contains("DISABLE_OOB=" + value) && !result.getStdout().contains(other),
				"out-of-band breaks " + (on ? "on" : "off") + ":\n" + result.getStdout());
	}

	@AfterAll
	public static void stopDatabases() {
		if (oracle != null) oracle.stop();
		if (postgres != null) postgres.stop();
		DispatcherTestUtils.restoreRequiredProperties();
	}

	@Test
	public void oracle() throws Exception {
		setOracleOutOfBandBreaks(true);
		String direct = directOracleUrl();
		String mapped = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
		String url = direct != null ? direct : mapped;
		Checks checks = new Checks(oracleFactory(url, false), direct != null);
		checks.all();

		// Out-of-band breaks off, in each way they can be: the JDBC cancel then goes in band, and the server may act on
		// it only after the lock is released. None of them may ever fail a status write.
		String mappedRoute = loginThrough(mapped);
		if (mappedRoute == null) {
			checks.with(oracleFactory(mapped, false))
					.aLockHeldPastTheTimeoutNeverFailsTheStatusWrite("the mapped port (a forwarded route on Docker Desktop)", 3001);
		} else {
			System.out.println("ORACLE: the mapped-port check SKIPPED: " + mappedRoute);
		}
		checks.with(oracleFactory(url, true))
				.aLockHeldPastTheTimeoutNeverFailsTheStatusWrite("client " + DISABLE_OOB + "=true", 3002);
		checks.with(oracleFactory(url, true))
				.aTimeoutRacingTheInsertNeverFailsAStatusWrite("client " + DISABLE_OOB + "=true", 40_000, 700, 2_600);
		setOracleOutOfBandBreaks(false);
		try {
			checks.with(oracleFactory(url, false))
					.aLockHeldPastTheTimeoutNeverFailsTheStatusWrite("server DISABLE_OOB=ON", 3003);
			checks.with(oracleFactory(url, false))
					.aTimeoutRacingTheInsertNeverFailsAStatusWrite("server DISABLE_OOB=ON", 50_000, 700, 2_600);
		} finally {
			setOracleOutOfBandBreaks(true);
		}
		// out-of-band breaks on: the timeout fires; the race is between the break and the insert's completion
		if (direct != null) {
			checks.with(oracleFactory(direct, false))
					.aTimeoutRacingTheInsertNeverFailsAStatusWrite("out-of-band breaks on", 30_000, 700, 2_600);
		} else {
			System.out.println("ORACLE: race check with out-of-band breaks on SKIPPED: no direct route to the container");
		}
	}

	/**
	 * Null if a session can log on through {@code url}, else why not. The mapped port is unreachable from a JVM in a
	 * container, and on a Linux host (CI) it goes through Docker's userland proxy, through which a logon fails with
	 * ORA-03113 once the server has out-of-band breaks on (measured 2026-12-01; on Docker Desktop it logs on).
	 */
	private static String loginThrough(String url) {
		java.net.URI uri = java.net.URI.create(url.substring(url.indexOf("//")));
		if (!reachable(uri.getHost(), uri.getPort())) {
			return "the port is unreachable from here (a JVM in a container)";
		}
		try (Connection ignored = oracleFactory(url, false).open()) {
			return null;
		} catch (SQLException e) {
			return "no logon through it: " + e.getMessage().lines().findFirst().orElse("");
		}
	}

	private static TestConnectionFactory oracleFactory(String url, boolean disableOob) {
		java.util.Properties props = new java.util.Properties();
		if (disableOob) {
			props.setProperty(DISABLE_OOB, "true");
		}
		return new TestConnectionFactory(url, "system", DatabaseSyntax.ORACLE, new OracleKeyFactory(), props);
	}

	@Test
	public void postgres() throws Exception {
		Checks checks = new Checks(new TestConnectionFactory(postgres.getJdbcUrl(), "vcell", DatabaseSyntax.POSTGRES,
				new PostgresKeyFactory(), new java.util.Properties()), true);
		checks.all();
		// pgjdbc's timeout fires at 1.0 s: holds around it
		checks.aTimeoutRacingTheInsertNeverFailsAStatusWrite("pgjdbc cancel", 30_000, 800, 1_300);
	}

	/**
	 * The Oracle container at its own address, port 1521, when this JVM can reach it (a Linux host such as CI, or a
	 * JVM in a container); otherwise null. A JDBC cancel reaches an Oracle server that waits for a lock only as an
	 * out-of-band break (TCP urgent data), and a userland port forwarder drops urgent data: Docker Desktop's does (as
	 * measured 2026-12-01, the cancel is never seen and the insert waits for the lock). So the slow-insert check needs
	 * the direct route; the other checks run either way.
	 */
	private static String directOracleUrl() {
		String ip = oracle.getContainerInfo().getNetworkSettings().getIpAddress();
		if (ip == null || ip.isBlank()) {
			ip = oracle.getContainerInfo().getNetworkSettings().getNetworks().values().stream()
					.map(n -> n.getIpAddress()).filter(a -> a != null && !a.isBlank()).findFirst().orElse(null);
		}
		if (ip == null) {
			return null;
		}
		return reachable(ip, 1521) ? "jdbc:oracle:thin:@//" + ip + ":1521/FREEPDB1" : null;
	}

	private static boolean reachable(String host, int port) {
		try (java.net.Socket socket = new java.net.Socket()) {
			socket.connect(new java.net.InetSocketAddress(host, port), 2_000);
			return true;
		} catch (java.io.IOException e) {
			return false;
		}
	}

	/** One database's checks. */
	private static final class Checks {
		private final TestConnectionFactory conFactory;
		private final DatabaseSyntax syntax;
		private final AtomicLong clock = new AtomicLong(T0);
		private final Simulation simulation;
		/** false: Oracle through a port forwarder that drops out-of-band breaks (see {@link #directOracleUrl}) */
		private final boolean cancelReachesServer;

		Checks(TestConnectionFactory conFactory, boolean cancelReachesServer) throws Exception {
			this.conFactory = conFactory;
			this.cancelReachesServer = cancelReachesServer;
			this.syntax = conFactory.getDatabaseSyntax();
			this.simulation = DispatcherTestUtils.createMockSimulation(10, 10, 10, OWNER);
		}

		/** the same database's checks over another connection factory (another route or client setting) */
		Checks with(TestConnectionFactory other) throws Exception {
			return new Checks(other, cancelReachesServer);
		}

		void all() throws Exception {
			createTables();
			lifecycleWritesOneEventPerTransitionAndCoalescesProgress();
			eachEventHasTheDatesAndHostOfTheStoredRow();
			clientMessagesAndJobRowsAreTheSameWithEventsOnAndOff();
			aSystemAbortsEventReachesTheOwner();
			aStopWritesStoppedAndAStopThatLosesToACompletionWritesNone();
			aScanStartedThroughTheRequestProcessorWritesOneWaitingEventPerJob();
			afterARestartTheFirstProgressWriteGetsAnEvent();
			aLongMessageIsCutInTheEventNotInTheRow();
			withTheEventTableMissingSchedKeepsWritingStatuses();
			aSlowEventInsertTimesOutAndTheStatusStillCommits();
		}

		// ------------------------------------------------------------------ checks

		private void lifecycleWritesOneEventPerTransitionAndCoalescesProgress() throws Exception {
			KeyValue simKey = simulation(2001);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			lifecycle(db, session, simKey);

			List<StoredEvent> events = events(simKey);
			List<String> summary = events.stream().map(StoredEvent::summary).toList();
			assertEquals(List.of(
							"waiting false null null",
							"dispatched false null null",
							"running false null null",          // starting
							"running false SLURM:4242 null",    // the batch job id first named
							"running false SLURM:4242 0.04",    // the first progress after "running" is never coalesced (#2451)
							"running false SLURM:4242 0.28",    // then at most once per 30 s: 30 s later
							"running false SLURM:4242 0.52",    // 60 s
							"running false SLURM:4242 0.76",    // 90 s
							"running true SLURM:4242 0.97",     // first data, 1 s later
							"completed true SLURM:4242 null"),  // 1 s later
					summary, syntax + ": one event per transition, progress at most once per 30 s");
			for (StoredEvent e : events) {
				assertEquals(OWNER.getID(), e.owner, syntax + ": the owner");
				assertEquals(VCellServerID.getSystemServerID().toString(), e.serverID, syntax + ": the site");
				assertEquals(JobEvent.EVENT_TYPE, e.eventType, syntax.toString());
				assertEquals("simulations/" + simKey + "/jobs/0", e.subject, syntax.toString());
				assertEquals(simKey.toString(), e.job.simulationId(), syntax.toString());
				assertEquals("0", e.job.runId(), syntax + ": job 0's run");
				assertEquals("0", e.job.taskId(), syntax.toString());
				assertEquals(0, e.job.jobIndex(), syntax.toString());
			}
			assertEquals(SchedulerStatus.COMPLETED, storedStatus(simKey, 0), syntax.toString());
		}

		/**
		 * The event is the record a read of the row returns (§3.4): after each write, the event's dates and host agree
		 * with the stored row's. Sched's real clock here, since the row's dates are the database's current_timestamp.
		 * Every date is compared on both databases, including those the SQL takes from the status (submit, and the
		 * explicit end date of a stop, #2373): they are bound, so PostgreSQL keeps their time of day (#2310).
		 */
		private void eachEventHasTheDatesAndHostOfTheStoredRow() throws Exception {
			KeyValue simKey = simulation(2081);
			SchedDB db = new SchedDB(new AdminDBTopLevel(conFactory), new JobEventWriter.Settings(true, 0L), System::currentTimeMillis);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, OWNER);

			sm.onStartRequest(OWNER, vcSimID, db, session);
			compareWithRow(simKey, "waiting");
			sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
			compareWithRow(simKey, "dispatched");  // startDate = current_timestamp
			Thread.sleep(1_100);
			sm.onWorkerEvent(new WorkerEvent(WorkerEvent.JOB_STARTING, simKey, vcSimID, 0, "Node-07.Cluster", 0, null, null,
					SimulationMessage.MESSAGE_SOLVEREVENT_STARTING), db, session);
			compareWithRow(simKey, "running");
			Thread.sleep(1_100);
			sm.onWorkerEvent(new WorkerEvent(WorkerEvent.JOB_PROGRESS, simKey, vcSimID, 0, "Node-07.Cluster", 0, 0.5, 1.0,
					SimulationMessage.workerProgress(0.5)), db, session);
			compareWithRow(simKey, "progress");
			sm.onStopRequest(OWNER, db.getLatestSimulationJobStatus(simKey, 0), db, session);
			compareWithRow(simKey, "stopped");     // endDate from the status: the stop time (#2373)
			assertEquals("node-07.cluster", last(simKey).job.computeHost(), syntax + ": lowercased, as stored");
		}

		private StoredEvent last(KeyValue simKey) throws Exception {
			List<StoredEvent> events = events(simKey);
			return events.get(events.size() - 1);
		}

		private void compareWithRow(KeyValue simKey, String step) throws Exception {
			SimulationJob event = last(simKey).job;
			SimulationJobStatus stored = new SimulationDatabaseDirect(new AdminDBTopLevel(conFactory), null, false).getLatestSimulationJobStatus(simKey, 0);
			SimulationJob row = org.vcell.api.mapping.simulations.SimulationJobMapper.toDto(stored, 0, null, null, true);
			String at = syntax + " " + step + ": ";
			assertClose(row.updatedAt(), event.updatedAt(), at + "updatedAt");
			assertEquals(row.computeHost(), event.computeHost(), at + "computeHost");
			assertEquals(row.endedAt() == null, event.endedAt() == null, at + "endedAt set " + row.endedAt() + " / " + event.endedAt());
			assertEquals(row.startedAt() == null, event.startedAt() == null, at + "startedAt set " + row.startedAt() + " / " + event.startedAt());
			assertClose(row.startedAt(), event.startedAt(), at + "startedAt");
			assertClose(row.endedAt(), event.endedAt(), at + "endedAt");
			assertClose(row.submittedAt(), event.submittedAt(), at + "submittedAt");
		}

		/** within 2 s: the JVM's now and the database's current_timestamp are taken a moment apart */
		private static void assertClose(java.time.OffsetDateTime expected, java.time.OffsetDateTime actual, String what) {
			if (expected == null || actual == null) {
				assertEquals(expected, actual, what);
				return;
			}
			long ms = Math.abs(java.time.Duration.between(expected, actual).toMillis());
			assertTrue(ms <= 2_000, what + ": row " + expected + ", event " + actual);
		}

		private void clientMessagesAndJobRowsAreTheSameWithEventsOnAndOff() throws Exception {
			KeyValue on = simulation(2011);
			KeyValue off = simulation(2012);
			MockVCMessageSession sessionOn = new MockVCMessageSession();
			MockVCMessageSession sessionOff = new MockVCMessageSession();
			lifecycle(schedDB(true), sessionOn, on);
			lifecycle(schedDB(false), sessionOff, off);

			List<String> sentOn = clientMessages(sessionOn);
			List<String> sentOff = clientMessages(sessionOff);
			assertEquals(sentOff, sentOn, syntax + ": the same JMS messages, in the same order, to the same users");
			// what the unchanged state machine sends for this lifecycle (master's output)
			List<String> expected = new ArrayList<>(List.of(
					"WAITING eventOwner null", "DISPATCHED eventOwner null", "RUNNING eventOwner null", "RUNNING eventOwner null"));
			for (int k = 1; k <= 24; k++) {
				expected.add("RUNNING eventOwner " + progress(k));
			}
			expected.add("RUNNING eventOwner 0.97");
			expected.add("COMPLETED eventOwner null");
			assertEquals(expected, sentOff, syntax.toString());

			assertEquals(10, events(on).size(), syntax + ": on");
			assertEquals(0, events(off).size(), syntax + ": the kill switch off writes no event");
			assertEquals(jobRows(on), jobRows(off), syntax + ": the same job rows");
		}

		private void aSystemAbortsEventReachesTheOwner() throws Exception {
			KeyValue simKey = simulation(2021);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
			sm.onStartRequest(OWNER, new VCSimulationIdentifier(simKey, OWNER), db, session);
			SimulationJobStatus waiting = db.getLatestSimulationJobStatus(simKey, 0);
			// the status names someone else, as a system abort's message names "All"
			SimulationJobStatus naming = new SimulationJobStatus(waiting.getServerID(), new VCSimulationIdentifier(simKey, OTHER),
					0, waiting.getSubmitDate(), waiting.getSchedulerStatus(), waiting.getTaskID(), waiting.getSimulationMessage(),
					waiting.getSimulationQueueEntryStatus(), waiting.getSimulationExecutionStatus());
			clientMessages(session);

			sm.onSystemAbort(naming, "system abort", db, session);

			List<StoredEvent> events = events(simKey);
			assertEquals(List.of("waiting", "failed"), events.stream().map(e -> e.job.state().value()).toList(), syntax.toString());
			assertEquals(OWNER.getID(), events.get(1).owner, syntax + ": the owner, from vc_simulation");
			assertEquals(List.of("FAILED " + VCMessagingConstants.USERNAME_PROPERTY_VALUE_ALL + " null"), clientMessages(session),
					syntax + ": v0 addressing unchanged (Q3)");
		}

		private void aStopWritesStoppedAndAStopThatLosesToACompletionWritesNone() throws Exception {
			KeyValue stopped = simulation(2031);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = runningJob(db, session, stopped);
			sm.onStopRequest(OWNER, db.getLatestSimulationJobStatus(stopped, 0), db, session);
			assertEquals(List.of("waiting", "dispatched", "running", "stopped"),
					events(stopped).stream().map(e -> e.job.state().value()).toList(), syntax.toString());

			KeyValue raced = simulation(2032);
			SimulationStateMachine sm2 = runningJob(db, session, raced);
			SimulationJobStatus stale = db.getLatestSimulationJobStatus(raced, 0);
			sm2.onWorkerEvent(worker(WorkerEvent.JOB_COMPLETED, raced, null, null, SimulationMessage.MESSAGE_WORKEREVENT_COMPLETED), db, session);
			assertThrows(UpdateSynchronizationException.class, () -> sm2.onStopRequest(OWNER, stale, db, session), syntax.toString());
			assertEquals(List.of("waiting", "dispatched", "running", "completed"),
					events(raced).stream().map(e -> e.job.state().value()).toList(), syntax + ": no stopped event");
			assertEquals(SchedulerStatus.COMPLETED, storedStatus(raced, 0), syntax.toString());
		}

		private void aScanStartedThroughTheRequestProcessorWritesOneWaitingEventPerJob() throws Exception {
			KeyValue simKey = simulation(2041);
			AdminDBTopLevel adminDb = new AdminDBTopLevel(conFactory);
			SimRunRequest request = adminDb.insertSimRunRequest(simKey, VCellServerID.getSystemServerID(), SimRunRequest.Kind.START, OWNER.getID(), null);
			SchedDB db = schedDB(true);
			db.scanCount = 3;
			RunRequestProcessor.create(RunRequestProcessor.RunRequestStore.of(adminDb), db, new SimulationDispatcherEngine(),
					new MockVCMessageSession(), new MockHtcProxy(null, "htcUser", null)).processPendingRequests();

			SimRunRequest decided = adminDb.getSimRunRequest(request.id(), false);
			assertEquals(SimRunRequest.State.ACCEPTED, decided.state(), syntax + ": the wrapper counted 3 inserts: " + decided);
			assertEquals(3, jobRows(simKey).size(), syntax.toString());
			List<StoredEvent> events = events(simKey);
			assertEquals(List.of("simulations/" + simKey + "/jobs/0 waiting 0", "simulations/" + simKey + "/jobs/1 waiting 0",
							"simulations/" + simKey + "/jobs/2 waiting 0"),
					events.stream().map(e -> e.subject + " " + e.job.state().value() + " " + e.job.runId()).toList(),
					syntax + ": one waiting event per job row, with job 0's run");

			// the wrapper itself: it delegates, so it still counts and keeps each inserted row, and each has its event
			KeyValue simKey2 = simulation(2042);
			InsertCountingSimulationDatabase wrapper = new InsertCountingSimulationDatabase(db);
			for (int job = 0; job < 3; job++) {
				SimulationStateMachine.saveSimulationStartRequest(new VCSimulationIdentifier(simKey2, OWNER), job, wrapper);
			}
			assertEquals(3, wrapper.getInserted(), syntax.toString());
			assertEquals(2, wrapper.getInserted(2).getJobIndex(), syntax.toString());
			assertEquals(3, events(simKey2).size(), syntax.toString());
		}

		private void afterARestartTheFirstProgressWriteGetsAnEvent() throws Exception {
			KeyValue simKey = simulation(2051);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = runningJob(db, session, simKey);
			clock.addAndGet(5_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_PROGRESS, simKey, 0.1, 1.0, SimulationMessage.workerProgress(0.1)), db, session);
			assertEquals(4, events(simKey).size(), syntax + ": the first progress after the running event is never coalesced (#2451)");
			clock.addAndGet(5_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_PROGRESS, simKey, 0.15, 1.5, SimulationMessage.workerProgress(0.15)), db, session);
			assertEquals(4, events(simKey).size(), syntax + ": coalesced, 5 s after the last progress event");

			// sched restarts: a new database layer and a new state machine; 5 s later, the next progress
			SchedDB restarted = schedDB(true);
			SimulationStateMachine sm2 = new SimulationStateMachine(simKey, 0);
			clock.addAndGet(5_000);
			sm2.onWorkerEvent(worker(WorkerEvent.JOB_PROGRESS, simKey, 0.2, 2.0, SimulationMessage.workerProgress(0.2)), restarted, session);
			List<StoredEvent> events = events(simKey);
			assertEquals(5, events.size(), syntax + ": the restarted process has no entry, so the progress gets an event");
			assertEquals(0.2, events.get(4).job.progress(), syntax.toString());
		}

		private void aLongMessageIsCutInTheEventNotInTheRow() throws Exception {
			String ascii = "a".repeat(3900);
			String multiByte = "é".repeat(1900); // 3,800 bytes: fits the job row, not the event with the rest
			int sim = 2061;
			for (String message : List.of(ascii, multiByte)) {
				KeyValue simKey = simulation(sim++);
				SchedDB db = schedDB(true);
				MockVCMessageSession session = new MockVCMessageSession();
				SimulationStateMachine sm = runningJob(db, session, simKey);
				sm.onWorkerEvent(worker(WorkerEvent.JOB_FAILURE, simKey, null, null, SimulationMessage.create(DetailedState.WORKEREVENT_FAILURE, message, null)), db, session);

				SimulationJobStatus row = new SimulationDatabaseDirect(new AdminDBTopLevel(conFactory), null, false).getLatestSimulationJobStatus(simKey, 0);
				assertEquals(SchedulerStatus.FAILED, row.getSchedulerStatus(), syntax.toString());
				assertEquals(message, row.getSimulationMessage().getDisplayMessage(), syntax + ": the job row keeps its message");
				List<StoredEvent> events = events(simKey);
				StoredEvent failed = events.get(events.size() - 1);
				assertEquals(JobState.FAILED, failed.job.state(), syntax.toString());
				assertTrue(failed.payloadBytes <= EventLogTable.PAYLOAD_MAX_BYTES, syntax + ": " + failed.payloadBytes + " bytes");
				String cut = failed.job.message();
				assertTrue(cut.endsWith(JobEventWriter.CUT_MARK) && message.startsWith(cut.substring(0, cut.length() - 1)),
						syntax + ": a prefix of the message, marked as cut");
			}
		}

		private void withTheEventTableMissingSchedKeepsWritingStatuses() throws Exception {
			KeyValue simKey = simulation(2071);
			KeyValue simKey2 = simulation(2072);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			StringWriter log = new StringWriter();
			EventLossLogs.reset();
			update("ALTER TABLE vc_eventlog RENAME TO vc_eventlog_away");
			try (LogCapture ignored = new LogCapture(log, syntax)) {
				SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
				sm.onStartRequest(OWNER, new VCSimulationIdentifier(simKey, OWNER), db, session);
				assertEquals(SchedulerStatus.WAITING, storedStatus(simKey, 0), syntax + ": start");
				sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
				assertEquals(SchedulerStatus.DISPATCHED, storedStatus(simKey, 0), syntax + ": dispatch (the task is sent once, the row moves on)");
				sm.onWorkerEvent(worker(WorkerEvent.JOB_STARTING, simKey, null, null, SimulationMessage.MESSAGE_SOLVEREVENT_STARTING), db, session);
				assertEquals(SchedulerStatus.RUNNING, storedStatus(simKey, 0), syntax + ": worker event");
				sm.onStopRequest(OWNER, db.getLatestSimulationJobStatus(simKey, 0), db, session);
				assertEquals(SchedulerStatus.STOPPED, storedStatus(simKey, 0), syntax + ": stop");

				SimulationStateMachine sm2 = runningJob(db, session, simKey2);
				sm2.onWorkerEvent(worker(WorkerEvent.JOB_COMPLETED, simKey2, null, null, SimulationMessage.MESSAGE_WORKEREVENT_COMPLETED), db, session);
				assertEquals(SchedulerStatus.COMPLETED, storedStatus(simKey2, 0), syntax + ": completion");
			} finally {
				update("ALTER TABLE vc_eventlog_away RENAME TO vc_eventlog");
			}
			assertEquals(0, events(simKey).size() + events(simKey2).size(), syntax.toString());
			long errorLines = log.toString().lines().filter(l -> l.startsWith("ERROR") && l.contains("event(s) lost")).count();
			assertEquals(1, errorLines, syntax + ": eight losses, one ERROR line within the minute:\n" + log);

			// with the table back, the next write has its event again
			KeyValue simKey3 = simulation(2073);
			new SimulationStateMachine(simKey3, 0).onStartRequest(OWNER, new VCSimulationIdentifier(simKey3, OWNER), db, session);
			assertEquals(1, events(simKey3).size(), syntax.toString());
		}

		/**
		 * A slow event insert (§3.7): another session holds an uncommitted {@code LOCK TABLE vc_eventlog IN EXCLUSIVE
		 * MODE}, so the event insert waits for its lock while sched holds the job row's. The insert's query timeout
		 * (default 2 s) cancels it; it is rolled back to its savepoint and counted as lost, and the status commits, both
		 * on the insert path (start) and on the update path (dispatch). The commit is seen from another connection
		 * while the lock is still held, so it does not depend on the lock going away. On PostgreSQL that the status is
		 * stored at all shows the transaction was usable after the rollback to the savepoint (a commit of an aborted
		 * transaction rolls back). Afterwards the next write, on the same pooled connection, has its event again.
		 *
		 * <p>Negative control: without the timeout the start blocks until the lock is released, and the guard
		 * ({@value #GUARD_MILLIS} ms) fails the test.
		 */
		private void aSlowEventInsertTimesOutAndTheStatusStillCommits() throws Exception {
			if (!cancelReachesServer) {
				// never skipped on Linux (CI): there the container's address is always reachable
				assertTrue(!System.getProperty("os.name").toLowerCase().contains("linux"),
						syntax + ": the Oracle container's own address is unreachable from a Linux host");
				System.out.println(syntax + ": slow-insert check SKIPPED: the container is reached only through a port"
						+ " forwarder that drops out-of-band breaks (Docker Desktop); run on Linux or from a container");
				return;
			}
			assertEquals(2, EventLogDbDriver.insertTimeoutSecondsFromProperties(), "the default timeout, 2 s");
			KeyValue simKey = simulation(2091);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, OWNER);
			SchedDB db = schedDB(true);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
			StringWriter log = new StringWriter();
			EventLossLogs.reset();
			long lostBefore = EventLossLogs.lostTotal();
			ExecutorService schedThread = Executors.newSingleThreadExecutor();
			Connection locker = conFactory.open();
			long startMillis;
			long dispatchMillis;
			try (LogCapture ignored = new LogCapture(log, syntax)) {
				locker.setAutoCommit(false);
				try (Statement stmt = locker.createStatement()) {
					stmt.execute("LOCK TABLE vc_eventlog IN EXCLUSIVE MODE");
				}
				startMillis = timed(schedThread, "start", () -> {
					sm.onStartRequest(OWNER, vcSimID, db, session);
					return null;
				});
				assertEquals(SchedulerStatus.WAITING, storedStatus(simKey, 0), syntax + ": the start committed, the lock still held");
				dispatchMillis = timed(schedThread, "dispatch", () -> {
					sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
					return null;
				});
				assertEquals(SchedulerStatus.DISPATCHED, storedStatus(simKey, 0), syntax + ": the dispatch committed, the lock still held");
				assertEquals(0, events(simKey).size(), syntax + ": no event while the lock is held");
			} finally {
				locker.rollback();
				locker.close();
				schedThread.shutdown();
			}
			System.out.println(syntax + ": a slow event insert: start " + startMillis + " ms, dispatch " + dispatchMillis + " ms; "
					+ log.toString().lines().filter(l -> l.startsWith("ERROR") || l.contains("Exception")).limit(3).toList());
			for (long millis : new long[]{startMillis, dispatchMillis}) {
				assertTrue(millis >= 1_500, syntax + ": the insert waited for the lock (" + millis + " ms)");
				long margin = syntax == DatabaseSyntax.ORACLE ? ORACLE_MARGIN_MILLIS : PG_MARGIN_MILLIS;
				assertTrue(millis <= 2_000 + margin, syntax + ": the status write took the timeout, not the lock (" + millis + " ms)");
			}
			assertEquals(0, events(simKey).size(), syntax + ": both events lost, none written later");
			assertEquals(2, EventLossLogs.lostTotal() - lostBefore, syntax + ": both losses counted");
			String expected = syntax == DatabaseSyntax.ORACLE ? "ORA-01013" : "canceling statement due to user request";
			assertTrue(log.toString().contains(expected), syntax + ": the loss's cause is the timeout (" + expected + "):\n" + log);

			// the lock gone, the next write (on the same pooled connection) has its event
			sm.onWorkerEvent(worker(WorkerEvent.JOB_STARTING, simKey, null, null, SimulationMessage.MESSAGE_SOLVEREVENT_STARTING), db, session);
			assertEquals(SchedulerStatus.RUNNING, storedStatus(simKey, 0), syntax.toString());
			assertEquals(List.of("running"), events(simKey).stream().map(e -> e.job.state().value()).toList(), syntax.toString());
		}

		/**
		 * Out-of-band breaks off (review R1): the event insert waits for a lock held 5 s, past the 2 s timeout, then
		 * released. The JDBC cancel goes in band and the server may act on it late, after the lock is released, possibly
		 * against the next call (the rollback to the savepoint, the commit, the next transaction's first statement).
		 * Whatever happens to the event, the start's status commits, no status write fails (none reaches
		 * AdminDBTopLevel's "failure in ...SimulationJobStatus()" path, where an ORA-01013 would land), and the next two
		 * writes on the same pooled connection commit with their events.
		 */
		void aLockHeldPastTheTimeoutNeverFailsTheStatusWrite(String mode, long simId) throws Exception {
			assertEquals(2, EventLogDbDriver.insertTimeoutSecondsFromProperties(), "the default timeout, 2 s");
			KeyValue simKey = simulation(simId);
			VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, OWNER);
			SchedDB db = new SchedDB(new AdminDBTopLevel(conFactory), new JobEventWriter.Settings(true, 0L), clock);
			MockVCMessageSession session = new MockVCMessageSession();
			SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
			StringWriter log = new StringWriter();
			long lostBefore = EventLossLogs.lostTotal();
			ExecutorService schedThread = Executors.newSingleThreadExecutor();
			java.util.concurrent.ScheduledExecutorService releaser = Executors.newSingleThreadScheduledExecutor();
			Connection locker = conFactory.open();
			long startMillis;
			try (LogCapture ignored = new LogCapture(log, syntax)) {
				locker.setAutoCommit(false);
				try (Statement stmt = locker.createStatement()) {
					stmt.execute("LOCK TABLE vc_eventlog IN EXCLUSIVE MODE");
				}
				Future<?> released = releaser.schedule(() -> {
					locker.rollback();
					return null;
				}, 5_000, TimeUnit.MILLISECONDS);
				startMillis = timed(schedThread, "start", () -> {
					sm.onStartRequest(OWNER, vcSimID, db, session);
					return null;
				});
				released.get();
				assertEquals(SchedulerStatus.WAITING, storedStatus(simKey, 0), mode + ": the start committed");
				timed(schedThread, "dispatch", () -> {
					sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
					return null;
				});
				assertEquals(SchedulerStatus.DISPATCHED, storedStatus(simKey, 0), mode + ": the next write committed");
				timed(schedThread, "worker event", () -> {
					sm.onWorkerEvent(worker(WorkerEvent.JOB_STARTING, simKey, null, null, SimulationMessage.MESSAGE_SOLVEREVENT_STARTING), db, session);
					return null;
				});
				assertEquals(SchedulerStatus.RUNNING, storedStatus(simKey, 0), mode + ": the write after it committed");
			} finally {
				locker.close();
				schedThread.shutdown();
				releaser.shutdown();
			}
			List<String> states = events(simKey).stream().map(e -> e.job.state().value()).toList();
			long lost = EventLossLogs.lostTotal() - lostBefore;
			System.out.println(syntax + " (" + mode + "): lock held 5 s: start " + startMillis + " ms, events " + states
					+ ", lost " + lost + "; " + log.toString().lines().filter(l -> l.contains("ORA-") || l.startsWith("ERROR")).limit(3).toList());
			assertNoStatusWriteFailed(log, mode);
			assertTrue(states.containsAll(List.of("dispatched", "running")), mode + ": the next writes have their events: " + states);
			assertEquals(1, states.size() - 2 + lost, mode + ": the start's event is written or counted lost, never both: " + states);
		}

		/**
		 * A timeout racing the insert's completion (review R2): {@code writes} starts, each with the event insert
		 * waiting for a lock released after a hold drawn from [{@code minHold}, {@code maxHold}) ms, with the timeout
		 * at 1 s, so the cancel fires before, around and after the lock goes away. Each start's status commits, and the
		 * next write (a dispatch, no lock, on the same pooled connection) commits with its event: a cancel that lands on
		 * the rollback to the savepoint, the commit or the next statement would show here. No status write reaches the
		 * "failure in" path.
		 */
		void aTimeoutRacingTheInsertNeverFailsAStatusWrite(String mode, long firstSimId, long minHold, long maxHold) throws Exception {
			String before = System.getProperty(TIMEOUT_PROPERTY);
			SchedDB db;
			System.setProperty(TIMEOUT_PROPERTY, "1");
			try {
				assertEquals(1, EventLogDbDriver.insertTimeoutSecondsFromProperties());
				db = new SchedDB(new AdminDBTopLevel(conFactory), new JobEventWriter.Settings(true, 0L), clock);
			} finally {
				if (before == null) {
					System.clearProperty(TIMEOUT_PROPERTY);
				} else {
					System.setProperty(TIMEOUT_PROPERTY, before);
				}
			}
			java.util.Random random = new java.util.Random(firstSimId);
			MockVCMessageSession session = new MockVCMessageSession();
			StringWriter log = new StringWriter();
			ExecutorService schedThread = Executors.newSingleThreadExecutor();
			java.util.concurrent.ScheduledExecutorService releaser = Executors.newSingleThreadScheduledExecutor();
			Connection locker = conFactory.open();
			int lostEvents = 0;
			long minMillis = Long.MAX_VALUE;
			long maxMillis = 0;
			long closestLoss = Long.MAX_VALUE;   // how close a lost event's write came to the lock's release
			try (LogCapture ignored = new LogCapture(log, syntax)) {
				locker.setAutoCommit(false);
				for (int i = 0; i < RACE_WRITES; i++) {
					KeyValue simKey = simulation(firstSimId + i);
					VCSimulationIdentifier vcSimID = new VCSimulationIdentifier(simKey, OWNER);
					SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
					try (Statement stmt = locker.createStatement()) {
						stmt.execute("LOCK TABLE vc_eventlog IN EXCLUSIVE MODE");
					}
					long hold = minHold + random.nextInt((int) (maxHold - minHold));
					long lostBefore = EventLossLogs.lostTotal();
					Future<?> released = releaser.schedule(() -> {
						locker.rollback();
						return null;
					}, hold, TimeUnit.MILLISECONDS);
					long millis = timed(schedThread, "start " + i, () -> {
						sm.onStartRequest(OWNER, vcSimID, db, session);
						return null;
					});
					released.get();
					String what = mode + ": write " + i + " (lock held " + hold + " ms, write " + millis + " ms)";
					assertEquals(SchedulerStatus.WAITING, storedStatus(simKey, 0), what + ": the start committed");
					timed(schedThread, "dispatch " + i, () -> {
						sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
						return null;
					});
					assertEquals(SchedulerStatus.DISPATCHED, storedStatus(simKey, 0), what + ": the next write committed");
					List<String> states = events(simKey).stream().map(e -> e.job.state().value()).toList();
					assertTrue(states.contains("dispatched"), what + ": the next write has its event: " + states);
					boolean lost = EventLossLogs.lostTotal() - lostBefore > 0;
					assertEquals(states.contains("waiting"), !lost, what + ": the start's event is written or lost: " + states);
					if (lost) {
						lostEvents++;
						closestLoss = Math.min(closestLoss, Math.abs(hold - millis));
					}
					minMillis = Math.min(minMillis, millis);
					maxMillis = Math.max(maxMillis, millis);
				}
			} finally {
				locker.close();
				schedThread.shutdown();
				releaser.shutdown();
			}
			System.out.println(syntax + " (" + mode + "): race, " + RACE_WRITES + " writes, holds " + minHold + "-" + maxHold
					+ " ms, timeout 1 s: every status committed; start events lost " + lostEvents + ", written "
					+ (RACE_WRITES - lostEvents) + "; start writes " + minMillis + "-" + maxMillis + " ms; closest lost write to its release "
					+ (lostEvents == 0 ? "n/a" : closestLoss + " ms") + "; causes logged "
					+ log.toString().lines().filter(l -> l.contains("Exception")).map(String::trim).distinct().limit(5).toList());
			assertNoStatusWriteFailed(log, mode);
		}

		/** No status write reached AdminDBTopLevel's failure path (where a stray ORA-01013 would land). */
		private void assertNoStatusWriteFailed(StringWriter log, String mode) {
			List<String> failures = log.toString().lines()
					.filter(l -> l.contains("failure in insertSimulationJobStatus") || l.contains("failure in updateSimulationJobStatus")
							|| l.contains("exception during rollback"))
					.toList();
			assertEquals(List.of(), failures, syntax + " (" + mode + "): a status write failed:\n" + log);
		}

		/** Runs a status write on sched's thread and returns how long it took; fails after {@value #GUARD_MILLIS} ms. */
		private long timed(ExecutorService schedThread, String what, java.util.concurrent.Callable<?> write) throws Exception {
			long t0 = System.nanoTime();
			Future<?> done = schedThread.submit(write);
			try {
				done.get(GUARD_MILLIS, TimeUnit.MILLISECONDS);
			} catch (java.util.concurrent.ExecutionException e) {
				throw new AssertionError(syntax + ": the " + what + " threw", e.getCause());
			} catch (TimeoutException e) {
				fail(syntax + ": the " + what + " was still blocked after " + GUARD_MILLIS + " ms: the event insert has no timeout");
			}
			return (System.nanoTime() - t0) / 1_000_000;
		}

		// ------------------------------------------------------------------ the lifecycle

		/** start, dispatch, starting (running), alive naming the batch job: 4 events, the clock at +2 s */
		private SimulationStateMachine runningJob(SchedDB db, MockVCMessageSession session, KeyValue simKey) throws Exception {
			SimulationStateMachine sm = new SimulationStateMachine(simKey, 0);
			sm.onStartRequest(OWNER, new VCSimulationIdentifier(simKey, OWNER), db, session);
			sm.onDispatch(simulation, db.getLatestSimulationJobStatus(simKey, 0), db, session);
			clock.addAndGet(1_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_STARTING, simKey, null, null, SimulationMessage.MESSAGE_SOLVEREVENT_STARTING), db, session);
			return sm;
		}

		/**
		 * start, dispatch, starting, alive with the batch job id, progress every 5 s for 2 minutes, new data 1 s later,
		 * completed 1 s later
		 */
		private void lifecycle(SchedDB db, MockVCMessageSession session, KeyValue simKey) throws Exception {
			SimulationStateMachine sm = runningJob(db, session, simKey);
			clock.addAndGet(1_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_WORKER_ALIVE, simKey, null, null,
					SimulationMessage.create(DetailedState.WORKEREVENT_WORKERALIVE, "running", HTC)), db, session);
			for (int k = 1; k <= 24; k++) {
				clock.addAndGet(5_000);
				double p = progress(k);
				sm.onWorkerEvent(worker(WorkerEvent.JOB_PROGRESS, simKey, p, (double) k, SimulationMessage.workerProgress(p)), db, session);
			}
			clock.addAndGet(1_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_DATA, simKey, 0.97, 25.0, SimulationMessage.workerData(25.0)), db, session);
			clock.addAndGet(1_000);
			sm.onWorkerEvent(worker(WorkerEvent.JOB_COMPLETED, simKey, null, null, SimulationMessage.MESSAGE_WORKEREVENT_COMPLETED), db, session);
			clock.addAndGet(60_000);
		}

		private static double progress(int k) {
			return k / 25.0;
		}

		private static WorkerEvent worker(int type, KeyValue simKey, Double progress, Double timepoint, SimulationMessage message) {
			return new WorkerEvent(type, simKey, new VCSimulationIdentifier(simKey, OWNER), 0, "host1", 0, progress, timepoint, message);
		}

		/** each client-status message: status, user name, progress */
		private static List<String> clientMessages(MockVCMessageSession session) throws Exception {
			List<String> sent = new ArrayList<>();
			while (true) {
				VCMessage m;
				try {
					m = session.getTopicMessage(VCellTopic.ClientStatusTopic);
				} catch (NoSuchElementException e) {
					return sent;
				}
				SimulationJobStatus status = (SimulationJobStatus) m.getObjectContent();
				String progress = m.propertyExists(MessageConstants.SIMULATION_STATUS_PROGRESS_PROPERTY)
						? Double.toString(m.getDoubleProperty(MessageConstants.SIMULATION_STATUS_PROGRESS_PROPERTY)) : "null";
				sent.add(status.getSchedulerStatus() + " " + m.getStringProperty(VCMessagingConstants.USERNAME_PROPERTY) + " " + progress);
			}
		}

		// ------------------------------------------------------------------ database

		private SchedDB schedDB(boolean eventsOn) throws SQLException {
			return new SchedDB(new AdminDBTopLevel(conFactory), new JobEventWriter.Settings(eventsOn, 30_000L), clock);
		}

		private void createTables() throws Exception {
			String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
			try (PooledConnection pc = conFactory.borrow(); Statement stmt = pc.con.createStatement()) {
				Connection con = pc.con;
				stmt.executeUpdate(conFactory.getKeyFactory().getCreateSQL());
				stmt.executeUpdate("CREATE TABLE vc_userinfo (id " + number + " PRIMARY KEY, userid VARCHAR(255) NOT NULL)");
				stmt.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY, ownerRef " + number + " NOT NULL REFERENCES vc_userinfo(id))");
				stmt.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
				stmt.executeUpdate(SimRunRequestTable.table.getCreateSQL(syntax));
				for (String indexSql : SimRunRequestTable.table.getCreateIndexSQL()) {
					stmt.executeUpdate(indexSql);
				}
				stmt.executeUpdate(EventLogTable.table.getCreateSQL(syntax));
				for (String indexSql : EventLogTable.table.getCreateIndexSQL()) {
					stmt.executeUpdate(indexSql);
				}
				for (User u : List.of(OWNER, OTHER)) {
					stmt.executeUpdate("INSERT INTO vc_userinfo (id, userid) VALUES (" + u.getID() + ",'" + u.getName() + "')");
				}
				con.commit();
			}
		}

		private KeyValue simulation(long id) throws Exception {
			update("INSERT INTO vc_simulation (id, ownerRef) VALUES (" + id + "," + OWNER.getID() + ")");
			return new KeyValue(Long.toString(id));
		}

		private void update(String sql) throws Exception {
			try (PooledConnection pc = conFactory.borrow(); Statement stmt = pc.con.createStatement()) {
				Connection con = pc.con;
				stmt.executeUpdate(sql);
				con.commit();
			}
		}

		private SchedulerStatus storedStatus(KeyValue simKey, int jobIndex) throws Exception {
			return new SimulationDatabaseDirect(new AdminDBTopLevel(conFactory), null, false)
					.getLatestSimulationJobStatus(simKey, jobIndex).getSchedulerStatus();
		}

		/** the job rows, without dates and keys: what must not differ with events on and off */
		private List<String> jobRows(KeyValue simKey) throws Exception {
			List<String> rows = new ArrayList<>();
			try (PooledConnection pc = conFactory.borrow();
				 PreparedStatement ps = pc.con.prepareStatement("SELECT jobIndex, taskID, schedulerStatus, statusMsg, queueID, computeHost, hasData, serverID, pbsJobID"
						 + " FROM vc_simulationjob WHERE simRef = ? ORDER BY jobIndex, taskID")) {
				ps.setBigDecimal(1, new BigDecimal(simKey.toString()));
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						StringBuilder row = new StringBuilder();
						for (int c = 1; c <= 9; c++) row.append(rs.getString(c)).append('|');
						rows.add(row.toString());
					}
				}
			}
			return rows;
		}

		private List<StoredEvent> events(KeyValue simKey) throws Exception {
			List<StoredEvent> events = new ArrayList<>();
			try (PooledConnection pc = conFactory.borrow();
				 PreparedStatement ps = pc.con.prepareStatement("SELECT id, ownerRef, serverID, eventType, subject, payload FROM vc_eventlog"
						 + " WHERE subject LIKE ? ORDER BY id")) {
				ps.setString(1, "simulations/" + simKey + "/jobs/%");
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						String payload = rs.getString(6);
						events.add(new StoredEvent(new KeyValue(rs.getBigDecimal(2)), rs.getString(3), rs.getString(4), rs.getString(5),
								WireJson.MAPPER.readValue(payload, SimulationJob.class), payload.getBytes(StandardCharsets.UTF_8).length));
					}
				}
			}
			return events;
		}
	}

	private record StoredEvent(KeyValue owner, String serverID, String eventType, String subject, SimulationJob job, int payloadBytes) {
		String summary() {
			return job.state().value() + " " + job.hasData() + " " + job.batchJobId() + " " + job.progress();
		}
	}

	/**
	 * sched's database layer: the real {@link SimulationDatabaseDirect} with its cache on, events per the given settings
	 * and clock; the simulation summary and info come from the stand-in tables (the request processor needs them).
	 */
	private static final class SchedDB extends SimulationDatabaseDirect {
		private final AdminDBTopLevel adminDb;
		volatile int scanCount = 1;

		SchedDB(AdminDBTopLevel adminDb, JobEventWriter.Settings settings, AtomicLong clock) {
			this(adminDb, settings, (java.util.function.LongSupplier) clock::get);
		}

		SchedDB(AdminDBTopLevel adminDb, JobEventWriter.Settings settings, java.util.function.LongSupplier clock) {
			super(adminDb, null, true, settings, clock);
			this.adminDb = adminDb;
		}

		@Override
		public SimulationRep getSimulationRep(KeyValue simKey) throws DataAccessException, SQLException {
			User owner = adminDb.getUserFromSimulationKey(simKey, false);
			int scans = scanCount;
			return new SimulationRep(simKey, BigDecimal.ONE, "sim" + simKey, owner, new KeyValue("3"), null, new MathOverrides.Element[0]) {
				@Override
				public int getScanCount() {
					return scans;
				}
			};
		}

		@Override
		public SimulationInfo getSimulationInfo(User user, KeyValue simKey) throws DataAccessException {
			return new MockSimulationDB().getSimulationInfo(user, simKey);
		}

		@Override
		public SpecialUser getUser(String username) {
			return new SpecialUser(OWNER.getName(), OWNER.getID(), new SpecialUser.SPECIAL_CLAIM[0]);
		}
	}

	/** Captures AdminDBTopLevel's log (the logger the lost-event log writes to). */
	private static final class LogCapture implements AutoCloseable {
		private final WriterAppender appender;
		private final LoggerContext context = LoggerContext.getContext(false);
		private final org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) AdminDBTopLevel.lg;

		LogCapture(StringWriter target, DatabaseSyntax syntax) {
			appender = WriterAppender.newBuilder().setTarget(target).setName("SchedEventLogSqlTest-" + syntax)
					.setLayout(PatternLayout.newBuilder().withPattern("%level %msg%n").build()).build();
			appender.start();
			context.getConfiguration().addLoggerAppender(logger, appender);
			context.updateLoggers();
		}

		@Override
		public void close() {
			context.getConfiguration().getLoggerConfig(logger.getName()).removeAppender(appender.getName());
			context.updateLoggers();
			appender.stop();
		}
	}

	/**
	 * Connections reused as the pooled factory sched uses reuses them (Oracle Free refuses a fast stream of new
	 * connections, ORA-12516), with a real key factory (the job and event inserts use {@code newSeq}).
	 */
	private static final class TestConnectionFactory implements ConnectionFactory {
		private final String url;
		private final String dbUser;
		private final DatabaseSyntax syntax;
		private final KeyFactory keyFactory;
		private final java.util.Properties props = new java.util.Properties();
		private final java.util.Deque<Connection> idle = new java.util.ArrayDeque<>();

		/** {@code clientProperties}: driver settings for every connection (e.g. {@code oracle.net.disableOob}) */
		TestConnectionFactory(String url, String dbUser, DatabaseSyntax syntax, KeyFactory keyFactory, java.util.Properties clientProperties) {
			this.url = url;
			this.dbUser = dbUser;
			this.syntax = syntax;
			this.keyFactory = keyFactory;
			this.props.putAll(clientProperties);
			this.props.setProperty("user", dbUser);
			this.props.setProperty("password", PASSWORD);
		}

		/** a new connection, outside the pool, closed by the caller */
		Connection open() throws SQLException {
			return DriverManager.getConnection(url, props);
		}

		/** a connection for the test's own SQL, committed by the caller and returned on close */
		PooledConnection borrow() throws SQLException {
			return new PooledConnection(this, getConnection(null));
		}

		@Override public synchronized Connection getConnection(Object lock) throws SQLException {
			Connection con = idle.poll();
			if (con == null || con.isClosed()) {
				con = DriverManager.getConnection(url, props);
			}
			con.setAutoCommit(false);
			return con;
		}
		@Override public synchronized void failed(Connection con, Object lock) throws SQLException { con.close(); }
		@Override public synchronized void release(Connection con, Object lock) throws SQLException {
			if (!con.isClosed()) {
				con.rollback(); // nothing uncommitted is carried to the next user
				idle.push(con);
			}
		}
		@Override public void close() { }
		@Override public KeyFactory getKeyFactory() { return keyFactory; }
		@Override public DatabaseSyntax getDatabaseSyntax() { return syntax; }
	}

	private record PooledConnection(TestConnectionFactory factory, Connection con) implements AutoCloseable {
		@Override
		public void close() throws SQLException {
			factory.release(con, null);
		}
	}
}
