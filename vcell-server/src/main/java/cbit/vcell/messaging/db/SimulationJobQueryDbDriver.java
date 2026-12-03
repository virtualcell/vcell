package cbit.vcell.messaging.db;

import cbit.vcell.modeldb.BioModelSimContextLinkTable;
import cbit.vcell.modeldb.BioModelSimulationLinkTable;
import cbit.vcell.modeldb.BioModelTable;
import cbit.vcell.modeldb.DatabaseConstants;
import cbit.vcell.modeldb.MathModelSimulationLinkTable;
import cbit.vcell.modeldb.MathModelTable;
import cbit.vcell.modeldb.ReferencingDocumentsQuery;
import cbit.vcell.modeldb.SimContextTable;
import cbit.vcell.modeldb.SimulationTable;
import cbit.vcell.modeldb.UserTable;
import cbit.vcell.server.BioModelLink;
import cbit.vcell.server.MathModelLink;
import cbit.vcell.server.SimpleJobStatus;
import cbit.vcell.server.SimulationDocumentLink;
import cbit.vcell.server.SimulationExecutionStatus;
import cbit.vcell.server.SimulationExecutionStatusPersistent;
import cbit.vcell.server.SimulationJobQuery;
import cbit.vcell.server.SimulationJobStatus;
import cbit.vcell.server.SimulationJobStatusPersistent;
import cbit.vcell.server.SimulationQueueEntryStatus;
import cbit.vcell.server.SimulationQueueEntryStatusPersistent;
import cbit.vcell.solver.SimulationMetadata;
import cbit.vcell.solver.SolverTaskDescription;
import cbit.vcell.solver.server.SimulationMessage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.db.DatabaseSyntax;
import org.vcell.util.CommentStringTokenizer;
import org.vcell.util.DataAccessException;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.KeyValue;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SQL for {@link SimulationJobQuery}: one page of simulation job rows, newest first by {@code (submitDate, id)},
 * starting after a position (keyset paging; docs/api-v2-run-control-design.md §2.6). It serves the v2 job queries
 * that replace the RPC's {@code getSimpleJobStatus} ({@link SimulationJobDbDriver#getSimpleJobStatus}), which builds
 * its SQL as text and pages by row offset.
 *
 * <p>Every value is a bind parameter; table and column names come from the {@code Table} definitions. Rows are parsed
 * by {@link SimulationJobTable#getSimulationJobStatus(ResultSet)}, as every other job read does. The caller owns the
 * connection. Covered on Oracle and PostgreSQL by {@code SimulationJobQuerySqlTest}.
 *
 * <p><b>Two statements per page.</b> The first reads the page's job rows (one row per job, so the keyset order is
 * strict); the second reads the documents that link the page's simulations and keeps the latest one per simulation
 * (highest key). The RPC's query joins the document links into the job query, which returns one row per linking
 * document version, so a job can appear several times.
 *
 * <p><b>Dates.</b> {@code submitDate} is a local wall-clock time, as stored, and is never converted through the JVM's
 * zone: the positions are read as {@link LocalDateTime} ({@code getObject}), and the bounds and positions are bound by
 * {@link ReferencingDocumentsQuery#bindDate} (Oracle: {@code setObject} of the {@code LocalDateTime}, compared through
 * {@code CAST(? AS DATE)}; PostgreSQL: its text, through {@code CAST(? AS TIMESTAMP)}), never through
 * {@code java.sql.Timestamp}, which moves a time in a daylight-saving gap by an hour (pods run with
 * {@code -Duser.timezone=America/New_York}) and would make paging repeat or skip rows. On Oracle the column is a
 * {@code DATE} (whole seconds), and the cast keeps an index on it usable; a {@code submittedFrom} with a fraction of a
 * second is rounded up and a {@code submittedTo} down (on PostgreSQL, to the microsecond its {@code timestamp} keeps),
 * which gives the same answer as comparing exactly. Positions read from a {@code DATE} are whole seconds already.
 *
 * <p><b>Indexes.</b> The tables' Java definitions declare none that serve this order (only the primary key and the
 * {@code (simRef, jobIndex, taskID)} unique constraint), so each page scans the job table and sorts the matches to keep
 * the top {@code limit + 1}: the same work the RPC query does today. The indexes that would make a page cheap are
 * proposed, not applied, in docs/database-design-patterns.md ("Shared-database DDL log").
 */
