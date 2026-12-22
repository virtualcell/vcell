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

/**
 * Names the version a save just made, with the name asked for before the save ({@link #VERSION_NAME_KEY}); with no
 * name there it leaves a Backup version. Saving and naming are two calls (docs/api-v2-database-families-design.md
 * §2.10), so a name the server refuses leaves the version saved, unnamed: the user is told, and can name it in
 * Version History.
 */
public class NameSavedVersion extends AsynchClientTask {
	/** The name for the version the save makes; absent for a Backup version. */
	public static final String VERSION_NAME_KEY = "versionName";

	public NameSavedVersion(){
		super("Naming the saved version", TASKTYPE_NONSWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		String versionName = (String) hashTable.get(NameSavedVersion.VERSION_NAME_KEY);
		if (null == versionName) return;
		VCDocument savedDocument = (VCDocument) hashTable.get(SaveDocument.DOC_KEY);
		if (null == savedDocument || null == savedDocument.getVersion()) return;
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		KeyValue savedKey = savedDocument.getVersion().getVersionKey();
		Version baseVersion = documentWindowManager.getVCDocument().getVersion();
		// nothing new was saved (the server found no change): never rename the version the edits were based on
		if (null != baseVersion && savedKey.equals(baseVersion.getVersionKey())) return;

		DocumentManager documentManager = (DocumentManager) hashTable.get(CommonTask.DOCUMENT_MANAGER.name);
		try {
			VCDocumentInfo savedInfo = switch (savedDocument.getDocumentType()) {
				case BIOMODEL_DOC -> documentManager.getBioModelInfo(savedKey);
				case MATHMODEL_DOC -> documentManager.getMathModelInfo(savedKey);
				default -> null; // geometries have no version names
			};
			if (null == savedInfo) return;
			documentManager.nameVersion(savedInfo, versionName);
		} catch (DataAccessException | RuntimeException notNamed) {
			DialogUtils.showWarningDialog(documentWindowManager.getComponent(), NameSavedVersion.notNamedMessage(versionName, notNamed));
		}
	}

	/** What to tell the user when a saved version could not be named. */
	public static String notNamedMessage(String versionName, Exception notNamed){
		return "The model was saved, but its new version could not be named \"" + versionName + "\": " + notNamed.getMessage()
				+ "\n\nIt is a Backup version for now. To name it, open File > Version History, select it and choose \"Make this Version Official\".";
	}
}
