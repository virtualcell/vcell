package org.vcell.client.versions;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Saving from a version that isn't Latest (docs/undo-redo-design.md §12.3): whether the edits' base is still the newest
 * version of its branch and, when it isn't, the four ways to save. Latest is the newest version by key, never by date.
 * Pure: the versions come in, the steps to take come out; the dialog and the tasks do the asking and the saving.
 *
 * @param base             the version the edits are based on
 * @param latest           the branch's newest version, which is not the base
 * @param ancestor         the newest Official version at or before the base, or null when there is none
 * @param namedAfterBase   how many Official versions were saved after the base (option 4 keeps them)
 */
public record StaleBase(Version base, Version latest, Version ancestor, int namedAfterBase) {

	/**
	 * One saved version of the branch, as far as this needs to know it.
	 * @param key       its database key, which only rises
	 * @param saved     when it was saved, for the user to read
	 * @param givenName its name, or null for a Backup version
	 */
	public record Version(BigDecimal key, LocalDateTime saved, String givenName) {
		public boolean isNamed(){
			return null != this.givenName;
		}
	}

	/** The four ways to save, in the order the dialog lists them. */
	public enum Option {
		/** Your work becomes a separate model (the Save As flow). */
		NEW_MODEL,
		/** Your work is kept under a name; Latest stays what it was (its content is saved again on top). */
		NAME_THIS_WORK,
		/** The current Latest is kept under a name; your work becomes the new Latest. */
		NAME_PREVIOUS_LATEST,
		/** Your work becomes Latest; the versions saved after the base drop out of Latest. */
		SET_ASIDE
	}

	public enum StepKind {SAVE_AS_NEW_MODEL, NAME_PREVIOUS_LATEST, SAVE_WORK, RESAVE_PREVIOUS_LATEST}

	/**
	 * One thing to do, in order.
	 * @param name the name it gives (NAME_PREVIOUS_LATEST, SAVE_WORK), or null for none
	 */
	public record Step(StepKind kind, String name) {
	}

	private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH);

	/**
	 * @param base     the version the edits are based on (it may have been deleted since, and so be missing below)
	 * @param versions the branch's versions, any order
	 * @return what is stale about the base, or empty when the base is still Latest (or the branch has no versions)
	 */
	public static Optional<StaleBase> find(Version base, List<Version> versions){
		Optional<Version> latest = versions.stream().max(Comparator.comparing(Version::key));
		if (latest.isEmpty() || 0 == latest.get().key().compareTo(base.key())) return Optional.empty();
		// a base newer than every listed version is Latest: the list hasn't caught up with it
		if (0 < base.key().compareTo(latest.get().key())) return Optional.empty();
		Version ancestor = null;
		int namedAfterBase = 0;
		for (Version version : versions) {
			boolean atOrBeforeBase = 0 >= version.key().compareTo(base.key());
			if (atOrBeforeBase && version.isNamed() && (null == ancestor || 0 < version.key().compareTo(ancestor.key()))) ancestor = version;
			if (!atOrBeforeBase && version.isNamed()) namedAfterBase++;
		}
		return Optional.of(new StaleBase(base, latest.get(), ancestor, namedAfterBase));
	}

	/**
	 * What to do for an option.
	 * @param typedName the name typed for option 2 (the previous Latest's) or 3 (this work's); ignored otherwise
	 */
	public List<Step> plan(Option option, String typedName){
		List<Step> steps = new ArrayList<>();
		switch (option) {
			case NEW_MODEL -> steps.add(new Step(StepKind.SAVE_AS_NEW_MODEL, null));
			case NAME_PREVIOUS_LATEST -> {
				// a Latest that already has a name is kept as it is
				if (!this.latest.isNamed()) steps.add(new Step(StepKind.NAME_PREVIOUS_LATEST, VersionNames.toStored(typedName)));
				steps.add(new Step(StepKind.SAVE_WORK, null));
			}
			case NAME_THIS_WORK -> {
				steps.add(new Step(StepKind.SAVE_WORK, VersionNames.toStored(typedName)));
				steps.add(new Step(StepKind.RESAVE_PREVIOUS_LATEST, null));
			}
			case SET_ASIDE -> steps.add(new Step(StepKind.SAVE_WORK, null));
		}
		return steps;
	}

	/** Whether the option needs a typed name before Confirm (2 when Latest is unnamed, and 3). */
	public boolean needsName(Option option){
		return switch (option) {
			case NAME_PREVIOUS_LATEST -> !this.latest.isNamed();
			case NAME_THIS_WORK -> true;
			default -> false;
		};
	}

	/**
	 * The dialog's question, in three paragraphs: the version the changes are based on ("Proposed" work), the Latest it
	 * conflicts with ("Current" work), and the ask.
	 */
	public String question(String modelName){
		String baseName = this.base.isNamed() ? ": \"" + this.base.givenName() + "\"" : "";
		String latestWhen = "saved " + StaleBase.WHEN.format(this.latest.saved());
		String latest = this.latest.isNamed() ? "\"" + this.latest.givenName() + "\", " + latestWhen : latestWhen;
		return "You are attempting to save changes that are based on an older version" + baseName
				+ " (" + StaleBase.WHEN.format(this.base.saved()) + ") of \"" + modelName + "\".\n\n"
				+ "As a result, this \"Proposed\" work conflicts with existing \"Current\" work of \"" + modelName + "\" ("
				+ latest + ").\n\n"
				+ "You must decide how to resolve the discrepancy. How would you like to proceed?";
	}

	/** The discard option's warning: what drops out of the model, and that its versions are in Version History for now. */
	public String setAsideWarning(){
		String after = null == this.ancestor
				? "the version you started from (" + StaleBase.WHEN.format(this.base.saved()) + ")"
				: "\"" + this.ancestor.givenName() + "\" (" + StaleBase.WHEN.format(this.ancestor.saved()) + ")";
		String warning = "Everything saved after " + after + " is discarded from the Model, including the \"Current\" work. Until VCell cleans them up, "
				+ "those versions can still be opened from Version History.";
		if (0 == this.namedAfterBase) return warning;
		if (1 == this.namedAfterBase) return warning + " The 1 Official version among them is kept.";
		return warning + " The " + this.namedAfterBase + " Official versions among them are kept.";
	}
}
