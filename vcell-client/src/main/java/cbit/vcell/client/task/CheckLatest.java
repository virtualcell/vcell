package cbit.vcell.client.task;

import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.client.UserMessage;
import cbit.vcell.client.desktop.StaleBaseDialog;
import cbit.vcell.clientdb.DocumentManager;
import org.vcell.client.versions.StaleBase;
import org.vcell.client.versions.VersionKind;
import org.vcell.client.versions.VersionNames;
import org.vcell.util.DataAccessException;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.gui.DialogUtils;

import java.awt.Component;
import java.math.BigDecimal;
import java.util.Hashtable;
import java.util.List;
import java.util.Optional;

/**
 * Before a plain Save (and the save before Run): if the version the edits are based on is no longer the model's
 * Latest, asks how to save ({@link StaleBaseDialog}, docs/undo-redo-design.md §12.3). Reads the model's versions from
 * the server, not the cache, and reads them again just before acting: if Latest moved meanwhile, it asks again. If the
 * base itself was deleted, the server can't save on top of it, so all it offers is Save As.
 * It names and saves nothing itself: it leaves what to do after the save to {@link NameSavedVersion} and
 * {@link ResavePreviousLatest}, so a save cancelled or refused changes nothing.
 */
public class CheckLatest extends AsynchClientTask {
	/** The previous Latest's info, for {@link ResavePreviousLatest} to save its content again on top. */
	public static final String RESAVE_LATEST_KEY = "resavePreviousLatest";

	/** What this asks and tells the user; a test answers for them. */
	interface Prompts {
		/** @return how to save, or null for not at all */
		StaleBaseDialog.Answer askHowToSave(StaleBase staleBase, String modelName) throws Exception;

		/** @return whether to save as a new model, the base having been deleted */
		boolean askToSaveAsNew(String modelName);

		void tell(String message);
	}

	public CheckLatest(){
		super("Checking that this is the latest version", TASKTYPE_NONSWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		DocumentManager documentManager = (DocumentManager) hashTable.get(CommonTask.DOCUMENT_MANAGER.name);
		CheckLatest.check(documentWindowManager.getVCDocument(), documentManager, new Dialogs(documentWindowManager.getComponent()), hashTable);
	}

	static void check(VCDocument document, DocumentManager documentManager, Prompts prompts, Hashtable<String, Object> hashTable) throws Exception {
		if (!VersionNames.canName(document)) return;
		Version baseVersion = document.getVersion();
		if (null == baseVersion || null == baseVersion.getBranchID()) return;

		while (true) {
			Optional<StaleBase> stale = CheckLatest.findStaleBase(document, documentManager, prompts);
			if (stale.isEmpty()) return;
			StaleBaseDialog.Answer answer = prompts.askHowToSave(stale.get(), document.getName());
			if (null == answer) throw UserCancelException.CANCEL_GENERIC;
			if (StaleBase.Option.NEW_MODEL == answer.option()) throw UserCancelException.CHOOSE_SAVE_AS; // the dispatcher starts Save As

			// again, just before acting: another computer may have saved meanwhile
			List<VCDocumentInfo> branchNow = CheckLatest.readBranch(documentManager, document);
			VCDocumentInfo latestNow = CheckLatest.newestOf(branchNow);
			boolean latestMoved = null == latestNow || 0 != CheckLatest.key(latestNow.getVersion()).compareTo(stale.get().latest().key());
			if (latestMoved) {
				prompts.tell("The versions of this model changed while you were choosing. VCell will check them again.");
				continue;
			}
			for (StaleBase.Step step : stale.get().plan(answer.option(), answer.name())) CheckLatest.prepare(step, latestNow, hashTable);
			return;
		}
	}

	private static Optional<StaleBase> findStaleBase(VCDocument document, DocumentManager documentManager, Prompts prompts) throws DataAccessException {
		List<VCDocumentInfo> branch = CheckLatest.readBranch(documentManager, document);
		BigDecimal baseKey = CheckLatest.key(document.getVersion());
		for (VCDocumentInfo info : branch) {
			if (0 != CheckLatest.key(info.getVersion()).compareTo(baseKey)) continue;
			return StaleBase.find(CheckLatest.toVersion(info), branch.stream().map(CheckLatest::toVersion).toList());
		}
		throw prompts.askToSaveAsNew(document.getName()) ? UserCancelException.CHOOSE_SAVE_AS : UserCancelException.CANCEL_GENERIC;
	}

	// leaves the step for the tasks after the save
	private static void prepare(StaleBase.Step step, VCDocumentInfo latest, Hashtable<String, Object> hashTable){
		switch (step.kind()) {
			case SAVE_AS_NEW_MODEL -> throw new IllegalStateException("Save As is started before this");
			case SAVE_WORK -> {
				if (null == step.name()) hashTable.remove(NameSavedVersion.VERSION_NAME_KEY);
				else hashTable.put(NameSavedVersion.VERSION_NAME_KEY, step.name());
			}
			case NAME_PREVIOUS_LATEST -> hashTable.put(NameSavedVersion.SHELVED_LATEST_KEY, new NameSavedVersion.Shelved(latest, step.name()));
			case RESAVE_PREVIOUS_LATEST -> hashTable.put(CheckLatest.RESAVE_LATEST_KEY, latest);
		}
	}

	/** Forgets what to do after the save: it turned into a save as another model. */
	static void forgetLatest(Hashtable<String, Object> hashTable){
		hashTable.remove(CheckLatest.RESAVE_LATEST_KEY);
		hashTable.remove(NameSavedVersion.SHELVED_LATEST_KEY);
	}

	static List<VCDocumentInfo> readBranch(DocumentManager documentManager, VCDocument document) throws DataAccessException {
		return List.of(documentManager.getBranchVersionsFromServer(document.getDocumentType(), document.getVersion().getBranchID()));
	}

	/** The newest version by key, or null for none. */
	static VCDocumentInfo newestOf(List<VCDocumentInfo> branch){
		VCDocumentInfo newest = null;
		for (VCDocumentInfo info : branch) {
			if (null == newest || 0 < CheckLatest.key(info.getVersion()).compareTo(CheckLatest.key(newest.getVersion()))) newest = info;
		}
		return newest;
	}

	static BigDecimal key(Version version){
		return new BigDecimal(version.getVersionKey().toString());
	}

	private static StaleBase.Version toVersion(VCDocumentInfo info){
		Version version = info.getVersion();
		boolean kept = VersionKind.isOfficial(info) || !version.getFlag().compareEqual(VersionFlag.Current); // archived, published
		return new StaleBase.Version(CheckLatest.key(version), VersionNames.localTime(version.getDate()), info.getGivenName(), kept);
	}

	private record Dialogs(Component requester) implements Prompts {
		private static final String SAVE_AS = "Save As...";

		@Override
		public StaleBaseDialog.Answer askHowToSave(StaleBase staleBase, String modelName) throws Exception {
			return StaleBaseDialog.ask(this.requester, staleBase, modelName);
		}

		@Override
		public boolean askToSaveAsNew(String modelName){
			String choice = DialogUtils.showWarningDialog(this.requester, "Version Deleted",
					"The version of \"" + modelName + "\" that these changes are based on has been deleted, so they can't be saved on top of it."
							+ "\n\nYou can save them as a new model.",
					new String[] {SAVE_AS, UserMessage.OPTION_CANCEL}, SAVE_AS);
			return SAVE_AS.equals(choice);
		}

		@Override
		public void tell(String message){
			DialogUtils.showWarningDialog(this.requester, message);
		}
	}
}
