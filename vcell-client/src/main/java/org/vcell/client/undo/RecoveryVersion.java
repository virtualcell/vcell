package org.vcell.client.undo;

import java.time.Instant;

/**
 * One recovery version of a document, as the <code>RecoveryStore</code> lists it.
 * @param documentKey  the document it belongs to (see <code>RecoveryDocument</code>)
 * @param id           its name in the store, unique within the document
 * @param savedAt      when it was written
 * @param reason       why it was written
 * @param label        the last edit it holds, such as "Delete Reaction r1", or null
 * @param documentName the document's name when it was written
 * @param documentType "BioModel" or "MathModel"
 * @param windowId     the window that wrote it: two windows can show versions of one document
 */
public record RecoveryVersion(String documentKey, String id, Instant savedAt, RecoveryReason reason, String label,
		String documentName, String documentType, String windowId) {
}
