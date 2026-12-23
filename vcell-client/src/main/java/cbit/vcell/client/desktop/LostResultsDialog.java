package cbit.vcell.client.desktop;

import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.logicalwindow.LWDialog;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.versions.VersionNames;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDateTime;

/**
 * "Losing Old Work": asked after a save whose math change leaves simulation results behind with the previous version
 * (docs/undo-redo-design.md §12.2 C). Two choices: name the previous version, which keeps it and its results, or let
 * the results go. Confirm (Enter) or Cancel (Escape). Keeping the results is selected at first.
 */
public final class LostResultsDialog extends LWDialog {

	/**
	 * @param keepResults whether to name the previous version, keeping its results
	 * @param name        the name for it when keepResults, else null
	 */
	public record Answer(boolean keepResults, String name) {
	}

	private final JRadioButton keepButton = new JRadioButton("1. Save the previous results as a new, specific version of this Model.");
	private final JRadioButton discardButton = new JRadioButton("2. Discard the previous results.");
	private final VersionNameField nameField;
	private final JButton confirmButton = new JButton("Confirm");
	private Answer answer = null;

	/**
	 * @param simulationCount      how many simulations' results the save leaves behind
	 * @param previousVersionSaved when the previous version, which has the results, was saved
	 */
	public LostResultsDialog(LWContainerHandle owner, int simulationCount, LocalDateTime previousVersionSaved){
		super(owner, "Losing Old Work");
		this.setName("LostResultsDialog");
		this.nameField = new VersionNameField("Version name:", VersionNames.forKeptResults(previousVersionSaved), "LostResultsNameField");

		JTextArea messageArea = VersionNameDialog.messageArea(LostResultsDialog.message(simulationCount));
		messageArea.setName("LostResultsMessage");
		this.getAccessibleContext().setAccessibleDescription(messageArea.getText());

		ButtonGroup group = new ButtonGroup();
		this.keepButton.setName("LostResultsKeep");
		this.discardButton.setName("LostResultsDiscard");
		for (JRadioButton radioButton : new JRadioButton[]{this.keepButton, this.discardButton}) {
			group.add(radioButton);
			radioButton.addActionListener(event -> this.update());
			radioButton.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "otherOption");
			radioButton.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "otherOption");
			radioButton.getActionMap().put("otherOption", new AbstractAction() {
				@Override
				public void actionPerformed(ActionEvent event){
					JRadioButton other = LostResultsDialog.this.keepButton == radioButton
							? LostResultsDialog.this.discardButton : LostResultsDialog.this.keepButton;
					other.setSelected(true);
					LostResultsDialog.this.update();
					other.requestFocusInWindow();
				}
			});
		}
		this.keepButton.setSelected(true);

		this.confirmButton.setName("LostResultsConfirmButton");
		this.confirmButton.addActionListener(event -> this.answerWithSelection());
		JButton cancelButton = new JButton("Cancel");
		cancelButton.setName("LostResultsCancelButton");
		cancelButton.addActionListener(event -> this.dispose());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
		buttons.add(cancelButton);
		buttons.add(this.confirmButton);

		JPanel content = new JPanel(new GridBagLayout());
		content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
		GridBagConstraints gbc = new GridBagConstraints();
		gbc.gridx = 0;
		gbc.gridwidth = 2;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.anchor = GridBagConstraints.FIRST_LINE_START;
		gbc.gridy = 0;
		gbc.insets = new Insets(0, 0, 10, 0);
		content.add(messageArea, gbc);
		gbc.gridy = 1;
		gbc.insets = new Insets(0, 0, 2, 0);
		content.add(this.keepButton, gbc);

		// the name belongs to the first choice: indented under it
		gbc.gridy = 2;
		gbc.gridwidth = 1;
		gbc.weightx = 0;
		gbc.fill = GridBagConstraints.NONE;
		gbc.insets = new Insets(0, 26, 0, 8);
		content.add(this.nameField.label(), gbc);
		gbc.gridx = 1;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(this.nameField.field(), gbc);
		gbc.gridy = 3;
		gbc.insets = new Insets(2, 0, 4, 0);
		content.add(this.nameField.problemLabel(), gbc);

		gbc.gridx = 0;
		gbc.gridy = 4;
		gbc.gridwidth = 2;
		gbc.insets = new Insets(0, 0, 14, 0);
		content.add(this.discardButton, gbc);
		gbc.gridy = 5;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(buttons, gbc);

		JPanel root = new JPanel(new BorderLayout());
		root.add(content, BorderLayout.CENTER);
		this.setContentPane(root);
		this.nameField.onChange(this::update);
		this.getRootPane().setDefaultButton(this.confirmButton);
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		HelpContext.setPage(this.getRootPane(), HelpIds.VERSION_HISTORY); // F1
		this.addWindowListener(new WindowAdapter() {
			@Override
			public void windowOpened(WindowEvent event){
				LostResultsDialog.this.nameField.focusAndSelect();
			}
		});
		this.update();
		this.pack();
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	/** "Warning: The model has changed significantly … There are 2 simulations whose results will be lost …" */
	public static String message(int simulationCount){
		String simulations = 1 == simulationCount ? "is 1 simulation" : "are " + simulationCount + " simulations";
		return "Warning: The model has changed significantly since the last time simulations were run. There "
				+ simulations + " whose results will be lost without further action:";
	}

	@Override
	public String menuDescription(){
		return this.getTitle();
	}

	/** The choice made with Confirm, or null if the dialog was cancelled or closed. */
	public Answer getAnswer(){
		return this.answer;
	}

	// only the selected choice takes a Tab stop (arrows move between them); the name counts only for the first
	private void update(){
		boolean keep = this.keepButton.isSelected();
		this.keepButton.setFocusable(keep);
		this.discardButton.setFocusable(!keep);
		this.nameField.setEnabled(keep);
		this.nameField.problemLabel().setVisible(keep);
		this.confirmButton.setEnabled(!keep || null == this.nameField.problem());
	}

	private void answerWithSelection(){
		if (!this.confirmButton.isEnabled()) return;
		boolean keep = this.keepButton.isSelected();
		this.answer = new Answer(keep, keep ? this.nameField.storedName() : null);
		this.dispose();
	}

	/** Shows the dialog over the requester and waits; callable from any thread. Returns null when cancelled. */
	public static Answer ask(Component requester, int simulationCount, LocalDateTime previousVersionSaved) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return LostResultsDialog.askOnSwingThread(requester, simulationCount, previousVersionSaved);
		Answer[] answer = {null};
		SwingUtilities.invokeAndWait(() -> answer[0] = LostResultsDialog.askOnSwingThread(requester, simulationCount, previousVersionSaved));
		return answer[0];
	}

	private static Answer askOnSwingThread(Component requester, int simulationCount, LocalDateTime previousVersionSaved){
		LostResultsDialog dialog = new LostResultsDialog(LWNamespace.findLWOwnerOrMostRecent(requester), simulationCount, previousVersionSaved);
		dialog.setVisible(true); // modal to its document: returns once it closes
		return dialog.getAnswer();
	}
}
