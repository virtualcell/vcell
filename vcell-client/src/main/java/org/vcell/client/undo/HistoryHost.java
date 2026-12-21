package org.vcell.client.undo;

import java.util.function.Consumer;

/**
 * The document side of a <code>DocumentHistory</code>: captures the open document and puts an earlier one back.
 * Implemented per document type by its window manager. All calls arrive on the Swing event thread.
 */
public interface HistoryHost {

	/**
	 * @return the open document as VCML (with keys), or null if it cannot be written right now; called after each edit,
	 * so it should not show anything to the user
	 */
	String captureVcml();

	/** @return the state of the open document that VCML does not hold */
	SidecarState captureSidecar();

	/**
	 * Replaces the open document with the one in <code>vcml</code>, in the same window, and re-applies the sidecar.
	 * May work in the background; must call <code>whenDone</code> on the Swing event thread once the window shows the
	 * restored document (true) or the restore failed and the window still shows the document it had (false).
	 */
	void restore(String vcml, SidecarState sidecarState, Consumer<Boolean> whenDone);

	/**
	 * Names an edit for the Edit menu ("Undo Delete Reaction r1") from the document before and after it.
	 * @return the name, or null for none (the menu then says only "Undo")
	 */
	default String describeEdit(String beforeVcml, String afterVcml){
		return null;
	}
}
