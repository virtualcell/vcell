# How to use parameter estimation in Virtual Cell

This section describes about how to use COPASI based parameter estimation in the Virtual Cell.

If you have a non-spatial deterministic model and have questions on some model paramters (say
kinetic rate constants), you can run a parameter estimation to get model parameters estimated. To
start your parameter estimation, open your non-spatial deterministic application in the Model
Navigator and choose its **Parameter Estimation**.

- **Parameter estimation tasks**

- **Parameter Estimation** lists the application's tasks: for each, how many parameters it
  estimates, its experimental data and its best fit so far. Each task is also in the Model
  Navigator, under Parameter Estimation, with its four sections under it: **Parameters**,
  **Experimental Data Import**, **Experimental Data Mapping** and **Run Task**. Choose a section
  there (or its tab), or double-click a task in the list outside its name (or choose it and press
  **Enter**) to open it on its Parameters.

- **Add Task...**, the list's last row, makes a new task: name it, and it opens on its Parameters.
  A new application has one task already, DefaultTask.

- **Add parameter to be estimated**

- Choose the task's **Parameters**. You can add parameters you want to be estimated with **Add
  Parameters...**, the table's last row. A "Select Parameters" window will pop up. You then can
  select one or more parameters (use "control" or "shift" + mouse click) in the window.

  ![](../../../images/pe_addParameter.gif)

  Click on the "OK" button. The selected parameters will show up in a table. In this table, you can
  change initial guess, lower and upper bounds of the parameters just by double clicking the
  corresponding table cells. Right-click menu allows copy/paste of "Initial Guess" values and items
  to edit other table values. The trash can at the right of a parameter's row (or **Delete**, on
  the chosen parameters) takes it out of the estimation.

  ![](../../../images/pe_parameterTable.png)

- **Set up Reference Data**

- Click on the "Experimental Data Import" tab, you will see there are two ways to load experimental
  data. Select a csv file to import using “Import from CSV file…” or click “Edit” and paste the
  desired reference data. Note that the data must be separated by commas, tabs or spaces. Column 1
  should contain the times. Each row represents data at that time point. The first row must contain
  column names. Once imported, the data is displayed as a graph in plot view or table in data view
  in the Reference Data tab.

  You can improve the optimization speed by reducing the number of time points. By clicking
  “Subsample”, points will be removed from the data set.

  ![](../../../images/pe_loadData.gif)

  **Experimental Data Mapping** tab shows the association of experimental data with model variables.
  Select a row from the 'Experimental Data' column and click the 'Map Experimental Data...' button,
  choose a model variable from the list dialog that appears.

  ![](../../../images/pe_mapData.png)

- **Run Parameter Estimation**

- Firstly, you have to choose a method. Go to “Run Task” tab. Select one of the COPASI methods
  available in the drop down menu for parameter estimation. You can find the detailed description of
  methods in the [previous section](parameterEstimationMethods.md), or click on the "Copasi Methods
  Help" button to see the embedded help.

  Secondly, you click "Solve by Copasi" to run the parameter estimation and acquire the results. You
  can stop at any time by clicking “Stop” button while it’s running. After the task is completed,
  you can use “Plot” to plot the estimated solution for the optimized variable and reference data.
  To save and apply the solution of the parameter estimation to the model, click “Save solution as
  new Simulation...”.

  Although, the reference data remains associated with the Application, optimized parameter values
  returned under the “Optimization” tab will be lost unless they are saved by using “Save solution
  as new Simulation”. After clicking “Save solution as new Simulation”, you will find the optimized
  parameter set as a newly created simulation under the Simulation tab.

  ![](../../../images/pe_results.png)

- **Object Properties**

- At the bottom of the window, there is an 'Object Properties' pane. you can change the name of the
  parameter estimation task and add an annotation. click the 'Problems' tab to see more information
  about any problems in the model.

- **Copy, rename and delete a parameter estimation task**

- In Parameter Estimation's list, the copy button at the right of a task's row copies it, with its
  parameters and data, as "name Copy1"; the trash can deletes it (VCell asks first), as does
  **Delete** on the chosen task. Double-click a task's name to rename it, or rename it in the
  Object Properties pane.
