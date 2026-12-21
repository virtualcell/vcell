package cbit.vcell.client.task;

import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.client.desktop.StaleBaseDialog;
import cbit.vcell.clientdb.DocumentManager;
import org.vcell.client.versions.StaleBase;
import org.vcell.util.DataAccessException;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.document.VersionFlag;
import org.vcell.util.gui.DialogUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Optional;

/**
 * Before a plain Save (and the save before Run): if the version the edits are based on is no longer the model's
 * Latest, asks how to save ({@link StaleBaseDialog}, docs/undo-redo-design.md §12.3). Reads the model's versions from
 * the server, not the cache, and reads them again just before acting: if Latest moved meanwhile, it asks again.
 * Option 1 turns the save into a Save As; 2 names the previous Latest here; 3 has the save named
 * ({@link NameSavedVersion}) and the previous Latest saved again after it ({@link ResavePreviousLatest}); 4 just saves.
 */
public class CheckLatest extends AsynchClientTask {
	/** The previous Latest's info, for {@link ResavePreviousLatest} to save its content again on top. */
	public static final String RESAVE_LATEST_KEY = "resavePreviousLatest";

	public CheckLatest(){
		super("Checking that this is the latest version", TASKTYPE_NONSWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		VCDocument document = documentWindowManager.getVCDocument();
		boolean hasVersionNames = VCDocumentType.BIOMODEL_DOC == document.getDocumentType() || VCDocumentType.MATHMODEL_DOC == document.getDocumentType();
		if (!hasVersionNames) return;
		Version baseVersion = document.getVersion();
		if (null == baseVersion || null == baseVersion.getBranchID()) return;
		if (!baseVersion.getFlag().compareEqual(VersionFlag.Current)) return; // archived and published: saved as new
		DocumentManager documentManager = (DocumentManager) hashTable.get(CommonTask.DOCUMENT_MANAGER.name);

		while (true) {
			List<VCDocumentInfo> branch = CheckLatest.readBranch(documentManager, document);
			Optional<StaleBase> stale = StaleBase.find(CheckLatest.toVersion(baseVersion, branch), CheckLatest.toVersions(branch));
			if (stale.isEmpty()) return;
			StaleBaseDialog.Answer answer = StaleBaseDialog.ask(documentWindowManager.getComponent(), stale.get(), document.getName());
			if (null == answer) throw UserCancelException.CANCEL_GENERIC;

			// again, just before acting: another computer may have saved meanwhile
			List<VCDocumentInfo> branchNow = CheckLatest.readBranch(documentManager, document);
			Optional<StaleBase> staleNow = StaleBase.find(CheckLatest.toVersion(baseVersion, branchNow), CheckLatest.toVersions(branchNow));
			if (staleNow.isEmpty()) return; // the base is Latest after all: a plain save
			if (0 != staleNow.get().latest().key().compareTo(stale.get().latest().key())) {
				DialogUtils.showWarningDialog(documentWindowManager.getComponent(),
						"Another version of this model was saved while you were choosing. Choose again, with that version as Latest.");
				continue;
			}
			VCDocumentInfo latestInfo = CheckLatest.find(branchNow, staleNow.get().latest().key());
			for (StaleBase.Step step : staleNow.get().plan(answer.option(), answer.name())) {
				CheckLatest.act(step, latestInfo, documentManager, hashTable);
			}
			return;
		}
	}

	private static void act(StaleBase.Step step, VCDocumentInfo latestInfo, DocumentManager documentManager,
			Hashtable<String, Object> hashTable) throws Exception {
		switch (step.kind()) {
			case SAVE_AS_NEW_MODEL -> throw UserCancelException.CHOOSE_SAVE_AS; // the dispatcher starts Save As
			case NAME_PREVIOUS_LATEST -> {
				try {
					documentManager.nameVersion(latestInfo, step.name());
				} catch (DataAccessException | RuntimeException notNamed) {
					throw new DataAccessException("Nothing was saved: the previous Latest could not be named \"" + step.name()
							+ "\": " + notNamed.getMessage(), notNamed);
				}
			}
			case SAVE_WORK -> {
				if (null == step.name()) hashTable.remove(NameSavedVersion.VERSION_NAME_KEY);
				else hashTable.put(NameSavedVersion.VERSION_NAME_KEY, step.name());
			}
			case RESAVE_PREVIOUS_LATEST -> hashTable.put(CheckLatest.RESAVE_LATEST_KEY, latestInfo);
		}
	}

	private static List<VCDocumentInfo> readBranch(DocumentManager documentManager, VCDocument document) throws DataAccessException {
		return List.of(documentManager.getBranchVersionsFromServer(document.getDocumentType(), document.getVersion().getBranchID()));
	}

	private static VCDocumentInfo find(List<VCDocumentInfo> branch, BigDecimal key){
		for (VCDocumentInfo info : branch) {
			if (0 == CheckLatest.key(info.getVersion()).compareTo(key)) return info;
		}
		throw new IllegalStateException("version " + key + " is not in its branch");
	}

	static BigDecimal key(Version version){
		return new BigDecimal(version.getVersionKey().toString());
	}

	static LocalDateTime saved(Version version){
		return LocalDateTime.ofInstant(version.getDate().toInstant(), ZoneId.systemDefault());
	}

	// the base, with its name from the branch's infos when it is still there
	private static StaleBase.Version toVersion(Version base, List<VCDocumentInfo> branch){
		BigDecimal key = CheckLatest.key(base);
		String givenName = null;
		for (VCDocumentInfo info : branch) {
			if (0 == CheckLatest.key(info.getVersion()).compareTo(key)) givenName = info.getGivenName();
		}
		return new StaleBase.Version(key, CheckLatest.saved(base), givenName);
	}

	private static List<StaleBase.Version> toVersions(List<VCDocumentInfo> branch){
		List<StaleBase.Version> versions = new ArrayList<>();
		for (VCDocumentInfo info : branch) {
			versions.add(new StaleBase.Version(CheckLatest.key(info.getVersion()), CheckLatest.saved(info.getVersion()), info.getGivenName()));
		}
		return versions;
	}
}
