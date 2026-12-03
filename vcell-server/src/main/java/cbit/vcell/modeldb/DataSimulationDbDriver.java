package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import cbit.vcell.messaging.db.SimRunRequestTable;
import cbit.vcell.messaging.db.SimulationJobTable;
import org.vcell.util.document.KeyValue;

/**
 * The simulation whose runs and results a simulation uses: its <b>data simulation</b> (docs/api-v2-run-control-design.md
 * §2.9). A simulation saved as mathematically equivalent to an earlier one has a {@code parentSimRef}; its runs are
 * stopped and read under the parent's key, where its job rows and data live, until it is run itself. The desktop does
 * this on the client ({@code SimulationInfo.getAuthoritativeVCSimulationIdentifier()}); {@code /api/v1} and {@code /api/v2}
 * do it here, the one rule every stop, status read, run-request read and result read of vcell-rest uses. Starts do not
 * resolve: running a child makes it independent (the desktop clears its version and saves it as an independent edition
 * first), so a start is always recorded on the simulation's own key.
 *
 * <p><b>Rule.</b> The data simulation of S is S's {@code parentSimRef} when all of these hold, otherwise S itself:
 * <ol>
 *   <li>{@code parentSimRef} is set and the parent row exists;</li>
 *   <li>the parent has <b>the same owner</b> as S ({@code ownerRef}). A cross-owner parent is not followed: results are
 *       stored under the owner, so another owner's parent has no runs S's owner may start or stop (the lead architect,
 *       2026-11-30; the same condition as {@code org.vcell.access.AccessPolicy}'s child rule);</li>
 *   <li><b>S was never started</b>: no {@code vc_simulationjob} row and no {@code vc_simrunrequest} row (of any kind
 *       or state) has S's key. A start of S is recorded on S's own key, so from that moment, its request (even one
 *       recorded moments ago and still pending), then its job rows, make S independent: it uses its own key for good.
 *       This also covers children that v1 (pyvcell) started before the server resolved children, whose runs are under
 *       their own keys.</li>
 * </ol>
 *
 * <p><b>One hop.</b> Parents do not chain: the save path ({@code SimulationDbDriver.insertVersionableInit} and
 * {@code updateVersionableInit}) points a new edition at the old one's {@code parentSimRef} when it has one, else at the old
 * one ("prior link is transitive"), so a parent is always a simulation with no parent of its own, and simulation rows are
 * never updated. A chain could only come from a row written some other way; it is resolved one hop, exactly as the desktop
 * and {@code AccessPolicy} do.
 *
 * <p>The rule is one SQL expression ({@link #dataKeyColumn}, with {@link #parentJoin}), used by the single-simulation
 * lookup here and by {@link DocumentSimulationsDbDriver}'s document query, so every caller gets the same answer. Primary-key
 * lookups and two bounded {@code EXISTS} probes on indexed columns ({@code sim_job_task_unique (simRef, jobIndex,
 * taskID)} and {@code simrunreq_simref}); bind parameters; no stored text (CLOB) read; the same SQL on Oracle and
 * PostgreSQL.
 */
public final class DataSimulationDbDriver {

	private static final SimulationTable sim = SimulationTable.table;
	private static final SimulationJobTable job = SimulationJobTable.table;
	private static final SimRunRequestTable req = SimRunRequestTable.table;

	/**
	 * {@code LEFT JOIN} of the parent row {@code parentAlias} to the simulation {@code childAlias}, by primary key, when it
	 * has the same owner (rules 1 and 2).
	 */
	static String parentJoin(String childAlias, String parentAlias) {
		return " LEFT JOIN " + sim.getTableName() + " " + parentAlias
				+ " ON " + parentAlias + "." + sim.id.getUnqualifiedColName() + " = " + childAlias + "." + sim.versionParentSimRef.getUnqualifiedColName()
				+ " AND " + parentAlias + "." + sim.ownerRef.getUnqualifiedColName() + " = " + childAlias + "." + sim.ownerRef.getUnqualifiedColName();
	}

	/**
	 * The data simulation's key, as a select-list expression over {@link #parentJoin}: the parent's key when the join found
	 * one and the child's own key holds no job row and no run request (rule 3), else the child's key.
	 */
	static String dataKeyColumn(String childAlias, String parentAlias) {
		String childId = childAlias + "." + sim.id.getUnqualifiedColName();
		return "CASE WHEN " + parentAlias + "." + sim.id.getUnqualifiedColName() + " IS NOT NULL"
				+ " AND NOT EXISTS (SELECT 1 FROM " + job.getTableName() + " dj WHERE dj." + job.simRef.getUnqualifiedColName() + " = " + childId + ")"
				+ " AND NOT EXISTS (SELECT 1 FROM " + req.getTableName() + " dr WHERE dr." + req.simRef.getUnqualifiedColName() + " = " + childId + ")"
				+ " THEN " + parentAlias + "." + sim.id.getUnqualifiedColName() + " ELSE " + childId + " END";
	}

	/** The data simulation of one simulation; no row when the simulation does not exist. */
	static final String DATA_SIMULATION =
			"SELECT " + dataKeyColumn("c", "p") + " AS dataid"
					+ " FROM " + sim.getTableName() + " c" + parentJoin("c", "p")
					+ " WHERE c." + sim.id.getUnqualifiedColName() + " = ?";

	private DataSimulationDbDriver() {
	}

	/**
	 * The key that holds {@code simulationKey}'s runs and results: its same-owner parent when it was never started, else
	 * itself (also when the simulation does not exist, which the caller has decided before).
	 */
	public static KeyValue dataSimulationKey(Connection con, KeyValue simulationKey) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(DATA_SIMULATION)) {
			// bound as a number: a numeric bind on a bigint column keeps the index usable on PostgreSQL
			ps.setLong(1, Long.parseLong(simulationKey.toString()));
			try (ResultSet rset = ps.executeQuery()) {
				if (rset.next()) {
					return new KeyValue(rset.getBigDecimal(1));
				}
			}
		}
		return simulationKey;
	}
}
