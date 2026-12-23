package org.vcell.client.undo;

/** Why a recovery version was written. */
public enum RecoveryReason {
	/** The document was saved; the version is what was saved. */
	SAVED("Saved", false),
	/** The document was about to be replaced (Revert to Saved, a change of unit system, ...); the version is the edits it replaced. */
	REPLACED("Before replacing", false),
	/** Written every few minutes while the document has unsaved edits, for crash recovery. */
	AUTOSAVE("Autosaved", true),
	/** The oldest undo step was dropped to keep memory in bounds; the version is that step. */
	UNDO_OVERFLOW("Older than Undo reaches", true),
	/** The window was closed without saving its edits. */
	CLOSED_UNSAVED("Closed without saving", false);

	private final String description;
	private final boolean unsavedWork; // true: written while the document had unsaved edits that a crash would lose

	RecoveryReason(String description, boolean unsavedWork){
		this.description = description;
		this.unsavedWork = unsavedWork;
	}

	/** @return what users see, such as "Autosaved" */
	public String description(){
		return this.description;
	}

	/** @return whether a crash right after this version leaves it holding work that was never saved */
	boolean isUnsavedWork(){
		return this.unsavedWork;
	}
}
