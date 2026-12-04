package cbit.vcell.client.desktop.biomodel;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.ButtonGroup;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.Scrollable;
import javax.swing.ScrollPaneConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.vcell.model.ssld.SsldUtils;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.ClientTaskManager;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveView;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SimulationContext.Application;

/**
 * The navigator's New Application row: which kind of application (each explained once chosen), its name, and whether it
 * starts empty or as a copy of one of the model's applications (keeping its geometry, or not); then Create.
 */
@SuppressWarnings("serial")
public class NewApplicationPanel extends DocumentEditorSubPanel {
	private static final Map<Application, String> KIND_NAMES = new EnumMap<>(Map.of(
			Application.NETWORK_DETERMINISTIC, GuiConstants.MENU_TEXT_DETERMINISTIC_APPLICATION,
			Application.NETWORK_STOCHASTIC, GuiConstants.MENU_TEXT_STOCHASTIC_APPLICATION,
			Application.RULE_BASED_STOCHASTIC, GuiConstants.MENU_TEXT_RULEBASED_APPLICATION,
			Application.SPRINGSALAD, GuiConstants.MENU_TEXT_SPRINGSALAD_APPLICATION));
	private static final Map<Application, String> KIND_DESCRIPTIONS = new EnumMap<>(Map.of(
			Application.NETWORK_DETERMINISTIC, "Solves the reaction network as differential equations: concentrations change smoothly. "
					+ "Ordinary equations when well mixed, partial ones in a spatial geometry. The usual choice when molecules are plentiful.",
			Application.NETWORK_STOCHASTIC, "Simulates the reaction network one reaction at a time, by chance: for small numbers of "
					+ "molecules, where noise matters. Particles move by diffusion in a spatial geometry.",
			Application.RULE_BASED_STOCHASTIC, "Simulates the model's molecules and reaction rules directly (with NFsim), without "
					+ "generating the reaction network first: for rules whose network would be too large. Not spatial.",
			Application.SPRINGSALAD, "Simulates molecules as linked spheres in three dimensions (with SpringSaLaD): their sites, "
					+ "binding and crowding. Always spatial."));
	private static final String EMPTY_NAME_ERROR = "Give the application a name.";
	private static final int FORM_WIDTH = 560; // at most: wider, its lines are hard to read

	private BioModel bioModel = null;
	private final Map<Application, JRadioButton> kindButtons = new EnumMap<>(Application.class);
	private final Map<Application, JTextArea> kindDescriptions = new EnumMap<>(Application.class);
	private final JTextField nameField = new JTextField(24);
	private final JRadioButton startEmpty = new JRadioButton("Empty");
	private final JRadioButton startAsCopy = new JRadioButton("A copy of");
	private final JComboBox<SimulationContext> copySource = new JComboBox<>();
	private final JCheckBox keepGeometry = new JCheckBox("Keep its geometry");
	private final JLabel copyNote = new JLabel(); // what a copy of another kind leaves behind
	private final JLabel problem = new JLabel(" ");
	private final JButton createButton = new JButton("Create Application");
	private boolean nameEdited = false; // typed by the user: no longer follows the choices
	private boolean settingName = false;

