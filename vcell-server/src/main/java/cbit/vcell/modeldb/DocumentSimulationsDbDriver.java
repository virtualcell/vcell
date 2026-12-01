package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

/**
 * The simulations one document version links ({@code vc_biomodelsim}, {@code vc_mathmodelsim}), with their owners, for
 * the document-scoped run-status views of {@code /api/v2} (docs/api-v2-run-control-design.md §2.1, #5 and #6). A read of
 * link rows, not an access decision: the caller decides first, through {@code org.vcell.access.AccessPolicy}, whether
 * the document may be read at all. One statement per document, joining the link table to {@code vc_simulation} and
 * {@code vc_userinfo} for the owner, and to the parent row for each simulation's <b>data simulation</b>, by the rule of
 * {@link DataSimulationDbDriver} (the same SQL expression), so the views need no lookup per simulation; no stored text
 * (CLOB) is read or parsed. Every value is a bind parameter; the SQL is the same on Oracle and PostgreSQL.
 */
public final class DocumentSimulationsDbDriver {

	/**
	 * A simulation a document links, with the key that holds its runs and results (its data simulation, design §2.9) and
	 * its owner ({@code vc_simulation.ownerRef} and that user's name).
	 */
	public record LinkedSimulation(KeyValue simulationKey, KeyValue dataSimulationKey, User owner) {
	}

	private static final BioModelSimulationLinkTable bmsim = BioModelSimulationLinkTable.table;
	private static final MathModelSimulationLinkTable mmsim = MathModelSimulationLinkTable.table;
	private static final SimulationTable sim = SimulationTable.table;
	private static final UserTable usr = UserTable.table;
	private static final BioModelTable bm = BioModelTable.table;
	private static final MathModelTable mm = MathModelTable.table;

	static final String BIOMODEL_SIMULATIONS = linkedSimulations(bmsim.getTableName(), bmsim.simRef.getQualifiedColName(),
			bmsim.bioModelRef.getQualifiedColName());
	static final String MATHMODEL_SIMULATIONS = linkedSimulations(mmsim.getTableName(), mmsim.simRef.getQualifiedColName(),
			mmsim.mathModelRef.getQualifiedColName());
	private static final String BIOMODEL_EXISTS = "SELECT " + bm.id.getQualifiedColName() + " FROM " + bm.getTableName()
			+ " WHERE " + bm.id.getQualifiedColName() + " = ?";
	private static final String MATHMODEL_EXISTS = "SELECT " + mm.id.getQualifiedColName() + " FROM " + mm.getTableName()
			+ " WHERE " + mm.id.getQualifiedColName() + " = ?";

	private static String linkedSimulations(String linkTable, String simRef, String documentRef) {
		return "SELECT DISTINCT s." + sim.id.getUnqualifiedColName() + " AS simid"
				+ ", " + DataSimulationDbDriver.dataKeyColumn("s", "p") + " AS dataid"
				+ ", s." + sim.ownerRef.getUnqualifiedColName() + " AS ownerid"
				+ ", " + usr.userid.getQualifiedColName() + " AS ownername"
				+ " FROM " + linkTable
				+ " JOIN " + sim.getTableName() + " s ON s." + sim.id.getUnqualifiedColName() + " = " + simRef
				+ " JOIN " + usr.getTableName() + " ON " + usr.id.getQualifiedColName() + " = s." + sim.ownerRef.getUnqualifiedColName()
				+ DataSimulationDbDriver.parentJoin("s", "p")
				+ " WHERE " + documentRef + " = ?"
				+ " ORDER BY simid";
	}

	private DocumentSimulationsDbDriver() {
	}

	/** The simulations BioModel version {@code bioModelKey} links, ascending by key; empty if it links none or does not exist. */
	public static List<LinkedSimulation> simulationsOfBioModel(Connection con, KeyValue bioModelKey) throws SQLException {
		return read(con, BIOMODEL_SIMULATIONS, bioModelKey);
	}

	/** The simulations MathModel version {@code mathModelKey} links, ascending by key; empty if it links none or does not exist. */
	public static List<LinkedSimulation> simulationsOfMathModel(Connection con, KeyValue mathModelKey) throws SQLException {
		return read(con, MATHMODEL_SIMULATIONS, mathModelKey);
	}

	/** Whether BioModel version {@code bioModelKey} exists (a cached access decision can outlive the document). */
	public static boolean bioModelExists(Connection con, KeyValue bioModelKey) throws SQLException {
		return exists(con, BIOMODEL_EXISTS, bioModelKey);
	}

	/** Whether MathModel version {@code mathModelKey} exists. */
	public static boolean mathModelExists(Connection con, KeyValue mathModelKey) throws SQLException {
		return exists(con, MATHMODEL_EXISTS, mathModelKey);
	}

	private static List<LinkedSimulation> read(Connection con, String sql, KeyValue documentKey) throws SQLException {
		List<LinkedSimulation> simulations = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bindKey(ps, documentKey);
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					simulations.add(new LinkedSimulation(new KeyValue(rset.getBigDecimal("simid")),
							new KeyValue(rset.getBigDecimal("dataid")),
							new User(rset.getString("ownername"), new KeyValue(rset.getBigDecimal("ownerid")))));
				}
			}
		}
		return simulations;
	}

	private static boolean exists(Connection con, String sql, KeyValue key) throws SQLException {
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			bindKey(ps, key);
			try (ResultSet rset = ps.executeQuery()) {
				return rset.next();
			}
		}
	}

	/** Bound as a number: a numeric bind on a bigint column keeps the index usable on PostgreSQL. */
	private static void bindKey(PreparedStatement ps, KeyValue key) throws SQLException {
		ps.setLong(1, Long.parseLong(key.toString()));
	}
}
