package cbit.vcell.client.task;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.desktop.StaleBaseDialog;
import cbit.vcell.client.task.CheckBeforeDelete.LostFlag;
import cbit.vcell.clientdb.DocumentManager;
import cbit.vcell.solver.Simulation;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.client.versions.StaleBase;
import org.vcell.util.DataAccessException;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.GroupAccessNone;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VCellSoftwareVersion;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;

/** What the tasks around a save ask, name and leave for each other, with a document manager and answers of the test's own. */
@Tag("Fast")
public class SaveVersionTasksTest {
	private static final User ME = new User("me", new KeyValue("1"));

	private final List<BioModelInfo> branch = new ArrayList<>();
	private final List<String> named = new ArrayList<>();
	private final List<String> told = new ArrayList<>();
	private final Hashtable<String, Object> hashTable = new Hashtable<>();
	private String refusedName = null;

	private static Version version(int key, VersionFlag flag){
		return new Version(new KeyValue(String.valueOf(key)), "model", ME, new GroupAccessNone(), null, BigDecimal.ONE,
				new Date(1_700_000_000_000L), flag, null);
	}

	private BioModelInfo save(int key, VersionFlag flag, String givenName){
		BioModelInfo info = new BioModelInfo(SaveVersionTasksTest.version(key, flag), (String) null, VCellSoftwareVersion.fromString("Rel_Version_8.4.2_build_01"));
		info.setGivenName(givenName);
		this.branch.add(info);
		return info;
	}

	private DocumentManager documentManager(){
		InvocationHandler handler = (proxy, method, arguments) -> switch (method.getName()) {
			case "getBranchVersionsFromServer" -> this.branch.toArray(new VCDocumentInfo[0]);
			case "getBioModelInfo" -> this.branch.stream().filter(info -> info.getVersion().getVersionKey().equals(arguments[0])).findFirst().orElse(null);
			case "nameVersion" -> {
				if (arguments[1].equals(this.refusedName)) throw new DataAccessException("refused");
				this.named.add(((VCDocumentInfo) arguments[0]).getVersion().getVersionKey() + "=" + arguments[1]);
				yield arguments[0];
			}
			default -> throw new UnsupportedOperationException(method.getName());
		};
		return (DocumentManager) Proxy.newProxyInstance(this.getClass().getClassLoader(), new Class<?>[] {DocumentManager.class}, handler);
	}

	private static BioModel basedOn(int key, VersionFlag flag) throws Exception {
		BioModel bioModel = new BioModel(SaveVersionTasksTest.version(key, flag));
		return bioModel;
	}

	// answers in order; asking more often than that fails the test
	private void check(BioModel document, boolean saveAsNew, StaleBaseDialog.Answer... answers) throws Exception {
		Deque<StaleBaseDialog.Answer> left = new ArrayDeque<>(List.of(answers));
		CheckLatest.check(document, this.documentManager(), new CheckLatest.Prompts() {
			@Override
			public StaleBaseDialog.Answer askHowToSave(StaleBase staleBase, String modelName){
				if (left.size() > 1) SaveVersionTasksTest.this.save(90, VersionFlag.Current, null); // saved elsewhere meanwhile
				return left.removeFirst();
			}

			@Override
			public boolean askToSaveAsNew(String modelName){
				return saveAsNew;
			}

			@Override
			public void tell(String message){
				SaveVersionTasksTest.this.told.add(message);
			}
		}, this.hashTable);
		Assertions.assertTrue(left.isEmpty(), "not asked");
	}

	private void giveNames(int baseKey, int savedKey) throws Exception {
		this.hashTable.put(SaveDocument.DOC_KEY, SaveVersionTasksTest.basedOn(savedKey, VersionFlag.Current));
		NameSavedVersion.giveNames(SaveVersionTasksTest.basedOn(baseKey, VersionFlag.Current), this.documentManager(), this.told::add, this.hashTable);
	}

