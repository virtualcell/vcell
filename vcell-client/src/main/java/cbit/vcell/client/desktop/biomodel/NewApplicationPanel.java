package cbit.vcell.client.desktop.biomodel;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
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
import java.util.function.Consumer;
import java.util.function.Supplier;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.JCheckBox;
import javax.swing.DefaultComboBoxModel;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JViewport;
import javax.swing.ScrollPaneConstants;
import javax.swing.Scrollable;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import org.vcell.documentation.HelpButton;
import org.vcell.documentation.HelpIds;
import org.vcell.model.ssld.SsldUtils;
import org.vcell.util.document.User;
import org.vcell.util.document.Version;
import org.vcell.util.gui.DialogUtils;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.client.ClientTaskManager;
import cbit.vcell.client.constants.GuiConstants;
import cbit.vcell.client.desktop.biomodel.SelectionManager.ActiveView;
import cbit.vcell.client.laf.VCellColors;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.geometry.Geometry;
import cbit.vcell.geometry.GeometryThumbnailImageFactoryAWT;
import cbit.vcell.mapping.MathMappingCallbackTaskAdapter;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SimulationContext.MathMappingCallback;
import cbit.vcell.mapping.SimulationContext.NetworkGenerationRequirements;
import cbit.vcell.mapping.SimulationContext.Application;
import cbit.vcell.math.ProblemRequirements;
import cbit.vcell.solver.LangevinSimulationOptions;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationOwner;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.solver.SolverTaskDescription;
import cbit.vcell.solver.TimeBounds;

