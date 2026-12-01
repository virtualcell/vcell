package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import org.vcell.util.document.KeyValue;

/**
 * The simulation whose runs and results a simulation uses: its <b>data simulation</b> (docs/api-v2-run-control-design.md
 * §2.9). A simulation saved as mathematically equivalent to an earlier one has a {@code parentSimRef}; its runs are
 * started, stopped and read under the parent's key, where its job rows and data live. The desktop does this on the client
 * ({@code SimulationInfo.getAuthoritativeVCSimulationIdentifier()}); {@code /api/v1} and {@code /api/v2} do it here, the one
 * resolver every run-control effect and status read of vcell-rest uses.
 *
 * <p><b>Rule.</b> The data simulation of S is S's {@code parentSimRef} when that is set, the parent row exists, and the
 * parent has <b>the same owner</b> as S ({@code ownerRef}); otherwise S itself. A cross-owner parent is not followed: results
 * are stored under the owner, so another owner's parent has no runs S's owner may start or stop (the lead architect,
 * 2026-11-30; the same condition as {@code org.vcell.access.AccessPolicy}'s child rule).
 *
 * <p><b>One hop.</b> Parents do not chain: the save path ({@code SimulationDbDriver.insertVersionableInit} and
 * {@code updateVersionableInit}) points a new edition at the old one's {@code parentSimRef} when it has one, else at the old
 * one ("prior link is transitive"), so a parent is always a simulation with no parent of its own, and simulation rows are
 * never updated. A chain could only come from a row written some other way; it is resolved one hop, exactly as the desktop
 * and {@code AccessPolicy} do.
 *
 * <p>One statement, two primary-key lookups, a bind parameter, no stored text (CLOB) read; the same SQL on Oracle and
 * PostgreSQL.
 */
public final class DataSimulationDbDriver {

	private static final SimulationTable sim = SimulationTable.table;

	/** The parent's key when it exists and has the child's owner; no row otherwise. */
	static final String SAME_OWNER_PARENT =
			"SELECT p." + sim.id.getUnqualifiedColName()
					+ " FROM " + sim.getTableName() + " c"
					+ " JOIN " + sim.getTableName() + " p ON p." + sim.id.getUnqualifiedColName()
					+ " = c." + sim.versionParentSimRef.getUnqualifiedColName()
					+ " AND p." + sim.ownerRef.getUnqualifiedColName() + " = c." + sim.ownerRef.getUnqualifiedColName()
					+ " WHERE c." + sim.id.getUnqualifiedColName() + " = ?";

	private DataSimulationDbDriver() {
	}

	/**
	 * The key that holds {@code simulationKey}'s runs and results: its same-owner parent, else itself (also when the
	 * simulation does not exist, which the caller has decided before).
	 */
	public static KeyValue dataSimulationKey(Connection con, KeyValue simulationKey) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(SAME_OWNER_PARENT)) {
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