	@Test
	public void aBaseThatIsLatestIsNotAskedAbout() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.save(9, VersionFlag.Current, "Older");
		this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Current), false);
		Assertions.assertTrue(this.hashTable.isEmpty());
	}

	@Test
	public void anArchivedBaseIsAskedAboutToo() throws Exception {
		this.save(10, VersionFlag.Archived, null);
		this.save(11, VersionFlag.Current, null);
		this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Archived), false, new StaleBaseDialog.Answer(StaleBase.Option.SET_ASIDE, null));
		Assertions.assertTrue(this.hashTable.isEmpty(), "nothing to do after the save");
	}

	@Test
	public void theShelvedLatestIsNamedOnlyOnceTheSaveIsDone() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.save(11, VersionFlag.Current, null);
		this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Current), false,
				new StaleBaseDialog.Answer(StaleBase.Option.NAME_PREVIOUS_LATEST, "Shelved"));
		Assertions.assertTrue(this.named.isEmpty(), "not before the save");

		this.save(12, VersionFlag.Current, null);
		this.giveNames(10, 12);
		Assertions.assertEquals(List.of("11=Shelved"), this.named, "the work itself is a Backup version");
	}

	@Test
	public void anArchivedLatestIsKeptWithoutAName() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.save(11, VersionFlag.Archived, null);
		this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Current), false,
				new StaleBaseDialog.Answer(StaleBase.Option.NAME_PREVIOUS_LATEST, null));
		Assertions.assertTrue(this.hashTable.isEmpty());
	}

	@Test
	public void aLatestThatMovedWhileChoosingIsAskedAboutAgain() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.save(11, VersionFlag.Current, null);
		this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Current), false,
				new StaleBaseDialog.Answer(StaleBase.Option.NAME_THIS_WORK, "First answer"),
				new StaleBaseDialog.Answer(StaleBase.Option.NAME_THIS_WORK, "Second answer"));
		Assertions.assertEquals(1, this.told.size());
		Assertions.assertEquals("Second answer", this.hashTable.get(NameSavedVersion.VERSION_NAME_KEY));
		VCDocumentInfo latest = (VCDocumentInfo) this.hashTable.get(CheckLatest.RESAVE_LATEST_KEY);
		Assertions.assertEquals("90", latest.getVersion().getVersionKey().toString());
	}

	@Test
	public void aNewModelAndADeletedBaseGoToSaveAs() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.save(11, VersionFlag.Current, null);
		StaleBaseDialog.Answer newModel = new StaleBaseDialog.Answer(StaleBase.Option.NEW_MODEL, null);
		Assertions.assertSame(UserCancelException.CHOOSE_SAVE_AS, Assertions.assertThrows(UserCancelException.class,
				() -> this.check(SaveVersionTasksTest.basedOn(10, VersionFlag.Current), false, newModel)));
		for (int deletedKey : new int[] {5, 20}) { // older and newer than what is left
			BioModel deleted = SaveVersionTasksTest.basedOn(deletedKey, VersionFlag.Current);
			Assertions.assertSame(UserCancelException.CHOOSE_SAVE_AS,
					Assertions.assertThrows(UserCancelException.class, () -> this.check(deleted, true)));
			Assertions.assertSame(UserCancelException.CANCEL_GENERIC,
					Assertions.assertThrows(UserCancelException.class, () -> this.check(deleted, false)));
		}
	}

	@Test
	public void namesNothingWhenNothingNewWasSaved() throws Exception {
		this.save(10, VersionFlag.Current, null);
		this.hashTable.put(NameSavedVersion.VERSION_NAME_KEY, "Figure 3");
		this.giveNames(10, 10);
		Assertions.assertTrue(this.named.isEmpty());
		Assertions.assertTrue(this.told.isEmpty());
	}

	@Test
	public void aRefusedNameIsReportedAndTheOtherStillGiven() throws Exception {
		BioModelInfo latest = this.save(11, VersionFlag.Current, null);
		this.save(12, VersionFlag.Current, null);
		this.hashTable.put(NameSavedVersion.SHELVED_LATEST_KEY, new NameSavedVersion.Shelved(latest, "Shelved"));
		this.hashTable.put(NameSavedVersion.VERSION_NAME_KEY, "Figure 3");
		this.refusedName = "Shelved";
		this.giveNames(10, 12);
		Assertions.assertEquals(List.of("12=Figure 3"), this.named);
		Assertions.assertEquals(1, this.told.size());
		Assertions.assertTrue(this.told.get(0).startsWith("The model was saved, but the version it replaced as Latest could not be named \"Shelved\": refused"), this.told.get(0));
	}

	@Test
	public void aSavedVersionThatIsNotListedIsReported() throws Exception {
		this.hashTable.put(NameSavedVersion.VERSION_NAME_KEY, "Figure 3");
		this.giveNames(10, 12);
		Assertions.assertEquals(1, this.told.size(), "never silently unnamed");
	}

	@Test
	public void theOldLatestIsNotSavedOverNewerWork() throws Exception {
		this.save(12, VersionFlag.Current, "This work");
		BioModel savedWork = SaveVersionTasksTest.basedOn(12, VersionFlag.Current);
		Assertions.assertDoesNotThrow(() -> ResavePreviousLatest.checkNothingSavedSince(this.documentManager(), savedWork));
		this.save(13, VersionFlag.Current, null);
		Assertions.assertThrows(DataAccessException.class, () -> ResavePreviousLatest.checkNothingSavedSince(this.documentManager(), savedWork));
	}

	@Test
	public void simulationsThatOnlyChangedPrecisionKeepTheirResults(){
		HashMap<Simulation, LostFlag> lost = new HashMap<>();
		Assertions.assertEquals(0, CheckBeforeDelete.countLost(lost));
		lost.put(null, LostFlag.LOW_PRECISION);
		Assertions.assertEquals(0, CheckBeforeDelete.countLost(lost));
		lost.put(null, LostFlag.DIFF_AND_LOW_PRECISION);
		Assertions.assertEquals(1, CheckBeforeDelete.countLost(lost));
	}
}
