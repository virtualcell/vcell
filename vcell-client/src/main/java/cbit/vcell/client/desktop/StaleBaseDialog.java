package cbit.vcell.client.desktop;

import cbit.vcell.client.laf.VCellColors;
import org.vcell.client.logicalwindow.LWContainerHandle;
import org.vcell.client.logicalwindow.LWDialog;
import org.vcell.client.logicalwindow.LWNamespace;
import org.vcell.client.versions.StaleBase;
import org.vcell.client.versions.VersionNames;
import org.vcell.documentation.HelpContext;
import org.vcell.documentation.HelpIds;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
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
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;

/**
 * "Latest Version Conflict": asked when a save's base is not the model's Latest any more
 * (docs/undo-redo-design.md §12.3). Four ways to save, as radio buttons; the selected one explains itself below, with a
 * name field or a warning where it has one. Confirm (Enter) or Cancel (Escape). Option 2, which loses nothing, is
 * selected at first. Arrow keys move within the options; Tab goes on to the name field.
 */
public final class StaleBaseDialog extends LWDialog {

	/**
	 * @param option the way to save
	 * @param name   the name typed for option 2 or 3, as it is to be stored (null for none)
	 */
	public record Answer(StaleBase.Option option, String name) {
	}

	private static final Map<StaleBase.Option, String> LABELS = new EnumMap<>(Map.of(
			StaleBase.Option.NEW_MODEL, "Save the proposed changes as a New Model.",
			StaleBase.Option.NAME_PREVIOUS_LATEST, "Make the previous \"Latest\" work its own special version, then overwrite the Model with the proposed changes.",
			StaleBase.Option.NAME_THIS_WORK, "Save the proposed changes as their own special version, but don't overwrite the \"Latest\" work.",
			StaleBase.Option.SET_ASIDE, "Overwrite the Model with the proposed work, and discard the previous \"Latest\" work."));

	private static final Map<StaleBase.Option, String> EXPLANATIONS = new EnumMap<>(Map.of(
			StaleBase.Option.NEW_MODEL, "Your changes are saved as a separate, new Model. This Model and its versions stay exactly as they are.",
			StaleBase.Option.NAME_PREVIOUS_LATEST, "The previous \"Latest\" work is kept as a version with the name below. Your changes then become this Model's \"Latest\" work.",
			StaleBase.Option.NAME_THIS_WORK, "Your changes are kept as a version with the name below. The previous \"Latest\" work stays this Model's \"Latest\" work: it is saved again, so it is still the newest version.",
			StaleBase.Option.SET_ASIDE, "Your changes become this Model's \"Latest\" work."));

	private static final String ALREADY_NAMED = "The previous \"Latest\" work already has its own name, so it is kept as it is."
			+ " Your changes then become this Model's \"Latest\" work.";

	private final StaleBase staleBase;
	private final Map<StaleBase.Option, JRadioButton> radioButtons = new EnumMap<>(StaleBase.Option.class);
	private final Map<StaleBase.Option, String> typedNames = new EnumMap<>(StaleBase.Option.class);
	private final JTextArea descriptionArea = VersionNameDialog.messageArea("");
	private final VersionNameField nameField = new VersionNameField("Name:", "", "StaleBaseNameField");
	private final JLabel warningLabel = new JLabel(" ");
	private final JButton confirmButton = new JButton("Confirm");
	private StaleBase.Option selected = StaleBase.Option.NAME_PREVIOUS_LATEST;
	private Answer answer = null;

