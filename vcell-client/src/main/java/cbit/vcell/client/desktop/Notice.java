package cbit.vcell.client.desktop;

/**
 * Something VCell wants its user to know, shown in the windows' footers ({@link NoticeIndicator}): a level, a
 * short title, what it means (HTML allowed, without the {@code <html>} tags), and optionally something to do about it.
 *
 * @param key         identifies the notice: posting another with the same key replaces it
 * @param actionLabel the label of a button that does something about it ("Open the notice"), or null for none
 * @param action      what that button does, or null
 * @param helpPage    a help page that explains it ({@code HelpIds}), or null
 */
public record Notice(String key, Level level, String title, String detail, String actionLabel, Runnable action, String helpPage) {

	/** How much a notice matters, the most first. */
	public enum Level {
		/** Notice, or action, should be taken: ignoring it has consequences, or means doing without something. */
		ALERT("Alerts"),
		/** A heads up of more importance: the user can act on it if they wish. */
		WARNING("Warnings"),
		/** A simple heads up: nothing for the user to do. */
		NOTIFICATION("Notifications");

		/** The heading of this level's notices in the list. */
		public final String heading;

		Level(String heading) {
			this.heading = heading;
		}
	}
}