public class SimulationJobQueryDbDriver {
	private static final Logger lg = LogManager.getLogger(SimulationJobQueryDbDriver.class);

	private static final SimulationJobTable jobTable = SimulationJobTable.table;
	private static final SimulationTable simTable = SimulationTable.table;
	private static final UserTable userTable = UserTable.table;

	private static final String SIM_NAME = "simname";

	private final DatabaseSyntax dbSyntax;

	public SimulationJobQueryDbDriver(DatabaseSyntax dbSyntax) {
		this.dbSyntax = dbSyntax;
	}

	/** One page of jobs matching the query, newest first, with {@code hasMore} set when more rows follow. */
	public SimulationJobQuery.Page query(Connection con, SimulationJobQuery query) throws SQLException {
		List<Object> params = new ArrayList<>();
		String sql = pageSql(query, params);
		if (lg.isTraceEnabled()) {
			lg.trace(sql + " " + params);
		}
		List<SimulationJobQuery.Row> rows = new ArrayList<>();
		boolean hasMore = false;
		int read = 0;
		SimulationJobQuery.Position last = null;
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bind(ps, params);
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					if (read == query.limit()) {
						hasMore = true;
						break;
					}
					read++;
					// the position comes from two NOT NULL columns, so it is readable even when the rest of the row is not
					last = position(rset);
					try {
						rows.add(row(rset, last));
					} catch (RuntimeException e) {
						skipUnreadable(last, e);
					}
				}
			}
		}
		SimulationJobQuery.Position next = hasMore ? last : null;
		if (rows.isEmpty()) {
			return new SimulationJobQuery.Page(rows, next);
		}
		Map<KeyValue, SimulationDocumentLink> links = latestDocumentLinks(con, rows);
		List<SimulationJobQuery.Row> withLinks = new ArrayList<>(rows.size());
		for (SimulationJobQuery.Row r : rows) {
			SimpleJobStatus s = r.status();
			SimulationDocumentLink link = links.get(s.jobStatus.getVCSimulationIdentifier().getSimulationKey());
			withLinks.add(new SimulationJobQuery.Row(r.position(),
					new SimpleJobStatus(s.simulationMetadata, link, s.jobStatus, null)));
		}
		return new SimulationJobQuery.Page(withLinks, next, job0Tasks(con, rows));
	}

	/**
	 * Every stored task of job 0 of each of the page's simulations, on any site: what decides the run of another job's
	 * task (design P5-1a; {@code RunTasks} in vcell-rest). Served by {@code sim_job_task_unique (simRef, jobIndex, …)}.
	 */
	private Map<KeyValue, List<SimulationJobQuery.Job0Task>> job0Tasks(Connection con, List<SimulationJobQuery.Row> rows) throws SQLException {
		Set<Long> simKeys = new LinkedHashSet<>();
		for (SimulationJobQuery.Row r : rows) {
			simKeys.add(key(r.status().jobStatus.getVCSimulationIdentifier().getSimulationKey()));
		}
		String sql = "SELECT " + jobTable.simRef.getQualifiedColName() + " AS simref"
				+ ", " + jobTable.taskID.getQualifiedColName() + " AS taskid"
				+ ", " + jobTable.submitDate.getQualifiedColName() + " AS submitdate"
				+ " FROM " + jobTable.getTableName()
				+ " WHERE " + jobTable.jobIndex.getQualifiedColName() + " = 0"
				+ " AND " + jobTable.simRef.getQualifiedColName() + " IN (" + placeholders(simKeys.size()) + ")";
		Map<KeyValue, List<SimulationJobQuery.Job0Task>> tasks = new HashMap<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bind(ps, new ArrayList<>(simKeys));
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					KeyValue simKey = new KeyValue(rset.getBigDecimal("simref"));
					tasks.computeIfAbsent(simKey, k -> new ArrayList<>()).add(new SimulationJobQuery.Job0Task(
							rset.getInt("taskid"), new java.util.Date(rset.getTimestamp("submitdate").getTime())));
				}
			}
		}
		return tasks;
	}

	// ------------------------------------------------------------------ the page of job rows

	/** The page's SQL; appends its bind values to {@code params} in order. */
	String pageSql(SimulationJobQuery q, List<Object> params) {
		String submitDate = jobTable.submitDate.getQualifiedColName();
		String jobId = jobTable.id.getQualifiedColName();
		StringBuilder where = new StringBuilder(" WHERE 1=1");
		if (q.ownerKey() != null) {
			where.append(" AND ").append(simTable.ownerRef.getQualifiedColName()).append(" = ?");
			params.add(key(q.ownerKey()));
		}
		if (!q.states().isEmpty()) {
			where.append(" AND ").append(jobTable.schedulerStatus.getQualifiedColName()).append(" IN (")
					.append(placeholders(q.states().size())).append(")");
			q.states().stream().map(SimulationJobStatus.SchedulerStatus::getDatabaseNumber).sorted().forEach(params::add);
		}
		if (q.submittedFrom() != null) {
			where.append(" AND ").append(submitDate).append(" >= ").append(dateParam());
			params.add(new WallClock(ceil(q.submittedFrom(), precision())));
		}
		if (q.submittedTo() != null) {
			where.append(" AND ").append(submitDate).append(" <= ").append(dateParam());
			params.add(new WallClock(q.submittedTo().truncatedTo(precision())));
		}
		if (q.simulationKey() != null) {
			where.append(" AND ").append(jobTable.simRef.getQualifiedColName()).append(" = ?");
			params.add(key(q.simulationKey()));
		}
		if (q.hasData() != null) {
			// the row parser reads any non-null hasData as true
			where.append(" AND ").append(jobTable.hasData.getQualifiedColName()).append(q.hasData() ? " IS NOT NULL" : " IS NULL");
		}
		if (q.site() != null) {
			where.append(" AND UPPER(").append(jobTable.serverID.getQualifiedColName()).append(") = UPPER(?)");
			params.add(q.site());
		}
		if (q.computeHost() != null) {
			where.append(" AND LOWER(").append(jobTable.computeHost.getQualifiedColName()).append(") = LOWER(?)");
			params.add(q.computeHost());
		}
		if (q.taskId() != null) {
			where.append(" AND ").append(jobTable.taskID.getQualifiedColName()).append(" = ?");
			params.add(q.taskId());
		}
		if (q.after() != null) {
			// keyset: strictly after the previous page's last row in (submitDate DESC, id DESC) order
			where.append(" AND (").append(submitDate).append(" < ").append(dateParam())
					.append(" OR (").append(submitDate).append(" = ").append(dateParam())
					.append(" AND ").append(jobId).append(" < ?))");
			WallClock at = new WallClock(q.after().submitDate());
			params.add(at);
			params.add(at);
			params.add(key(q.after().jobKey()));
		}
		String select = "SELECT current_timestamp AS " + DatabaseConstants.SYSDATE_COLUMN_NAME
				+ ", " + jobTable.getTableName() + ".*"
				+ ", " + simTable.ownerRef.getQualifiedColName()
				+ ", " + userTable.userid.getQualifiedColName()
				+ ", " + simTable.name.getQualifiedColName() + " AS " + SIM_NAME
				+ ", " + simTable.taskDescription.getQualifiedColName()
				+ " FROM " + jobTable.getTableName()
				+ " JOIN " + simTable.getTableName() + " ON " + simTable.id.getQualifiedColName() + " = " + jobTable.simRef.getQualifiedColName()
				+ " JOIN " + userTable.getTableName() + " ON " + userTable.id.getQualifiedColName() + " = " + simTable.ownerRef.getQualifiedColName()
				+ where
				+ " ORDER BY " + submitDate + " DESC, " + jobId + " DESC";
		params.add(q.limit() + 1);   // one more than a page, to tell whether more rows follow
		return switch (dbSyntax) {
			case ORACLE -> "SELECT * FROM (" + select + ") WHERE ROWNUM <= ?";
			case POSTGRES -> select + " LIMIT ?";
		};
	}

	private static SimulationJobQuery.Position position(ResultSet rset) throws SQLException {
		KeyValue jobKey = new KeyValue(rset.getBigDecimal(jobTable.id.getUnqualifiedColName()));
		// the stored wall-clock time, never through java.sql.Timestamp (see "Dates" above)
		LocalDateTime submitted = rset.getObject(jobTable.submitDate.getUnqualifiedColName(), LocalDateTime.class);
		return new SimulationJobQuery.Position(submitted, jobKey);
	}

	/**
	 * One row, parsed as every job read parses it.
	 *
	 * @throws RuntimeException for a row this software cannot read (an unknown {@code schedulerStatus}, a missing
	 *                          {@code queueID} or {@code serverID}, …); the caller skips it
	 */
	private SimulationJobQuery.Row row(ResultSet rset, SimulationJobQuery.Position position) throws SQLException {
		SimulationJobStatusPersistent persistent = jobTable.getSimulationJobStatus(rset);
		SimulationJobStatus jobStatus = toTransient(persistent);
		SimulationMetadata metadata = new SimulationMetadata(jobStatus.getVCSimulationIdentifier(), rset.getString(SIM_NAME),
				jobStatus.getVCSimulationIdentifier().getOwner(), solverTaskDescription(rset), null, null, null, null);
		return new SimulationJobQuery.Row(position, new SimpleJobStatus(metadata, null, jobStatus, null));
	}

	private static final long WARN_INTERVAL_MS = 60_000;
	private static final AtomicLong lastWarnMs = new AtomicLong(Long.MIN_VALUE / 2);
	private static final AtomicLong skippedSinceWarn = new AtomicLong();

	/**
	 * Leaves out a row this software cannot read, so that one bad row (old data, or a value written by a newer
	 * release) never fails the listing or stops paging: the page's cursor still moves past it. The response could not
	 * carry it faithfully anyway (the server never sends {@code JobState.UNKNOWN}). Logged at WARN at most once a
	 * minute, with how many rows were skipped since the last warning.
	 */
	private static void skipUnreadable(SimulationJobQuery.Position position, RuntimeException e) {
		long skipped = skippedSinceWarn.incrementAndGet();
		long now = System.currentTimeMillis();
		long previous = lastWarnMs.get();
		if (now - previous >= WARN_INTERVAL_MS && lastWarnMs.compareAndSet(previous, now)) {
			skippedSinceWarn.set(0);
			lg.warn("job query skipped " + skipped + " unreadable vc_simulationjob row(s) since the last warning; latest id="
					+ position.jobKey() + ": " + e);
		} else if (lg.isDebugEnabled()) {
			lg.debug("job query skipped unreadable vc_simulationjob row id=" + position.jobKey(), e);
		}
	}

	/** The stored solver settings; null when absent or unreadable (a listing never fails on one bad row). */
	private static SolverTaskDescription solverTaskDescription(ResultSet rset) throws SQLException {
		String taskDesc = rset.getString(simTable.taskDescription.getUnqualifiedColName());
		if (taskDesc == null) {
			return null;
		}
		try {
			return new SolverTaskDescription(new CommentStringTokenizer(TokenMangler.getSQLRestoredString(taskDesc)));
		} catch (DataAccessException | RuntimeException e) {
			lg.error("failed to parse the solver task description of a simulation job", e);
			return null;
		}
	}

	/** The job as the rest of the server uses it (the same translation sched's {@code SimulationDatabaseDirect} makes). */
	static SimulationJobStatus toTransient(SimulationJobStatusPersistent p) {
		SimulationQueueEntryStatusPersistent q = p.getSimulationQueueEntryStatus();
		SimulationExecutionStatusPersistent e = p.getSimulationExecutionStatus();
		return new SimulationJobStatus(p.getServerID(), p.getVCSimulationIdentifier(), p.getJobIndex(), p.getSubmitDate(),
				SimulationJobStatus.SchedulerStatus.valueOf(p.getSchedulerStatus().name()), p.getTaskID(),
				SimulationMessage.fromSerializedMessage(p.getSimulationMessage().toSerialization()),
				new SimulationQueueEntryStatus(q.getQueueDate(), q.getQueuePriority(),
						SimulationJobStatus.SimulationQueueID.valueOf(q.getQueueID().name())),
				new SimulationExecutionStatus(e.getStartDate(), e.getComputeHost(), e.getLatestUpdateDate(), e.getEndDate(),
						e.hasData(), e.getHtcJobID()));
	}

	// ------------------------------------------------------------------ the documents that link the page's simulations

	/** For each simulation of the page, the latest document version that links it: a BioModel if any, else a MathModel. */
	private Map<KeyValue, SimulationDocumentLink> latestDocumentLinks(Connection con, List<SimulationJobQuery.Row> rows) throws SQLException {
		Set<Long> simKeys = new LinkedHashSet<>();
		for (SimulationJobQuery.Row r : rows) {
			simKeys.add(key(r.status().jobStatus.getVCSimulationIdentifier().getSimulationKey()));
		}
		Map<KeyValue, SimulationDocumentLink> links = new HashMap<>();
		readMathModelLinks(con, simKeys, links);
		readBioModelLinks(con, simKeys, links);   // second: a BioModel link replaces a MathModel one
		return links;
	}

	private void readBioModelLinks(Connection con, Set<Long> simKeys, Map<KeyValue, SimulationDocumentLink> links) throws SQLException {
		BioModelSimulationLinkTable bmSim = BioModelSimulationLinkTable.table;
		BioModelTable bm = BioModelTable.table;
		BioModelSimContextLinkTable bmSc = BioModelSimContextLinkTable.table;
		SimContextTable sc = SimContextTable.table;
		String sql = "SELECT " + bmSim.simRef.getQualifiedColName() + " AS simref"
				+ ", " + bm.id.getQualifiedColName() + " AS bmid"
				+ ", " + bm.versionBranchID.getQualifiedColName() + " AS bmbranch"
				+ ", " + bm.name.getQualifiedColName() + " AS bmname"
				+ ", " + sc.id.getQualifiedColName() + " AS scid"
				+ ", " + sc.versionBranchID.getQualifiedColName() + " AS scbranch"
				+ ", " + sc.name.getQualifiedColName() + " AS scname"
				+ " FROM " + bmSim.getTableName()
				+ " JOIN " + bm.getTableName() + " ON " + bm.id.getQualifiedColName() + " = " + bmSim.bioModelRef.getQualifiedColName()
				+ " JOIN " + simTable.getTableName() + " ON " + simTable.id.getQualifiedColName() + " = " + bmSim.simRef.getQualifiedColName()
				+ " JOIN " + bmSc.getTableName() + " ON " + bmSc.bioModelRef.getQualifiedColName() + " = " + bm.id.getQualifiedColName()
				+ " JOIN " + sc.getTableName() + " ON " + sc.id.getQualifiedColName() + " = " + bmSc.simContextRef.getQualifiedColName()
				+ " AND " + sc.mathRef.getQualifiedColName() + " = " + simTable.mathRef.getQualifiedColName()
				+ " WHERE " + bmSim.simRef.getQualifiedColName() + " IN (" + placeholders(simKeys.size()) + ")";
		Map<KeyValue, long[]> best = new HashMap<>();   // simulation -> {bmid, scid} of the link kept
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bind(ps, new ArrayList<>(simKeys));
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					KeyValue simKey = new KeyValue(rset.getBigDecimal("simref"));
					long bmId = rset.getLong("bmid");
					long scId = rset.getLong("scid");
					long[] kept = best.get(simKey);
					if (kept != null && (kept[0] > bmId || (kept[0] == bmId && kept[1] >= scId))) {
						continue;
					}
					best.put(simKey, new long[]{bmId, scId});
					links.put(simKey, new BioModelLink(Long.toString(bmId), rset.getString("bmbranch"), rset.getString("bmname"),
							Long.toString(scId), rset.getString("scbranch"), rset.getString("scname")));
				}
			}
		}
	}

	private void readMathModelLinks(Connection con, Set<Long> simKeys, Map<KeyValue, SimulationDocumentLink> links) throws SQLException {
		MathModelSimulationLinkTable mmSim = MathModelSimulationLinkTable.table;
		MathModelTable mm = MathModelTable.table;
		String sql = "SELECT " + mmSim.simRef.getQualifiedColName() + " AS simref"
				+ ", " + mm.id.getQualifiedColName() + " AS mmid"
				+ ", " + mm.versionBranchID.getQualifiedColName() + " AS mmbranch"
				+ ", " + mm.name.getQualifiedColName() + " AS mmname"
				+ " FROM " + mmSim.getTableName()
				+ " JOIN " + mm.getTableName() + " ON " + mm.id.getQualifiedColName() + " = " + mmSim.mathModelRef.getQualifiedColName()
				+ " WHERE " + mmSim.simRef.getQualifiedColName() + " IN (" + placeholders(simKeys.size()) + ")";
		Map<KeyValue, Long> best = new HashMap<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bind(ps, new ArrayList<>(simKeys));
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					KeyValue simKey = new KeyValue(rset.getBigDecimal("simref"));
					long mmId = rset.getLong("mmid");
					Long kept = best.get(simKey);
					if (kept != null && kept >= mmId) {
						continue;
					}
					best.put(simKey, mmId);
					links.put(simKey, new MathModelLink(Long.toString(mmId), rset.getString("mmbranch"), rset.getString("mmname")));
				}
			}
		}
	}

	// ------------------------------------------------------------------ helpers

	/**
	 * A placeholder for a date, bound by {@link ReferencingDocumentsQuery#bindDate}: on Oracle cast to {@code DATE}, so
	 * the column is not converted and an index stays usable; on PostgreSQL the text cast to {@code timestamp}.
	 */
	private String dateParam() {
		return dbSyntax == DatabaseSyntax.ORACLE ? "CAST(? AS DATE)" : "CAST(? AS TIMESTAMP)";
	}

	/** A bind value that is a wall-clock date ({@link #dateParam}). */
	private record WallClock(LocalDateTime value) {
	}

	/**
	 * The finest time the column keeps: whole seconds in an Oracle {@code DATE}, microseconds in a PostgreSQL
	 * {@code timestamp}. A bound is rounded to it (from: up, to: down), which gives the same answer as comparing exactly.
	 */
	private ChronoUnit precision() {
		return dbSyntax == DatabaseSyntax.ORACLE ? ChronoUnit.SECONDS : ChronoUnit.MICROS;
	}

	static LocalDateTime ceil(LocalDateTime t, ChronoUnit unit) {
		LocalDateTime floor = t.truncatedTo(unit);
		return floor.equals(t) ? t : floor.plus(1, unit);
	}

	/** A database key as a number, so it binds as one (a numeric bind on a bigint column would defeat its index on PostgreSQL). */
	private static Long key(KeyValue key) {
		return Long.parseLong(key.toString());
	}

	private static String placeholders(int n) {
		return String.join(",", java.util.Collections.nCopies(n, "?"));
	}

	private void bind(PreparedStatement ps, List<Object> params) throws SQLException {
		for (int i = 0; i < params.size(); i++) {
			if (params.get(i) instanceof WallClock date) {
				ReferencingDocumentsQuery.bindDate(ps, i + 1, date.value(), dbSyntax);
			} else {
				ps.setObject(i + 1, params.get(i));
			}
		}
	}
}
