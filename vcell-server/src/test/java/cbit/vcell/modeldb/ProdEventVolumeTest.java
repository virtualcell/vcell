package cbit.vcell.modeldb;

import cbit.vcell.messaging.db.SimulationJobTable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.vcell.db.DatabaseSyntax;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * RELEASING.md "Before the first prod release from the master line", item 4: an estimate of the {@code vc_eventlog}
 * rows per minute prod's sched would write (api-v2-run-control-design.md §3.2, §5.4), from prod's own job rows in the
 * shared {@code vc_simulationjob} table (its {@code serverID}, {@code REL} on prod).
 *
 * <p><b>What the rows allow.</b> A job row keeps only its last state and a few dates: {@code submitDate} (the
 * {@code waiting} insert), {@code queueDate} (set again at dispatch), {@code startDate} (running), {@code endDate}
 * (done), {@code latestUpdateDate} (the last write, which for a running job is its last progress write),
 * {@code pbsJobID} (the "accepted" write that names the batch job) and {@code hasData}. From these each row's
 * <i>transition</i> events are rebuilt and placed in time (§3.5 of sched-event-log-proposal.md: waiting, dispatched,
 * accepted, running, first data, completed/stopped/failed, each one event, never coalesced), and its running interval
 * [{@code startDate}, {@code endDate} or {@code latestUpdateDate}] gives the <i>progress</i> events, at most one per
 * job per 30 s ({@code vcell.eventlog.progressIntervalSeconds}): an upper bound of 2 per running job per minute.
 *
 * <p><b>Gated, never in CI.</b> {@link #measureOnTheSharedDatabase} runs only when {@code VCELL_DEVDB_EVENT_VOLUME=1}
 * (or {@code -Dvcell.devdb.eventVolume=true}), with the settings and account rules of {@link DevDatabaseCountsTest}
 * ({@code VCELL_DEVDB_URL}, {@code VCELL_DEVDB_USER=vcell_dev}, {@code VCELL_DEVDB_PASSWORD}, optional
 * {@code VCELL_DEVDB_SCHEMA}), plus optional {@code VCELL_DEVDB_SERVER_ID} (default {@code REL}) and
 * {@code VCELL_DEVDB_DAYS} (default 30, at most 90). One connection attempt; a read-only connection and transaction;
 * three {@code SELECT}s, each bounded by dates and a query timeout; rolled back at the end. Run it with
 * {@code tools/devdb/run-prod-event-volume.sh}, which prompts for the password.
 *
 * <p>{@link #theQueriesRunOnOracleAndPostgres} checks the same SQL and the arithmetic on throwaway Oracle and PostgreSQL
 * containers (regression group, like {@code EventLogSqlTest}); the other tests check the arithmetic alone.
 */
public class ProdEventVolumeTest {

	static final String PREFIX = "[event-volume] ";
	/** 60 s / the 30 s progress interval of sched-event-log-proposal.md §3.5: the most progress events a running job writes per minute. */
	static final int PROGRESS_EVENTS_PER_RUNNING_MINUTE = 2;
	/** The flat cross-check: waiting, dispatched, accepted, running, done (first data makes 6 for a job that writes results). */
	static final int TRANSITIONS_PER_STARTED_JOB = 5;
	static final int QUERY_TIMEOUT_SECONDS = 300;
	static final int MAX_ROWS = 5_000_000;
	static final int MAX_DAYS = 90;

	// SchedulerStatus database numbers (SimulationJobStatus.SchedulerStatus)
	private static final int DISPATCHED = 2, RUNNING = 3, COMPLETED = 4, STOPPED = 5, FAILED = 6;

	/** The columns of one {@code vc_simulationjob} row this estimate reads. */
	record JobRow(LocalDateTime submit, LocalDateTime queue, LocalDateTime start, LocalDateTime end, LocalDateTime latest,
				  int status, boolean hasData, boolean hasBatchJobId) {

		boolean isDone() { return status == COMPLETED || status == STOPPED || status == FAILED; }

		/** The times of this row's transition events (sched-event-log-proposal.md §3.5), as far as its columns show them. */
		List<LocalDateTime> transitionTimes() {
			List<LocalDateTime> times = new ArrayList<>();
			times.add(submit);                                                   // waiting (the insert)
			LocalDateTime dispatch = queue != null ? queue : submit;
			boolean dispatched = status == DISPATCHED || status == RUNNING || start != null || hasBatchJobId;
			if (dispatched) times.add(dispatch);                                 // dispatched
			if (hasBatchJobId) times.add(dispatch);                              // accepted (names the batch job; seconds after dispatch)
			if (start != null) times.add(start);                                 // running
			if (hasData) times.add(start != null ? start : latest);              // first data (time unknown: placed at the start)
			if (isDone()) times.add(end != null ? end : latest);                 // completed / stopped / failed
			return times;
		}

		/** The interval in which this job ran and could write progress, or null. */
		LocalDateTime[] running() {
			if (start == null) return null;
			LocalDateTime stop = end != null ? end : latest;
			return stop.isBefore(start) ? null : new LocalDateTime[]{start, stop};
		}
	}

	/** Per-minute counts over a window [from, to], minute 0 being {@code from} truncated to the minute. */
	static final class Volume {
		final LocalDateTime from, to;
		final int minutes;
		final long[] submits, starts, latestUpdates, transitions;
		final int[] running;          // jobs running in each minute
		long rows;

		Volume(LocalDateTime from, LocalDateTime to) {
			this.from = from.truncatedTo(ChronoUnit.MINUTES);
			this.to = to;
			this.minutes = (int) ChronoUnit.MINUTES.between(this.from, to.truncatedTo(ChronoUnit.MINUTES)) + 1;
			submits = new long[minutes];
			starts = new long[minutes];
			latestUpdates = new long[minutes];
			transitions = new long[minutes];
			running = new int[minutes];
		}

		/** The minute index of a time, or -1 outside the window. */
		int minute(LocalDateTime t) {
			if (t == null) return -1;
			long m = ChronoUnit.MINUTES.between(from, t.truncatedTo(ChronoUnit.MINUTES));
			return m < 0 || m >= minutes ? -1 : (int) m;
		}

		LocalDateTime timeOf(int minute) { return from.plusMinutes(minute); }

		void add(JobRow row) {
			rows++;
			bump(submits, row.submit());
			bump(starts, row.start());
			bump(latestUpdates, row.latest());
			for (LocalDateTime t : row.transitionTimes()) bump(transitions, t);
			LocalDateTime[] run = row.running();
			if (run != null) {
				long a = Math.max(0, ChronoUnit.MINUTES.between(from, run[0].truncatedTo(ChronoUnit.MINUTES)));
				long b = Math.min(minutes - 1, ChronoUnit.MINUTES.between(from, run[1].truncatedTo(ChronoUnit.MINUTES)));
				for (long m = a; m <= b; m++) running[(int) m]++;
			}
		}

		private void bump(long[] counts, LocalDateTime t) {
			int m = minute(t);
			if (m >= 0) counts[m]++;
		}

		long progress(int minute) { return (long) PROGRESS_EVENTS_PER_RUNNING_MINUTE * running[minute]; }

		long events(int minute) { return transitions[minute] + progress(minute); }
	}

	/** The busiest minute or hour of a series: its start and its count. */
	record Peak(LocalDateTime at, long count) {
		@Override public String toString() { return count + " at " + at; }
	}

	static Peak peakMinute(Volume v, java.util.function.IntToLongFunction series) {
		int best = 0;
		for (int m = 1; m < v.minutes; m++) if (series.applyAsLong(m) > series.applyAsLong(best)) best = m;
		return new Peak(v.timeOf(best), v.minutes == 0 ? 0 : series.applyAsLong(best));
	}

	/** The busiest clock hour (hh:00 to hh:59) of a series. */
	static Peak peakHour(Volume v, java.util.function.IntToLongFunction series) {
		Map<LocalDateTime, Long> byHour = new TreeMap<>();
		for (int m = 0; m < v.minutes; m++) byHour.merge(v.timeOf(m).truncatedTo(ChronoUnit.HOURS), series.applyAsLong(m), Long::sum);
		return byHour.entrySet().stream().max(Map.Entry.comparingByValue())
				.map(e -> new Peak(e.getKey(), e.getValue())).orElse(new Peak(v.from, 0));
	}

	static long percentile(Volume v, java.util.function.IntToLongFunction series, double p) {
		long[] values = new long[v.minutes];
		for (int m = 0; m < v.minutes; m++) values[m] = series.applyAsLong(m);
		Arrays.sort(values);
		return values.length == 0 ? 0 : values[(int) Math.min(values.length - 1, Math.ceil(p * values.length) - 1)];
	}

	static long sum(Volume v, java.util.function.IntToLongFunction series) {
		long total = 0;
		for (int m = 0; m < v.minutes; m++) total += series.applyAsLong(m);
		return total;
	}

	/** The printed summary: assumptions, the per-day table, then the averages and peaks. */
	static List<String> report(Volume v, String serverId, Map<String, Long> rowsByServer) {
		List<String> out = new ArrayList<>();
		out.add("serverID " + serverId + ", window " + v.from + " .. " + v.to.truncatedTo(ChronoUnit.SECONDS) + " (" + v.minutes + " minutes, database clock),"
				+ " job rows with latestUpdateDate in the window: " + v.rows);
		out.add("job rows per serverID updated in the window (all sites): " + rowsByServer);
		out.add("assumptions:");
		out.add("  - one event per transition, never coalesced: waiting (at submitDate), dispatched (queueDate), accepted"
				+ " (pbsJobID set; at queueDate), running (startDate), first data (hasData; at startDate), done (endDate)");
		out.add("  - progress: at most one event per running job per 30 s, so <= " + PROGRESS_EVENTS_PER_RUNNING_MINUTE
				+ " per running job per minute, running = [startDate, endDate or latestUpdateDate]; an upper bound"
				+ " (assumes every running solver reports progress at least every 30 s)");
		out.add("  - rows deleted since (a simulation's deletion cascades to its job rows) are not seen: a slight undercount");
		out.add("  - a retried task is its own row and is counted as its own job; a sched restart's burst (one event per"
				+ " active job) is not modelled; export-job and announcement events are not included");
		out.add("  - transitions a row overwrote are inferred from the columns left; dispatched-then-stopped before accept"
				+ " without a pbsJobID counts no dispatched event");
		out.add(String.format("%-10s %7s %7s %7s %8s %9s %11s %9s", "day", "submit", "start", "updated", "transit",
				"progress", "events/min", "peak/min"));
		Map<LocalDate, long[]> days = new TreeMap<>();   // submits, starts, latest, transitions, progress, minutes, peak
		for (int m = 0; m < v.minutes; m++) {
			long[] d = days.computeIfAbsent(v.timeOf(m).toLocalDate(), k -> new long[7]);
			d[0] += v.submits[m];
			d[1] += v.starts[m];
			d[2] += v.latestUpdates[m];
			d[3] += v.transitions[m];
			d[4] += v.progress(m);
			d[5]++;
			d[6] = Math.max(d[6], v.events(m));
		}
		days.forEach((day, d) -> out.add(String.format("%-10s %7d %7d %7d %8d %9d %11.2f %9d", day, d[0], d[1], d[2], d[3], d[4],
				(d[3] + d[4]) / (double) d[5], d[6])));

		long transitions = sum(v, m -> v.transitions[m]);
		long progress = sum(v, v::progress);
		long submits = sum(v, m -> v.submits[m]);
		long starts = sum(v, m -> v.starts[m]);
		out.add("jobs submitted (submitDate): " + submits + ", " + perMinute(submits, v) + "/min; peak minute "
				+ peakMinute(v, m -> v.submits[m]) + "; peak hour " + peakHour(v, m -> v.submits[m]));
		out.add("jobs started (startDate): " + starts + ", " + perMinute(starts, v) + "/min; peak minute "
				+ peakMinute(v, m -> v.starts[m]) + "; peak hour " + peakHour(v, m -> v.starts[m]));
		out.add("rows by latestUpdateDate: peak minute " + peakMinute(v, m -> v.latestUpdates[m]) + "; peak hour "
				+ peakHour(v, m -> v.latestUpdates[m]));
		out.add("jobs running at once: mean " + perMinute(sum(v, m -> v.running[m]), v) + ", peak " + peakMinute(v, m -> v.running[m]));
		out.add("ESTIMATE transition events: " + transitions + ", mean " + perMinute(transitions, v) + "/min, p99 minute "
				+ percentile(v, m -> v.transitions[m], 0.99) + ", peak minute " + peakMinute(v, m -> v.transitions[m])
				+ ", peak hour " + peakHour(v, m -> v.transitions[m]));
		out.add("ESTIMATE progress events (upper bound): " + progress + ", mean " + perMinute(progress, v) + "/min, peak minute "
				+ peakMinute(v, v::progress));
		Peak hour = peakHour(v, v::events);
		out.add("ESTIMATE all simulation-job events: mean " + perMinute(transitions + progress, v) + "/min, p99 minute "
				+ percentile(v, v::events, 0.99) + ", peak minute " + peakMinute(v, v::events) + ", peak hour " + hour
				+ " (" + String.format("%.1f", hour.count() / 60.0) + "/min over that hour)");
		out.add("cross-check, jobs started x " + TRANSITIONS_PER_STARTED_JOB + ": mean " + perMinute(starts * TRANSITIONS_PER_STARTED_JOB, v)
				+ "/min, peak minute " + peakMinute(v, m -> v.starts[m]).count() * TRANSITIONS_PER_STARTED_JOB);
		out.replaceAll(line -> PREFIX + line);
		return out;
	}

	private static String perMinute(long total, Volume v) {
		return String.format("%.3f", total / (double) v.minutes);
	}

	// ---- the SQL: plain SELECTs with bound parameters, the same text on Oracle and PostgreSQL ----

	static String latestUpdateSql(UnaryOperator<String> t) {
		return "SELECT MAX(latestUpdateDate) FROM " + t.apply("vc_simulationjob")
				+ " WHERE serverID = ? AND latestUpdateDate >= ? AND latestUpdateDate <= ?";
	}

	static String rowsByServerSql(UnaryOperator<String> t) {
		return "SELECT serverID, COUNT(*) FROM " + t.apply("vc_simulationjob")
				+ " WHERE latestUpdateDate >= ? AND latestUpdateDate <= ? GROUP BY serverID ORDER BY serverID";
	}

	static String rowsSql(UnaryOperator<String> t) {
		return "SELECT submitDate, queueDate, startDate, endDate, latestUpdateDate, schedulerStatus, hasData, pbsJobID FROM "
				+ t.apply("vc_simulationjob") + " WHERE serverID = ? AND latestUpdateDate >= ? AND latestUpdateDate <= ?";
	}

	/**
	 * Measures the site's job rows: the window ends at the site's latest {@code latestUpdateDate} (the database's own
	 * clock, at most a day past {@code now}) and covers {@code days} days before it. Null when the site has no row
	 * updated in the past year.
	 */
	static Measurement measure(Connection c, UnaryOperator<String> t, String serverId, int days, LocalDateTime now) throws Exception {
		if (days < 1 || days > MAX_DAYS) throw new IllegalArgumentException("days must be 1.." + MAX_DAYS);
		LocalDateTime to;
		try (PreparedStatement ps = c.prepareStatement(latestUpdateSql(t))) {
			ps.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
			ps.setString(1, serverId);
			ps.setTimestamp(2, Timestamp.valueOf(now.minusDays(365)));
			ps.setTimestamp(3, Timestamp.valueOf(now.plusDays(1)));
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				Timestamp latest = rs.getTimestamp(1);
				if (latest == null) return null;
				to = latest.toLocalDateTime();
			}
		}
		LocalDateTime from = to.minusDays(days);
		Map<String, Long> rowsByServer = new TreeMap<>();
		try (PreparedStatement ps = c.prepareStatement(rowsByServerSql(t))) {
			ps.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
			ps.setTimestamp(1, Timestamp.valueOf(from));
			ps.setTimestamp(2, Timestamp.valueOf(to));
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) rowsByServer.put(rs.getString(1), rs.getLong(2));
			}
		}
		Volume v = new Volume(from, to);
		boolean truncated;
		try (PreparedStatement ps = c.prepareStatement(rowsSql(t))) {
			ps.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
			ps.setFetchSize(10_000);
			ps.setMaxRows(MAX_ROWS);
			ps.setString(1, serverId);
			ps.setTimestamp(2, Timestamp.valueOf(from));
			ps.setTimestamp(3, Timestamp.valueOf(to));
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					v.add(new JobRow(time(rs, 1), time(rs, 2), time(rs, 3), time(rs, 4), time(rs, 5), rs.getInt(6),
							"Y".equalsIgnoreCase(rs.getString(7)), rs.getString(8) != null && !rs.getString(8).isBlank()));
				}
			}
			truncated = v.rows >= MAX_ROWS;
		}
		return new Measurement(v, rowsByServer, truncated);
	}

	record Measurement(Volume volume, Map<String, Long> rowsByServer, boolean truncated) {}

	private static LocalDateTime time(ResultSet rs, int column) throws Exception {
		Timestamp ts = rs.getTimestamp(column);
		return ts == null ? null : ts.toLocalDateTime();
	}

	// ---- the gated measurement ----

	@Test
	@Tag("live-database")
	public void measureOnTheSharedDatabase() throws Exception {
		Assumptions.assumeTrue("1".equals(System.getenv("VCELL_DEVDB_EVENT_VOLUME")) || Boolean.getBoolean("vcell.devdb.eventVolume"),
				"event-volume measurement skipped: set VCELL_DEVDB_EVENT_VOLUME=1 (read-only, vcell_dev)");
		String url = DevDatabaseCountsTest.url(DevDatabaseCountsTest.setting("url"));
		String user = DevDatabaseCountsTest.account(DevDatabaseCountsTest.setting("user"));
		String password = DevDatabaseCountsTest.setting("password");
		assertTrue(password != null, "set VCELL_DEVDB_PASSWORD");
		String schema = DevDatabaseCountsTest.setting("schema") == null ? "VCELL" : DevDatabaseCountsTest.setting("schema");
		assertTrue(schema.matches("[A-Za-z_][A-Za-z0-9_$]*"), "schema must be a plain identifier");
		String serverId = DevDatabaseCountsTest.setting("serverId") == null ? "REL" : DevDatabaseCountsTest.setting("serverId");
		int days = DevDatabaseCountsTest.setting("days") == null ? 30 : Integer.parseInt(DevDatabaseCountsTest.setting("days"));
		UnaryOperator<String> t = table -> schema + "." + table;

		DriverManager.setLoginTimeout(30);
		try (Connection c = DriverManager.getConnection(url, user, password)) {  // one attempt, no retry
			c.setAutoCommit(false);
			c.setReadOnly(true);
			if (c.getMetaData().getDatabaseProductName().toLowerCase().contains("oracle")) {
				try (Statement s = c.createStatement()) { s.execute("SET TRANSACTION READ ONLY"); }
			}
			try {
				Measurement m = measure(c, t, serverId, days, LocalDateTime.now());
				if (m == null) {
					System.out.println(PREFIX + "no " + serverId + " job row updated in the past year: check VCELL_DEVDB_SERVER_ID");
					return;
				}
				if (m.truncated()) System.out.println(PREFIX + "WARNING: stopped at " + MAX_ROWS + " rows; the counts are low");
				report(m.volume(), serverId, m.rowsByServer()).forEach(System.out::println);
			} finally {
				c.rollback();
			}
		}
	}

	// ---- checks without the shared database ----

	private static final LocalDateTime T0 = LocalDateTime.of(2026, 11, 2, 10, 0, 0);

	/** A 3-job scan: submitted together, dispatched and accepted a minute later, run 10 minutes, one fails early. */
	static List<JobRow> scan() {
		return List.of(
				new JobRow(T0, T0.plusMinutes(1), T0.plusMinutes(2), T0.plusMinutes(12), T0.plusMinutes(12), COMPLETED, true, true),
				new JobRow(T0, T0.plusMinutes(1), T0.plusMinutes(2), T0.plusMinutes(12), T0.plusMinutes(12), COMPLETED, true, true),
				new JobRow(T0, T0.plusMinutes(1), null, T0.plusMinutes(1), T0.plusMinutes(1), FAILED, false, false));
	}

	@Test
	@Tag("Fast")
	public void transitionsFollowTheColumns() {
		List<JobRow> rows = scan();
		assertEquals(6, rows.get(0).transitionTimes().size(), "waiting, dispatched, accepted, running, first data, completed");
		assertEquals(2, rows.get(2).transitionTimes().size(), "waiting, failed (refused before dispatch)");
		JobRow running = new JobRow(T0, T0, T0.plusMinutes(1), null, T0.plusMinutes(5), RUNNING, false, true);
		assertEquals(4, running.transitionTimes().size(), "waiting, dispatched, accepted, running; not done yet");
		assertEquals(T0.plusMinutes(5), running.running()[1], "a running job's progress runs to its last write");
	}

	@Test
	@Tag("Fast")
	public void countsPerMinuteAndPeaks() {
		Volume v = new Volume(T0.minusMinutes(30), T0.plusMinutes(30));
		scan().forEach(v::add);
		assertEquals(61, v.minutes);
		assertEquals(3, sum(v, m -> v.submits[m]));
		assertEquals(6 + 6 + 2, sum(v, m -> v.transitions[m]));
		assertEquals(2 * 11, sum(v, m -> v.running[m]), "two jobs, minutes 2..12 inclusive");
		assertEquals(new Peak(T0, 3), peakMinute(v, m -> v.submits[m]));
		// minute 1: dispatched x2, accepted x2, failed x1 = 5 transitions, no job running yet
		assertEquals(new Peak(T0.plusMinutes(1), 5), peakMinute(v, m -> v.transitions[m]));
		// minute 2: running x2 + first data x2 = 4 transitions, plus 2 running jobs x 2 progress = 8
		assertEquals(new Peak(T0.plusMinutes(2), 8), peakMinute(v, v::events));
		assertEquals(8 + 5 + 3 + 9 * 4 + 6, sum(v, v::events), "minutes 2, 1, 0, 3..11, 12");
		assertEquals(new Peak(T0, 8 + 5 + 3 + 9 * 4 + 6), peakHour(v, v::events), "the 10:00 hour holds every event");
	}

	@Test
	@Tag("Fast")
	public void theWindowClipsEventsOutsideIt() {
		Volume v = new Volume(T0.plusMinutes(5), T0.plusMinutes(8));
		scan().forEach(v::add);
		assertEquals(0, sum(v, m -> v.transitions[m]), "every transition is outside [5, 8]");
		assertEquals(2 * 4, sum(v, m -> v.running[m]), "minutes 5..8 of two running jobs");
		assertThrows(IllegalArgumentException.class, () -> measure(null, s -> s, "REL", 0, T0));
		assertThrows(IllegalArgumentException.class, () -> measure(null, s -> s, "REL", MAX_DAYS + 1, T0));
	}

	@Test
	@Tag("Fast")
	public void theReportStatesItsAssumptions() {
		Volume v = new Volume(T0.minusMinutes(30), T0.plusMinutes(30));
		scan().forEach(v::add);
		List<String> lines = report(v, "REL", Map.of("REL", 3L));
		assertTrue(lines.stream().allMatch(l -> l.startsWith(PREFIX)));
		assertTrue(lines.stream().anyMatch(l -> l.contains("assumptions:")));
		assertTrue(lines.stream().anyMatch(l -> l.contains("ESTIMATE all simulation-job events")));
	}

	// ---- the SQL on throwaway Oracle and PostgreSQL containers ----

	@Test
	@Tag("Oracle_IT")
	public void theQueriesRunOnOracleAndPostgres() throws Exception {
		Assumptions.assumeTrue(DockerClientFactory.instance().isDockerAvailable(), "needs Docker");
		String password = "vcelltest";
		try (PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15")
				.withUsername("vcell").withPassword(password).withDatabaseName("vcelltest")) {
			postgres.start();
			try (Connection c = DriverManager.getConnection(postgres.getJdbcUrl(), "vcell", password)) {
				checkQueries(c, DatabaseSyntax.POSTGRES);
			}
		}
		try (GenericContainer<?> oracle = new GenericContainer<>("gvenzl/oracle-free:23-slim-faststart")
				.withExposedPorts(1521).withEnv("ORACLE_PASSWORD", password)
				.waitingFor(Wait.forLogMessage(".*DATABASE IS READY TO USE!.*\\n", 1).withStartupTimeout(Duration.ofMinutes(10)))) {
			oracle.start();
			String url = "jdbc:oracle:thin:@//" + oracle.getHost() + ":" + oracle.getMappedPort(1521) + "/FREEPDB1";
			try (Connection c = DriverManager.getConnection(url, "system", password)) {
				checkQueries(c, DatabaseSyntax.ORACLE);
			}
		}
	}

	private static void checkQueries(Connection c, DatabaseSyntax syntax) throws Exception {
		String number = syntax == DatabaseSyntax.ORACLE ? "NUMBER" : "NUMERIC";
		try (Statement s = c.createStatement()) {
			s.executeUpdate("CREATE TABLE vc_simulation (id " + number + " PRIMARY KEY)");
			s.executeUpdate(SimulationJobTable.table.getCreateSQL(syntax));
			s.executeUpdate("INSERT INTO vc_simulation (id) VALUES (1)");
		}
		String insert = "INSERT INTO vc_simulationjob (id, simRef, submitDate, taskID, schedulerStatus, queueDate, startDate,"
				+ " latestUpdateDate, endDate, hasData, serverID, jobIndex, pbsJobID) VALUES (?, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
		try (PreparedStatement ps = c.prepareStatement(insert)) {
			int id = 0;
			for (String site : List.of("REL", "ALPHA")) {
				int job = 0;
				for (JobRow r : scan()) {
					ps.setInt(1, ++id);
					ps.setTimestamp(2, ts(r.submit()));
					ps.setInt(3, id);   // its own task: the sites' rows share the simulation and job index
					ps.setInt(4, r.status());
					ps.setTimestamp(5, ts(r.queue()));
					ps.setTimestamp(6, ts(r.start()));
					ps.setTimestamp(7, ts(r.latest()));
					ps.setTimestamp(8, ts(r.end()));
					ps.setString(9, r.hasData() ? "Y" : null);
					ps.setString(10, site);
					ps.setInt(11, job++);
					ps.setString(12, r.hasBatchJobId() ? "12345" : null);
					ps.executeUpdate();
				}
			}
		}
		c.setReadOnly(true);
		Measurement m = measure(c, s -> s, "REL", 1, T0.plusDays(1));
		assertEquals(Map.of("ALPHA", 3L, "REL", 3L), m.rowsByServer(), syntax.name());
		Volume v = m.volume();
		assertEquals(T0.plusMinutes(12), v.to, "the window ends at the site's latest update");
		assertEquals(3, v.rows);
		assertEquals(14, sum(v, x -> v.transitions[x]), syntax.name());
		assertEquals(22, sum(v, x -> v.running[x]), syntax.name());
		report(v, "REL", m.rowsByServer()).forEach(System.out::println);
		assertEquals(null, measure(c, s -> s, "NONE", 30, T0.plusDays(1)), "a site without rows");
	}

	private static Timestamp ts(LocalDateTime t) { return t == null ? null : Timestamp.valueOf(t); }
}
