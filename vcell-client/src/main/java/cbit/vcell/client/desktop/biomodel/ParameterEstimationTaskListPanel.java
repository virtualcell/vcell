/*
 * Copyright (C) 1999-2026 University of Connecticut Health Center
 *
 * Licensed under the MIT License (the "License").
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at:
 *
 *  http://www.opensource.org/licenses/mit-license.php
 */

package cbit.vcell.client.desktop.biomodel;

import java.awt.BorderLayout;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.beans.PropertyVetoException;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.AbstractAction;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

import org.vcell.util.TokenMangler;
import org.vcell.util.UtilCancelException;
import org.vcell.util.gui.DialogUtils;
import org.vcell.util.gui.TableRowActions;
import org.vcell.util.gui.TrashIcon;
import org.vcell.util.gui.VCellIcons;

import cbit.vcell.client.PopupGenerator;
import cbit.vcell.client.UserMessage;
import cbit.vcell.client.task.AsynchClientTask;
import cbit.vcell.client.task.ClientTaskDispatcher;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.modelopt.AnalysisTask;
import cbit.vcell.modelopt.ParameterEstimationTask;
import cbit.vcell.modelopt.ParameterMappingSpec;
import cbit.vcell.opt.ReferenceData;

/**
 * Parameter Estimation's own view: the application's tasks, one a row, with Copy and Delete at the right of each and
 * Add Task as the last row. Double-click (or Enter on) a task to open it; its sections are under it in the tree.
 */
@SuppressWarnings("serial")
class ParameterEstimationTaskListPanel extends JPanel {

	private final TaskTableModel tableModel = new TaskTableModel();
	private final JTable table = new JTable(this.tableModel);
	private final JButton addButton = new JButton("Add Task...");
	private final Consumer<ParameterEstimationTask> chosen;
	private final Consumer<ParameterEstimationTask> opened;
	private SimulationContext simulationContext;

