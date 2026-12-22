package org.vcell.client.versions;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Tag("Fast")
public class StaleBaseTest {

	private static StaleBase.Version version(long key, String name){
		// dates deliberately out of key order: Latest is by key
		return new StaleBase.Version(BigDecimal.valueOf(key), LocalDateTime.of(2026, 12, 1, 9, 0).minusMinutes(key), name);
	}

	private static final StaleBase.Version V10 = StaleBaseTest.version(10, "Figure 3");
	private static final StaleBase.Version V11 = StaleBaseTest.version(11, null);
	private static final StaleBase.Version V12 = StaleBaseTest.version(12, null);
	private static final StaleBase.Version V13 = StaleBaseTest.version(13, "Submitted");
	private static final StaleBase.Version V14 = StaleBaseTest.version(14, null);
	private static final List<StaleBase.Version> BRANCH = List.of(V12, V10, V14, V11, V13);

	@Test
	public void latestIsNotStale(){
		Assertions.assertTrue(StaleBase.find(V14, BRANCH).isEmpty());
		Assertions.assertTrue(StaleBase.find(V10, List.of()).isEmpty());
		// a base the list hasn't caught up with yet is the newest
		Assertions.assertTrue(StaleBase.find(StaleBaseTest.version(15, null), BRANCH).isEmpty());
	}

	@Test
	public void olderBaseIsStale(){
		StaleBase stale = StaleBase.find(V11, BRANCH).orElseThrow();
		Assertions.assertEquals(V14, stale.latest());
		Assertions.assertEquals(V10, stale.ancestor());
		Assertions.assertEquals(1, stale.namedAfterBase()); // V13
	}

	@Test
	public void ancestorIsTheNewestNamedAtOrBeforeTheBase(){
		Assertions.assertEquals(V10, StaleBase.find(V10, BRANCH).orElseThrow().ancestor());
		Assertions.assertEquals(V13, StaleBase.find(V13, BRANCH).orElseThrow().ancestor());
		StaleBase noAncestor = StaleBase.find(V11, List.of(V11, V12)).orElseThrow();
		Assertions.assertNull(noAncestor.ancestor());
		Assertions.assertTrue(noAncestor.setAsideWarning().startsWith("Everything saved after the version you started from ("));
	}

	@Test
	public void deletedBaseStillFindsItsAncestor(){
		StaleBase stale = StaleBase.find(V12, List.of(V10, V11, V13, V14)).orElseThrow();
		Assertions.assertEquals(V10, stale.ancestor());
	}

	@Test
	public void plans(){
		StaleBase unnamedLatest = StaleBase.find(V11, BRANCH).orElseThrow();
		Assertions.assertEquals(List.of(new StaleBase.Step(StaleBase.StepKind.SAVE_AS_NEW_MODEL, null)),
				unnamedLatest.plan(StaleBase.Option.NEW_MODEL, "ignored"));
		Assertions.assertEquals(List.of(new StaleBase.Step(StaleBase.StepKind.NAME_PREVIOUS_LATEST, "Before merge"),
						new StaleBase.Step(StaleBase.StepKind.SAVE_WORK, null)),
				unnamedLatest.plan(StaleBase.Option.NAME_PREVIOUS_LATEST, "Before merge"));
		Assertions.assertEquals(List.of(new StaleBase.Step(StaleBase.StepKind.SAVE_WORK, "Alternative"),
						new StaleBase.Step(StaleBase.StepKind.RESAVE_PREVIOUS_LATEST, null)),
				unnamedLatest.plan(StaleBase.Option.NAME_THIS_WORK, "Alternative"));
		Assertions.assertEquals(List.of(new StaleBase.Step(StaleBase.StepKind.SAVE_WORK, null)),
				unnamedLatest.plan(StaleBase.Option.SET_ASIDE, "ignored"));
		Assertions.assertTrue(unnamedLatest.needsName(StaleBase.Option.NAME_PREVIOUS_LATEST));
		Assertions.assertTrue(unnamedLatest.needsName(StaleBase.Option.NAME_THIS_WORK));
		Assertions.assertFalse(unnamedLatest.needsName(StaleBase.Option.SET_ASIDE));

		// a Latest that has a name keeps it: option 2 only saves
		StaleBase namedLatest = StaleBase.find(V11, List.of(V10, V11, V13)).orElseThrow();
		Assertions.assertEquals(List.of(new StaleBase.Step(StaleBase.StepKind.SAVE_WORK, null)),
				namedLatest.plan(StaleBase.Option.NAME_PREVIOUS_LATEST, "ignored"));
		Assertions.assertFalse(namedLatest.needsName(StaleBase.Option.NAME_PREVIOUS_LATEST));
	}

	@Test
	public void setAsideWarningCountsNamedVersions(){
		Assertions.assertEquals("Everything saved after \"Figure 3\" (1 Dec 2026, 08:50) is discarded from the Model,"
						+ " including the \"Current\" work. Until VCell cleans them up, those versions can still be opened"
						+ " from Version History. The 1 Official version among them is kept.",
				StaleBase.find(V11, BRANCH).orElseThrow().setAsideWarning());
		Assertions.assertTrue(StaleBase.find(V13, BRANCH).orElseThrow().setAsideWarning().endsWith("from Version History."));
		StaleBase twoNamed = StaleBase.find(V10, List.of(V10, V13, StaleBaseTest.version(16, "Later"), V14)).orElseThrow();
		Assertions.assertTrue(twoNamed.setAsideWarning().endsWith("The 2 Official versions among them are kept."));
	}

	@Test
	public void questionNamesBothVersionsWhereTheyHaveNames(){
		Assertions.assertEquals("You are attempting to save changes that are based on an older version (1 Dec 2026, 08:49)"
				+ " of \"My model\".\n\nAs a result, this \"Proposed\" work conflicts with existing \"Current\" work of"
				+ " \"My model\" (saved 1 Dec 2026, 08:46).\n\nYou must decide how to resolve the discrepancy."
				+ " How would you like to proceed?", StaleBase.find(V11, BRANCH).orElseThrow().question("My model"));
		StaleBase bothNamed = StaleBase.find(V10, List.of(V10, V11, V13)).orElseThrow();
		Assertions.assertTrue(bothNamed.question("My model").startsWith(
				"You are attempting to save changes that are based on an older version: \"Figure 3\" (1 Dec 2026, 08:50) of"), bothNamed.question("My model"));
		Assertions.assertTrue(bothNamed.question("My model").contains(
				"\"Current\" work of \"My model\" (\"Submitted\", saved 1 Dec 2026, 08:47)."), bothNamed.question("My model"));
	}
}
