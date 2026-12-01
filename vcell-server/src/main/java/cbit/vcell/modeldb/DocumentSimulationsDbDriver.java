package cbit.vcell.modeldb;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import org.vcell.util.document.KeyValue;

/**
 * The simulations one document version links ({@code vc_biomodelsim}, {@code vc_mathmodelsim}), for the document-scoped
 * run-status views of {@code /api/v2} (docs/api-v2-run-control-design.md §2.1, #5 and #6). A read of link rows, not an
 * access decision: the caller decides first, through {@code org.vcell.access.AccessPolicy}, whether the document may be
 * read at all. The same lookup by document key that {@link BioModelTable#attachChildKeys} makes for the desktop's model
 * listing. Every value is a bind parameter.
 */
public final class DocumentSimulationsDbDriver {

	private static final BioModelSimulationLinkTable bmsim = BioModelSimulationLinkTable.table;
	private static final MathModelSimulationLinkTable mmsim = MathModelSimulationLinkTable.table;

	private static final String BIOMODEL_SIMULATIONS = "SELECT DISTINCT " + bmsim.simRef.getQualifiedColName() + " AS simref"
			+ " FROM " + bmsim.getTableName()
			+ " WHERE " + bmsim.bioModelRef.getQualifiedColName() + " = ?"
			+ " ORDER BY simref";

	private static final String MATHMODEL_SIMULATIONS = "SELECT DISTINCT " + mmsim.simRef.getQualifiedColName() + " AS simref"
			+ " FROM " + mmsim.getTableName()
			+ " WHERE " + mmsim.mathModelRef.getQualifiedColName() + " = ?"
			+ " ORDER BY simref";

	private DocumentSimulationsDbDriver() {
	}

	/** The keys of the simulations BioModel version {@code bioModelKey} links, ascending; empty if it links none or does not exist. */
	public static List<KeyValue> simulationsOfBioModel(Connection con, KeyValue bioModelKey) throws SQLException {
		return read(con, BIOMODEL_SIMULATIONS, bioModelKey);
	}

	/** The keys of the simulations MathModel version {@code mathModelKey} links, ascending; empty if it links none or does not exist. */
	public static List<KeyValue> simulationsOfMathModel(Connection con, KeyValue mathModelKey) throws SQLException {
		return read(con, MATHMODEL_SIMULATIONS, mathModelKey);
	}

	private static List<KeyValue> read(Connection con, String sql, KeyValue documentKey) throws SQLException {
		List<KeyValue> keys = new ArrayList<>();
		try (PreparedStatement ps = con.prepareStatement(sql)) {
			// bound as a number: a numeric bind on a bigint column keeps the index usable on PostgreSQL
			ps.setLong(1, Long.parseLong(documentKey.toString()));
			try (ResultSet rset = ps.executeQuery()) {
				while (rset.next()) {
					keys.add(new KeyValue(rset.getBigDecimal("simref")));
				}
			}
		}
		return keys;
	}
}
