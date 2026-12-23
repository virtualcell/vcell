package cbit.vcell.client.task;

import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.clientdb.DocumentManager;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.Version;
import org.vcell.util.gui.DialogUtils;

import java.util.Hashtable;
import java.util.function.Consumer;

/**
 * Gives the names asked for before a save, once it has succeeded: the new version's ({@link #VERSION_NAME_KEY}; with
 * none it stays a Backup version) and the shelved Latest's ({@link #SHELVED_LATEST_KEY}). Saving and naming are two
 * calls (docs/api-v2-database-families-design.md §2.10), so a name the server refuses leaves the version unnamed: the
 * user is told, and can name it in Version History.
 */
public class NameSavedVersion extends AsynchClientTask {
	/** The name for the version the save makes; absent for a Backup version. */
	public static final String VERSION_NAME_KEY = "versionName";
	/** The {@link Shelved} Latest to name; absent unless the user chose to shelve it ({@link CheckLatest}). */
	public static final String SHELVED_LATEST_KEY = "shelvedLatest";

	/** The version that was Latest before the save, and the name it is to be kept under. */
	record Shelved(VCDocumentInfo latest, String name) {
	}

	public NameSavedVersion(){
		super("Naming the saved version", TASKTYPE_NONSWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		DocumentManager documentManager = (DocumentManager) hashTable.get(CommonTask.DOCUMENT_MANAGER.name);
		NameSavedVersion.giveNames(documentWindowManager.getVCDocument(), documentManager,
				message -> DialogUtils.showWarningDialog(documentWindowManager.getComponent(), message), hashTable);
	}

	static void giveNames(VCDocument baseDocument, DocumentManager documentManager, Consumer<String> warnUser, Hashtable<String, Object> hashTable){
		VCDocument savedDocument = (VCDocument) hashTable.get(SaveDocument.DOC_KEY);
		if (null == savedDocument || null == savedDocument.getVersion()) return;
		KeyValue savedKey = savedDocument.getVersion().getVersionKey();
		Version baseVersion = baseDocument.getVersion();
		// nothing new was saved (the server found no change): never rename the version the edits were based on
		if (null != baseVersion && savedKey.equals(baseVersion.getVersionKey())) return;

		if (hashTable.get(NameSavedVersion.SHELVED_LATEST_KEY) instanceof Shelved shelved) {
			try {
				documentManager.nameVersion(shelved.latest(), shelved.name());
			} catch (DataAccessException | RuntimeException notNamed) {
				warnUser.accept(NameSavedVersion.notNamedMessage("the version it replaced as Latest", shelved.name(), notNamed));
			}
		}
		if (!(hashTable.get(NameSavedVersion.VERSION_NAME_KEY) instanceof String versionName)) return;
		try {
			documentManager.nameVersion(NameSavedVersion.findInfo(documentManager, savedDocument), versionName);
		} catch (DataAccessException | RuntimeException notNamed) {
			warnUser.accept(NameSavedVersion.notNamedMessage("its new version", versionName, notNamed));
		}
	}

	/** The info of a saved BioModel or MathModel. */
	static VCDocumentInfo findInfo(DocumentManager documentManager, VCDocument saved) throws DataAccessException {
		KeyValue key = saved.getVersion().getVersionKey();
		VCDocumentInfo info = switch (saved.getDocumentType()) {
			case BIOMODEL_DOC -> documentManager.getBioModelInfo(key);
			case MATHMODEL_DOC -> documentManager.getMathModelInfo(key);
			default -> throw new IllegalArgumentException("versions of a " + saved.getDocumentType() + " have no names");
		};
		if (null == info) throw new DataAccessException("VCell can't find the version.");
		return info;
	}

	/**
	 * What to tell the user when a version could not be named after a save.
	 * @param whichVersion as it reads in "the model was saved, but ... could not be named"
	 */
	static String notNamedMessage(String whichVersion, String versionName, Exception notNamed){
		return "The model was saved, but " + whichVersion + " could not be named \"" + versionName + "\": " + notNamed.getMessage()
				+ "\n\nIt is a Backup version for now. To name it, open File > Version History, select it and choose \"Make this Version Official\".";
	}
}
