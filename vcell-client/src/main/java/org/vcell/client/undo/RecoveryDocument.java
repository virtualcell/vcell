package org.vcell.client.undo;

/**
 * Which document a recovery version belongs to.
 * @param key          stable across saves of one document: its version branch once saved, else an id of its own
 * @param documentType "BioModel" or "MathModel"
 * @param documentName its name now
 */
public record RecoveryDocument(String key, String documentType, String documentName) {

	/**
	 * @param documentType   "BioModel" or "MathModel"
	 * @param documentName   the document's name
	 * @param versionBranch  its version branch id if it has been saved, else null
	 * @param unsavedId      an id for it while it has never been saved, kept by its window
	 */
	public static RecoveryDocument of(String documentType, String documentName, String versionBranch, String unsavedId){
		String kind = documentType.toLowerCase(java.util.Locale.ROOT);
		String key = null != versionBranch ? kind + "-branch-" + versionBranch : kind + "-new-" + unsavedId;
		return new RecoveryDocument(key, documentType, documentName);
	}
}