	public NewApplicationPanel() {
		super();
		this.setName("NewApplicationPanel");
		this.setLayout(new BorderLayout());
		JScrollPane scrollPane = new JScrollPane(new WidthCappedView(this.createForm()), ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
		scrollPane.setBorder(BorderFactory.createEmptyBorder());
		this.add(scrollPane, BorderLayout.CENTER);
	}

	/** The model the application is added to; the panel starts over for it. */
	public void setBioModel(BioModel bioModel) {
		this.bioModel = bioModel;
		this.refresh();
	}

	@Override
	protected void onSelectedObjectsChange(Object[] selectedObjects) {
	}

	private JComponent createForm() {
		JPanel form = new JPanel(new GridBagLayout());
		form.setBorder(BorderFactory.createEmptyBorder(12, 16, 12, 16));
		int row = 0;
		form.add(NewApplicationPanel.heading("New Application"), NewApplicationPanel.at(row++, 0, 4));

		form.add(NewApplicationPanel.heading("Kind"), NewApplicationPanel.at(row++, 0, 12));
		ButtonGroup kinds = new ButtonGroup();
		for (Application kind : Application.values()) {
			if (Application.SPRINGSALAD == kind && !SsldUtils.isSsldEnabled()) continue;
			JRadioButton button = new JRadioButton(KIND_NAMES.get(kind));
			button.setName("NewApplicationKind_" + kind.name());
			button.addActionListener(e -> this.kindChosen());
			kinds.add(button);
			this.kindButtons.put(kind, button);
			form.add(button, NewApplicationPanel.at(row++, 0, 2));
			JTextArea description = new JTextArea(KIND_DESCRIPTIONS.get(kind));
			description.setName("NewApplicationKindDescription_" + kind.name());
			description.setLineWrap(true);
			description.setWrapStyleWord(true);
			description.setEditable(false);
			description.setFocusable(false);
			description.setOpaque(false);
			description.setFont(new JLabel().getFont());
			description.setForeground(VCellColors.getDimForeground());
			description.setVisible(false);
			this.kindDescriptions.put(kind, description);
			form.add(description, NewApplicationPanel.at(row++, 24, 2));
		}
		this.kindButtons.get(Application.NETWORK_DETERMINISTIC).setSelected(true);

		form.add(NewApplicationPanel.heading("Name"), NewApplicationPanel.at(row++, 0, 12));
		this.nameField.setName("NewApplicationName");
		this.nameField.getAccessibleContext().setAccessibleName("Name");
		this.nameField.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent e) { NewApplicationPanel.this.nameTyped(); }
			@Override public void removeUpdate(DocumentEvent e) { NewApplicationPanel.this.nameTyped(); }
			@Override public void changedUpdate(DocumentEvent e) { NewApplicationPanel.this.nameTyped(); }
		});
		form.add(this.nameField, NewApplicationPanel.at(row++, 0, 2));

		form.add(NewApplicationPanel.heading("Start from"), NewApplicationPanel.at(row++, 0, 12));
		ButtonGroup starts = new ButtonGroup();
		starts.add(this.startEmpty);
		starts.add(this.startAsCopy);
		this.startEmpty.setName("NewApplicationStartEmpty");
		this.startEmpty.setSelected(true);
		this.startAsCopy.setName("NewApplicationStartAsCopy");
		this.startEmpty.addActionListener(e -> this.choicesChanged());
		this.startAsCopy.addActionListener(e -> this.choicesChanged());
		form.add(this.startEmpty, NewApplicationPanel.at(row++, 0, 2));
		JPanel copyRow = new JPanel(new BorderLayout(6, 0));
		copyRow.setOpaque(false);
		copyRow.add(this.startAsCopy, BorderLayout.WEST);
		this.copySource.setName("NewApplicationCopySource");
		this.copySource.getAccessibleContext().setAccessibleName("Application to copy");
		this.copySource.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
				super.getListCellRendererComponent(list, value, index, selected, focused);
				if (value instanceof SimulationContext simulationContext) this.setText(NewApplicationPanel.describe(simulationContext));
				return this;
			}
		});
		this.copySource.addActionListener(e -> this.choicesChanged());
		copyRow.add(this.copySource, BorderLayout.CENTER);
		form.add(copyRow, NewApplicationPanel.at(row++, 0, 2));
		this.keepGeometry.setName("NewApplicationKeepGeometry");
		this.keepGeometry.setSelected(true);
		this.keepGeometry.addActionListener(e -> this.choicesChanged());
		form.add(this.keepGeometry, NewApplicationPanel.at(row++, 24, 2));
		this.copyNote.setName("NewApplicationCopyNote");
		this.copyNote.setForeground(VCellColors.getDimForeground());
		form.add(this.copyNote, NewApplicationPanel.at(row++, 24, 2));

		this.problem.setName("NewApplicationProblem");
		this.problem.setForeground(VCellColors.getDimForeground());
		form.add(this.problem, NewApplicationPanel.at(row++, 0, 12));
		this.createButton.setName("NewApplicationCreate");
		this.createButton.addActionListener(e -> this.create());
		JPanel buttonRow = new JPanel(new BorderLayout());
		buttonRow.setOpaque(false);
		buttonRow.add(this.createButton, BorderLayout.WEST);
		form.add(buttonRow, NewApplicationPanel.at(row++, 0, 4));

		GridBagConstraints filler = NewApplicationPanel.at(row, 0, 0);
		filler.weighty = 1;
		form.add(new JPanel() {{ this.setOpaque(false); }}, filler);
		this.kindChosen();
		return form;
	}

	// a row of the form, set in from the left, with room above it
	private static GridBagConstraints at(int row, int indent, int spaceAbove) {
		GridBagConstraints constraints = new GridBagConstraints();
		constraints.gridx = 0;
		constraints.gridy = row;
		constraints.weightx = 1;
		constraints.anchor = GridBagConstraints.LINE_START;
		constraints.fill = GridBagConstraints.HORIZONTAL;
		constraints.insets = new Insets(spaceAbove, indent, 0, 0);
		return constraints;
	}

	private static JLabel heading(String text) {
		JLabel heading = new JLabel(text);
		heading.setFont(heading.getFont().deriveFont(java.awt.Font.BOLD));
		return heading;
	}

	// "Spatial (Deterministic, 2D)", for the list of applications to copy
	private static String describe(SimulationContext simulationContext) {
		String kind = KIND_NAMES.getOrDefault(simulationContext.getApplicationType(), "");
		int dimension = simulationContext.getGeometry().getDimension();
		return simulationContext.getName() + "  (" + kind + (dimension > 0 ? ", " + dimension + "D" : "") + ")";
	}

	// the model's applications, to copy; the choices start over
	private void refresh() {
		List<SimulationContext> applications = null == this.bioModel ? List.of() : new ArrayList<>(Arrays.asList(this.bioModel.getSimulationContexts()));
		applications.sort(Comparator.comparing(SimulationContext::getName, String.CASE_INSENSITIVE_ORDER));
		this.copySource.setModel(new DefaultComboBoxModel<>(applications.toArray(new SimulationContext[0])));
		this.startEmpty.setSelected(true);
		this.nameEdited = false;
		this.kindChosen();
	}

	private Application chosenKind() {
		for (Map.Entry<Application, JRadioButton> entry : this.kindButtons.entrySet()) {
			if (entry.getValue().isSelected()) return entry.getKey();
		}
		return Application.NETWORK_DETERMINISTIC;
	}

	private SimulationContext chosenSource() {
		return this.startAsCopy.isSelected() ? (SimulationContext) this.copySource.getSelectedItem() : null;
	}

	// the chosen kind's description, and only its
	private void kindChosen() {
		Application chosen = this.chosenKind();
		for (Map.Entry<Application, JTextArea> entry : this.kindDescriptions.entrySet()) entry.getValue().setVisible(chosen == entry.getKey());
		this.revalidate();
		this.choicesChanged();
	}

	private void nameTyped() {
		if (!this.settingName) this.nameEdited = true;
		this.updateProblem();
	}

	// what the copy can keep, the suggested name, and anything that stops Create
	private void choicesChanged() {
		Application kind = this.chosenKind();
		boolean hasApplications = this.copySource.getItemCount() > 0;
		this.startAsCopy.setEnabled(hasApplications);
		if (!hasApplications) this.startEmpty.setSelected(true);
		this.copySource.setEnabled(this.startAsCopy.isSelected());
		SimulationContext source = this.chosenSource();
		boolean spatialSource = null != source && source.getGeometry().getDimension() > 0;
		// network-free applications aren't spatial, and SpringSaLaD ones always are
		this.keepGeometry.setVisible(this.startAsCopy.isSelected());
		this.keepGeometry.setEnabled(spatialSource && Application.RULE_BASED_STOCHASTIC != kind && Application.SPRINGSALAD != kind);
		if (Application.RULE_BASED_STOCHASTIC == kind || !spatialSource) this.keepGeometry.setSelected(false);
		if (Application.SPRINGSALAD == kind && spatialSource) this.keepGeometry.setSelected(true);
		boolean otherKind = null != source && source.getApplicationType() != kind;
		this.copyNote.setText(otherKind ? "Its simulations aren't copied: they're only copied to the same kind." : "");
		this.copyNote.setVisible(otherKind);
		if (!this.nameEdited) this.suggestName(source);
		this.updateProblem();
	}

	private void suggestName(SimulationContext source) {
		if (null == this.bioModel) return;
		String name = null == source ? this.bioModel.getFreeSimulationContextName() : this.freeName("Copy of " + source.getName());
		this.settingName = true;
		try {
			this.nameField.setText(name);
		} finally {
			this.settingName = false;
		}
	}

	private String freeName(String baseName) {
		String name = baseName;
		for (int count = 1; null != this.bioModel.getSimulationContext(name); count++) name = baseName + " " + count;
		return name;
	}

	// why Create can't be done now, or nothing
	private String currentProblem() {
		if (null == this.bioModel) return "No model.";
		String name = this.nameField.getText().strip();
		if (name.isEmpty()) return EMPTY_NAME_ERROR;
		if (null != this.bioModel.getSimulationContext(name)) return "There's already an application named “" + name + "”.";
		Application kind = this.chosenKind();
		SimulationContext source = this.chosenSource();
		if (Application.RULE_BASED_STOCHASTIC == kind && this.bioModel.getModel().getRbmModelContainer().getMolecularTypeList().isEmpty()) {
			return "Network-free applications need molecules: add some under Physiology > Molecules.";
		}
		if (Application.SPRINGSALAD == kind && null != source && source.getGeometry().getDimension() == 0) {
			return "SpringSaLaD applications are spatial: copy a spatial application, or start empty.";
		}
		return null;
	}

	private void updateProblem() {
		String problem = this.currentProblem();
		this.problem.setText(null == problem ? " " : problem);
		this.createButton.setEnabled(null == problem);
	}

	// as the New Application menu and Copy As do, then renamed as asked, and shown
	private void create() {
		if (null != this.currentProblem()) return;
		String name = this.nameField.getText().strip();
		SimulationContext source = this.chosenSource();
		Application kind = this.chosenKind();
		AsynchClientTask[] making = null == source ? ClientTaskManager.newApplication(this, this.bioModel, kind)
				: ClientTaskManager.copyApplication(this, this.bioModel, source, this.keepGeometry.isSelected(), kind);
		AsynchClientTask[] tasks = Arrays.copyOf(making, making.length + 1);
		tasks[making.length] = new AsynchClientTask("showing the new application", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				SimulationContext created = (SimulationContext) hashTable.get("newSimulationContext");
				if (null == created) return;
				if (!name.equals(created.getName())) created.setName(name);
				NewApplicationPanel.this.refresh();
				NewApplicationPanel.this.setActiveView(new ActiveView(created, null, null)); // the navigator, on the new application
			}
		};
		ClientTaskDispatcher.dispatch(this, new Hashtable<>(), tasks, false);
	}

	// The form in the scroll pane: as wide as the pane, up to FORM_WIDTH, at the left; as tall as it is at that width
	private static final class WidthCappedView extends JPanel implements Scrollable {
		private final JComponent form;

		WidthCappedView(JComponent form) {
			super(null);
			this.form = form;
			this.add(form);
		}

		private int formWidth() {
			int available = this.getParent() instanceof javax.swing.JViewport viewport ? viewport.getWidth() : this.getWidth();
			return Math.max(0, Math.min(FORM_WIDTH, available));
		}

		@Override
		public void doLayout() {
			int width = this.formWidth();
			this.form.setSize(width, Short.MAX_VALUE); // so the descriptions wrap at this width before measuring
			this.form.setBounds(0, 0, width, this.form.getPreferredSize().height);
		}

		@Override
		public java.awt.Dimension getPreferredSize() {
			int width = this.formWidth();
			this.form.setSize(width, Short.MAX_VALUE);
			return new java.awt.Dimension(width, this.form.getPreferredSize().height);
		}

		@Override public java.awt.Dimension getPreferredScrollableViewportSize() { return this.getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) { return 16; }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) { return visible.height; }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }
		@Override public boolean getScrollableTracksViewportHeight() { return this.getParent() instanceof javax.swing.JViewport viewport && viewport.getHeight() > this.getPreferredSize().height; }
	}
}
