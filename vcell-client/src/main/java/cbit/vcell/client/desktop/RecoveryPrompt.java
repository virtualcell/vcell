package cbit.vcell.client.desktop;

import org.vcell.client.undo.RecoveryVersion;
import org.vcell.util.gui.DialogUtils;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.Component;
import java.util.ArrayList;
import java.util.List;

/**
 * Asks, at startup, what to do with work VCell autosaved but never got to close: when VCell stopped without closing a
 * model window that had unsaved edits.
 */
public final class RecoveryPrompt {
	private static final String OPEN_OPTION = "Open";
	private static final String LATER_OPTION = "Not Now";
	private static final String DISCARD_OPTION = "Discard";

	/** What the user chose. */
	public enum Action {
		/** Open the chosen documents now; ask about the others again next time VCell starts. */
		OPEN,
		/** Ask again next time VCell starts. */
		LATER,
		/** Do not offer them again (those saved before stay in their Version History). */
		DISCARD
	}

	/**
	 * @param action   what to do
	 * @param toOpen   the documents to open, for OPEN
	 */
	public record Choice(Action action, List<RecoveryVersion> toOpen) {}

	private RecoveryPrompt(){
	}

	/**
	 * @param owner    the window to show the question over
	 * @param unclosed the newest recovery version of each unclosed document
	 * @return what to do
	 */
	public static Choice ask(Component owner, List<RecoveryVersion> unclosed){
		JPanel panel = new JPanel();
		panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
		JLabel message = new JLabel("<html>VCell stopped last time without closing these models, which had changes that were not"
				+ " saved.<br>Open them as VCell last kept them?</html>");
		message.setAlignmentX(Component.LEFT_ALIGNMENT);
		panel.add(message);
		JPanel choices = new JPanel();
		choices.setLayout(new BoxLayout(choices, BoxLayout.Y_AXIS));
		choices.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 0));
		choices.setAlignmentX(Component.LEFT_ALIGNMENT);
		List<JCheckBox> checkBoxes = new ArrayList<>();
		for (RecoveryVersion version : unclosed) {
			JCheckBox checkBox = new JCheckBox(RecoveryPrompt.describe(version), true);
			checkBox.setName("RecoverDocument_" + version.documentKey() + "_" + version.id());
			checkBoxes.add(checkBox);
			choices.add(checkBox);
		}
		panel.add(choices);
		JLabel note = new JLabel("<html>VCell offers the models you leave unticked again the next time it starts."
				+ "<br><b>Discard</b> stops offering them all: one that was never saved can't be recovered after that.</html>");
		note.setAlignmentX(Component.LEFT_ALIGNMENT);
		panel.add(note);

		String[] options = {OPEN_OPTION, LATER_OPTION, DISCARD_OPTION};
		String answer = DialogUtils.showOptionsDialog(owner, panel, JOptionPane.QUESTION_MESSAGE, options, OPEN_OPTION, null,
				"Recover Unsaved Changes");
		if (DISCARD_OPTION.equals(answer)) return new Choice(Action.DISCARD, List.of());
		if (!OPEN_OPTION.equals(answer)) return new Choice(Action.LATER, List.of()); // Not Now, or the dialog was closed
		List<RecoveryVersion> toOpen = new ArrayList<>();
		for (int index = 0; index < unclosed.size(); index++) {
			if (checkBoxes.get(index).isSelected()) toOpen.add(unclosed.get(index));
		}
		return new Choice(Action.OPEN, toOpen);
	}

	/** @return one line about a recovery version: "Model A (BioModel), kept 8 Dec 2026, 12:05 - after Add Species s0" */
	public static String describe(RecoveryVersion version){
		String description = version.documentName() + " (" + version.documentType() + "), kept " + VersionHistoryDialog.describeWhen(version.savedAt());
		if (null == version.label()) return description;
		return description + " - after " + version.label();
	}
}