	public StaleBaseDialog(LWContainerHandle owner, StaleBase staleBase, String modelName, LocalDateTime now){
		super(owner, "Latest Version Conflict");
		this.setName("StaleBaseDialog");
		this.staleBase = staleBase;
		this.typedNames.put(StaleBase.Option.NAME_PREVIOUS_LATEST,
				staleBase.latest().isNamed() ? staleBase.latest().givenName() : VersionNames.forPreviousLatest(now));
		this.typedNames.put(StaleBase.Option.NAME_THIS_WORK, VersionNames.forNewVersion(now));

		JTextArea messageArea = VersionNameDialog.messageArea(staleBase.question(modelName));
		messageArea.setName("StaleBaseMessage");
		JTextArea latestArea = VersionNameDialog.messageArea(staleBase.latestLine());
		latestArea.setName("StaleBaseLatest");
		this.descriptionArea.setName("StaleBaseDescription");
		this.warningLabel.setName("StaleBaseWarning");
		this.warningLabel.setForeground(VCellColors.getErrorForeground());

		JPanel options = new JPanel(new GridBagLayout());
		ButtonGroup group = new ButtonGroup();
		GridBagConstraints optionGbc = new GridBagConstraints();
		optionGbc.gridx = 0;
		optionGbc.weightx = 1;
		optionGbc.anchor = GridBagConstraints.LINE_START; // left-aligned, under the message
		for (StaleBase.Option option : StaleBase.Option.values()) {
			JRadioButton radioButton = new JRadioButton((option.ordinal() + 1) + ". " + StaleBaseDialog.LABELS.get(option));
			radioButton.setName("StaleBaseOption" + (option.ordinal() + 1));
			radioButton.addActionListener(event -> this.select(option));
			radioButton.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, 0), "nextOption");
			radioButton.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_UP, 0), "previousOption");
			radioButton.getActionMap().put("nextOption", this.moveAction(+1));
			radioButton.getActionMap().put("previousOption", this.moveAction(-1));
			group.add(radioButton);
			this.radioButtons.put(option, radioButton);
			optionGbc.gridy = option.ordinal();
			options.add(radioButton, optionGbc);
		}

		this.confirmButton.setName("StaleBaseConfirmButton");
		this.confirmButton.addActionListener(event -> this.answerWithSelection());
		JButton cancelButton = new JButton("Cancel");
		cancelButton.setName("StaleBaseCancelButton");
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
		gbc.insets = new Insets(0, 0, 8, 0);
		content.add(messageArea, gbc);
		gbc.gridy = 1;
		gbc.insets = new Insets(0, 0, 10, 0);
		content.add(latestArea, gbc);
		gbc.gridy = 2;
		content.add(options, gbc);
		gbc.gridy = 3;
		content.add(this.descriptionArea, gbc);

		gbc.gridy = 4;
		gbc.gridwidth = 1;
		gbc.weightx = 0;
		gbc.fill = GridBagConstraints.NONE;
		gbc.insets = new Insets(0, 0, 0, 8);
		content.add(this.nameField.label(), gbc);
		gbc.gridx = 1;
		gbc.weightx = 1;
		gbc.fill = GridBagConstraints.HORIZONTAL;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(this.nameField.field(), gbc);
		gbc.gridy = 5;
		gbc.insets = new Insets(4, 0, 4, 0);
		content.add(this.nameField.problemLabel(), gbc);

		gbc.gridx = 0;
		gbc.gridy = 6;
		gbc.gridwidth = 2;
		gbc.insets = new Insets(0, 0, 12, 0);
		content.add(this.warningLabel, gbc);
		gbc.gridy = 7;
		gbc.insets = new Insets(0, 0, 0, 0);
		content.add(buttons, gbc);

		JPanel root = new JPanel(new BorderLayout());
		root.add(content, BorderLayout.CENTER);
		this.setContentPane(root);
		this.nameField.onChange(this::nameChanged);
		this.getRootPane().setDefaultButton(this.confirmButton);
		this.getRootPane().registerKeyboardAction(event -> this.dispose(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
				JComponent.WHEN_IN_FOCUSED_WINDOW);
		HelpContext.setPage(this.getRootPane(), HelpIds.VERSION_HISTORY); // F1
		this.select(StaleBase.Option.NAME_PREVIOUS_LATEST);
		this.pack();
		this.setLocationRelativeTo(null == owner ? null : owner.getWindow());
	}

	@Override
	public String menuDescription(){
		return this.getTitle();
	}

	/** The way chosen with Confirm, or null if the dialog was cancelled or closed. */
	public Answer getAnswer(){
		return this.answer;
	}

	private AbstractAction moveAction(int step){
		return new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event){
				StaleBase.Option[] all = StaleBase.Option.values();
				StaleBase.Option next = all[Math.floorMod(StaleBaseDialog.this.selected.ordinal() + step, all.length)];
				StaleBaseDialog.this.select(next);
				StaleBaseDialog.this.radioButtons.get(next).requestFocusInWindow();
			}
		};
	}

	// shows the option's description, name field and warning; only the selected radio button takes a Tab stop
	private void select(StaleBase.Option option){
		this.selected = option;
		for (Map.Entry<StaleBase.Option, JRadioButton> entry : this.radioButtons.entrySet()) {
			boolean isSelected = entry.getKey() == option;
			entry.getValue().setSelected(isSelected);
			entry.getValue().setFocusable(isSelected);
		}
		boolean latestNamed = this.staleBase.latest().isNamed();
		this.descriptionArea.setText(StaleBase.Option.NAME_PREVIOUS_LATEST == option && latestNamed
				? StaleBaseDialog.ALREADY_NAMED : StaleBaseDialog.EXPLANATIONS.get(option));

		boolean hasName = this.typedNames.containsKey(option);
		this.nameField.label().setVisible(hasName);
		this.nameField.field().setVisible(hasName);
		this.nameField.problemLabel().setVisible(hasName);
		if (hasName) {
			boolean fixed = StaleBase.Option.NAME_PREVIOUS_LATEST == option && latestNamed;
			this.nameField.label().setText(StaleBase.Option.NAME_PREVIOUS_LATEST == option ? "Name for the previous \"Latest\" work:" : "Name for your changes:");
			this.nameField.field().setText(this.typedNames.get(option));
			this.nameField.field().setEditable(!fixed); // it keeps the name it has
			this.nameField.focusAndSelect();
		}

		String warning = switch (option) {
			case SET_ASIDE -> "<html><div style='width:600px'>" + StaleBaseDialog.escape(this.staleBase.setAsideWarning()) + "</div></html>";
			default -> null;
		};
		this.warningLabel.setText(null == warning ? " " : warning);
		this.updateConfirmButton();
		if (this.isDisplayable()) this.pack();
	}

	private void nameChanged(){
		if (this.typedNames.containsKey(this.selected) && this.nameField.field().isEditable()) {
			this.typedNames.put(this.selected, this.nameField.field().getText());
		}
		this.updateConfirmButton();
	}

	private void updateConfirmButton(){
		boolean needsName = this.staleBase.needsName(this.selected);
		boolean usable = !needsName || (null != this.nameField.storedName() && null == this.nameField.problem());
		this.confirmButton.setEnabled(usable);
	}

	private void answerWithSelection(){
		if (!this.confirmButton.isEnabled()) return;
		String name = this.typedNames.containsKey(this.selected) ? VersionNames.toStored(this.typedNames.get(this.selected)) : null;
		this.answer = new Answer(this.selected, name);
		this.dispose();
	}

	private static String escape(String text){
		return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
	}

	/** Shows the dialog over the requester and waits; callable from any thread. Returns null when cancelled. */
	public static Answer ask(Component requester, StaleBase staleBase, String modelName) throws Exception {
		if (SwingUtilities.isEventDispatchThread()) return StaleBaseDialog.askOnSwingThread(requester, staleBase, modelName);
		Answer[] answer = {null};
		SwingUtilities.invokeAndWait(() -> answer[0] = StaleBaseDialog.askOnSwingThread(requester, staleBase, modelName));
		return answer[0];
	}

	private static Answer askOnSwingThread(Component requester, StaleBase staleBase, String modelName){
		StaleBaseDialog dialog = new StaleBaseDialog(LWNamespace.findLWOwnerOrMostRecent(requester), staleBase, modelName, LocalDateTime.now());
		dialog.setVisible(true);
		return dialog.getAnswer();
	}
}
