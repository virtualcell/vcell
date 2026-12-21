package org.vcell.client.versions;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * The names of saved versions, as the desktop handles them (docs/undo-redo-design.md §12.1): a version with a name is
 * a named version, one without is a record version. The desktop, not the database, suggests the name a new version
 * gets; the user can change or clear it. The server stores a name as sent, up to {@link #MAX_LENGTH} UTF-16 units,
 * and refuses a blank one or one with control characters.
 */
public final class VersionNames {
	/** The longest name the server stores, in UTF-16 units ({@link String#length()}). */
	public static final int MAX_LENGTH = 255;

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

	private VersionNames(){
	}

	/** For Save New Version, Save As and a version saved under a name: "Saved 21 Dec 2026, 14:05". */
	public static String forNewVersion(LocalDateTime now){
		return "Saved " + VersionNames.WHEN.format(now);
	}

	/** For the version that keeps the results a save leaves behind: "Results of 21 Dec 2026, 14:05", its save time. */
	public static String forKeptResults(LocalDateTime previousVersionSaved){
		return "Results of " + VersionNames.WHEN.format(previousVersionSaved);
	}

	/** For the version that was Latest before this save made a new one: "Latest until 21 Dec 2026, 14:05". */
	public static String forPreviousLatest(LocalDateTime now){
		return "Latest until " + VersionNames.WHEN.format(now);
	}

	/**
	 * What to store for a typed name: null (a record version) when it is empty or only spaces, else the name as typed.
	 */
	public static String toStored(String typed){
		if (null == typed || typed.isBlank()) return null;
		return typed;
	}

	/**
	 * Why a typed name can't be stored, as a sentence for the user, or null when it can. Empty is fine: it saves a
	 * record version.
	 */
	public static String findProblem(String typed){
		if (null == typed || typed.isBlank()) return null;
		if (VersionNames.MAX_LENGTH < typed.length()) {
			return "Too long: shorten it by " + (typed.length() - VersionNames.MAX_LENGTH) + " characters or more.";
		}
		boolean hasControl = typed.codePoints().anyMatch(Character::isISOControl);
		if (hasControl) return "Remove line breaks, tabs and other invisible characters.";
		return null;
	}
}
