package cbit.vcell.modeldb;

import cbit.vcell.model.ReactionDescription;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The reaction search's row reader ({@link ReactStepTable#getUserReactionList(ResultSet, int)}): a saved model's
 * reaction that a dictionary entry cannot hold (a reactant of stoichiometry 0) is left out of the results, and the
 * search still answers with the others (a single such reaction made "ATP" answer 500 on dev, 2026-12-19).
 */
@Tag("Fast")
public class UserReactionListReaderTest {

	/** One participant row: reaction id, BioModel id, reaction name, participant, role, stoichiometry. */
	private static Map<String, Object> row(long rx, long bm, String rxName, String species, String role, int stoich) {
		return Map.of(
				ReactStepTable.table.id.toString(), BigDecimal.valueOf(rx),
				"bmid", BigDecimal.valueOf(bm),
				ReactStepTable.table.reactType.toString(), "simple",
				ReactStepTable.table.name.toString(), rxName,
				ReactStepTable.table.structRef.toString(), BigDecimal.valueOf(9),
				"scname", species,
				ReactPartTable.table.role.toString(), role,
				ReactPartTable.table.stoich.toString(), stoich);
	}

	private static ResultSet rows(List<Map<String, Object>> rows) {
		int[] at = {-1};
		return (ResultSet) Proxy.newProxyInstance(ResultSet.class.getClassLoader(), new Class<?>[]{ResultSet.class},
				(proxy, method, args) -> switch (method.getName()) {
					case "next" -> ++at[0] < rows.size();
					case "getBigDecimal", "getString" -> rows.get(at[0]).get((String) args[0]);
					case "getInt" -> rows.get(at[0]).get((String) args[0]);
					case "close" -> null;
					default -> throw new UnsupportedOperationException(method.getName());
				});
	}

	private static String[] names(ReactStepTable.UserReactionList list) {
		return Arrays.stream(list.reactions()).map(ReactionDescription::getReactionName).toArray(String[]::new);
	}

	@Test
	public void aReactionTheDictionaryCannotHoldIsLeftOutNotFatal() throws Exception {
		ReactStepTable.UserReactionList list = ReactStepTable.table.getUserReactionList(rows(List.of(
				row(1, 100, "hydrolysis", "ATP", "reactant", 1),
				row(1, 100, "hydrolysis", "ADP", "product", 1),
				row(2, 100, "zero", "ATP", "reactant", 0),     // stoichiometry 0: cannot be a dictionary entry
				row(2, 100, "zero", "AMP", "product", 1),      // the same reaction's later rows are skipped too
				row(3, 200, "kinase", "ATP", "reactant", 2),
				row(3, 200, "kinase", "P", "product", 1))), 50);
		assertArrayEquals(new String[]{"hydrolysis", "kinase"}, names(list));
		assertFalse(list.truncated());
		assertEquals("ATP", list.reactions()[1].getReactionElement(0).getPreferredName(), "the next reaction is read whole");
		assertEquals("P", list.reactions()[1].getReactionElement(1).getPreferredName());
	}

	@Test
	public void onlyUnholdableReactionsIsNoResult() throws Exception {
		ReactStepTable.UserReactionList list = ReactStepTable.table.getUserReactionList(rows(List.of(
				row(2, 100, "zero", "ATP", "reactant", 0))), 50);
		assertEquals(null, list.reactions(), "none is null, as before");
	}

	@Test
	public void theBoundStillTruncates() throws Exception {
		ReactStepTable.UserReactionList list = ReactStepTable.table.getUserReactionList(rows(List.of(
				row(1, 100, "a", "ATP", "reactant", 1),
				row(2, 100, "b", "ATP", "reactant", 1))), 1);
		assertArrayEquals(new String[]{"a"}, names(list));
		assertTrue(list.truncated());
	}
}
