package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.logicalwindow.LWDialog;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.versions.VersionKind;
import org.vcell.client.versions.VersionNames;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;
import org.vcell.util.document.VCDocumentInfo;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Asks for a version's name: a name field (pre-filled with the desktop's suggestion, selected and focused; its tooltip
 * says what it is for), Cancel, and one button that uses the name. Used by Save New Version, by Version History's
 * rename button and by a listed model's menu. The button needs a name: the desktop never asks for a name to make a
 * Backup version. Enter presses the button, Escape cancels.
 */
public final class VersionNameDialog extends LWDialog {

	/**
	 * @param name the name to store, or null when cancelled
	 */
	public record Answer(String name) {
		public static final Answer CANCELLED = new Answer(null);

		public boolean cancelled(){
			return null == this.name;
		}
	}

	/**
	 * What to ask.
	 * @param title         the window's title
	 * @param fieldLabel    the name field's label
	 * @param suggestedName the name the field starts with
	 * @param primaryText   the default button, which uses the name
	 * @param helpPageId    the help page F1 opens, or null
	 */
	public record Question(String title, String fieldLabel, String suggestedName, String primaryText, String helpPageId) {
	}

	private final VersionNameField nameField;
	private final JButton primaryButton;
	private Answer answer = Answer.CANCELLED;

	public VersionNameDialog(LWContainerHandle owner, Question question){
		super(owner, question.title());
		this.setName("VersionNameDialog");
		this.nameField = new VersionNameField(question.fieldLabel(), question.suggestedName(), "VersionNameField");
		this.primaryButton = new JButton(question.primaryText());
		this.primaryButton.setName("VersionNamePrimaryButton");
		this.primaryButton.addActionListener(event -> this.answerWithName());

		JButton cancelButton = new JButton("Cancel");
		cancelButton.setName("VersionNameCancelButton");
		cancelButton.addActionListener(event -> this.dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
		buttons.add(cancelButton);
		buttons.add(this.primaryButton);

		JPanel content = new JPanel(new GridBagLayout());
		content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridy = 0;
		gbc.anchor = GridBagConstraints.LINE_START;
		gbc.insets = new Insets(0, 0, 0, 8);
		content.add(this.nameField.label(), gbc);
		gbc.gridx = 1;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(this.nameField.field(), gbc);
		gbc.gridy = 1;
		gbc.insets = new Insets(4, 0, 12, 0);
		content.add(this.nameField.problemLabel(), gbc);

		gbc.gridx = 0;
		gbc.gridy = 2;
		gbc.gridwidth = 2;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(buttons, gbc);

		JPanel root = new JPanel(new BorderLayout());
		root.add(content, BorderLayout.CENTER);
		this.setContentPane(root);
		this.nameField.onChange(this::updatePrimaryButton);
		this.updatePrimaryButton();
		this.getRootPane().setDefaultButton(this.primaryButton);
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		if (null != question.helpPageId()) HelpContext.setPage(this.getRootPane(), question.helpPageId()); // F1
		this.addWindowListener(new WindowAdapter() {
			@Override
			public void windowOpened(WindowEvent event){
				VersionNameDialog.this.nameField.focusAndSelect();
			}
		});
		this.pack();
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	// read-only, wrapped text that takes no Tab stop; make it the dialog's description, so a screen reader reads it
	static JTextArea messageArea(String message){
		JTextArea area = new JTextArea(message);
		area.setName("VersionNameMessage");
		area.setEditable(false);
		area.setFocusable(false);
		area.setLineWrap(true);
		area.setWrapStyleWord(true);
		area.setOpaque(false);
		area.setFont(UIManager.getFont("Label.font"));
		area.setColumns(42);
		area.setBorder(null);
		return area;
	}

	@Override
	public String menuDescription(){
		return this.getTitle();
	}

	public Answer getAnswer(){
		return this.answer;
	}

	private void updatePrimaryButton(){
		this.primaryButton.setEnabled(null == this.nameField.problem());
	}

	private void answerWithName(){
		if (!this.primaryButton.isEnabled()) return;
		this.answer = new Answer(this.nameField.storedName());
		this.dispose();
	}

	/**
	 * Shows the question over the requester and waits for an answer; callable from any thread.
	 */
	public static Answer ask(Component requester, Question question) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return VersionNameDialog.askOnSwingThread(requester, question);
		Answer[] answer = {Answer.CANCELLED};
		SwingUtilities.invokeAndWait(() -> answer[0] = VersionNameDialog.askOnSwingThread(requester, question));
		return answer[0];
	}

	/**
	 * Asks for a saved version's name, or a new one, over the requester; on the Swing thread. Cancelled too when the
	 * name is left as it was: there is nothing to do.
	 */
	public static Answer askToRename(Component requester, VCDocumentInfo saved){
		String current = saved.getGivenName();
		boolean official = VersionKind.isOfficial(saved);
		String suggestion = null != current ? current : VersionNames.forNewVersion(
				LocalDateTime.ofInstant(saved.getVersion().getDate().toInstant(), ZoneId.systemDefault()));
		Answer answer = VersionNameDialog.askOnSwingThread(requester, new Question(official ? "Rename Version" : "Make Version Official",
				"Version name:", suggestion, official ? "Rename" : "Make Official", HelpIds.VERSION_HISTORY));
		return !answer.cancelled() && answer.name().equals(current) ? Answer.CANCELLED : answer;
	}

	private static Answer askOnSwingThread(Component requester, Question question){
		VersionNameDialog dialog = new VersionNameDialog(LWNamespace.findLWOwnerOrMostRecent(requester), question);
		dialog.setVisible(true); // modal to its document: returns once it closes
		return dialog.getAnswer();
	}
}
