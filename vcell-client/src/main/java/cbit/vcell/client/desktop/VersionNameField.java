package cbit.vcell.client.desktop;

import cbit.vcell.client.laf.VCellColors;
import org.vcell.client.versions.VersionNames;

import javax.swing.JLabel;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;

/**
 * A version name's text field, with its label and the line that says what is wrong with the name. Typing and pasting
 * stop at {@link VersionNames#MAX_LENGTH} UTF-16 units, so the name always fits. An empty field is a problem: wherever
 * the desktop asks for a version's name, it needs one.
 */
public final class VersionNameField {
	private final JTextField field = new JTextField(30);
	private final JLabel label;
	private final JLabel problemLabel = new JLabel(" "); // a space keeps its height while there's no problem

	/**
	 * @param labelText     the field's label, e.g. "Version name:"
	 * @param suggestedName what the field starts with, or null
	 * @param name          the developer name, for tests and the debug bridge
	 */
	public VersionNameField(String labelText, String suggestedName, String name){
		this.label = new JLabel(labelText);
		this.label.setLabelFor(this.field);
		this.label.setToolTipText(VersionNames.FIELD_TOOLTIP);
		this.field.setToolTipText(VersionNames.FIELD_TOOLTIP);
		this.field.setName(name);
		this.problemLabel.setName(name + "Problem");
		this.problemLabel.setForeground(VCellColors.getErrorForeground());
		((AbstractDocument) this.field.getDocument()).setDocumentFilter(new LengthCap());
		if (null != suggestedName) this.field.setText(suggestedName);
		this.onChange(this::showProblem);
	}

	public JTextField field(){
		return this.field;
	}

	public JLabel label(){
		return this.label;
	}

	public JLabel problemLabel(){
		return this.problemLabel;
	}

	/** Runs whenever the text changes. */
	public void onChange(Runnable listener){
		this.field.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent event){ listener.run(); }
			@Override public void removeUpdate(DocumentEvent event){ listener.run(); }
			@Override public void changedUpdate(DocumentEvent event){ listener.run(); }
		});
	}

	/** What to store, or null while the field is empty. */
	public String storedName(){
		return VersionNames.toStored(this.field.getText());
	}

	/** Why the name can't be stored, or null. */
	public String problem(){
		return VersionNames.findProblem(this.field.getText());
	}

	/** Puts the caret in the field with all of it selected, so typing replaces the suggestion. */
	public void focusAndSelect(){
		SwingUtilities.invokeLater(() -> {
			this.field.requestFocusInWindow();
			this.field.selectAll();
		});
	}

	public void setEnabled(boolean enabled){
		this.field.setEnabled(enabled);
		this.label.setEnabled(enabled);
	}

	private void showProblem(){
		String problem = this.problem();
		this.problemLabel.setText(null == problem ? " " : problem);
		this.field.getAccessibleContext().setAccessibleDescription(problem); // read out with the field
	}

	// keeps the text within MAX_LENGTH, cutting a paste short rather than refusing it
	private static final class LengthCap extends DocumentFilter {
		@Override
		public void insertString(FilterBypass bypass, int offset, String text, AttributeSet attributes) throws BadLocationException {
			this.replace(bypass, offset, 0, text, attributes);
		}

		@Override
		public void replace(FilterBypass bypass, int offset, int length, String text, AttributeSet attributes) throws BadLocationException {
			if (null == text) text = "";
			int room = VersionNames.MAX_LENGTH - (bypass.getDocument().getLength() - length);
			if (room < text.length()) {
				int cut = Math.max(0, room);
				// never split a character made of two UTF-16 units
				if (0 < cut && Character.isHighSurrogate(text.charAt(cut - 1))) cut--;
				text = text.substring(0, cut);
			}
			super.replace(bypass, offset, length, text, attributes);
		}
	}
}