/**
 * The navigator's New Application row, in three columns. At the left its name, its kind, what it starts from (empty, or
 * a copy of one of the model's applications) and its geometry. In the middle the chosen kind explained, whether it's
 * spatial, and what the choices will do; below, a first simulation for it, and its solver. At the right its warnings and, below, its
 * errors, which keep Create, at the bottom right, from being pressed.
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
					+ "binding and crowding. Always spatial, in a geometry of its own."));
	private static final int LEFT_WIDTH = 320, MIDDLE_WIDTH = 300, RIGHT_WIDTH = 280, COLUMN_GAP = 24; // the columns, at most
	private static final String BULLET = "\u2022 ", NONE = "None";

	/** Where the new application's geometry comes from. */
	private enum GeometrySource { NONE, COPIED, OTHER_APPLICATION, DATABASE }

	private BioModel bioModel = null;
	private Consumer<SimulationContext> databaseGeometryChooser = simulationContext -> {};
	private final JTextField nameField = new JTextField(20);
	private final Map<Application, JRadioButton> kindButtons = new EnumMap<>(Application.class);
	private final JRadioButton startEmpty = new JRadioButton("Empty");
	private final JRadioButton startAsCopy = new JRadioButton("A copy of");
	private final JComboBox<SimulationContext> copySource = NewApplicationPanel.applicationChooser("NewApplicationCopySource", "Application to copy");
	private final Map<GeometrySource, JRadioButton> geometryButtons = new EnumMap<>(GeometrySource.class);
	private final JComboBox<SimulationContext> geometrySource = NewApplicationPanel.applicationChooser("NewApplicationGeometrySource", "Application whose geometry to use");
	private final JLabel kindHeading = NewApplicationPanel.heading("");
	private final JTextArea kindDescription = NewApplicationPanel.paragraph("NewApplicationKindDescription");
	private final JTextArea notes = NewApplicationPanel.paragraph("NewApplicationNotes"); // what the choices will do
	private final JTextArea warningsText = NewApplicationPanel.paragraph("NewApplicationWarnings"); // what they'll do that may not be wanted
	private final JTextArea errorsText = NewApplicationPanel.paragraph("NewApplicationErrors"); // why Create can't be done
	private final JLabel spatialHeading = NewApplicationPanel.heading(""); // "Spatial (2D)", or "Non-Spatial (Compartmental)"
	private final JTextArea spatialText = NewApplicationPanel.paragraph("NewApplicationSpatialText"); // why
	private final JCheckBox addSimulation = new JCheckBox("Add a simulation", true);
	private final JTextField simulationName = new JTextField(14);
	private final JTextField endTime = new JTextField("1.0", 8);
	private final JLabel timeUnit = new JLabel("s");
	private final JComboBox<SolverDescription> solverChooser = new JComboBox<>();
	private final JTextArea simulationNote = NewApplicationPanel.paragraph("NewApplicationSimulationNote"); // why it can't be added
	private boolean simulationNameEdited = false;
	private boolean endTimeEdited = false;
	private final JButton createButton = new JButton("Create Application");
	private final JButton saveAsButton = new JButton("Save As...");
	private Supplier<User> user = () -> null; // who's signed in
	private Runnable saveAs = () -> {};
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
		if (!SwingUtilities.isEventDispatchThread()) {
			// adding an application fires the navigator's changes on a worker thread, and its New Application row,
			// chosen again, lands here: a form changed off the event thread can deadlock with its painting
			SwingUtilities.invokeLater(() -> this.setBioModel(bioModel));
			return;
		}
		this.bioModel = bioModel;
		this.refresh();
	}

	/** Who's signed in, to tell whether the model is theirs: only their own can have applications added. */
	public void setUserSupplier(Supplier<User> user) {
		this.user = null == user ? () -> null : user;
	}

	/** What saves the model as the user's own (Save As), offered while it's someone else's. */
	public void setSaveAs(Runnable saveAs) {
		this.saveAs = null == saveAs ? () -> {} : saveAs;
	}

	/** What asks for a geometry from a model in the database, and puts it on the new application, once it's created. */
	public void setDatabaseGeometryChooser(Consumer<SimulationContext> chooser) {
		this.databaseGeometryChooser = null == chooser ? simulationContext -> {} : chooser;
	}

	@Override
	protected void onSelectedObjectsChange(Object[] selectedObjects) {
	}

	// the three columns: the choices at the left, beside two rows at the right, lined up across, of the kind explained
	// and the warnings, then the first simulation and the errors; under those, Create at the right
	private JComponent createForm() {
		JPanel form = new JPanel(new GridBagLayout());
		form.setBorder(BorderFactory.createEmptyBorder(8, 16, 8, 16));
		GridBagConstraints left = NewApplicationPanel.cell(0, 0, GridBagConstraints.HORIZONTAL, 0);
		left.gridheight = 3; // beside Create too
		left.weighty = 0; // the spare height to the right two columns' rows
		form.add(this.createChoices(), left);
		form.add(this.createExplanations(), NewApplicationPanel.cell(1, 0, GridBagConstraints.HORIZONTAL, COLUMN_GAP));
		JComponent warnings = NewApplicationPanel.box(RIGHT_WIDTH, NewApplicationPanel.heading("Warnings"), this.warningsText);
		warnings.setName("NewApplicationWarningsBox");
		form.add(warnings, NewApplicationPanel.cell(2, 0, GridBagConstraints.BOTH, COLUMN_GAP));
		GridBagConstraints simulation = NewApplicationPanel.cell(1, 1, GridBagConstraints.BOTH, COLUMN_GAP);
		simulation.insets.top = 12;
		form.add(this.createSimulationBox(), simulation);
		JComponent errors = NewApplicationPanel.box(RIGHT_WIDTH, NewApplicationPanel.heading("Errors"), this.errorsText);
		errors.setName("NewApplicationErrorsBox");
		GridBagConstraints errorsCell = NewApplicationPanel.cell(2, 1, GridBagConstraints.BOTH, COLUMN_GAP);
		errorsCell.insets.top = 12;
		form.add(errors, errorsCell);
		GridBagConstraints create = new GridBagConstraints();
		create.gridx = 1;
		create.gridy = 2;
		create.gridwidth = 2;
		create.anchor = GridBagConstraints.LAST_LINE_END;
		create.insets = new Insets(10, 0, 0, 0);
		this.createButton.setName("NewApplicationCreate");
		this.createButton.addActionListener(e -> this.create());
		this.saveAsButton.setName("NewApplicationSaveAs");
		this.saveAsButton.setToolTipText("Saves a copy of this model as your own, to add applications to");
		this.saveAsButton.addActionListener(e -> this.saveAs.run());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 6, 0));
		buttons.setOpaque(false);
		buttons.add(this.saveAsButton);
		buttons.add(this.createButton);
		form.add(buttons, create);
		this.kindChosen();
		return form;
	}

	// name, kind, start from, geometry
	private JComponent createChoices() {
		JPanel choices = NewApplicationPanel.column();
		choices.add(NewApplicationPanel.heading("Name"));
		this.nameField.setName("NewApplicationName");
		this.nameField.getAccessibleContext().setAccessibleName("Name");
		NewApplicationPanel.onEdit(this.nameField, this::nameTyped);
		choices.add(NewApplicationPanel.row(this.nameField));

		choices.add(NewApplicationPanel.sectionHeading("Kind"));
		ButtonGroup kinds = new ButtonGroup();
		for (Application kind : Application.values()) {
			if (Application.SPRINGSALAD == kind && !SsldUtils.isSsldEnabled()) continue;
			JRadioButton button = new JRadioButton(KIND_NAMES.get(kind));
			button.setName("NewApplicationKind_" + kind.name());
			button.addActionListener(e -> this.kindChosen());
			kinds.add(button);
			this.kindButtons.put(kind, button);
			choices.add(NewApplicationPanel.row(button));
		}
		this.kindButtons.get(Application.NETWORK_DETERMINISTIC).setSelected(true);

		choices.add(NewApplicationPanel.sectionHeading("Start from"));
		ButtonGroup starts = new ButtonGroup();
		for (JRadioButton start : List.of(this.startEmpty, this.startAsCopy)) {
			starts.add(start);
			start.addActionListener(e -> this.choicesChanged());
		}
		this.startEmpty.setName("NewApplicationStartEmpty");
		this.startAsCopy.setName("NewApplicationStartAsCopy");
		this.startEmpty.setSelected(true);
		this.copySource.addActionListener(e -> this.choicesChanged());
		choices.add(NewApplicationPanel.row(this.startEmpty));
		choices.add(NewApplicationPanel.row(this.startAsCopy, this.copySource));

		HelpButton geometryHelp = HelpButton.forPage("NewApplicationGeometryHelp", "the new application's geometry", HelpIds.GEOMETRY);
		geometryHelp.setExplanation("<html>To draw a new geometry, or make one from images,<br>use the application's Geometry tab once it's created.</html>");
		geometryHelp.setLeadingGap(4);
		choices.add(NewApplicationPanel.sectionHeading("Geometry", geometryHelp));
		ButtonGroup geometries = new ButtonGroup();
		Map<GeometrySource, String> labels = Map.of(GeometrySource.NONE, "None (Non-Spatial)", GeometrySource.COPIED, "Copy from original",
				GeometrySource.OTHER_APPLICATION, "From application...", GeometrySource.DATABASE, "From a model in the database...");
		for (GeometrySource source : GeometrySource.values()) {
			JRadioButton button = new JRadioButton(labels.get(source));
			button.setName("NewApplicationGeometry_" + source.name());
			button.addActionListener(e -> this.choicesChanged());
			geometries.add(button);
			this.geometryButtons.put(source, button);
			choices.add(GeometrySource.OTHER_APPLICATION == source ? NewApplicationPanel.row(button, this.geometrySource) : NewApplicationPanel.row(button));
		}
		this.geometryButtons.get(GeometrySource.NONE).setSelected(true);
		this.geometrySource.addActionListener(e -> this.choicesChanged());
		return NewApplicationPanel.capped(choices, LEFT_WIDTH);
	}

	// the chosen kind explained, then the notes on the choices
	private JComponent createExplanations() {
		JPanel explanations = NewApplicationPanel.column();
		this.kindHeading.setName("NewApplicationKindHeading");
		explanations.add(NewApplicationPanel.row(this.kindHeading));
		explanations.add(Box.createVerticalStrut(4));
		explanations.add(this.kindDescription);
		explanations.add(Box.createVerticalStrut(8));
		this.spatialHeading.setName("NewApplicationSpatialHeading");
		explanations.add(NewApplicationPanel.row(this.spatialHeading)); // what the geometry chosen makes it
		explanations.add(Box.createVerticalStrut(2));
		explanations.add(this.spatialText);
		explanations.add(Box.createVerticalStrut(8));
		explanations.add(this.notes);
		this.notes.setForeground(UIManager.getColor("Label.foreground"));
		return NewApplicationPanel.capped(explanations, MIDDLE_WIDTH);
	}

	// a first simulation for it: whether to add one, its name, and how long it runs
	private JComponent createSimulationBox() {
		this.addSimulation.setName("NewApplicationAddSimulation");
		this.addSimulation.setFont(this.addSimulation.getFont().deriveFont(Font.BOLD));
		this.addSimulation.addActionListener(e -> this.updateNotes());
		this.simulationName.setName("NewApplicationSimulationName");
		this.simulationName.getAccessibleContext().setAccessibleName("Simulation name");
		this.endTime.setName("NewApplicationEndTime");
		this.endTime.getAccessibleContext().setAccessibleName("Simulation end time");
		NewApplicationPanel.onEdit(this.simulationName, () -> {
			if (this.settingName) return; // the panel's own suggestion, mid-update
			this.simulationNameEdited = true;
			this.updateNotes();
		});
		NewApplicationPanel.onEdit(this.endTime, () -> {
			if (this.settingName) return; // the kind's suggestion, mid-update
			this.endTimeEdited = true;
			this.updateNotes();
		});
		this.solverChooser.setName("NewApplicationSolver");
		this.solverChooser.getAccessibleContext().setAccessibleName("Simulation solver");
		this.solverChooser.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
				super.getListCellRendererComponent(list, value, index, selected, focused);
				if (value instanceof SolverDescription solver) this.setText(solver.getDisplayLabel());
				return this;
			}
		});
		this.solverChooser.addActionListener(e -> this.solverChooser.setToolTipText(
				this.solverChooser.getSelectedItem() instanceof SolverDescription solver ? solver.getDisplayLabel() : null));
		JLabel nameLabel = new JLabel("Name"), endLabel = new JLabel("End time"), solverLabel = new JLabel("Solver");
		nameLabel.setLabelFor(this.simulationName);
		endLabel.setLabelFor(this.endTime);
		solverLabel.setLabelFor(this.solverChooser);
		int labelWidth = Math.max(solverLabel.getPreferredSize().width, Math.max(nameLabel.getPreferredSize().width, endLabel.getPreferredSize().width));
		for (JLabel label : List.of(nameLabel, endLabel, solverLabel)) label.setPreferredSize(new Dimension(labelWidth, label.getPreferredSize().height));
		JPanel timeAndUnit = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
		timeAndUnit.setOpaque(false);
		timeAndUnit.add(this.endTime);
		timeAndUnit.add(this.timeUnit);
		JPanel inside = NewApplicationPanel.column();
		inside.add(NewApplicationPanel.row(this.addSimulation));
		inside.add(Box.createVerticalStrut(6));
		inside.add(NewApplicationPanel.row(nameLabel, this.simulationName));
		inside.add(Box.createVerticalStrut(4));
		inside.add(NewApplicationPanel.row(endLabel, timeAndUnit));
		inside.add(Box.createVerticalStrut(4));
		inside.add(NewApplicationPanel.row(solverLabel, this.solverChooser));
		inside.add(Box.createVerticalStrut(8));
		inside.add(this.simulationNote);
		JComponent box = NewApplicationPanel.frame(MIDDLE_WIDTH, inside);
		box.setName("NewApplicationSimulation");
		return box;
	}

	private static void onEdit(JTextField field, Runnable edited) {
		field.getDocument().addDocumentListener(new DocumentListener() {
			@Override public void insertUpdate(DocumentEvent e) { edited.run(); }
			@Override public void removeUpdate(DocumentEvent e) { edited.run(); }
			@Override public void changedUpdate(DocumentEvent e) { edited.run(); }
		});
	}

	// a heading and its text, framed
	private static JComponent box(int width, JLabel heading, JTextArea text) {
		JPanel inside = NewApplicationPanel.column();
		inside.add(NewApplicationPanel.row(heading));
		inside.add(Box.createVerticalStrut(4));
		inside.add(text);
		return NewApplicationPanel.frame(width, inside);
	}

	private static JComponent frame(int width, JComponent inside) {
		FramedBox box = new FramedBox(width);
		box.add(inside, BorderLayout.NORTH);
		return box;
	}

	// a panel in a thin frame: the text's color, mostly faded into the background, whatever the theme
	private static final class FramedBox extends JPanel {
		private final int width;

		FramedBox(int width) {
			super(new BorderLayout());
			this.width = width;
			this.setOpaque(false);
			this.setBorder(BorderFactory.createEmptyBorder(9, 11, 9, 11));
		}

		@Override
		public Dimension getPreferredSize() {
			return new Dimension(this.width, super.getPreferredSize().height); // its column's, whatever its contents'
		}

		@Override
		protected void paintBorder(Graphics graphics) {
			Color text = UIManager.getColor("Label.foreground"), background = UIManager.getColor("Panel.background");
			if (null == text || null == background) return;
			graphics.setColor(VCellColors.blend(text, background, VCellColors.isDark(background) ? 0.7f : 0.6f));
			graphics.drawRect(0, 0, this.getWidth() - 1, this.getHeight() - 1);
		}
	}

	// a cell of the right two columns' rows, taking a share of any spare height
	private static GridBagConstraints cell(int x, int y, int fill, int leftGap) {
		GridBagConstraints cell = new GridBagConstraints();
		cell.gridx = x;
		cell.gridy = y;
		cell.anchor = GridBagConstraints.FIRST_LINE_START;
		cell.fill = fill;
		cell.weightx = 1;
		cell.weighty = 1;
		cell.insets = new Insets(0, leftGap, 0, 0);
		return cell;
	}

	private static JPanel column() {
		JPanel column = new JPanel();
		column.setLayout(new BoxLayout(column, BoxLayout.Y_AXIS));
		column.setOpaque(false);
		return column;
	}

	// components side by side, at the left of the column
	private static JComponent row(JComponent... components) {
		JPanel row = new JPanel(new BorderLayout(6, 0));
		row.setOpaque(false);
		row.add(components[0], 1 == components.length && components[0] instanceof JTextField ? BorderLayout.CENTER : BorderLayout.WEST);
		if (components.length > 1) row.add(components[1], BorderLayout.CENTER);
		row.setAlignmentX(Component.LEFT_ALIGNMENT);
		row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
		return row;
	}

	// a column no wider than it should be
	private static JComponent capped(JComponent column, int width) {
		JPanel holder = new JPanel(new BorderLayout()) {
			@Override
			public Dimension getPreferredSize() {
				return new Dimension(width, super.getPreferredSize().height);
			}
		};
		holder.setOpaque(false);
		holder.add(column, BorderLayout.NORTH);
		return holder;
	}

	private static JLabel heading(String text) {
		JLabel heading = new JLabel(text);
		heading.setFont(heading.getFont().deriveFont(Font.BOLD));
		heading.setAlignmentX(Component.LEFT_ALIGNMENT);
		return heading;
	}

	private static JComponent sectionHeading(String text, JComponent... after) {
		JPanel section = new JPanel(new FlowLayout(FlowLayout.LEADING, 0, 0));
		section.setOpaque(false);
		section.setBorder(BorderFactory.createEmptyBorder(10, 0, 2, 0));
		section.add(NewApplicationPanel.heading(text));
		for (JComponent component : after) section.add(component);
		section.setAlignmentX(Component.LEFT_ALIGNMENT);
		section.setMaximumSize(new Dimension(Integer.MAX_VALUE, section.getPreferredSize().height));
		return section;
	}

	// wrapping text, read-only, in the label font
	private static JTextArea paragraph(String name) {
		JTextArea paragraph = new JTextArea();
		paragraph.setName(name);
		paragraph.setLineWrap(true);
		paragraph.setWrapStyleWord(true);
		paragraph.setEditable(false);
		paragraph.setFocusable(false);
		paragraph.setOpaque(false);
		paragraph.setFont(new JLabel().getFont());
		paragraph.setForeground(NewApplicationPanel.secondaryColor());
		paragraph.setAlignmentX(Component.LEFT_ALIGNMENT);
		return paragraph;
	}

	private static JComboBox<SimulationContext> applicationChooser(String name, String accessibleName) {
		JComboBox<SimulationContext> chooser = new JComboBox<>();
		chooser.setName(name);
		chooser.getAccessibleContext().setAccessibleName(accessibleName);
		chooser.setRenderer(new DefaultListCellRenderer() {
			@Override
			public Component getListCellRendererComponent(JList<?> list, Object value, int index, boolean selected, boolean focused) {
				super.getListCellRendererComponent(list, value, index, selected, focused);
				if (value instanceof SimulationContext simulationContext) this.setText(NewApplicationPanel.describe(simulationContext));
				return this;
			}
		});
		return chooser;
	}

	// "Spatial  (Deterministic, 2D)", for the lists of applications
	private static String describe(SimulationContext simulationContext) {
		String kind = KIND_NAMES.getOrDefault(simulationContext.getApplicationType(), "");
		int dimension = simulationContext.getGeometry().getDimension();
		return simulationContext.getName() + "  (" + kind + (dimension > 0 ? ", " + dimension + "D" : "") + ")";
	}

	private static boolean isSpatial(SimulationContext simulationContext) {
		return null != simulationContext && simulationContext.getGeometry().getDimension() > 0;
	}

	// the model's applications, to copy, and its spatial ones, for their geometry; the choices start over
	private void refresh() {
		List<SimulationContext> applications = null == this.bioModel ? new ArrayList<>() : new ArrayList<>(Arrays.asList(this.bioModel.getSimulationContexts()));
		applications.sort(Comparator.comparing(SimulationContext::getName, String.CASE_INSENSITIVE_ORDER));
		this.copySource.setModel(new DefaultComboBoxModel<>(applications.toArray(new SimulationContext[0])));
		SimulationContext[] spatial = applications.stream().filter(NewApplicationPanel::isSpatial).toArray(SimulationContext[]::new);
		this.geometrySource.setModel(new DefaultComboBoxModel<>(spatial));
		this.startEmpty.setSelected(true);
		this.geometryButtons.get(GeometrySource.NONE).setSelected(true);
		this.nameEdited = false;
		this.simulationNameEdited = false;
		this.endTimeEdited = false;
		this.addSimulation.setSelected(true);
		this.solverChooser.setModel(new DefaultComboBoxModel<>());
		this.timeUnit.setText(null == this.bioModel ? "s" : this.bioModel.getModel().getUnitSystem().getTimeUnit().getSymbol());
		this.kindChosen();
	}

	private Application chosenKind() {
		for (Map.Entry<Application, JRadioButton> entry : this.kindButtons.entrySet()) {
			if (entry.getValue().isSelected()) return entry.getKey();
		}
		return Application.NETWORK_DETERMINISTIC;
	}

	private SimulationContext chosenCopySource() {
		return this.startAsCopy.isSelected() ? (SimulationContext) this.copySource.getSelectedItem() : null;
	}

	private GeometrySource chosenGeometry() {
		for (Map.Entry<GeometrySource, JRadioButton> entry : this.geometryButtons.entrySet()) {
			if (entry.getValue().isSelected() && entry.getValue().isEnabled()) return entry.getKey();
		}
		return GeometrySource.NONE;
	}

	private void kindChosen() {
		Application kind = this.chosenKind();
		this.kindHeading.setText(KIND_NAMES.get(kind));
		this.kindDescription.setText(KIND_DESCRIPTIONS.get(kind));
		this.choicesChanged();
	}

	private void nameTyped() {
		if (!this.settingName) this.nameEdited = true;
		this.updateNotes();
	}

	// what applies now (a network-free application has no geometry; a SpringSaLaD one brings its own, unless copied),
	// the suggested name, and the notes
	private void choicesChanged() {
		Application kind = this.chosenKind();
		boolean hasApplications = this.copySource.getItemCount() > 0;
		this.startAsCopy.setEnabled(hasApplications);
		if (!hasApplications) this.startEmpty.setSelected(true);
		this.copySource.setEnabled(this.startAsCopy.isSelected());
		SimulationContext copied = this.chosenCopySource();
		boolean geometryChoosable = Application.RULE_BASED_STOCHASTIC != kind && Application.SPRINGSALAD != kind;
		this.geometryButtons.get(GeometrySource.NONE).setEnabled(geometryChoosable || Application.RULE_BASED_STOCHASTIC == kind);
		this.geometryButtons.get(GeometrySource.COPIED).setEnabled(NewApplicationPanel.isSpatial(copied) && Application.RULE_BASED_STOCHASTIC != kind);
		this.geometryButtons.get(GeometrySource.OTHER_APPLICATION).setEnabled(geometryChoosable && this.geometrySource.getItemCount() > 0);
		this.geometryButtons.get(GeometrySource.DATABASE).setEnabled(geometryChoosable);
		if (Application.SPRINGSALAD == kind && NewApplicationPanel.isSpatial(copied)) this.geometryButtons.get(GeometrySource.COPIED).setSelected(true);
		if (!this.geometryButtons.get(this.selectedGeometryButton()).isEnabled()) this.geometryButtons.get(GeometrySource.NONE).setSelected(true);
		this.geometrySource.setEnabled(GeometrySource.OTHER_APPLICATION == this.chosenGeometry());
		if (!this.nameEdited) this.suggestName(copied);
		this.updateNotes();
	}

	private GeometrySource selectedGeometryButton() {
		for (Map.Entry<GeometrySource, JRadioButton> entry : this.geometryButtons.entrySet()) {
			if (entry.getValue().isSelected()) return entry.getKey();
		}
		return GeometrySource.NONE;
	}

	private void suggestName(SimulationContext copied) {
		if (null == this.bioModel) return;
		String name = null == copied ? this.bioModel.getFreeSimulationContextName() : this.freeName("Copy of " + copied.getName());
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

	// what stops Create, if anything
	private List<String> problems() {
		List<String> problems = new ArrayList<>();
		if (null == this.bioModel) return List.of("No model.");
		String owner = this.othersOwner();
		if (null != owner) problems.add("This model is " + owner + "'s: save a copy of your own (Save As), then add the application to that.");
		String name = this.nameField.getText().strip();
		if (name.isEmpty()) problems.add("Give the application a name.");
		else if (null != this.bioModel.getSimulationContext(name)) problems.add("There's already an application named “" + name + "”.");
		Application kind = this.chosenKind();
		SimulationContext copied = this.chosenCopySource();
		if (Application.RULE_BASED_STOCHASTIC == kind && this.bioModel.getModel().getRbmModelContainer().getMolecularTypeList().isEmpty()) {
			problems.add("Network-free applications need molecules: add some under Physiology > Molecules.");
		}
		if (Application.SPRINGSALAD == kind && null != copied && !NewApplicationPanel.isSpatial(copied)) {
			problems.add("SpringSaLaD applications are spatial: copy a spatial application, or start empty.");
		}
		if (!this.isAddingSimulation()) return problems;
		String simulationName = this.simulationName.getText().strip();
		if (simulationName.isEmpty()) problems.add("Give the simulation a name.");
		else if (Arrays.stream(this.bioModel.getSimulations()).anyMatch(simulation -> simulation.getName().equals(simulationName))) {
			problems.add("There's already a simulation named “" + simulationName + "”.");
		}
		if (Double.isNaN(this.chosenEndTime())) problems.add("The simulation's end time must be a number greater than 0.");
		return problems;
	}

	// a simulation can be added only once its structures are mapped: not to another application's geometry, or one
	// from the database, which start unmapped
	private boolean canAddSimulation() {
		GeometrySource geometry = this.chosenGeometry();
		return GeometrySource.OTHER_APPLICATION != geometry && GeometrySource.DATABASE != geometry;
	}

	private boolean isAddingSimulation() {
		return this.addSimulation.isSelected() && this.canAddSimulation();
	}

	// the end time typed, or NaN if it isn't a number greater than 0
	private double chosenEndTime() {
		try {
			double end = Double.parseDouble(this.endTime.getText().strip());
			return end > 0 && Double.isFinite(end) ? end : Double.NaN;
		} catch (NumberFormatException e) {
			return Double.NaN;
		}
	}

	private String freeSimulationName() {
		List<String> taken = null == this.bioModel ? List.of() : Arrays.stream(this.bioModel.getSimulations()).map(Simulation::getName).toList();
		for (int number = 0; ; number++) {
			String name = SimulationOwner.DEFAULT_SIM_NAME_PREFIX + number;
			if (!taken.contains(name)) return name;
		}
	}

	private void updateSimulationBox() {
		boolean possible = this.canAddSimulation();
		this.addSimulation.setEnabled(possible);
		this.simulationName.setEnabled(this.isAddingSimulation());
		this.endTime.setEnabled(this.isAddingSimulation());
		this.solverChooser.setEnabled(this.isAddingSimulation());
		this.settingName = true;
		if (!this.simulationNameEdited && !this.simulationName.getText().equals(this.freeSimulationName())) this.simulationName.setText(this.freeSimulationName());
		String suggestedEnd = Application.SPRINGSALAD == this.chosenKind() ? Double.toString(LangevinSimulationOptions.DefaultEndingTime) : "1.0";
		if (!this.endTimeEdited && !this.endTime.getText().equals(suggestedEnd)) this.endTime.setText(suggestedEnd);
		this.settingName = false;
		this.updateSolvers();
		this.simulationNote.setText("Its structures start unmapped in the new geometry: add a simulation in its Simulations tab once they're mapped.");
		this.simulationNote.setVisible(!possible);
	}

	// the solvers for the math the choices will make, the default chosen; the one chosen kept while it still applies
	private void updateSolvers() {
		ProblemRequirements requirements = this.expectedRequirements();
		List<SolverDescription> solvers = SolverDescription.getSupportingSolverDescriptions(requirements).stream()
				.filter(SolverDescription::isOffered).sorted().toList();
		List<SolverDescription> shown = new ArrayList<>();
		for (int index = 0; index < this.solverChooser.getItemCount(); index++) shown.add(this.solverChooser.getItemAt(index));
		if (shown.equals(solvers)) return;
		SolverDescription chosen = (SolverDescription) this.solverChooser.getSelectedItem();
		this.solverChooser.setModel(new DefaultComboBoxModel<>(solvers.toArray(new SolverDescription[0])));
		this.solverChooser.setSelectedItem(solvers.contains(chosen) ? chosen : SolverDescription.getDefaultSolverDescription(requirements));
	}

	// what the new application's math will need, as near as the choices tell before it's made (fast systems and
	// boundary conditions show only once it is: the solver is checked against the real math then)
	private ProblemRequirements expectedRequirements() {
		Application kind = this.chosenKind();
		boolean spatial = Application.SPRINGSALAD == kind || (GeometrySource.NONE != this.chosenGeometry() && Application.RULE_BASED_STOCHASTIC != kind);
		boolean stochastic = Application.NETWORK_STOCHASTIC == kind;
		return new ProblemRequirements() {
			@Override public boolean isSpatial() { return spatial; }
			@Override public boolean isSpatialHybrid() { return false; }
			@Override public boolean isSpatialStoch() { return spatial && stochastic; }
			@Override public boolean isNonSpatialStoch() { return !spatial && stochastic; }
			@Override public boolean hasDirichletAtMembrane() { return false; }
			@Override public boolean hasFastSystems() { return false; }
			@Override public boolean isRuleBased() { return Application.RULE_BASED_STOCHASTIC == kind; }
			@Override public boolean isLangevin() { return Application.SPRINGSALAD == kind; }
			@Override public boolean isMovingMembrane() { return false; }
		};
	}

	// the owner's name while the model is someone else's (or, signed out, anyone's saved model); else null
	private String othersOwner() {
		Version version = null == this.bioModel ? null : this.bioModel.getVersion();
		User owner = null == version ? null : version.getOwner();
		User user = this.user.get();
		return null != owner && (null == user || !owner.compareEqual(user)) ? owner.getName() : null;
	}

	// what the choices will do, plainly
	private List<String> notesOnChoices() {
		List<String> notes = new ArrayList<>();
		Application kind = this.chosenKind();
		SimulationContext copied = this.chosenCopySource();
		GeometrySource geometry = this.chosenGeometry();
		int simulations = null == copied ? 0 : copied.getSimulations().length;
		if (simulations > 0 && copied.getApplicationType() == kind) {
			notes.add(simulations + (1 == simulations ? " simulation is" : " simulations are") + " copied with it.");
		}
		if (NewApplicationPanel.isSpatial(copied) && GeometrySource.NONE == geometry && Application.SPRINGSALAD != kind) {
			notes.add("Without its geometry, each structure keeps the size it had in it.");
		}
		return notes;
	}

	// what the choices will do that may not be wanted
	private List<String> warnings() {
		List<String> warnings = new ArrayList<>();
		Application kind = this.chosenKind();
		SimulationContext copied = this.chosenCopySource();
		GeometrySource geometry = this.chosenGeometry();
		if (null != copied && copied.getSimulations().length > 0 && copied.getApplicationType() != kind) {
			warnings.add("Its simulations aren't copied: simulations are copied only to an application of the same kind.");
		}
		if (null != copied && Application.NETWORK_STOCHASTIC == copied.getApplicationType() && Application.NETWORK_DETERMINISTIC == kind
				&& !copied.isUsingConcentration()) {
			warnings.add("Its initial conditions, given as numbers of particles, are converted to concentrations.");
		}
		if (GeometrySource.OTHER_APPLICATION == geometry || GeometrySource.DATABASE == geometry) {
			warnings.add("Its structures start unmapped in the new geometry: map them in its Geometry tab.");
		}
		return warnings;
	}

	// whether it will have a geometry, and which
	private void updateSpatial() {
		Application kind = this.chosenKind();
		SimulationContext copied = this.chosenCopySource();
		SimulationContext other = (SimulationContext) this.geometrySource.getSelectedItem();
		switch (this.chosenGeometry()) {
		case COPIED -> this.showSpatial("Spatial (" + copied.getGeometry().getDimension() + "D)",
				"A copy of " + copied.getName() + "'s geometry, mapped as it was there.");
		case OTHER_APPLICATION -> this.showSpatial("Spatial (" + other.getGeometry().getDimension() + "D)",
				"A copy of " + other.getName() + "'s geometry.");
		case DATABASE -> this.showSpatial("Spatial", "Its geometry, and how many dimensions it has, come from the model you choose once you press Create.");
		case NONE -> {
			if (Application.SPRINGSALAD == kind) {
				this.showSpatial("Spatial", "SpringSaLaD applications always are: it starts with a SpringSaLaD geometry of its own.");
			} else if (Application.RULE_BASED_STOCHASTIC == kind) {
				this.showSpatial("Non-Spatial", "Network-free applications are always well mixed, with no geometry.");
			} else {
				this.showSpatial("Non-Spatial (Compartmental)", "Each structure is well mixed, with a size but no shape.");
			}
		}
		}
	}

	// "Non-Spatial (Compartmental)", over why
	private void showSpatial(String verdict, String reason) {
		this.spatialHeading.setText(verdict);
		this.spatialText.setText(reason);
	}

	private void updateNotes() {
		this.updateSpatial();
		this.updateSimulationBox();
		List<String> errors = this.problems();
		List<String> warnings = this.warnings();
		NewApplicationPanel.showList(this.notes, this.notesOnChoices(), null);
		NewApplicationPanel.showList(this.warningsText, warnings, NONE);
		NewApplicationPanel.showList(this.errorsText, errors, NONE);
		this.warningsText.setForeground(warnings.isEmpty() ? NewApplicationPanel.secondaryColor() : NewApplicationPanel.warningColor());
		this.errorsText.setForeground(errors.isEmpty() ? NewApplicationPanel.secondaryColor() : VCellColors.getErrorForeground());
		this.createButton.setEnabled(errors.isEmpty());
		this.saveAsButton.setVisible(null != this.othersOwner());
		this.revalidate();
	}

	// the lines, bulleted; or what to show when there are none (null: nothing, hiding it)
	private static void showList(JTextArea area, List<String> lines, String whenNone) {
		StringBuilder text = new StringBuilder();
		for (String line : lines) text.append(BULLET).append(line).append('\n');
		area.setText(lines.isEmpty() ? (null == whenNone ? "" : whenNone) : text.toString().strip());
		area.setVisible(!lines.isEmpty() || null != whenNone);
	}

	// amber, readable on light and dark themes alike
	private static Color warningColor() {
		return VCellColors.getReadableForeground(new Color(0x8A5A00));
	}

	// grey, quieter than the labels, yet readable on light and dark themes alike
	private static Color secondaryColor() {
		return VCellColors.getReadableForeground(new Color(0x5E5E5E));
	}

	// as the New Application menu and Copy As do; then its geometry, its name, and the navigator on it
	private void create() {
		if (!this.problems().isEmpty()) return;
		String name = this.nameField.getText().strip();
		Application kind = this.chosenKind();
		SimulationContext copied = this.chosenCopySource();
		GeometrySource geometry = this.chosenGeometry();
		SimulationContext geometryOwner = GeometrySource.OTHER_APPLICATION == geometry ? (SimulationContext) this.geometrySource.getSelectedItem() : null;
		AsynchClientTask[] making = null == copied ? ClientTaskManager.newApplication(this, this.bioModel, kind)
				: ClientTaskManager.copyApplication(this, this.bioModel, copied, GeometrySource.COPIED == geometry, kind, false);
		List<AsynchClientTask> tasks = new ArrayList<>(Arrays.asList(making));
		if (null != geometryOwner) {
			tasks.add(new AsynchClientTask("copying the geometry", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
				@Override
				public void run(Hashtable<String, Object> hashTable) throws Exception {
					Geometry copy = new Geometry(geometryOwner.getGeometry());
					copy.precomputeAll(new GeometryThumbnailImageFactoryAWT());
					hashTable.put("newGeometry", copy);
				}
			});
		}
		tasks.add(new AsynchClientTask("naming the new application", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				SimulationContext created = (SimulationContext) hashTable.get("newSimulationContext");
				if (null == created) return;
				if (hashTable.get("newGeometry") instanceof Geometry newGeometry) created.setGeometry(newGeometry);
				if (!name.equals(created.getName())) created.setName(name);
			}
		});
		if (this.isAddingSimulation()) tasks.addAll(this.addingSimulation(this.simulationName.getText().strip(), this.chosenEndTime(), (SolverDescription) this.solverChooser.getSelectedItem()));
		tasks.add(new AsynchClientTask("showing the new application", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				SimulationContext created = (SimulationContext) hashTable.get("newSimulationContext");
				if (null == created) return;
				NewApplicationPanel.this.refresh();
				NewApplicationPanel.this.setActiveView(new ActiveView(created, null, null)); // the navigator, on the new application
				if (GeometrySource.DATABASE == geometry) NewApplicationPanel.this.databaseGeometryChooser.accept(created);
			}
		});
		ClientTaskDispatcher.dispatch(this, new Hashtable<>(), tasks.toArray(new AsynchClientTask[0]), false);
	}

	// its math made (which may take a while), then a simulation of it, named, with the solver chosen if its math allows
	// it (else the default, said so), ending when asked
	private List<AsynchClientTask> addingSimulation(String simulationName, double endTime, SolverDescription solver) {
		AsynchClientTask math = new AsynchClientTask("making the new application's math", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				if (!(hashTable.get("newSimulationContext") instanceof SimulationContext created)) return;
				MathMappingCallback callback = new MathMappingCallbackTaskAdapter(this.getClientTaskStatusSupport());
				created.refreshMathDescription(callback, NetworkGenerationRequirements.AllowTruncatedStandardTimeout);
			}
		};
		AsynchClientTask simulation = new AsynchClientTask("adding a simulation", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				if (!(hashTable.get("newSimulationContext") instanceof SimulationContext created)) return;
				MathMappingCallback callback = new MathMappingCallbackTaskAdapter(this.getClientTaskStatusSupport());
				Simulation added = created.addNewSimulation(SimulationOwner.DEFAULT_SIM_NAME_PREFIX, callback, NetworkGenerationRequirements.AllowTruncatedStandardTimeout);
				if (!simulationName.equals(added.getName())) added.setName(simulationName);
				SolverTaskDescription task = added.getSolverTaskDescription();
				if (null != solver && SolverDescription.getSupportingSolverDescriptions(added.getMathDescription()).contains(solver)) {
					task.setSolverDescription(solver); // before the end time: some solvers set their own
				} else if (null != solver) {
					DialogUtils.showWarningDialog(NewApplicationPanel.this, "The new application's math can't be solved by " + solver.getDisplayLabel()
							+ ", so " + simulationName + " uses " + task.getSolverDescription().getDisplayLabel() + ". Choose another solver in its Simulations tab.");
				}
				task.setTimeBounds(new TimeBounds(0, endTime));
			}
		};
		return List.of(math, simulation);
	}

	// The form in the scroll pane: as wide as the pane, at the left; as tall as it is at that width
	private static final class WidthCappedView extends JPanel implements Scrollable {
		private final JComponent form;

		WidthCappedView(JComponent form) {
			super(null);
			this.form = form;
			this.add(form);
		}

		private int formWidth() {
			int available = this.getParent() instanceof JViewport viewport ? viewport.getWidth() : this.getWidth();
			int widest = LEFT_WIDTH + MIDDLE_WIDTH + RIGHT_WIDTH + 2 * COLUMN_GAP + 32;
			return Math.max(0, Math.min(widest, available));
		}

		@Override
		public void doLayout() {
			int width = this.formWidth();
			this.form.setSize(width, Short.MAX_VALUE); // so the text wraps at this width before it's measured
			this.form.doLayout();
			this.form.setBounds(0, 0, width, this.form.getPreferredSize().height);
		}

		@Override
		public Dimension getPreferredSize() {
			int width = this.formWidth();
			this.form.setSize(width, Short.MAX_VALUE);
			this.form.doLayout();
			return new Dimension(width, this.form.getPreferredSize().height);
		}

		@Override public Dimension getPreferredScrollableViewportSize() { return this.getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle visible, int orientation, int direction) { return 16; }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle visible, int orientation, int direction) { return visible.height; }
		@Override public boolean getScrollableTracksViewportWidth() { return true; }
		@Override public boolean getScrollableTracksViewportHeight() { return this.getParent() instanceof JViewport viewport && viewport.getHeight() > this.getPreferredSize().height; }
	}
}
