# File -> Export / Save to File

**File -> Export / Save to File...** saves a copy of the open document as a file on your computer.
Its file dialog starts with **VCML** selected, which keeps everything in the model; choose another
format there to export instead. (This one menu item replaces the former **Save As Local...**, which
saved VCML only.)

The file always includes the model as it is in the window, unsaved changes and all. If the model has
changes that aren't saved to the VCell database (and you're logged in), VCell first asks whether to
save them there too: **Save, then Export**, **Export Without Saving**, or **Cancel**.

If saving a model to the VCell database fails, its error message offers **Save to File...**, which
saves the model as a VCML file so your work isn't lost. VCML files are saved even when the model has
errors, so you can open the file again later to fix it, or send it to the VCell team for help.

**VCML** is the **V**irtual **C**ell **M**arkup **L**anguage and the native Virtual Cell format. The
Virtual Cell supports interoperability with other standard representations for biological systems
modeling. Non-spatial BioModels can be easily exported as XML and Matlab files when users want to
use their models outside of the VCell environment.

**Note:** If you plan on importing the model back into the Virtual Cell, make sure to export a copy
as VCML. SBML is an XML format that should only be used if you need to import the models into
another program that requires this format.

**Export Formats Available**

- SBML format Level 1 Version 2 (.xml, .sbml) can be exported from a BioModel.
- SBML format Level 2 Versions 1, 2, 3 4 (.xml, .sbml) can be exported from a BioModel.
- SBML format Level 3 Version 1 (.xml, .sbml) can be exported from a BioModel.
- SEDML format Level 1 Version 2 (.xml, .sedml, .sedx(archive)) can be exported from a BioModel.
- VCML format (.vcml) can be exported from a BioModel or MathModel.
- MATLAB v5.0 ODE File (\*.m) can be exported from a BioModel or MathModel.
- MATLAB v6.0 ODE Function (\*.m) can be exported from a BioModel or MathModel.
- PDF Files (\*.pdf) can be exported from a BioModel or MathModel.
- Smoldyn Input Files (.smoldyninput, .txt) can be exported from a BioModel or MathModel.

![](../../images/FileExport.png)

To export a model, open the BioModel or MathModel document to be export and choose the **File ->
Export / Save to File...** menu option. This opens a "Choose File" dialog. Navigate to the folder
where the model has to be saved on your local drive, select the desired export format from the
"Files of Type" combobox and press **Save**.

**Exporting to SBML**

SBML export is available only for BioModels. Exporting MathModels to SBML will be provided in future
versions of VCell. Deterministic and stochastic applications can be exported, both non-spatial and
spatial; a spatial application is written with the SBML spatial package, and a spatial stochastic
or hybrid application records in a VCell annotation which species are particles.

These applications cannot be exported, and the reason is reported: rule-based applications
(reaction rules), SpringSaLaD applications, a membrane with membrane potential enabled, a reaction
with an electric current, a species whose initial condition is field data, a microscope measurement
with a point spread function, a lumped reaction in a spatial deterministic application, and a
spatial application with spatial processes (cell kinematics). Since there is no formal
representation for electrophysiological models in SBML, a BioModel that is electrophysiology based
is likewise not exported and an error message is displayed.

- **Multiple applications**

  ![](../../images/ExportAppSelect.gif)

  When a VCell BioModel has multiple applications, a list of the applications that can be
  exported is presented. Select the application to export to SBML. If the compartment sizes for
  the selected application are not already set, the user is asked to provide the size for any one
  compartment in the BioModel.

- **Mapping Structures**

  SBML requires absolute sizes for compartments. If in the selected application, compartment sizes
  have not been set (i.e. in models generated prior to VCell Version 4.4), the user is prompted to
  provide the size of any one compartment. Compartment size units are um3 for feature and um2 for
  membrane. All compartment sizes will be automatically computed using a constraint solver, the user
  input and relative sizes of the compartments (volume fractions and surface to volume ratios).

  The panel to set compartment size is disabled if the sizes of all the compartments have been
  previously set. If a model was generated with VCell 4.4 or later, all sizes for non-spatial
  applications are already in the required absolute terms.

- **Unit Conversions**

  While exporting to SBML, Virtual Cell converts species concentrations to 'molecules per um3' or
  'molecules per um2', volume to 'um3', area to 'um2' and kinetic reaction rates to substance/time
  units (molecules/sec). Due to this conversion process the user may see additional parameters
  associated with each reaction or species. One such factor is 'KMOLE' or sometimes simplified to
  '0.00166112956810631', or '602.0' (1/KMOLE) in the expressions (KMOLE is a dimensionless flux
  conversion factor used internally within the Virtual Cell, with a value of 1/602
  uM.um3/molecules).

- **Parameter overrides**

  ![](../../images/ExportParamOverrides.gif)

  If simulations do not have parameter overrides in the selected application, the selected
  application is exported to SBML with its default parameter settings. If a selected application has
  simulations with overridden parameters (parameters changed through the simulation task panel), the
  user is provided a list of these simulation names and the corresponding "Simulation Summary" is
  displayed. The user can select one of these simulations and press **OK**. The selected simulation
  (with parameter overrides) is exported to SBML. If the overridden parameter is a parameter scan,
  each scan value is exported into a different SBML file. The names of the exported parameter scans
  will be of the form: **exportFileName_Indx.xml**. The 'exportFileName' is the user-provided name
  for the exported file. 'Indx' is the number of the parameter scan.

  For example, if the simulation has a parameter 'P' with 5 scan values, 5 different SBML files are
  generated. each file corresponds to each scan value of 'P' and 'Indx' takes on the values 0, 1
  ...4;. Pressing **Cancel** will ignore the parameter override simulations and export the default
  parameter values of the chosen application to SBML.

- **Expressions in Initial Conditions**

  If the BioModel to be exported contains species that have initial conditions specified as an
  expression, such species initial conditions are exported to SBML as an assignment rule in SBML
  Level2 and Level 3 **ONLY IF** the species is marked as "Clamped".
