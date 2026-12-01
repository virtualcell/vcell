package cbit.vcell.messaging.db;

import cbit.sql.Field;
import cbit.sql.Field.SQLDataType;
import cbit.sql.Table;
import cbit.vcell.modeldb.SimulationTable;
import cbit.vcell.modeldb.UserTable;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCellServerID;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;

/**
 * Table definition for {@code vc_simrunrequest}: start and stop requests that a writer (vcell-rest) records
 * and the sched of site {@code serverID} carries out (docs/sched-run-request-proposal.md §3.1).
 *
 * <p>An operational table. It lives in the database shared by dev and prod, so it follows the
 * "Shared database" rule of docs/database-design-patterns.md: every foreign key cascades, so a delete made by
 * prod is never refused because of a request row, and every foreign key is indexed ({@link #getCreateIndexSQL}),
 * so a cascading delete in a parent table never scans or locks this table.
 */
public class SimRunRequestTable extends Table {
	private static final String TABLE_NAME = "vc_simrunrequest";
	public static final String REF_TYPE = "REFERENCES " + TABLE_NAME + "(" + Table.id_ColumnName + ")";

	public final Field simRef       = new Field("simRef",       SQLDataType.integer,       "NOT NULL " + SimulationTable.REF_TYPE + " ON DELETE CASCADE");
	public final Field serverID     = new Field("serverID",     SQLDataType.varchar2_20,   "NOT NULL");
	public final Field kind         = new Field("kind",         SQLDataType.varchar2_10,   "NOT NULL");
	public final Field ownerRef     = new Field("ownerRef",     SQLDataType.integer,       "NOT NULL " + UserTable.REF_TYPE + " ON DELETE CASCADE");
	public final Field requesterRef = new Field("requesterRef", SQLDataType.integer,       "NOT NULL " + UserTable.REF_TYPE + " ON DELETE CASCADE");
	public final Field baseTaskID   = new Field("baseTaskID",   SQLDataType.integer,       "");
	public final Field runID        = new Field("runID",        SQLDataType.integer,       "");
	public final Field state        = new Field("state",        SQLDataType.varchar2_10,   "NOT NULL");
	public final Field problem      = new Field("problem",      SQLDataType.varchar2_64,   "");
	public final Field detail       = new Field("detail",       SQLDataType.varchar2_1024, "");
	public final Field createDate   = new Field("createDate",   SQLDataType.date,          "NOT NULL");
	public final Field processDate  = new Field("processDate",  SQLDataType.date,          "");

	/** Maximum length of {@link #problem}, in bytes of UTF-8 (Oracle's default VARCHAR2 length semantics is bytes). */
	public static final int PROBLEM_MAX_BYTES = 64;
	/** Maximum length of {@link #detail}, in bytes of UTF-8 (Oracle's default VARCHAR2 length semantics is bytes). */
	public static final int DETAIL_MAX_BYTES = 1024;

	private final Field[] fields = {
			simRef, serverID, kind, ownerRef, requesterRef, baseTaskID, runID,
			state, problem, detail, createDate, processDate
	};

	public static final SimRunRequestTable table = new SimRunRequestTable();

	private SimRunRequestTable() {
		super(TABLE_NAME);
		addFields(fields);
	}

	/**
	 * The indexes this table needs, as {@code CREATE INDEX} statements valid on Oracle and PostgreSQL:
	 * sched's poll ({@code serverID, state, id}) and one per foreign key.
	 */
	public List<String> getCreateIndexSQL() {
		return List.of(
				"CREATE INDEX simrunreq_poll ON " + TABLE_NAME + "(" + serverID.getUnqualifiedColName() + "," + state.getUnqualifiedColName() + "," + id.getUnqualifiedColName() + ")",
				"CREATE INDEX simrunreq_simref ON " + TABLE_NAME + "(" + simRef.getUnqualifiedColName() + ")",
				"CREATE INDEX simrunreq_ownerref ON " + TABLE_NAME + "(" + ownerRef.getUnqualifiedColName() + ")",
				"CREATE INDEX simrunreq_requesterref ON " + TABLE_NAME + "(" + requesterRef.getUnqualifiedColName() + ")");
	}

	public SimRunRequest getSimRunRequest(ResultSet rset) throws SQLException {
		return new SimRunRequest(
				new KeyValue(rset.getBigDecimal(id.toString())),
				new KeyValue(rset.getBigDecimal(simRef.toString())),
				VCellServerID.getServerID(rset.getString(serverID.toString())),
				SimRunRequest.Kind.fromDatabase(rset.getString(kind.toString())),
				new KeyValue(rset.getBigDecimal(ownerRef.toString())),
				new KeyValue(rset.getBigDecimal(requesterRef.toString())),
				getNullableInt(rset, baseTaskID),
				getNullableInt(rset, runID),
				SimRunRequest.State.fromDatabase(rset.getString(state.toString())),
				rset.getString(problem.toString()),
				rset.getString(detail.toString()),
				toInstant(rset.getTimestamp(createDate.toString())),
				toInstant(rset.getTimestamp(processDate.toString())));
	}

	private static Integer getNullableInt(ResultSet rset, Field field) throws SQLException {
		BigDecimal value = rset.getBigDecimal(field.toString());
		return value == null ? null : value.intValueExact();
	}

	private static java.time.Instant toInstant(Timestamp ts) {
		return ts == null ? null : ts.toInstant();
	}
}
