package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.logicalwindow.LWDialog;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.documentation.HelpContext;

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

/**
 * Asks for a version's name: a message, a name field (pre-filled with the desktop's suggestion, selected and focused),
 * and up to two answers besides Cancel. Used by Save New Version ("Save" / Cancel) and by the keep-old-results prompt
 * ("Keep Results" / "Discard Results" / Cancel). Enter gives the first answer, Escape cancels.
 */
public final class VersionNameDialog extends LWDialog {

	public enum Choice {PRIMARY, SECONDARY, CANCEL}

	/**
	 * @param choice the button the user chose
	 * @param name   the name to store: null for a record version (an empty field), and for SECONDARY and CANCEL
	 */
	public record Answer(Choice choice, String name) {
		public static final Answer CANCELLED = new Answer(Choice.CANCEL, null);
	}

	/**
	 * What to ask.
	 * @param title             the window's title
	 * @param message           what is happening and what the choices do
	 * @param fieldLabel        the name field's label
	 * @param suggestedName     the name the field starts with
	 * @param primaryText       the default button, which uses the name
	 * @param primaryNeedsName  whether the default button needs a name (else an empty field saves a record version)
	 * @param secondaryText     a second answer that ignores the name, or null for none
	 * @param helpPageId        the help page F1 opens, or null
	 */
	public record Question(String title, String message, String fieldLabel, String suggestedName, String primaryText,
						   boolean primaryNeedsName, String secondaryText, String helpPageId) {
	}

	private final Question question;
	private final VersionNameField nameField;
	private final JButton primaryButton;
	private Answer answer = Answer.CANCELLED;

	public VersionNameDialog(LWContainerHandle owner, Question question){
		super(owner, question.title());
		this.setName("VersionNameDialog");
		this.question = question;
		this.nameField = new VersionNameField(question.fieldLabel(), question.suggestedName(), "VersionNameField");
		this.primaryButton = new JButton(question.primaryText());
		this.primaryButton.setName("VersionNamePrimaryButton");
		this.primaryButton.addActionListener(event -> this.answerWith(Choice.PRIMARY));

		JButton cancelButton = new JButton("Cancel");
		cancelButton.setName("VersionNameCancelButton");
		cancelButton.addActionListener(event -> this.dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
		buttons.add(cancelButton);
		if (null != question.secondaryText()) {
			JButton secondaryButton = new JButton(question.secondaryText());
			secondaryButton.setName("VersionNameSecondaryButton");
			secondaryButton.addActionListener(event -> this.answerWith(Choice.SECONDARY));
			buttons.add(secondaryButton);
		}
		buttons.add(this.primaryButton);

		JPanel content = new JPanel(new GridBagLayout());
		content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridy = 0;
		gbc.gridwidth = 2;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.insets = new Insets(0, 0, 10, 0);
		content.add(VersionNameDialog.messageArea(question.message()), gbc);

		gbc.gridy = 1;
		gbc.gridwidth = 1;
		gbc.weightx = 0;
		gbc.fill = GridBagConstraints.NONE;
		gbc.anchor = GridBagConstraints.LINE_START;
		gbc.insets = new Insets(0, 0, 0, 8);
		content.add(this.nameField.label(), gbc);
		gbc.gridx = 1;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(this.nameField.field(), gbc);
		gbc.gridy = 2;
		gbc.insets = new Insets(4, 0, 12, 0);
		content.add(this.nameField.problemLabel(), gbc);

		gbc.gridx = 0;
		gbc.gridy = 3;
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

	// read-only, wrapped text that takes no Tab stop; a screen reader reads it as the dialog's description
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
		boolean named = null != this.nameField.storedName();
		boolean usable = null == this.nameField.problem() && (named || !this.question.primaryNeedsName());
		this.primaryButton.setEnabled(usable);
	}

	private void answerWith(Choice choice){
		if (Choice.PRIMARY == choice && !this.primaryButton.isEnabled()) return;
		String name = Choice.PRIMARY == choice ? this.nameField.storedName() : null;
		this.answer = new Answer(choice, name);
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

	private static Answer askOnSwingThread(Component requester, Question question){
		VersionNameDialog dialog = new VersionNameDialog(LWNamespace.findLWOwnerOrMostRecent(requester), question);
		dialog.setVisible(true); // modal to its document: returns once it closes
		return dialog.getAnswer();
	}
}
