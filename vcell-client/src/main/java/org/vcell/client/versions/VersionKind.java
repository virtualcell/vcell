package org.vcell.client.versions;

import org.vcell.util.document.VCDocumentInfo;
import org.vcell.util.document.VCellSoftwareVersion;

/**
 * What kind of saved version one is (docs/undo-redo-design.md §12.1). Users know two, Official and Backup: a classic
 * version is an Official one to them, everywhere, so ask {@link #isOfficial} rather than whether it has a name.
 */
public enum VersionKind {
	/** It has a name: its owner chose to keep it. */
	OFFICIAL,
	/** It has no name: a plain Save made it, and cleanup may remove it as it ages. */
	BACKUP,
	/**
	 * It has no name because it was saved before versions could have one. Back then a Save deleted the version before it,
	 * so one that is still there was kept on purpose or is its model's last. Never cleaned up.
	 */
	CLASSIC;

	private static final int FIRST_MAJOR_WITH_NAMES = 8; // versions have names from VCell 8.4 on
	private static final int FIRST_MINOR_WITH_NAMES = 4;

	public static VersionKind of(VCDocumentInfo saved){
		if (null != saved.getGivenName()) return VersionKind.OFFICIAL;
		return VersionKind.predatesNames(saved.getSoftwareVersion()) ? VersionKind.CLASSIC : VersionKind.BACKUP;
	}

	/** Whether the version is Official to the user: it has a name, or is a classic version. */
	public static boolean isOfficial(VCDocumentInfo saved){
		return VersionKind.BACKUP != VersionKind.of(saved);
	}

	// by the server's VCell version, recorded at each save; none, or one that can't be read, is from long before names
	private static boolean predatesNames(VCellSoftwareVersion savedWith){
		if (null == savedWith || FIRST_MAJOR_WITH_NAMES > savedWith.getMajorVersion()) return true;
		return FIRST_MAJOR_WITH_NAMES == savedWith.getMajorVersion() && FIRST_MINOR_WITH_NAMES > savedWith.getMinorVersion();
	}
}