	/**
	 * @param chosen told the task chosen in the table (null for none)
	 * @param opened told to open a task
	 */
	ParameterEstimationTaskListPanel(Consumer<ParameterEstimationTask> chosen, Consumer<ParameterEstimationTask> opened) {
		super(new BorderLayout());
		this.chosen = chosen;
		this.opened = opened;
		this.setName("ParameterEstimationTaskList");
		this.table.setName("ParameterEstimationTaskTable");
		this.table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		this.table.setFillsViewportHeight(true);
		this.table.getColumnModel().getColumn(TaskTableModel.COLUMN_NAME).setPreferredWidth(200);
		this.table.getSelectionModel().addListSelectionListener(event -> {
			if (event.getValueIsAdjusting()) return;
			this.chosen.accept(this.chosenTask());
		});
		this.table.addMouseListener(new MouseAdapter() {
			@Override
			public void mouseClicked(MouseEvent event) {
				if (2 != event.getClickCount()) return;
				int row = ParameterEstimationTaskListPanel.this.table.rowAtPoint(event.getPoint());
				if (row < 0 || ParameterEstimationTaskListPanel.this.table.isCellEditable(row, ParameterEstimationTaskListPanel.this.table.columnAtPoint(event.getPoint()))) return;
				ParameterEstimationTaskListPanel.this.opened.accept(ParameterEstimationTaskListPanel.this.tableModel.taskAt(row));
			}
		});
		this.bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "openTask", () -> {
			ParameterEstimationTask task = this.chosenTask();
			if (null != task) this.opened.accept(task);
		});
		this.bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteTask", this::deleteChosenTask);
		this.bindKey(KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE, 0), "deleteTask", this::deleteChosenTask);

		this.addButton.setName("AddEstimationTaskButton");
		this.addButton.setToolTipText("A new parameter estimation task, named as you choose");
		this.addButton.addActionListener(event -> this.addTask());

		JLabel hint = new JLabel("Double-click a task, or choose it in the tree, to set its parameters, data and run.");
		hint.setBorder(javax.swing.BorderFactory.createEmptyBorder(4, 4, 4, 4));
		this.add(hint, BorderLayout.NORTH);
		this.add(new JScrollPane(this.table), BorderLayout.CENTER);
		TableRowActions.install(this.table, List.of(
				TableRowActions.Action.always(VCellIcons.copySimIcon, "Copy this task", (row, invoker, button) -> this.copyTask(this.tableModel.taskAt(row))),
				TableRowActions.Action.always(new TrashIcon(), "Delete this task", (row, invoker, button) -> this.deleteChosenTask())),
				this.addButton);
	}

	private void bindKey(KeyStroke key, String name, Runnable action) {
		this.table.getInputMap(JComponent.WHEN_FOCUSED).put(key, name);
		this.table.getActionMap().put(name, new AbstractAction() {
			@Override
			public void actionPerformed(ActionEvent event) {
				action.run();
			}
		});
	}

	void setSimulationContext(SimulationContext newValue) {
		if (newValue == this.simulationContext) return;
		if (null != this.simulationContext) this.simulationContext.removePropertyChangeListener(this.tableModel);
		this.simulationContext = newValue;
		if (null != newValue) newValue.addPropertyChangeListener(this.tableModel);
		this.tableModel.refresh();
		this.refreshAdd();
	}

	/** Shows the tasks as they are now (their parameters and data may have changed in their sections), with one chosen. */
	void showTasks(ParameterEstimationTask chosenTask) {
		this.tableModel.refresh();
		int row = this.tableModel.rowOf(chosenTask);
		if (row < 0) {
			this.table.clearSelection();
			return;
		}
		this.table.setRowSelectionInterval(row, row);
	}

	ParameterEstimationTask chosenTask() {
		int row = this.table.getSelectedRow();
		return row < 0 ? null : this.tableModel.taskAt(row);
	}

	// tasks fit only a compartmental deterministic application (as the tree shows Parameter Estimation for)
	private void refreshAdd() {
		this.addButton.setEnabled(null != this.simulationContext && 0 == this.simulationContext.getGeometry().getDimension());
	}

	private void addTask() {
		if (null == this.simulationContext) return;
		String name;
		try {
			name = DialogUtils.showInputDialog0(this, "Name for the new parameter estimation task", this.unusedName("task0"));
		} catch (UtilCancelException cancel) {
			return;
		}
		if (null == name) return;
		name = name.strip();
		if (name.isEmpty()) {
			PopupGenerator.showErrorDialog(this, "A parameter estimation task needs a name.");
			return;
		}
		if (null != this.taskNamed(name)) {
			PopupGenerator.showErrorDialog(this, "There's a task named '" + name + "' already.");
			return;
		}
		final String taskName = name;
		final SimulationContext application = this.simulationContext;
		AsynchClientTask make = new AsynchClientTask("making the task", AsynchClientTask.TASKTYPE_NONSWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				ParameterEstimationTask task = new ParameterEstimationTask(application);
				task.setName(taskName);
				hashTable.put("newParameterEstimationTask", task);
			}
		};
		AsynchClientTask add = new AsynchClientTask("adding the task", AsynchClientTask.TASKTYPE_SWING_BLOCKING) {
			@Override
			public void run(Hashtable<String, Object> hashTable) throws Exception {
				ParameterEstimationTask task = (ParameterEstimationTask) hashTable.get("newParameterEstimationTask");
				application.addAnalysisTask(task);
				ParameterEstimationTaskListPanel.this.opened.accept(task); // straight to its parameters
			}
		};
		ClientTaskDispatcher.dispatch(this, new Hashtable<>(), new AsynchClientTask[] { make, add });
	}

	private void copyTask(ParameterEstimationTask task) {
		if (null == this.simulationContext || null == task) return;
		try {
			AnalysisTask copy = this.simulationContext.copyAnalysisTask(task);
			this.showTasks(copy instanceof ParameterEstimationTask estimationTask ? estimationTask : task);
		} catch (Exception exception) {
			exception.printStackTrace(System.out);
			DialogUtils.showErrorDialog(this, exception.getMessage(), exception);
		}
	}

	private void deleteChosenTask() {
		ParameterEstimationTask task = this.chosenTask();
		if (null == this.simulationContext || null == task) return;
		String confirm = PopupGenerator.showOKCancelWarningDialog(this, "Delete Parameter Estimation Task",
				"Delete parameter estimation task '" + task.getName() + "', with its parameters, data and results?");
		if (UserMessage.OPTION_CANCEL.equals(confirm)) return;
		try {
			this.simulationContext.removeAnalysisTask(task);
		} catch (PropertyVetoException exception) {
			exception.printStackTrace(System.out);
			DialogUtils.showErrorDialog(this, exception.getMessage());
		}
	}

	private String unusedName(String start) {
		String name = start;
		do {
			name = TokenMangler.getNextEnumeratedToken(name);
		} while (null != this.taskNamed(name));
		return name;
	}

	private ParameterEstimationTask taskNamed(String name) {
		for (ParameterEstimationTask task : this.tableModel.tasks) {
			if (task.getName().equals(name)) return task;
		}
		return null;
	}

	private class TaskTableModel extends AbstractTableModel implements PropertyChangeListener {
		static final int COLUMN_NAME = 0;
		static final int COLUMN_PARAMETERS = 1;
		static final int COLUMN_DATA = 2;
		static final int COLUMN_FIT = 3;
		private static final String[] COLUMN_NAMES = { "Task", "Parameters to Estimate", "Experimental Data", "Best Fit" };

		private final List<ParameterEstimationTask> tasks = new ArrayList<>();

		void refresh() {
			ParameterEstimationTask chosenTask = ParameterEstimationTaskListPanel.this.chosenTask();
			for (ParameterEstimationTask task : this.tasks) task.removePropertyChangeListener(this);
			this.tasks.clear();
			SimulationContext application = ParameterEstimationTaskListPanel.this.simulationContext;
			AnalysisTask[] analysisTasks = null == application ? null : application.getAnalysisTasks();
			if (null != analysisTasks) {
				for (AnalysisTask task : analysisTasks) {
					if (!(task instanceof ParameterEstimationTask estimationTask)) continue;
					this.tasks.add(estimationTask);
					estimationTask.addPropertyChangeListener(this);
				}
			}
			this.fireTableDataChanged();
			int row = this.rowOf(chosenTask);
			if (row >= 0) ParameterEstimationTaskListPanel.this.table.setRowSelectionInterval(row, row);
		}

		ParameterEstimationTask taskAt(int row) {
			return this.tasks.get(row);
		}

		int rowOf(ParameterEstimationTask task) {
			return this.tasks.indexOf(task);
		}

		@Override
		public void propertyChange(PropertyChangeEvent event) {
			if (event.getSource() == ParameterEstimationTaskListPanel.this.simulationContext) {
				if (SimulationContext.PROPERTY_NAME_ANALYSIS_TASKS.equals(event.getPropertyName())) this.refresh();
				return;
			}
			int row = this.tasks.indexOf(event.getSource());
			if (row >= 0) this.fireTableRowsUpdated(row, row);
		}

		@Override
		public int getRowCount() {
			return this.tasks.size();
		}

		@Override
		public int getColumnCount() {
			return TaskTableModel.COLUMN_NAMES.length;
		}

		@Override
		public String getColumnName(int column) {
			return TaskTableModel.COLUMN_NAMES[column];
		}

		@Override
		public boolean isCellEditable(int row, int column) {
			return TaskTableModel.COLUMN_NAME == column;
		}

		@Override
		public Object getValueAt(int row, int column) {
			ParameterEstimationTask task = this.tasks.get(row);
			return switch (column) {
				case TaskTableModel.COLUMN_NAME -> task.getName();
				case TaskTableModel.COLUMN_PARAMETERS -> TaskTableModel.describeParameters(task);
				case TaskTableModel.COLUMN_DATA -> TaskTableModel.describeData(task);
				case TaskTableModel.COLUMN_FIT -> TaskTableModel.describeFit(task);
				default -> null;
			};
		}

		@Override
		public void setValueAt(Object value, int row, int column) {
			if (TaskTableModel.COLUMN_NAME != column || !(value instanceof String text)) return;
			ParameterEstimationTask task = this.tasks.get(row);
			String name = text.strip();
			if (name.isEmpty() || name.equals(task.getName())) return;
			ParameterEstimationTask named = ParameterEstimationTaskListPanel.this.taskNamed(name);
			if (null != named) {
				DialogUtils.showErrorDialog(ParameterEstimationTaskListPanel.this, "There's a task named '" + name + "' already.");
				return;
			}
			try {
				task.setName(name);
			} catch (PropertyVetoException exception) {
				DialogUtils.showErrorDialog(ParameterEstimationTaskListPanel.this, exception.getMessage());
			}
		}

		private static String describeParameters(ParameterEstimationTask task) {
			if (null == task.getModelOptimizationSpec()) return "";
			ParameterMappingSpec[] specs = task.getModelOptimizationSpec().getParameterMappingSpecs();
			if (null == specs) return "none";
			int chosen = 0;
			for (ParameterMappingSpec spec : specs) {
				if (spec.isSelected()) chosen ++;
			}
			return 0 == chosen ? "none" : chosen + " of " + specs.length;
		}

		private static String describeData(ParameterEstimationTask task) {
			ReferenceData data = null == task.getModelOptimizationSpec() ? null : task.getModelOptimizationSpec().getReferenceData();
			if (null == data) return "none";
			int columns = data.getNumDataColumns();
			return data.getNumDataRows() + " rows, " + columns + (1 == columns ? " column" : " columns");
		}

		private static String describeFit(ParameterEstimationTask task) {
			if (null == task.getOptimizationResultSet() || null == task.getOptimizationResultSet().getOptSolverResultSet()) return "not run";
			Double objective = task.getOptimizationResultSet().getOptSolverResultSet().getLeastObjectiveFunctionValue();
			return null == objective ? "not run" : "objective " + String.format("%.4g", objective);
		}
	}
}
