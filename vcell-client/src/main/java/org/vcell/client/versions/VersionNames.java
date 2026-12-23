package org.vcell.client.versions;

import org.vcell.api.mapping.documents.VersionNameMapper;
import org.vcell.util.document.VCDocument;
import org.vcell.util.document.VCDocument.VCDocumentType;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;

/**
 * The names of saved versions, as the desktop handles them (docs/undo-redo-design.md §12.1): a version with a name is
 * an Official version, one without is a Backup version (or from before names: {@link VersionKind}). Only a plain Save
 * makes Backup versions: wherever the desktop asks for a name, it needs one. The desktop, not the database, suggests
 * the name; the user can change it. The server stores a name as sent, up to {@link #MAX_LENGTH} UTF-16 units, and
 * refuses a blank one or one with characters a line can't hold: the desktop asks the server's own rules
 * ({@link VersionNameMapper}).
 */
public final class VersionNames {
	/** The longest name the server stores, in UTF-16 units ({@link String#length()}). */
	public static final int MAX_LENGTH = 255;

	/** The tooltip on every field that asks for a version's name. */
	public static final String FIELD_TOOLTIP = "Enter the name to apply to this version of the Model.";

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

	private VersionNames(){
	}

	/** Whether this document's versions can have names: BioModels and MathModels; geometries can't. */
	public static boolean canName(VCDocument document){
		VCDocumentType documentType = document.getDocumentType();
		return VCDocumentType.BIOMODEL_DOC == documentType || VCDocumentType.MATHMODEL_DOC == documentType;
	}

	/** A time as the user reads it, in names and prompts: "21 Dec 2026, 14:05". */
	public static String describe(LocalDateTime when){
		return VersionNames.WHEN.format(when);
	}

	/** When a version was saved, on this computer's clock. */
	public static LocalDateTime localTime(Date saved){
		return LocalDateTime.ofInstant(saved.toInstant(), ZoneId.systemDefault());
	}

	/** For Save New Version, Save As and a version saved under a name: "Saved 21 Dec 2026, 14:05". */
	public static String forNewVersion(LocalDateTime now){
		return "Saved " + VersionNames.describe(now);
	}

	/** For the version that keeps the results a save leaves behind: "Results of 21 Dec 2026, 14:05", its save time. */
	public static String forKeptResults(LocalDateTime previousVersionSaved){
		return "Results of " + VersionNames.describe(previousVersionSaved);
	}

	/** For the version that was Latest before this save made a new one: "Latest until 21 Dec 2026, 14:05". */
	public static String forPreviousLatest(LocalDateTime now){
		return "Latest until " + VersionNames.describe(now);
	}

	/** What to store for a typed name: null (a Backup version) when there is nothing to see in it, else the name as typed. */
	public static String toStored(String typed){
		if (null == typed || VersionNameMapper.isBlank(typed)) return null;
		return typed;
	}

	/**
	 * Why a typed name can't be stored, as a sentence for the user, or null when it can. A name is needed: the desktop
	 * never asks for a name to make a Backup version.
	 */
	public static String findProblem(String typed){
		if (null == typed || VersionNameMapper.isBlank(typed)) return "Enter a name.";
		if (VersionNames.MAX_LENGTH < typed.length()) {
			int excess = typed.length() - VersionNames.MAX_LENGTH;
			return "Too long: shorten it by " + excess + (1 == excess ? " character" : " characters") + " or more.";
		}
		if (VersionNameMapper.hasUnusableCharacter(typed)) return "Remove line breaks, tabs and other invisible characters.";
		return null;
	}
}
