package org.vcell.client.undo;

import java.util.Locale;

/**
 * Which document a recovery version belongs to.
 * @param key          stable across saves of one document: its version branch once saved, else an id of its own
 * @param documentType "BioModel" or "MathModel"
 * @param documentName its name now
 * @param windowId     the window it is open in; a window that carries on a recovered document takes over the id of the
 *                     window that wrote it
 */
public record RecoveryDocument(String key, String documentType, String documentName, String windowId) {

	/**
	 * @param documentType   "BioModel" or "MathModel"
	 * @param documentName   the document's name
	 * @param versionBranch  its version branch id if it has been saved, else null
	 * @param windowId       its window's id, which also names it while it has never been saved
	 */
	public static RecoveryDocument of(String documentType, String documentName, String versionBranch, String windowId){
		String kind = documentType.toLowerCase(Locale.ROOT);
		String key = null != versionBranch ? kind + "-branch-" + versionBranch : kind + "-new-" + windowId;
		return new RecoveryDocument(key, documentType, documentName, windowId);
	}
}
