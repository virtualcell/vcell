package cbit.vcell.client.task;

import cbit.vcell.client.DocumentWindowManager;
import cbit.vcell.client.desktop.VersionNameDialog;
import org.vcell.client.versions.VersionNames;
import org.vcell.documentation.HelpIds;
import org.vcell.util.UserCancelException;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;

import java.awt.Component;
import java.time.LocalDateTime;
import java.util.Hashtable;

/**
 * Save New Version: asks for the new version's name before it is saved (pre-filled with the desktop's suggestion).
 * An empty name saves a record version; Cancel cancels the save. {@link NameSavedVersion} gives the name after it.
 */
public class AskVersionName extends AsynchClientTask {

	public AskVersionName(){
		super("Asking for the version's name", TASKTYPE_SWING_BLOCKING);
	}

	@Override
	public void run(Hashtable<String, Object> hashTable) throws Exception {
		DocumentWindowManager documentWindowManager = (DocumentWindowManager) hashTable.get(CommonTask.DOCUMENT_WINDOW_MANAGER.name);
		VCDocument document = documentWindowManager.getVCDocument();
		boolean hasVersionNames = VCDocumentType.BIOMODEL_DOC == document.getDocumentType() || VCDocumentType.MATHMODEL_DOC == document.getDocumentType();
		if (!hasVersionNames) return;
		Component requester = (Component) hashTable.get("currentDocumentWindow");
		VersionNameDialog.Answer answer = VersionNameDialog.ask(null == requester ? documentWindowManager.getComponent() : requester,
				AskVersionName.question(document.getName(), LocalDateTime.now()));
		if (VersionNameDialog.Choice.CANCEL == answer.choice()) throw UserCancelException.CANCEL_GENERIC;
		if (null == answer.name()) {
			hashTable.remove(NameSavedVersion.VERSION_NAME_KEY);
			return;
		}
		hashTable.put(NameSavedVersion.VERSION_NAME_KEY, answer.name());
	}

	static VersionNameDialog.Question question(String documentName, LocalDateTime now){
		return new VersionNameDialog.Question("Save New Version",
				"Saves your changes as a new version of \"" + documentName + "\", which becomes its latest version. "
						+ "A named version is kept until you delete it. Clear the name to save a record version instead: "
						+ "VCell may clean those up as they age.",
				"Version name:", VersionNames.forNewVersion(now), "Save", false, null, HelpIds.VERSION_HISTORY);
	}
}
