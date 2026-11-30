package org.vcell.sedml;

import cbit.util.xml.XmlRdfUtil;
import cbit.util.xml.XmlUtil;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.ModelUnitConverter;
import cbit.vcell.geometry.GeometryClass;
import cbit.vcell.mapping.*;
import cbit.vcell.mapping.SimulationContext.Application;
import cbit.vcell.mapping.SpeciesContextSpec.SpeciesContextSpecParameter;
import cbit.vcell.mapping.StructureMapping.StructureMappingParameter;
import cbit.vcell.math.Constant;
import cbit.vcell.math.MathUtilities;
import cbit.vcell.model.*;
import cbit.vcell.model.Kinetics.KineticsParameter;
import cbit.vcell.model.Model.ModelParameter;
import cbit.vcell.model.Model.ReservedSymbol;
import cbit.vcell.model.Structure.StructureSize;
import cbit.vcell.parser.*;
import org.vcell.util.OperatingSystemInfo;
import cbit.vcell.solver.*;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.MathOverridesResolver.SymbolReplacement;
import cbit.vcell.xml.*;
import de.unirostock.sems.cbarchive.CombineArchive;
import de.unirostock.sems.cbarchive.meta.OmexMetaDataObject;
import de.unirostock.sems.cbarchive.meta.omex.OmexDescription;
import org.apache.commons.io.FilenameUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jdom2.Element;
import org.jdom2.Namespace;
import org.jlibsedml.components.*;
import org.jlibsedml.components.algorithm.Algorithm;
import org.jlibsedml.components.algorithm.AlgorithmParameter;
import org.jlibsedml.components.dataGenerator.DataGenerator;
import org.jlibsedml.components.model.ChangeAttribute;
import org.jlibsedml.components.model.ComputeChange;
import org.jlibsedml.components.model.Model;
import org.jlibsedml.*;
import org.jlibsedml.components.output.*;
import org.jlibsedml.components.task.UniformRange.UniformType;
import org.jlibsedml.components.simulation.UniformTimeCourse;
import org.jlibsedml.components.task.*;
import org.jlibsedml.modelsupport.SBMLSupport;
import org.jlibsedml.modelsupport.SBMLSupport.CompartmentAttribute;
import org.jlibsedml.modelsupport.SBMLSupport.ParameterAttribute;
import org.jlibsedml.modelsupport.SBMLSupport.SpeciesAttribute;
import org.jlibsedml.modelsupport.SUPPORTED_LANGUAGE;
import org.jmathml.ASTNode;
import org.sbml.jsbml.Annotation;
import org.sbml.jsbml.InitialAssignment;
import org.sbml.jsbml.Parameter;
import org.sbml.jsbml.SBMLDocument;
import org.sbml.jsbml.SBMLReader;
import org.sbml.jsbml.xml.XMLNode;
import org.vcell.sbml.OmexPythonUtils;
import org.vcell.sbml.SbmlException;
import org.vcell.sbml.SimSpec;
import org.vcell.sbml.UnsupportedSbmlExportException;
import org.vcell.sbml.vcell.SBMLExporter;
import org.vcell.util.FileUtils;
import org.vcell.util.ISize;
import org.vcell.util.Pair;
import org.vcell.util.TokenMangler;
import org.vcell.util.document.BioModelInfo;
import org.vcell.util.document.Version;

import javax.xml.stream.XMLStreamException;
import java.beans.PropertyVetoException;
import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;


public class SEDMLExporter {
    private final static Logger logger = LogManager.getLogger(SEDMLExporter.class);

    private final int sedmlLevel;
    private final int sedmlVersion;
    private SedMLDataContainer sedmlModel = null;
    private cbit.vcell.biomodel.BioModel vcBioModel;
    private final String jobId;
    private final List<String> modelFilePathStrAbsoluteList = new ArrayList<>();
    private final List<String> sedmlFilePathStrAbsoluteList = new ArrayList<>();
    private List<String> simsToExport = new ArrayList<>();

    private static final String DATA_GENERATOR_TIME_NAME = "time";
    private static final String DATA_GENERATOR_TIME_SYMBOL = "t";

    private final String sbmlLanguageURN = SUPPORTED_LANGUAGE.SBML_GENERIC.getURN();
    private final String vcmlLanguageURN = SUPPORTED_LANGUAGE.VCELL_GENERIC.getURN();

    private final SedMLRecorder sedmlRecorder;
    private int simCount;
    private int overrideCount;

    /** Application to the SED-ML id it was exported under; see {@link #getSimContextId}. */
    private final Map<SimulationContext, String> simContextIdMap = new LinkedHashMap<>();

    /**
     * Every SId this exporter has minted into the current document; see {@link #uniqueId}.
     */
    private final Set<String> usedSedmlIds = new LinkedHashSet<>();

    /** The 'time' data generator minted for each task, so outputs can reference it without re-deriving its id. */
    private final Map<SId, SId> timeDataGeneratorIdByTask = new LinkedHashMap<>();

    /**
     * Ids the current application's SBML gave an {@code <initialAssignment>} rather than an
     * initial-value attribute. Read back from the emitted SBML rather than predicted, so the
     * SED-ML targets whatever the export actually chose. Reset per application by
     * {@link #exportSimulations}.
     */
    private Set<String> speciesWithInitialAssignment = Collections.emptySet();

    private final SBMLSupport sbmlSupport = new SBMLSupport();


    public SEDMLExporter(String argJobId, BioModel argBiomodel, int argLevel, int argVersion, List<Simulation> argSimsToExport) {
        this(argJobId, argBiomodel, argLevel, argVersion, argSimsToExport, null);
    }

    public SEDMLExporter(String argJobId, BioModel argBiomodel, int argLevel, int argVersion, List<Simulation> argSimsToExport, String jsonFilePath) {

        super();

        this.jobId = argJobId;
        this.vcBioModel = argBiomodel;
        this.sedmlLevel = argLevel;
        this.sedmlVersion = argVersion;

        this.sedmlRecorder = new SedMLRecorder(argJobId, SEDMLConversion.EXPORT, jsonFilePath);
        // we need to collect simulation names to be able to match sims in BioModel clone
        if (argSimsToExport != null && !argSimsToExport.isEmpty()) {
            for (Simulation sim : argSimsToExport) {
                this.simsToExport.add(sim.getName());
            }
        } else {
            this.simsToExport = null;
        }
    }

    public SedMLDocument getSEDMLDocument(String sPath, String sBaseFileName, ModelFormat modelFormat,
                                          boolean bRoundTripSBMLValidation, Predicate<SimulationContext> simContextExportFilter) {
        double start = System.currentTimeMillis();

        // Create an SEDMLDocument and create the SEDMLModel from the document, so that other details can be added to it in translateBioModel()
        SedMLDocument sedmlDocument = new SedMLDocument(this.sedmlLevel, this.sedmlVersion);

        final String VCML_NS = "http://sourceforge.net/projects/vcell/vcml";
        final String VCML_NS_PREFIX = "vcml";

        List<Namespace> nsList = new ArrayList<>();
        Namespace ns = Namespace.getNamespace(SedMLTags.MATHML_NS_PREFIX, SedMLTags.MATHML_NS);
        nsList.add(ns);
        ns = Namespace.getNamespace(VCML_NS_PREFIX, VCML_NS);
        nsList.add(ns);

        if (modelFormat.equals(ModelFormat.SBML)) {
            final String SBML_NS = "http://www.sbml.org/sbml/level3/version2/core";
            final String SBML_NS_PREFIX = "sbml";
            final String SPATIAL_NS = "https://sbml.org/documents/specifications/level-3/version-1/spatial";
            final String SPATIAL_NS_PREFIX = "spatial";
            ns = Namespace.getNamespace(SBML_NS_PREFIX, SBML_NS);
            nsList.add(ns);
            SimulationContext[] simContexts = this.vcBioModel.getSimulationContexts();
            for (SimulationContext sc : simContexts) {
                if (sc.getGeometry() != null && sc.getGeometry().getDimension() > 0) {
                    ns = Namespace.getNamespace(SPATIAL_NS_PREFIX, SPATIAL_NS);
                    nsList.add(ns);
                    break;
                }
            }
        }
        this.sedmlModel = sedmlDocument.getSedMLModel();
        this.sedmlModel.addAllAdditionalNamespaces(nsList);


        this.translateBioModelToSedML(sPath, sBaseFileName, modelFormat, bRoundTripSBMLValidation, simContextExportFilter);

        double stop = System.currentTimeMillis();
        Exception timer = new Exception(((stop - start) / 1000) + " seconds");
        // update overall status
        if (this.sedmlRecorder.hasErrors()) {
            this.sedmlRecorder.addTaskRecord(this.vcBioModel.getName(), TaskType.BIOMODEL, TaskResult.FAILED, timer);
        } else {
            this.sedmlRecorder.addTaskRecord(this.vcBioModel.getName(), TaskType.BIOMODEL, TaskResult.SUCCEEDED, timer);
        }
        // should never bomb out just because we fail to export to json...
        try {
            this.sedmlRecorder.exportToJSON();
        } catch (Exception e) {
            logger.error("Failed to export to JSON", e);
        }
        return sedmlDocument;
    }

    private void translateBioModelToSedML(String savePath, String sBaseFileName, ModelFormat modelFormat,
                                          boolean bRoundTripSBMLValidation, Predicate<SimulationContext> simContextExportFilter) {
        SedML sedml = this.sedmlModel.getSedML();
        this.modelFilePathStrAbsoluteList.clear();
        this.simContextIdMap.clear();
        this.usedSedmlIds.clear();
        this.timeDataGeneratorIdByTask.clear();
        try {

            if (modelFormat == ModelFormat.VCML) {
                BioModel prunedBM = XmlHelper.cloneBioModel(this.vcBioModel);
                for (Simulation sim : prunedBM.getSimulations()) {
                    prunedBM.removeSimulation(sim);
                }
                String vcmlString = XmlHelper.bioModelToXML(prunedBM);
                String modelFileNameRel = sBaseFileName + "_sedml.vcml";
                String modelFileNameAbs = Paths.get(savePath, modelFileNameRel).toString();
                XmlUtil.writeXMLStringToFile(vcmlString, modelFileNameAbs, false);
                this.modelFilePathStrAbsoluteList.add(modelFileNameRel);
                this.reserveSimContextIds(this.vcBioModel.getSimulationContexts());
                for (int i = 0; i < this.vcBioModel.getSimulationContexts().length; i++) {
                    this.writeModelVCML(modelFileNameRel, this.vcBioModel.getSimulationContext(i));
                    this.sedmlRecorder.addTaskRecord(this.vcBioModel.getSimulationContext(i).getName(), TaskType.SIMCONTEXT, TaskResult.SUCCEEDED, null);
                    this.exportSimulations(i, this.vcBioModel.getSimulationContext(i), null, null, this.vcmlLanguageURN);
                }
            }
            if (modelFormat == ModelFormat.SBML) {
                try {
//					// TODO: uncomment the for loop below to only export non-spatial
//					for(Simulation sim : vcBioModel.getSimulations()) {
//						if(sim.isSpatial()) {
//							sedmlRecorder.addTaskLog(vcBioModel.getName(), TaskType.MODEL, TaskResult.FAILED, new RuntimeException("spatial"));
//							return;
//						}
//					}

                    // convert to SBML units; this also ensures we will use a clone
                    this.vcBioModel = ModelUnitConverter.createBioModelWithSBMLUnitSystem(this.vcBioModel);
                    this.sedmlRecorder.addTaskRecord(this.vcBioModel.getName(), TaskType.UNITS, TaskResult.SUCCEEDED, null);
                } catch (Exception e1) {
                    String msg = "unit conversion failed for BioModel '" + this.vcBioModel.getName() + "': " + e1.getMessage();
                    logger.error(msg, e1);
                    this.sedmlRecorder.addTaskRecord(this.vcBioModel.getName(), TaskType.UNITS, TaskResult.FAILED, e1);
                    throw e1;
                }
                SimulationContext[] simContexts = Arrays.stream(this.vcBioModel.getSimulationContexts())
                        .filter(simContextExportFilter).toArray(SimulationContext[]::new);

                if (simContexts.length == 0) {
                    this.sedmlRecorder.addTaskRecord(this.vcBioModel.getName(), TaskType.MODEL, TaskResult.FAILED, new Exception("Model has no Applications"));
                } else {
                    this.reserveSimContextIds(simContexts);
                    int simContextCnt = 0;    // for model count, task subcount
                    for (SimulationContext simContext : simContexts) {
                        // Export the application itself to SBML, with default values (overrides will become model changes or repeated tasks)
                        String sbmlString = null;
                        Map<Pair<String, String>, String> l2gMap = null;        // local to global translation map
                        boolean sbmlExportFailed = false;
                        Exception simContextException = null;
                        try {
                            SBMLExporter.validateSimulationContextSupport(simContext);
                            boolean isSpatial = simContext.getGeometry().getDimension() > 0;
                            Pair<String, Map<Pair<String, String>, String>> pair = XmlHelper.exportSBMLwithMap(this.vcBioModel, 3, 2, 0, isSpatial, simContext, bRoundTripSBMLValidation);
                            sbmlString = pair.one;
                            l2gMap = pair.two;
                            this.writeModelSBML(savePath, sBaseFileName, sbmlString, simContext);
                            this.sedmlRecorder.addTaskRecord(simContext.getName(), TaskType.SIMCONTEXT, TaskResult.SUCCEEDED, null);
                        } catch (Exception e) {
                            String msg = "SBML export failed for simContext '" + simContext.getName() + "': " + e.getMessage();
                            logger.error(msg, e);
                            sbmlExportFailed = true;
                            simContextException = e;
                            this.sedmlRecorder.addTaskRecord(simContext.getName(), TaskType.SIMCONTEXT, TaskResult.FAILED, e);
                        }

                        if (!sbmlExportFailed) {
                            // simContext was exported succesfully, now we try to export its simulations
                            this.exportSimulations(simContextCnt, simContext, sbmlString, l2gMap, this.sbmlLanguageURN);
                        } else {
                            System.err.println(this.sedmlRecorder.getRecordsAsCSV());
                            throw new Exception("SimContext '" + simContext.getName() + "' could not be exported to SBML :" + simContextException.getMessage(), simContextException);
                        }
                        simContextCnt++;
                    }
                }
            }
            if (sedml.getModels() != null && !sedml.getModels().isEmpty())
                logger.trace("Number of models in the sedml is " + sedml.getModels().size());

            if (this.sedmlRecorder.hasErrors()) {
                System.err.println(this.sedmlRecorder.getRecordsAsCSV());
            } else {
                System.out.println(this.sedmlRecorder.getRecordsAsCSV());
            }
        } catch (Exception e) {
            // this only happens if not from CLI, we need to pass this down the calling thread
            throw new RuntimeException("Error adding model to SEDML document : " + e.getMessage(), e);
        }
    }

    /**
     * Mint an SId that no other object in this document uses.
     * <p>
     * SED-ML SIds share one namespace across every kind of object, but the ids here are built from
     * several independent recipes — application names, simulation names, mangled variable names,
     * per-kind counters — so nothing stops two of them landing on the same string. A BioModel with
     * an application <em>and</em> a simulation both named {@code compartmental} produced a document
     * with {@code <model id="compartmental">} and {@code <uniformTimeCourse id="compartmental">},
     * which is invalid. Routing every mint through here makes that impossible by construction.
     * <p>
     * A free {@code base} is returned unchanged, so ids only move where they previously collided.
     * {@code kindTag} names the kind of object being identified, so a disambiguated id still reads
     * as what it is ({@code compartmental_sim0}).
     */
    private String uniqueId(String base, String kindTag) {
        String candidate = base;
        int collisionCount = 0;
        while (!this.usedSedmlIds.add(candidate)) {
            candidate = base + "_" + kindTag + collisionCount++;
        }
        return candidate;
    }

    private SId uniqueSId(String base, String kindTag) {
        return new SId(this.uniqueId(base, kindTag));
    }

    /**
     * The SED-ML id for an application, unique across the exported document.
     * <p>
     * {@link TokenMangler#mangleToSName} replaces every non-alphanumeric character with an
     * underscore, so it is many-to-one: applications named {@code +sorafenib} and {@code -sorafenib}
     * both mangle to {@code _sorafenib}. Both the model id and the SBML file name are derived from
     * it, so without disambiguation the second application overwrites the first application's SBML
     * file and re-uses its model id — leaving that application's data generators pointing at another
     * application's parameters, and silently shipping the wrong model in the archive.
     */
    private String getSimContextId(SimulationContext simContext) {
        return this.simContextIdMap.computeIfAbsent(simContext,
                sc -> this.uniqueId(TokenMangler.mangleToSName(sc.getName()), "app"));
    }

    /**
     * Claim the id of every application before exporting anything else.
     * <p>
     * Applications are exported one at a time, so without this an application's id could be taken
     * first by a simulation of an earlier application. Applications get first refusal because their
     * id also names the SBML file written for them.
     */
    private void reserveSimContextIds(SimulationContext[] simContexts) {
        for (SimulationContext simContext : simContexts) {
            this.getSimContextId(simContext);
        }
    }

    private void writeModelVCML(String filePathStrRelative, SimulationContext simContext) {
        String simContextName = simContext.getName();
        String simContextId = getSimContextId(simContext);
        this.sedmlModel.getSedML().addModel(new Model(new SId(simContextId), simContextName, this.vcmlLanguageURN, filePathStrRelative + "#" + VCMLSupport.getXPathForSimContext(simContextName)));
    }

    private void exportSimulations(int simContextCnt, SimulationContext simContext,
                                   String sbmlString, Map<Pair<String, String>, String> l2gMap, String languageURN) throws Exception {
        // -------
        // create sedml objects (simulation, task, datagenerators, report, plot) for each simulation in simcontext
        // -------
        String simContextName = simContext.getName();
        String simContextId = getSimContextId(simContext);
        this.speciesWithInitialAssignment = readInitialAssignmentSymbols(sbmlString);
        this.simCount = 0;
        this.overrideCount = 0;
        simContext.getSimulations();
        for (Simulation vcSimulation : simContext.getSimulations()) {
            try {
                // if we have a hash containing a subset of simulations to export
                // skip simulations not present in hash
                if (this.simsToExport != null && !this.simsToExport.contains(vcSimulation.getName())) continue;

                // 1 -------> check compatibility
                // if simContext is non-spatial stochastic, check if sim is histogram; if so, skip it, it can't be encoded in sedml 1.x
                SolverTaskDescription simTaskDesc = vcSimulation.getSolverTaskDescription();
                if (simContext.getGeometry().getDimension() == 0 && simContext.isStoch()) {
                    long numOfTrials = simTaskDesc.getStochOpt().getNumOfTrials();
                    if (numOfTrials > 1) {
                        String msg = simContextName + " ( " + vcSimulation.getName() + " ) : export of non-spatial stochastic simulation with histogram option to SEDML not supported at this time.";
                        throw new Exception(msg);
                    }
                }

                // 2 ------->
                // create sedmlSimulation (UniformTimeCourse) with specs and algorithm parameters
                UniformTimeCourse utcSim = this.createSedMLSim(simTaskDesc);

                // 3 ------->
                // create Tasks
                Set<SId> dataGeneratorTasksSet = new LinkedHashSet<>();    // tasks not referenced as subtasks by any other (repeated) task; only these will have data generators
                MathOverrides mathOverrides = vcSimulation.getMathOverrides(); // need to clone so we can manipulate expressions
                this.createSedMLTasks(simContextCnt, l2gMap, simContextName, simContextId,
                        vcSimulation, utcSim, dataGeneratorTasksSet, mathOverrides, languageURN);

                // 4 ------->
                // Create DataGenerators

                List<DataGenerator> dataGeneratorsOfSim = this.createSEDMLDataGens(sbmlString, simContext, dataGeneratorTasksSet);

                // 5 ------->
                // create Report and Plot

                for (SId taskRef : dataGeneratorTasksSet) {
                    this.createSedMLOutputs(simContext, vcSimulation, dataGeneratorsOfSim, taskRef);
                }
                this.sedmlRecorder.addTaskRecord(vcSimulation.getName(), TaskType.SIMULATION, TaskResult.SUCCEEDED, null);
            } catch (Exception e) {
                String msg = "SEDML export failed for simulation '" + vcSimulation.getName() + "': " + e.getMessage();
                logger.error(msg, e);
                this.sedmlRecorder.addTaskRecord(vcSimulation.getName(), TaskType.SIMULATION, TaskResult.FAILED, e);
                System.err.println(this.sedmlRecorder.getRecordsAsCSV());
                throw e;
            }
            this.simCount++;
        }
    }

    /**
     * The 'time' data generator for a task, looked up by the id it was actually given rather than
     * by rebuilding that id here — the allocator is free to move it, and outputs are meaningless
     * without an x axis.
     */
    private DataGenerator findTimeDataGenerator(SId taskRef, SimulationContext simContext) {
        SId timeDataGenId = this.timeDataGeneratorIdByTask.get(taskRef);
        DataGenerator dgTime = timeDataGenId == null ? null : this.sedmlModel.findDataGeneratorById(timeDataGenId);
        if (dgTime == null) {
            throw new RuntimeException("DataGenerator referring time could not be found (sim context: '" + simContext.getName() + "')");
        }
        return dgTime;
    }

    private void createSedMLOutputs(SimulationContext simContext, Simulation vcSimulation, List<DataGenerator> dataGeneratorsOfSim, SId taskRef) {
        // add output to sedml Model : 1 plot2d for each non-spatial simulation with all vars (species/output functions) vs time (1 curve per var)
        // ignoring output for spatial deterministic (spatial stochastic is not exported to SEDML) and non-spatial stochastic applications with histogram
        if (!(simContext.getGeometry().getDimension() > 0)) {
            String plot2dId = this.uniqueId("plot2d_" + TokenMangler.mangleToSName(vcSimulation.getName()), "plot");
            String reportId = this.uniqueId("report_" + TokenMangler.mangleToSName(vcSimulation.getName()), "report");
            //								String reportId = "__plot__" + plot2dId;
            String plotName = simContext.getName() + "_" + vcSimulation.getName() + "_plot";
            Plot2D sedmlPlot2d = new Plot2D(new SId(plot2dId), plotName);
            Report sedmlReport = new Report(new SId(reportId), plotName);

            sedmlPlot2d.setNotes(this.createNotesElement("Plot of all variables and output functions from application '" + simContext.getName() + "' ; simulation '" + vcSimulation.getName() + "' in VCell model"));
            sedmlReport.setNotes(this.createNotesElement("Report of all variables and output functions from application '" + simContext.getName() + "' ; simulation '" + vcSimulation.getName() + "' in VCell model"));
            DataGenerator dgTime = this.findTimeDataGenerator(taskRef, simContext);
            SId xDataRef = dgTime.getId();
            SId xDatasetXId = this.uniqueSId("__data_set__" + plot2dId + dgTime.getIdAsString(), "dataSet");
            DataSet dataSet = new DataSet(xDatasetXId, DATA_GENERATOR_TIME_NAME, "time", xDataRef);    // id, name, label, data generator reference
            sedmlReport.addDataSet(dataSet);

            // add a curve for each dataGenerator in SEDML model
            int curveCnt = 0;
            // String id, String name, ASTNode math
            for (DataGenerator dg : dataGeneratorsOfSim) {
                // no curve for time, since time is xDateReference
                if (dg.getId().equals(xDataRef)) {
                    continue;
                }
                SId curveId = this.uniqueSId("curve_" + plot2dId + "_" + dg.getIdAsString(), "curve");
                SId datasetYId = this.uniqueSId("__data_set__" + plot2dId + dg.getIdAsString(), "dataSet");
                Curve curve = new Curve(curveId, dg.getName(), xDataRef, dg.getId());
                sedmlPlot2d.addCurve(curve);
                //									// id, name, label, dataRef
                //									// dataset id    <- unique id
                //									// dataset name  <- data generator name
                //									// dataset label <- dataset id
                DataSet yDataSet = new DataSet(datasetYId, dg.getName(), dg.getIdAsString(), dg.getId());
                sedmlReport.addDataSet(yDataSet);
                curveCnt++;
            }
            this.sedmlModel.getSedML().addOutput(sedmlPlot2d);
            this.sedmlModel.getSedML().addOutput(sedmlReport);
        } else {        // spatial deterministic
            if (simContext.getApplicationType().equals(Application.NETWORK_DETERMINISTIC)) {    // we ignore spatial stochastic (Smoldyn)
                // TODO: add curves/surfaces to the plots
                SId plot3dId = this.uniqueSId("plot3d_" + TokenMangler.mangleToSName(vcSimulation.getName()), "plot");
                SId reportId = this.uniqueSId("report_" + TokenMangler.mangleToSName(vcSimulation.getName()), "report");
                String plotName = simContext.getName() + "plots";
                Plot3D sedmlPlot3d = new Plot3D(plot3dId, plotName);
                Report sedmlReport = new Report(reportId, plotName);

                sedmlPlot3d.setNotes(this.createNotesElement("Plot of all variables and output functions from application '" + simContext.getName() + "' ; simulation '" + vcSimulation.getName() + "' in VCell model"));
                sedmlReport.setNotes(this.createNotesElement("Report of all variables and output functions from application '" + simContext.getName() + "' ; simulation '" + vcSimulation.getName() + "' in VCell model"));
                DataGenerator dgTime = this.findTimeDataGenerator(taskRef, simContext);
                SId xDataRef = dgTime.getId();
                SId xDatasetXId = this.uniqueSId("__data_set__" + plot3dId.string() + dgTime.getIdAsString(), "dataSet");
                DataSet dataSet = new DataSet(xDatasetXId, DATA_GENERATOR_TIME_NAME, "time", xDataRef);    // id, name, label, data generator reference
                sedmlReport.addDataSet(dataSet);

                // add a curve for each dataGenerator in SEDML model
                int curveCnt = 0;
                // String id, String name, ASTNode math
                for (DataGenerator dg : dataGeneratorsOfSim) {
                    // no curve for time, since time is xDateReference
                    if (dg.getId().equals(xDataRef)) {
                        continue;
                    }
                    SId curveId = this.uniqueSId("curve_" + plot3dId.string() + "_" + dg.getIdAsString(), "curve");
                    SId datasetYId = this.uniqueSId("__data_set__" + plot3dId.string() + dg.getIdAsString(), "dataSet");

                    DataSet yDataSet = new DataSet(datasetYId, dg.getName(), dg.getIdAsString(), dg.getId());
                    sedmlReport.addDataSet(yDataSet);
                    curveCnt++;
                }
                this.sedmlModel.getSedML().addOutput(sedmlReport);
            }
        }
    }

    private List<DataGenerator> createSEDMLDataGens(String sbmlString, SimulationContext simContext, Set<SId> dataGeneratorTasksSet)
            throws IOException, SbmlException, XMLStreamException {
        List<DataGenerator> dataGeneratorsOfSim = new ArrayList<>();
        for (SId taskRef : dataGeneratorTasksSet) {
            // add one DataGenerator for 'time'
            SId timeDataGenId = this.uniqueSId(DATA_GENERATOR_TIME_NAME + "_" + taskRef.string(), "dataGen");
            this.timeDataGeneratorIdByTask.put(taskRef, timeDataGenId);
            SId timeVarId = this.uniqueSId(DATA_GENERATOR_TIME_SYMBOL + "_" + taskRef.string(), "var");
            Variable timeVar = new Variable(timeVarId, DATA_GENERATOR_TIME_SYMBOL, taskRef, VariableSymbol.TIME);
            ASTNode math = Libsedml.parseFormulaString(timeVarId.string());
            DataGenerator timeDataGen = new DataGenerator(timeDataGenId, timeDataGenId.string(), math);
            timeDataGen.addVariable(timeVar);
            dataGeneratorsOfSim.add(timeDataGen);

            String dataGenIdPrefix = "dataGen_" + taskRef.string();

            // add dataGenerators for species
            // get species list from SBML model.
            ArrayList<String> varNamesList = new ArrayList<>();
            if (sbmlString != null) {
                String[] sbmlVars = SimSpec.fromSBML(sbmlString).getVarsList();
                Collections.addAll(varNamesList, sbmlVars);
            } else {
                SpeciesContextSpec[] scSpecs = simContext.getReactionContext().getSpeciesContextSpecs();
                for (SpeciesContextSpec scs : scSpecs) {
                    varNamesList.add(scs.getSpeciesContext().getName());
                }
            }
            for (String varName : varNamesList) {
                SId varId = this.uniqueSId(TokenMangler.mangleToSName(varName) + "_" + taskRef.string(), "var");
                String xPathForSpecies = sbmlString != null ? this.sbmlSupport.getXPathForSpecies(varName) : VCMLSupport.getXPathForSpeciesContextSpec(simContext.getName(), varName);
                Variable sedmlVar = new Variable(varId, varName, taskRef, xPathForSpecies);
                ASTNode varMath = Libsedml.parseFormulaString(varId.string());
                SId dataGenId = this.uniqueSId(dataGenIdPrefix + "_" + TokenMangler.mangleToSName(varName), "dataGen"); //"dataGen_" + varCount; - old code
                DataGenerator dataGen = new DataGenerator(dataGenId, varName, varMath);
                dataGen.addVariable(sedmlVar);
                dataGeneratorsOfSim.add(dataGen);
            }
            // add dataGenerators for output functions
            // get output function list from SBML model
            varNamesList = new ArrayList<>();
            if (sbmlString != null) {
                SBMLDocument sbmlDoc = new SBMLReader().readSBMLFromString(sbmlString);
                List<Parameter> listofGlobalParams = sbmlDoc.getModel().getListOfParameters();
                for (Parameter sbmlGlobalParam : listofGlobalParams) {
                    // check whether it is a vcell-exported output function
                    Annotation paramAnnotation = sbmlGlobalParam.getAnnotation();
                    if (paramAnnotation != null && paramAnnotation.getNonRDFannotation() != null) {
                        XMLNode paramElement = paramAnnotation.getNonRDFannotation().getChildElement(XMLTags.SBML_VCELL_OutputFunctionTag, "*");
                        if (paramElement != null) {
                            String varName = sbmlGlobalParam.getId();
                            varNamesList.add(varName);
                        }
                    }
                }
            } else {
                List<AnnotatedFunction> ofs = simContext.getOutputFunctionContext().getOutputFunctionsList();
                for (AnnotatedFunction of : ofs) {
                    varNamesList.add(of.getName());
                }
            }
            for (String varName : varNamesList) {
                SId varId = this.uniqueSId(TokenMangler.mangleToSName(varName) + "_" + taskRef.string(), "var");
                String xPathForSpecies = sbmlString != null ? this.sbmlSupport.getXPathForGlobalParameter(varName) : VCMLSupport.getXPathForOutputFunction(simContext.getName(), varName);
                Variable sedmlVar = new Variable(varId, varName, taskRef, xPathForSpecies);
                ASTNode varMath = Libsedml.parseFormulaString(varId.string());
                SId dataGenId = this.uniqueSId(dataGenIdPrefix + "_" + TokenMangler.mangleToSName(varName), "dataGen"); //"dataGen_" + varCount; - old code
                DataGenerator dataGen = new DataGenerator(dataGenId, varName, varMath);
                dataGen.addVariable(sedmlVar);
                dataGeneratorsOfSim.add(dataGen);
            }
        }
        for (DataGenerator dataGen : dataGeneratorsOfSim) {
            this.sedmlModel.getSedML().addDataGenerator(dataGen);
        }
        return dataGeneratorsOfSim;
    }

    private UniformTimeCourse createSedMLSim(SolverTaskDescription simTaskDesc) {
        // list of kisao terms in vcell-core/src/main/resources/kisao_algs.obo
        SolverDescription vcSolverDesc = simTaskDesc.getSolverDescription();
        String kiSAOIdStr = vcSolverDesc.getKisao();
        Algorithm sedmlAlgorithm = new Algorithm(kiSAOIdStr);
        Notes an = this.createNotesElement("");    // we show the description of kisao terms for AlgorithmParameters as notes
        // for L1V4 and up, AlgorithmParameters has a "name" field we can use instead
        sedmlAlgorithm.setNotes(an);
        TimeBounds vcSimTimeBounds = simTaskDesc.getTimeBounds();
        double startingTime = vcSimTimeBounds.getStartingTime();
        String simName = simTaskDesc.getSimulation().getName();
        UniformTimeCourse utcSim = new UniformTimeCourse(this.uniqueSId(TokenMangler.mangleToSName(simName), "sim"), simName, startingTime, startingTime,
                vcSimTimeBounds.getEndingTime(), (int) simTaskDesc.getExpectedNumTimePoints(), sedmlAlgorithm);

        boolean enableAbsoluteErrorTolerance;        // --------- deal with error tolerance
        boolean enableRelativeErrorTolerance;
        if (vcSolverDesc.isSemiImplicitPdeSolver() || vcSolverDesc.isChomboSolver()) {
            enableAbsoluteErrorTolerance = false;
            enableRelativeErrorTolerance = true;
        } else if (vcSolverDesc.hasErrorTolerance()) {
            enableAbsoluteErrorTolerance = true;
            enableRelativeErrorTolerance = true;
        } else {
            enableAbsoluteErrorTolerance = false;
            enableRelativeErrorTolerance = false;
        }
        if (enableAbsoluteErrorTolerance) {
            ErrorTolerance et = simTaskDesc.getErrorTolerance();
            String kisaoStr = ErrorTolerance.ErrorToleranceDescription.Absolute.getKisao();
            String kisaoDesc = ErrorTolerance.ErrorToleranceDescription.Absolute.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, et.getAbsoluteErrorTolerance() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }
        if (enableRelativeErrorTolerance) {
            ErrorTolerance et = simTaskDesc.getErrorTolerance();
            String kisaoStr = ErrorTolerance.ErrorToleranceDescription.Relative.getKisao();
            String kisaoDesc = ErrorTolerance.ErrorToleranceDescription.Relative.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, et.getRelativeErrorTolerance() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }

        boolean enableDefaultTimeStep;        // ---------- deal with time step (code adapted from TimeSpecPanel.refresh()
        boolean enableMinTimeStep;
        boolean enableMaxTimeStep;
        if (vcSolverDesc.compareEqual(SolverDescription.StochGibson)) { // stochastic time
            enableDefaultTimeStep = false;
            enableMinTimeStep = false;
            enableMaxTimeStep = false;
        } else if (vcSolverDesc.compareEqual(SolverDescription.NFSim)) {
            enableDefaultTimeStep = false;
            enableMinTimeStep = false;
            enableMaxTimeStep = false;
        } else {
            // fixed time step solvers and non spatial stochastic solvers only show default time step.
            if (!vcSolverDesc.hasVariableTimestep() || vcSolverDesc.isNonSpatialStochasticSolver()) {
                enableDefaultTimeStep = true;
                enableMinTimeStep = false;
                enableMaxTimeStep = false;
            } else {
                // variable time step solvers shows min and max, but sundials solvers don't show min
                enableDefaultTimeStep = false;
                enableMinTimeStep = true;
                enableMaxTimeStep = true;
                if (vcSolverDesc.hasSundialsTimeStepping()) {
                    enableMinTimeStep = false;
                }
            }
        }
        if (vcSolverDesc == SolverDescription.SundialsPDE) {
            String kisaoStr = SolverDescription.AlgorithmParameterDescription.PDEMeshSize.getKisao();
            String kisaoDesc = SolverDescription.AlgorithmParameterDescription.PDEMeshSize.getDescription();
            ISize meshSize = simTaskDesc.getSimulation().getMeshSpecification().getSamplingSize();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, meshSize.toTemporaryKISAOvalue());
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }
        TimeStep ts = simTaskDesc.getTimeStep();
        if (enableDefaultTimeStep) {
            String kisaoStr = TimeStep.TimeStepDescription.Default.getKisao();
            String kisaoDesc = TimeStep.TimeStepDescription.Default.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, ts.getDefaultTimeStep() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }
        if (enableMinTimeStep) {
            String kisaoStr = TimeStep.TimeStepDescription.Minimum.getKisao();
            String kisaoDesc = TimeStep.TimeStepDescription.Minimum.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, ts.getMinimumTimeStep() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }
        if (enableMaxTimeStep) {
            String kisaoStr = TimeStep.TimeStepDescription.Maximum.getKisao();
            String kisaoDesc = TimeStep.TimeStepDescription.Maximum.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, ts.getMaximumTimeStep() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }

        if (simTaskDesc.getSimulation().getMathDescription().isNonSpatialStoch()) {    // ------- deal with seed
            NonspatialStochSimOptions nssso = simTaskDesc.getStochOpt();
            if (nssso.isUseCustomSeed()) {
                String kisaoStr = SolverDescription.AlgorithmParameterDescription.Seed.getKisao();    // 488
                String kisaoDesc = SolverDescription.AlgorithmParameterDescription.Seed.getDescription();
                AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, nssso.getCustomSeed() + "");
                sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
                this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
            }
        } else {
            // (... isRuleBased(), isSpatial(), isMovingMembrane(), isSpatialHybrid() ...
        }

        if (vcSolverDesc == SolverDescription.HybridEuler ||                        // -------- deal with hybrid solvers (non-spatial)
                vcSolverDesc == SolverDescription.HybridMilAdaptive ||
                vcSolverDesc == SolverDescription.HybridMilstein) {
            NonspatialStochHybridOptions nssho = simTaskDesc.getStochHybridOpt();

            String kisaoStr = SolverDescription.AlgorithmParameterDescription.Epsilon.getKisao();
            String kisaoDesc = SolverDescription.AlgorithmParameterDescription.Epsilon.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, nssho.getEpsilon() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);

            kisaoStr = SolverDescription.AlgorithmParameterDescription.Lambda.getKisao();
            kisaoDesc = SolverDescription.AlgorithmParameterDescription.Lambda.getDescription();
            sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, nssho.getLambda() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);

            kisaoStr = SolverDescription.AlgorithmParameterDescription.MSRTolerance.getKisao();
            kisaoDesc = SolverDescription.AlgorithmParameterDescription.MSRTolerance.getDescription();
            sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, nssho.getMSRTolerance() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }
        if (vcSolverDesc == SolverDescription.HybridMilAdaptive) {                    // --------- one more param for hybrid-adaptive
            NonspatialStochHybridOptions nssho = simTaskDesc.getStochHybridOpt();

            String kisaoStr = SolverDescription.AlgorithmParameterDescription.SDETolerance.getKisao();
            String kisaoDesc = SolverDescription.AlgorithmParameterDescription.SDETolerance.getDescription();
            AlgorithmParameter sedmlAlgorithmParameter = new AlgorithmParameter(kisaoStr, nssho.getSDETolerance() + "");
            sedmlAlgorithm.addAlgorithmParameter(sedmlAlgorithmParameter);
            this.addNotesChild(an, TokenMangler.mangleToSName(kisaoStr), kisaoDesc);
        }

        // add a note to utcSim to indicate actual solver name
        String simNotesStr = "Actual Solver Name : '" + vcSolverDesc.getDisplayLabel() + "'.";
        utcSim.setNotes(this.createNotesElement(simNotesStr));
        this.sedmlModel.getSedML().addSimulation(utcSim);
        return utcSim;
    }

    private void createSedMLTasks(int simContextCnt, Map<Pair<String, String>, String> l2gMap, String simContextName,
                                  String simContextId, Simulation vcSimulation, UniformTimeCourse utcSim,
                                  Set<SId> dataGeneratorTasksSet, MathOverrides mathOverrides, String languageURN)
            throws ExpressionException, MappingException {
        if (mathOverrides == null || !mathOverrides.hasOverrides()) {
            // no math overrides, add basic task.
            SId taskId = this.uniqueSId("tsk_" + simContextCnt + "_" + this.simCount, "tsk");
            Task sedmlTask = new Task(taskId, vcSimulation.getName(), new SId(simContextId), utcSim.getId());
            dataGeneratorTasksSet.add(sedmlTask.getId());
            this.sedmlModel.getSedML().addTask(sedmlTask);
//						taskRef = taskId;		// to be used later to add dataGenerators : one set of DGs per model (simContext).
            return;
        }

        String[] overriddenConstantNames = mathOverrides.getOverridenConstantNames();
        String[] scannedConstantsNames = mathOverrides.getScannedConstantNames();
        HashMap<String, SId> scannedParamHash = new HashMap<>();
        HashMap<String, String> unscannedParamHash = new HashMap<>();

        VariableSymbolTable varST = new VariableSymbolTable();
        String[] constantNames = mathOverrides.getAllConstantNames();
        final HashMap<String, Expression> substitutedConstants = new HashMap<>();
        {
            final ArrayList<Constant> overrides = new ArrayList<>();
            for (String constantName : constantNames) {
                overrides.add(new Constant(constantName, new Expression(mathOverrides.getActualExpression(constantName, MathOverrides.ScanIndex.ZERO))));
            }
            for (Constant override : overrides) {
                varST.addVar(override);
            }
            for (Constant override : overrides) {
                override.bind(varST);
            }
            for (Constant override : overrides) {
                Expression flattened = MathUtilities.substituteFunctions(override.getExpression(), varST, true);
                substitutedConstants.put(override.getName(), new Expression(flattened));
            }
        }

        // need to check for "leftover" overrides from parameter renaming or other model editing
        HashMap<String, String> missingParamHash = new HashMap<>();
        for (String name : scannedConstantsNames) {
            if (!mathOverrides.isUnusedParameter(name)) {
                scannedParamHash.put(name, new SId(name));
            } else {
                missingParamHash.put(name, name);
            }
        }
        for (String name : overriddenConstantNames) {
            if (!scannedParamHash.containsKey(name)) {
                if (!mathOverrides.isUnusedParameter(name)) {
                    unscannedParamHash.put(name, name);
                } else {
                    missingParamHash.put(name, name);
                }
            }
        }
        if (!missingParamHash.isEmpty()) {
            for (String missingParamName : missingParamHash.values()) {
                logger.error("ERROR: there is an override entry for non-existent parameter " + missingParamName);
                throw new MappingException("MathOverrides has entry for non-existent parameter " + missingParamName);
            }
        }

        SimulationContext simContext = (SimulationContext) vcSimulation.getSimulationOwner();
        MathSymbolMapping mathSymbolMapping = (MathSymbolMapping) simContext.getMathDescription().getSourceSymbolMapping();
        if (!unscannedParamHash.isEmpty() && scannedParamHash.isEmpty()) {
            // only parameters with simple overrides (numeric/expression) no scans
            // create new model with change for each parameter that has override; add simple task
            SId overriddenSimContextId = this.uniqueSId(simContextId + "_" + this.overrideCount, "model");
            String overriddenSimContextName = simContextName + " modified";
            Model sedModel = new Model(overriddenSimContextId, overriddenSimContextName, languageURN, "#" + simContextId);
            this.overrideCount++;

            int variableCount = 0;
            for (String unscannedParamName : unscannedParamHash.values()) {
                SymbolTableEntry ste = getSymbolTableEntryForModelEntity(mathSymbolMapping, unscannedParamName);
                Expression unscannedParamExpr = mathOverrides.getActualExpression(unscannedParamName, MathOverrides.ScanIndex.ZERO);
                unscannedParamExpr = SEDMLExporter.withNumericKMOLE(unscannedParamExpr, simContext);
                unscannedParamExpr = this.adjustIfRateParam(vcSimulation, ste, unscannedParamExpr);
                if (unscannedParamExpr.isNumeric()) {
                    // if expression is numeric, add ChangeAttribute to model created above
                    XPathTarget targetXpath = this.getTargetAttributeXPath(ste, l2gMap, simContext);
                    ChangeAttribute changeAttribute = new ChangeAttribute(targetXpath, unscannedParamExpr.infix());
                    sedModel.addChange(changeAttribute);
                } else {
                    Map<String, XPathTarget> symbolToTargetMap = new LinkedHashMap<>();
                    // create setValue for unscannedParamName (which contains a scanned param in its expression)
                    String[] symbols = unscannedParamExpr.getSymbols();
                    for (String symbol : symbols) {
                        SymbolTableEntry entry = getSymbolTableEntryForModelEntity(mathSymbolMapping, symbol);
                        XPathTarget target = this.getTargetAttributeXPath(entry, l2gMap, simContext);
                        symbolToTargetMap.put(symbol, target);
                    }

                    // non-numeric expression : add 'computeChange' to modified model
                    XPathTarget targetXpath = this.getTargetAttributeXPath(ste, l2gMap, simContext);
                    ComputeChange computeChange = new ComputeChange(targetXpath);

                    Expression expr = new Expression(unscannedParamExpr);
                    String[] exprSymbols = expr.getSymbols();
                    for (String symbol : exprSymbols) {
                        SId varName = this.uniqueSId(overriddenSimContextId.string() + "_" + symbol + "_" + variableCount, "var");
                        Variable sedmlVar = new Variable(varName, varName.string(), symbolToTargetMap.get(symbol).toString(), overriddenSimContextId);
                        expr.substituteInPlace(new Expression(symbol), new Expression(varName.string()));
                        computeChange.addVariable(sedmlVar);
                        variableCount++;
                    }
                    ASTNode math = Libsedml.parseFormulaString(expr.infix());
                    computeChange.setMath(math);
                    sedModel.addChange(computeChange);
                }
            }
            this.sedmlModel.getSedML().addModel(sedModel);

            SId taskId = this.uniqueSId("tsk_" + simContextCnt + "_" + this.simCount, "tsk");
            Task sedmlTask = new Task(taskId, vcSimulation.getName(), sedModel.getId(), utcSim.getId());
            dataGeneratorTasksSet.add(sedmlTask.getId());
            this.sedmlModel.getSedML().addTask(sedmlTask);
        } else if (!scannedParamHash.isEmpty() && unscannedParamHash.isEmpty()) {
            // only parameters with scans
            SId taskId = this.uniqueSId("tsk_" + simContextCnt + "_" + this.simCount, "tsk");
            Task sedmlTask = new Task(taskId, vcSimulation.getName(), new SId(simContextId), utcSim.getId());
            dataGeneratorTasksSet.add(sedmlTask.getId());
            this.sedmlModel.getSedML().addTask(sedmlTask);

            int repeatedTaskIndex = 0;
            SId ownerTaskId = taskId;
            for (String scannedConstName : scannedConstantsNames) {
                SId repeatedTaskId = this.uniqueSId("repTsk_" + simContextCnt + "_" + this.simCount + "_" + repeatedTaskIndex, "repTsk");
                SId rangeId = this.uniqueSId("range_" + simContextCnt + "_" + this.simCount + "_" + scannedConstName, "range");
                RepeatedTask rt = this.createSedMLRepeatedTask(rangeId, l2gMap, simContext, dataGeneratorTasksSet, mathOverrides, ownerTaskId, scannedConstName, repeatedTaskId, new SId(simContextId));
                ownerTaskId = repeatedTaskId;
                repeatedTaskIndex++;
                this.sedmlModel.getSedML().addTask(rt);
            }

        } else {
            // both scanned and simple parameters : create new model with change for each simple override; add RepeatedTask
            Map<SId, RepeatedTask> rangeIdToOwningRepeatedTaskHash = new LinkedHashMap<>();
            List<RepeatedTask> repeatedTasksList = new ArrayList<>();

            // create new model with change for each unscanned parameter that has override
            SId overriddenSimContextId = this.uniqueSId(simContextId + "_" + this.overrideCount, "model");
            String overriddenSimContextName = simContextName + " modified";
            Model sedModel = new Model(overriddenSimContextId, overriddenSimContextName, languageURN, "#" + simContextId);
            this.overrideCount++;

            SId taskId = this.uniqueSId("tsk_" + simContextCnt + "_" + this.simCount, "tsk");
            Task sedmlTask = new Task(taskId, vcSimulation.getName(), overriddenSimContextId, utcSim.getId());
            dataGeneratorTasksSet.add(sedmlTask.getId());
            this.sedmlModel.getSedML().addTask(sedmlTask);

            // scanned parameters
            int repeatedTaskIndex = 0;
            int variableCount = 0;
            SId ownerTaskId = taskId;
            for (String scannedConstName : scannedConstantsNames) {
                SId repeatedTaskId = this.uniqueSId("repTsk_" + simContextCnt + "_" + this.simCount + "_" + repeatedTaskIndex, "repTsk");
                SId rangeId = this.uniqueSId("range_" + simContextCnt + "_" + this.simCount + "_" + scannedConstName, "range");
                RepeatedTask rt = this.createSedMLRepeatedTask(rangeId, l2gMap, simContext, dataGeneratorTasksSet, mathOverrides, ownerTaskId, scannedConstName, repeatedTaskId, overriddenSimContextId);
                ownerTaskId = repeatedTaskId;
                repeatedTaskIndex++;

                // use scannedParamHash to store rangeId for that param, since it might be needed if unscanned param has a scanned param in expr.
                if (scannedParamHash.get(scannedConstName).string().equals(scannedConstName)) {
                    // the hash was originally populated as <scannedParamName, scannedParamName>. Replace 'value' with rangeId for scannedParam
                    scannedParamHash.put(scannedConstName, rangeId);
                    rangeIdToOwningRepeatedTaskHash.put(rangeId, rt);        // we'll need the right repeated task for this range later on, in the unscanned loop
                }
                // add to local list; will be added to sedml doc later
                repeatedTasksList.add(rt);
            }

            // for unscanned parameter overrides
            for (String unscannedParamName : unscannedParamHash.values()) {
                SymbolTableEntry ste = getSymbolTableEntryForModelEntity(mathSymbolMapping, unscannedParamName);
                Expression unscannedParamExpr = mathOverrides.getActualExpression(unscannedParamName, MathOverrides.ScanIndex.ZERO);
                unscannedParamExpr = SEDMLExporter.withNumericKMOLE(unscannedParamExpr, simContext);
                unscannedParamExpr = this.adjustIfRateParam(vcSimulation, ste, unscannedParamExpr);
                if (unscannedParamExpr.isNumeric()) {
                    // if expression is numeric, add ChangeAttribute to model created above
                    XPathTarget targetXpath = this.getTargetAttributeXPath(ste, l2gMap, simContext);
                    ChangeAttribute changeAttribute = new ChangeAttribute(targetXpath, unscannedParamExpr.infix());
                    sedModel.addChange(changeAttribute);
                } else {
                    // check for any scanned parameter in unscanned parameter expression
                    String[] exprSymbols = unscannedParamExpr.getSymbols();
                    boolean bHasScannedParameter = false;
                    List<String> scannedParamNameInUnscannedParamExpList = new ArrayList<>();
                    for (String symbol : exprSymbols) {
                        if (scannedParamHash.get(symbol) != null) {
                            bHasScannedParameter = true;
                            scannedParamNameInUnscannedParamExpList.add(symbol);
                        }
                    }
                    // (scanned parameter in expr) ? (add setValue for unscanned param in repeatedTask) : (add computeChange to modifiedModel)
                    Map<String, XPathTarget> symbolToTargetMap = new LinkedHashMap<>();
                    String[] symbols = unscannedParamExpr.getSymbols();
                    for (String symbol : symbols) {
                        SymbolTableEntry entry = getSymbolTableEntryForModelEntity(mathSymbolMapping, symbol);
                        XPathTarget target = this.getTargetAttributeXPath(entry, l2gMap, simContext);
                        symbolToTargetMap.put(symbol, target);
                    }
                    if (bHasScannedParameter) {
                        // create setValue for unscannedParamName (which contains a scanned param in its expression)
                        SymbolTableEntry entry = getSymbolTableEntryForModelEntity(mathSymbolMapping, unscannedParamName);
                        XPathTarget target = this.getTargetAttributeXPath(entry, l2gMap, simContext);
                        Set<SId> rangeIdSet = new HashSet<>();
                        for (String scannedParamNameInUnscannedParamExp : scannedParamNameInUnscannedParamExpList) {
                            SId rangeId = scannedParamHash.get(scannedParamNameInUnscannedParamExp);
                            rangeIdSet.add(rangeId);    // all the ranges referred in the scannedParamNameInUnscannedParamExpList
                        }
                        for (SId rangeId : rangeIdSet) {
                            SetValue setValue = new SetValue(target, rangeId, overriddenSimContextId);    // @TODO: we have no range??
                            Expression expr = new Expression(unscannedParamExpr);
                            for (String symbol : symbols) {
                                SId symbolName = this.uniqueSId(rangeId.string() + "_" + symbol + "_" + variableCount, "var");
                                Variable sedmlVar = new Variable(symbolName, symbolName.string(), symbolToTargetMap.get(symbol).toString(), overriddenSimContextId);    // sbmlSupport.getXPathForSpecies(symbol));
                                setValue.addVariable(sedmlVar);
                                expr.substituteInPlace(new Expression(symbol), new Expression(symbolName.string()));
                                variableCount++;
                            }
                            ASTNode math = Libsedml.parseFormulaString(expr.infix());
                            setValue.setMath(math);
                            RepeatedTask rtRecovered = rangeIdToOwningRepeatedTaskHash.get(rangeId);
                            rtRecovered.addChange(setValue);
                        }
                    } else {
                        // non-numeric expression : add 'computeChange' to modified model
                        XPathTarget targetXpath = this.getTargetAttributeXPath(ste, l2gMap, simContext);
                        ComputeChange computeChange = new ComputeChange(targetXpath);
                        Expression expr = new Expression(unscannedParamExpr);
                        for (String symbol : exprSymbols) {
                            SId varName = this.uniqueSId(overriddenSimContextId.string() + "_" + symbol + "_" + variableCount, "var");
                            Variable sedmlVar = new Variable(varName, varName.string(), symbolToTargetMap.get(symbol).toString(), overriddenSimContextId);
                            expr.substituteInPlace(new Expression(symbol), new Expression(varName.string()));
                            computeChange.addVariable(sedmlVar);
                            variableCount++;
                        }
                        ASTNode math = Libsedml.parseFormulaString(expr.infix());
                        computeChange.setMath(math);
                        sedModel.addChange(computeChange);
                    }
                }
            }
            this.sedmlModel.getSedML().addModel(sedModel);
            for (RepeatedTask rt : repeatedTasksList) {
                this.sedmlModel.getSedML().addTask(rt);
            }
        }
    }

    /**
     * Converting a model to SBML units leaves KMOLE in override values (a membrane density override becomes e.g.
     * {@code 2.7 * KMOLE}). KMOLE is a fixed number, so evaluate it: the value stays a number (a changeAttribute
     * or numeric range), not a computeChange over a KMOLE variable that importers cannot resolve.
     */
    static Expression withNumericKMOLE(Expression expression, SimulationContext simContext) throws ExpressionException {
        ReservedSymbol kmole = simContext.getModel().getKMOLE();
        if (null == expression || null == kmole || !expression.hasSymbol(kmole.getName())) return expression;
        Expression numeric = new Expression(expression);
        numeric.substituteInPlace(new Expression(kmole.getName()), new Expression(kmole.getExpression().evaluateConstant()));
        numeric = numeric.flattenSafe();
        return numeric.isNumeric() ? new Expression(numeric.evaluateConstant()) : numeric;
    }

    private static ConstantArraySpec withNumericKMOLE(ConstantArraySpec spec, SimulationContext simContext) throws ExpressionException {
        if (spec.getType() == ConstantArraySpec.TYPE_INTERVAL) {
            Expression min = SEDMLExporter.withNumericKMOLE(spec.getMinValue(), simContext);
            Expression max = SEDMLExporter.withNumericKMOLE(spec.getMaxValue(), simContext);
            if (min == spec.getMinValue() && max == spec.getMaxValue()) return spec;
            return ConstantArraySpec.createIntervalSpec(spec.getName(), min.infix(), max.infix(), spec.getNumValues(), spec.isLogInterval());
        }
        Constant[] constants = spec.getConstants();
        String[] values = new String[constants.length];
        boolean changed = false;
        for (int constantIndex = 0; constantIndex < constants.length; constantIndex++) {
            Expression value = SEDMLExporter.withNumericKMOLE(constants[constantIndex].getExpression(), simContext);
            changed |= value != constants[constantIndex].getExpression();
            values[constantIndex] = value.infix();
        }
        return changed ? ConstantArraySpec.createListSpec(spec.getName(), values) : spec;
    }

    private Expression adjustIfRateParam(Simulation vcSimulation, SymbolTableEntry ste, Expression unscannedParamExpr)
            throws ExpressionException {
        if (ste instanceof KineticsParameter kp) {
            if (kp.getKinetics().getAuthoritativeParameter() == kp) {
                SimulationContext simulationContext = (SimulationContext) vcSimulation.getSimulationOwner();
                boolean bSpatial = simulationContext.getGeometry().getDimension() > 0;
                boolean bLumped = kp.getKinetics() instanceof LumpedKinetics;
                if (!bLumped && !bSpatial) {
                    MathSymbolMapping msm = (MathSymbolMapping) simulationContext.getMathDescription().getSourceSymbolMapping();
                    cbit.vcell.math.Variable structSize = msm.getVariable(simulationContext.getGeometryContext().getStructureMapping(kp.getKinetics().getReactionStep().getStructure()).getSizeParameter());
                    unscannedParamExpr = Expression.mult(unscannedParamExpr, new Expression(structSize.getName()));
                }
            }
        }
        return unscannedParamExpr;
    }

    private RepeatedTask createSedMLRepeatedTask(SId rangeId, Map<Pair<String, String>, String> l2gMap,
                                                 SimulationContext simContext, Set<SId> dataGeneratorTasksSet,
                                                 MathOverrides mathOverrides, SId ownerTaskId, String scannedConstName, SId repeatedTaskId, SId modelReferenceId)
            throws ExpressionException, MappingException {
        RepeatedTask rt = new RepeatedTask(repeatedTaskId, mathOverrides.getSimulation().getName(), true, rangeId);
        dataGeneratorTasksSet.add(repeatedTaskId);
        SubTask subTask = new SubTask(0, ownerTaskId);
        dataGeneratorTasksSet.remove(ownerTaskId);
        rt.addSubtask(subTask);
        ConstantArraySpec constantArraySpec = mathOverrides.getConstantArraySpec(scannedConstName);
        MathSymbolMapping mathSymbolMapping = (MathSymbolMapping) simContext.getMathDescription().getSourceSymbolMapping();
        // list of Ranges, if sim is parameter scan.
        Range r = this.createSedMLRange(rangeId, rt, constantArraySpec, scannedConstName, simContext, l2gMap, modelReferenceId, mathOverrides.getSimulation());
        // list of Changes
        SymbolTableEntry ste = getSymbolTableEntryForModelEntity(mathSymbolMapping, scannedConstName);
        XPathTarget target = this.getTargetAttributeXPath(ste, l2gMap, simContext);
        //ASTNode math1 = new ASTCi(r.getId());		// was scannedConstName
        ASTNode math1 = Libsedml.parseFormulaString(r.getId().string());        // here the math is always the range id expression
        SetValue setValue = new SetValue(target, r.getId(), modelReferenceId);
        setValue.setMath(math1);
        rt.addChange(setValue);
        return rt;
    }

    private Range createSedMLRange(SId rangeId, RepeatedTask rt, ConstantArraySpec constantArraySpec, String scannedConstantName, SimulationContext simContext, Map<Pair<String, String>, String> l2gMap, SId modelReferenceId, Simulation vcSim)
            throws ExpressionException, MappingException {
        Range r;
        SimulationContext sc = (SimulationContext) vcSim.getSimulationOwner();
        SymbolReplacement sr = sc.getMathOverridesResolver().getSymbolReplacement(scannedConstantName, true);
        String cName = sr != null ? sr.newName : scannedConstantName;
        MathSymbolMapping msm = (MathSymbolMapping) simContext.getMathDescription().getSourceSymbolMapping();
        SymbolTableEntry ste = msm.getBiologicalSymbol(vcSim.getMathOverrides().getConstant(cName))[0];
        constantArraySpec = SEDMLExporter.withNumericKMOLE(constantArraySpec, simContext);
        if (constantArraySpec.getType() == ConstantArraySpec.TYPE_INTERVAL) {
            // ------ Uniform Range
            UniformType type = constantArraySpec.isLogInterval() ? UniformType.LOG : UniformType.LINEAR;
            if (constantArraySpec.getMinValue().isNumeric() && constantArraySpec.getMaxValue().isNumeric()) {
                r = new UniformRange(rangeId, constantArraySpec.getMinValue().evaluateConstant(),
                        constantArraySpec.getMaxValue().evaluateConstant(), constantArraySpec.getNumValues(), type);
                rt.addRange(r);
                return r;
            } else {
                r = new UniformRange(rangeId, 1, 2, constantArraySpec.getNumValues(), type);
                rt.addRange(r);
                // now make a FunctionalRange with expressions
                FunctionalRange fr = new FunctionalRange(this.uniqueSId("fr_" + rangeId.string(), "range"), rangeId);
                Expression expMin = constantArraySpec.getMinValue();
                expMin = this.adjustIfRateParam(vcSim, ste, expMin);
                Expression expMax = constantArraySpec.getMaxValue();
                expMax = this.adjustIfRateParam(vcSim, ste, expMax);
                Expression trans = Expression.add(new Expression(rangeId.string()), new Expression("-1"));
                Expression func = Expression.add(expMax, Expression.negate(expMin));
                func = Expression.mult(func, trans);
                func = Expression.add(expMin, func);
                this.createFunctionalRangeElements(fr, func, simContext, l2gMap, modelReferenceId);
                rt.addRange(fr);
                return fr;
            }
        } else {
            // ----- Vector Range
            // we try to preserve symbolic values coming from unit transforms...
            cbit.vcell.math.Constant[] cs = constantArraySpec.getConstants();
            ArrayList<Double> values = new ArrayList<>();
            Expression expFact = null;
            for (Constant c : cs) {
                if (!(c.getExpression().evaluateConstant() == 0)) {
                    expFact = c.getExpression();
                    break;
                }
            }
            // compute list of numeric multipliers
            for (Constant c : cs) {
                Expression exp = c.getExpression();
                exp = Expression.div(exp, expFact).simplifyJSCL();
                values.add(exp.evaluateConstant());
            }
            r = new VectorRange(rangeId, values);
            rt.addRange(r);
            // now make a FunctionalRange with expressions
            FunctionalRange fr = new FunctionalRange(this.uniqueSId("fr_" + rangeId.string(), "range"), rangeId);
            expFact = Expression.mult(new Expression(rangeId.string()), expFact);
            expFact = this.adjustIfRateParam(vcSim, ste, expFact);
            this.createFunctionalRangeElements(fr, expFact, simContext, l2gMap, modelReferenceId);
            rt.addRange(fr);
            return fr;
        }
    }

    private void createFunctionalRangeElements(FunctionalRange fr, Expression func, SimulationContext simContext,
                                               Map<Pair<String, String>, String> l2gMap, SId modelReferenceId) throws ExpressionException, MappingException {
        String[] symbols = func.getSymbols();
        MathSymbolMapping msm = (MathSymbolMapping) simContext.getMathDescription().getSourceSymbolMapping();
        for (String symbol : symbols) {
            if (symbol.equals(fr.getRange().string())) continue;
            SymbolTableEntry entry = getSymbolTableEntryForModelEntity(msm, symbol);
            XPathTarget target = this.getTargetAttributeXPath(entry, l2gMap, simContext);
            SId symbolName = this.uniqueSId(fr.getRange().string() + "_" + symbol, "var");
            Variable sedmlVar = new Variable(symbolName, symbolName.string(), target.toString(), modelReferenceId);    // sbmlSupport.getXPathForSpecies(symbol));
            fr.addVariable(sedmlVar);
            func.substituteInPlace(new Expression(symbol), new Expression(symbolName.string()));
        }
        ASTNode math = Libsedml.parseFormulaString(func.infix());
        fr.setMath(math);
    }

    private void writeModelSBML(String savePath, String sBaseFileName, String sbmlString, SimulationContext simContext) throws IOException {
        String simContextName = simContext.getName();
        String simContextId = getSimContextId(simContext);
        String filePathStrAbsolute = Paths.get(savePath, sBaseFileName + "_" + simContextId + ".xml").toString();
        String filePathStrRelative = sBaseFileName + "_" + simContextId + ".xml";
        XmlUtil.writeXMLStringToFile(sbmlString, filePathStrAbsolute, true);
        this.modelFilePathStrAbsoluteList.add(filePathStrRelative);
        this.sedmlModel.getSedML().addModel(new Model(new SId(simContextId), simContextName, this.sbmlLanguageURN, filePathStrRelative));
    }

    private Notes createNotesElement(String notesStr) {
        // create some xhtml. E.g.,
        org.jdom2.Element para = new org.jdom2.Element("p");
        para.setText(notesStr);
        // create a notes element
        return new Notes(para);
    }

    private void addNotesChild(Notes note, String kisao, String desc) {
        Element sub = new Element("AlgorithmParameter", "http://www.biomodels.net/kisao/KISAO_FULL#");
        sub.setAttribute(TokenMangler.mangleToSName(kisao), desc);
        note.addNote(sub);
    }

    public static SymbolTableEntry getSymbolTableEntryForModelEntity(MathSymbolMapping mathSymbolMapping, String paramName) throws MappingException {
        cbit.vcell.math.Variable mathVar = mathSymbolMapping.findVariableByName(paramName);
        if (mathVar == null) {
            throw new MappingException("No variable found for parameter: " + paramName);
        }
        SymbolTableEntry[] stEntries = mathSymbolMapping.getBiologicalSymbol(mathVar);
        if (stEntries == null) {
            throw new MappingException("No matching biological symbol for variable: " + mathVar);
        }

        // if the extra stes in the array are KineticsProxyParameters/ModelQuantities, remove them from array. Should be left with only one entry for overriddenConstantName
        if (stEntries.length > 1) {
            //
            // If there are more than one stEntries, usually, it is a regular ste (species, global parameter, structure, etc) together with
            // kineticsProxyParameters (that have the regular ste as target) or Model quantities (structure size, membrane voltage).
            // So filtering out the kinticProxyParametes should leave only the regular parameter,
            // which is what we want. If there are more, then there is a problem.
            //
            List<SymbolTableEntry> steList = new ArrayList<>(Arrays.asList(stEntries));
            for (SymbolTableEntry stEntry : stEntries) {
                if (stEntry instanceof ProxyParameter) {
                    SymbolTableEntry ppTargetSte = ((ProxyParameter) stEntry).getTarget();
                    if (steList.contains(ppTargetSte) || ppTargetSte instanceof ModelQuantity) {
                        steList.remove(stEntry);
                    }
                }
                if (stEntry instanceof ModelQuantity) {
                    steList.remove(stEntry);
                }
            }
            // after removing proxy parameters, cannot have more than one ste in list
            if (steList.isEmpty()) {
                throw new MappingException("No mapping entry for constant : '" + paramName + "'.");
            }
            if (steList.size() > 1) {
                throw new MappingException("Cannot have more than one mapping entry for constant : '" + paramName + "'.");
            }
            SymbolTableEntry[] stes = steList.toArray(SymbolTableEntry[]::new);
            return stes[0];
        } else {
            return stEntries[0];
        }
    }

    /**
     * The symbols this SBML initialises with an {@code <initialAssignment>}. Empty for the VCML
     * export path, where {@code sbmlString} is null.
     */
    static Set<String> readInitialAssignmentSymbols(String sbmlString) {
        if (sbmlString == null) {
            return Collections.emptySet();
        }
        try {
            SBMLDocument sbmlDoc = new SBMLReader().readSBMLFromString(sbmlString);
            Set<String> symbols = new LinkedHashSet<>();
            for (InitialAssignment initialAssignment : sbmlDoc.getModel().getListOfInitialAssignments()) {
                if (initialAssignment.isSetVariable()) {
                    symbols.add(initialAssignment.getVariable());
                }
            }
            return symbols;
        } catch (XMLStreamException e) {
            // the SBML was produced a moment ago and is parsed again elsewhere; if it somehow will
            // not parse, fall back to the attribute target rather than fail the whole export
            logger.warn("could not re-read exported SBML to find initialAssignments; "
                    + "SED-ML will target initialConcentration attributes", e);
            return Collections.emptySet();
        }
    }

    private XPathTarget getTargetAttributeXPath(SymbolTableEntry ste, Map<Pair<String, String>, String> l2gMap, SimulationContext simContext) {
        // VCML model format
        if (null == l2gMap) return SEDMLExporter.getVCMLTargetXPath(ste, simContext);
        // SBML model format
        return SEDMLExporter.getSBMLTargetXPath(ste, l2gMap, this.speciesWithInitialAssignment);
    }

    /**
     * The SED-ML target for a VCell entity in the SBML this exporter writes for its application.
     * {@link VcmlSourceConversion} uses it to retarget changes in VCML-sourced SED-ML, so both
     * produce the same targets.
     *
     * @param l2gMap local-to-global kinetic parameter map returned with the SBML
     * @param speciesWithInitialAssignment species the SBML initializes with an initialAssignment
     *                                     (see {@link #readInitialAssignmentSymbols(String)})
     */
    static XPathTarget getSBMLTargetXPath(SymbolTableEntry ste, Map<Pair<String, String>, String> l2gMap,
                                          Set<String> speciesWithInitialAssignment) {
        if (ste instanceof SpeciesContext || ste instanceof SpeciesContextSpecParameter) {
            return SEDMLExporter.getSBMLSpeciesTargetXPath(ste, speciesWithInitialAssignment);
        }
        if (ste instanceof ModelParameter || ste instanceof ReservedSymbol) {
            // can only change parameter value.
            return new XPathTarget(new SBMLSupport().getXPathForGlobalParameter(ste.getName(), ParameterAttribute.value));
        }
        if (ste instanceof Structure || ste instanceof Structure.StructureSize || ste instanceof StructureMappingParameter) {
            return SEDMLExporter.getSBMLCompartmentTargetXPath(ste);
        }
        if (ste instanceof KineticsParameter kineticsParameter) {
            return SEDMLExporter.getSBMLKineticsTargetXPath(kineticsParameter, l2gMap);
        }
        if (ste instanceof Membrane.MembraneVoltage) {
            // they are exported as globals
            return new XPathTarget(new SBMLSupport().getXPathForGlobalParameter(TokenMangler.mangleToSName(ste.getName()), ParameterAttribute.value));
        }
        logger.error("redundant error log: " + "Entity should be SpeciesContext, Structure, ModelParameter, ReserverdSymbol, KineticsParameter, or MembraneVoltage : " + ste.getClass());
        throw new RuntimeException("Unsupported entity in SBML model export: " + ste.getClass());
    }

    /** A species, or a species' initial concentration, initial count or diffusion rate. */
    private static XPathTarget getSBMLSpeciesTargetXPath(SymbolTableEntry ste, Set<String> speciesWithInitialAssignment) {
        SBMLSupport sbmlSupport = new SBMLSupport();
        String speciesId = ste instanceof SpeciesContextSpecParameter scsp
                ? TokenMangler.mangleToSName(scsp.getSpeciesContext().getName())
                : TokenMangler.mangleToSName(ste.getName());
        String speciesAttr = SEDMLExporter.getSpeciesParameterAttribute(ste);
        if (speciesAttr.isEmpty()) {
            return new XPathTarget(sbmlSupport.getXPathForCompartment(speciesId));
        }
        if ("initialConcentration".equalsIgnoreCase(speciesAttr) || "initConc".equalsIgnoreCase(speciesAttr)) {
            // Follow whichever form the SBML export actually emitted. SBMLExporter writes an
            // initialConcentration attribute only when the initial expression evaluates to a
            // constant, and an <initialAssignment> otherwise (a membrane species carrying the
            // KMOLE unit conversion takes the latter path), in which case the attribute is
            // absent and an XPath naming it matches nothing. Retargeting rather than adding the
            // attribute is also the only correct option: SBML gives an initialAssignment
            // precedence, so a change aimed at the attribute would be silently ignored.
            if (speciesWithInitialAssignment.contains(speciesId)) {
                return new XPathTarget(sbmlSupport.getXPathForInitialAssignment(speciesId));
            }
            return new XPathTarget(sbmlSupport.getXPathForSpecies(speciesId, SpeciesAttribute.initialConcentration));
        }
        if ("initialCount".equalsIgnoreCase(speciesAttr) || "initCount".equalsIgnoreCase(speciesAttr)) {
            return new XPathTarget(sbmlSupport.getXPathForSpecies(speciesId, SpeciesAttribute.initialAmount));
        }
        if ("diff".equalsIgnoreCase(speciesAttr)) {
            return new XPathTarget(sbmlSupport.getXPathForGlobalParameter(speciesId + "_" + speciesAttr, ParameterAttribute.value));
        }
        throw new RuntimeException("Unknown species attribute '" + speciesAttr + "'; cannot get xpath target for species '" + speciesId + "'.");
    }

    /** The name of a species parameter that can be changed (initial concentration, count, diffusion), else "". */
    private static String getSpeciesParameterAttribute(SymbolTableEntry ste) {
        if (!(ste instanceof SpeciesContextSpecParameter scsp)) return "";
        int role = scsp.getRole();
        if (SpeciesContextSpec.ROLE_InitialConcentration == role) return scsp.getName();
        if (SpeciesContextSpec.ROLE_InitialCount == role) return scsp.getName();
        if (SpeciesContextSpec.ROLE_DiffusionRate == role) return scsp.getName();
        return "";
    }

    /** A compartment, its size, or its size relative to its geometry class (for a structure mapping). */
    private static XPathTarget getSBMLCompartmentTargetXPath(SymbolTableEntry ste) {
        // can change compartment size or spatial dimension, but in vcell, we cannot change compartment dimension.
        if (ste instanceof Structure.StructureSize structureSize) {
            String compartmentId = TokenMangler.mangleToSName(structureSize.getStructure().getName());
            return SEDMLExporter.getSBMLCompartmentTargetXPath(compartmentId, ste.getName(), "");
        }
        if (!(ste instanceof StructureMappingParameter smp)) {
            return SEDMLExporter.getSBMLCompartmentTargetXPath(TokenMangler.mangleToSName(ste.getName()), "", "");
        }
        String compartmentId = TokenMangler.mangleToSName(smp.getStructure().getName());
        int role = smp.getRole();
        if (StructureMapping.ROLE_Size == role) {
            return SEDMLExporter.getSBMLCompartmentTargetXPath(compartmentId, smp.getName(), "");
        }
        if (StructureMapping.ROLE_AreaPerUnitArea != role && StructureMapping.ROLE_VolumePerUnitVolume != role) {
            return SEDMLExporter.getSBMLCompartmentTargetXPath(compartmentId, "", "");
        }
        Structure structure = smp.getStructure();
        GeometryClass geometryClass = smp.getSimulationContext().getGeometryContext().getStructureMapping(structure).getGeometryClass();
        String mappingId = TokenMangler.mangleToSName(geometryClass.getName() + structure.getName());
        return SEDMLExporter.getSBMLCompartmentTargetXPath(compartmentId, smp.getName(), mappingId);
    }

    private static XPathTarget getSBMLCompartmentTargetXPath(String compartmentId, String compartmentAttr, String mappingId) {
        SBMLSupport sbmlSupport = new SBMLSupport();
        if (compartmentAttr.isEmpty()) {
            return new XPathTarget(sbmlSupport.getXPathForCompartment(compartmentId));
        }
        if ("size".equalsIgnoreCase(compartmentAttr)) {
            return new XPathTarget(sbmlSupport.getXPathForCompartment(compartmentId, CompartmentAttribute.size));
        }
        if ("AreaPerUnitArea".equalsIgnoreCase(compartmentAttr) || "VolPerUnitVol".equalsIgnoreCase(compartmentAttr)) {
            return new XPathTarget(sbmlSupport.getXPathForCompartmentMapping(compartmentId, mappingId, CompartmentAttribute.unitSize));
        }
        throw new RuntimeException("Unknown compartment attribute '" + compartmentAttr + "'; cannot get xpath target for compartment '" + compartmentId + "'.");
    }

    /** A kinetic law's local parameter, or the global one SBML export promoted it to. */
    private static XPathTarget getSBMLKineticsTargetXPath(KineticsParameter kp, Map<Pair<String, String>, String> l2gMap) {
        SBMLSupport sbmlSupport = new SBMLSupport();
        String reactionID = kp.getKinetics().getReactionStep().getName();
        String parameterID = kp.getName();
        String globalId = l2gMap.get(new Pair<>(reactionID, parameterID));
        if (null == globalId) {
            // stays as local parameter
            return new XPathTarget(sbmlSupport.getXPathForKineticLawParameter(reactionID, parameterID, ParameterAttribute.value));
        }
        // became a global in SBML, we need to refer to that global
        return new XPathTarget(sbmlSupport.getXPathForGlobalParameter(globalId, ParameterAttribute.value));
    }


    /**
     * The SED-ML target this exporter writes for a VCell entity in VCML. {@link VcmlSourceConversion}
     * matches targets in VCML-sourced SED-ML against it, so archives written by every past version of
     * this method, including its quirks (e.g. {@code @name} on model parameters), keep resolving.
     * Change it only together with that matching.
     */
    static XPathTarget getVCMLTargetXPath(SymbolTableEntry ste, SimulationContext simContext) {
        if (ste instanceof SpeciesContextSpecParameter scsp) {
            String baseXpath = VCMLSupport.getXPathForSpeciesContextSpec(simContext.getName(), scsp.getSpeciesContextSpec().getSpeciesContext().getName());
            return new XPathTarget(baseXpath + SEDMLExporter.getVCMLSpeciesParameterElement(scsp.getRole()));
        }
        if (ste instanceof ModelParameter) {
            // can only change parameter value.
            return new XPathTarget(VCMLSupport.getXPathForModelParameter(ste.getName()));
        }
        if (ste instanceof Structure || ste instanceof Structure.StructureSize || ste instanceof StructureMappingParameter) {
            return SEDMLExporter.getVCMLStructureTargetXPath(ste, simContext);
        }
        if (ste instanceof KineticsParameter kp) {
            return new XPathTarget(VCMLSupport.getXPathForKineticLawParameter(kp.getKinetics().getReactionStep().getName(), kp.getName()));
        }
        if (ste instanceof Membrane.MembraneVoltage membraneVoltage) {
            return new XPathTarget(VCMLSupport.getXPathForMembraneMappingAttribute(simContext.getName(),
                    membraneVoltage.getMembrane().getName(), "InitialVoltage"));
        }
        logger.error("redundant error log: " + "Entity should be SpeciesContext, Structure, ModelParameter, KineticsParameter, or MembraneVoltage : " + ste.getClass());
        throw new RuntimeException("Unsupported entity in VCML model export: " + ste.getClass());
    }

    /** The child element of a VCML LocalizedCompoundSpec holding a species parameter, or "" for the spec itself. */
    private static String getVCMLSpeciesParameterElement(int role) {
        if (SpeciesContextSpec.ROLE_InitialConcentration == role) return "/vcml:InitialConcentration";
        if (SpeciesContextSpec.ROLE_InitialCount == role) return "/vcml:InitialCount";
        if (SpeciesContextSpec.ROLE_DiffusionRate == role) return "/vcml:Diffusion";
        return "";
    }

    /** A structure mapping attribute: size, or size relative to its geometry class. */
    private static XPathTarget getVCMLStructureTargetXPath(SymbolTableEntry ste, SimulationContext simContext) {
        // can change compartment size or spatial dimension, but in vcell, we cannot change compartment dimension.
        Structure struct = ste instanceof Structure.StructureSize structureSize ? structureSize.getStructure()
                : ste instanceof StructureMappingParameter smp ? smp.getStructure()
                : (Structure) ste;
        String attributeName = SEDMLExporter.getVCMLStructureAttribute(ste);
        if (struct instanceof Feature) {
            return new XPathTarget(VCMLSupport.getXPathForFeatureMappingAttribute(simContext.getName(), struct.getName(), attributeName));
        }
        return new XPathTarget(VCMLSupport.getXPathForMembraneMappingAttribute(simContext.getName(), struct.getName(), attributeName));
    }

    private static String getVCMLStructureAttribute(SymbolTableEntry ste) {
        if (!(ste instanceof StructureMappingParameter smp)) return "Size";
        if (StructureMapping.ROLE_AreaPerUnitArea == smp.getRole()) return "AreaPerUnitArea";
        if (StructureMapping.ROLE_VolumePerUnitVolume == smp.getRole()) return "VolumePerUnitVolume";
        return "Size";
    }

    public void addSedmlFileToList(String sedmlFileName) {
        if (sedmlFileName != null && !sedmlFileName.isEmpty()) {
            this.sedmlFilePathStrAbsoluteList.add(sedmlFileName);
        }
    }


    public boolean createOmexArchive(String srcFolder, String sFileName) {
        // writing into combine archive, deleting file if already exists with same name
        String omexPath = Paths.get(srcFolder, sFileName + ".omex").toString();
        File omexFile = new File(omexPath);
        if (omexFile.exists()) {
            omexFile.delete();
        }

        try (CombineArchive archive = new CombineArchive(omexFile)) {


            for (String sd : this.sedmlFilePathStrAbsoluteList) {
                File s = Paths.get(srcFolder, sd).toFile();
                archive.addEntry(
                        s,
                        "./" + sd, // target file name
                        new URI("http://identifiers.org/combine.specifications/sed-ml"),
                        true // mark file as master
                );
            }
            for (String sd : this.modelFilePathStrAbsoluteList) {
                archive.addEntry(
                        Paths.get(srcFolder, sd).toFile(),
                        "./" + sd, // target file name
                        new URI("http://identifiers.org/combine.specifications/sbml"),
                        false // mark file as master
                );
            }

            archive.addEntry(
                    Paths.get(srcFolder, sFileName + ".vcml").toFile(),
                    "./" + sFileName + ".vcml",
                    new URI("http://purl.org/NET/mediatypes/application/vcml+xml"),
                    false
            );

            File dir = new File(srcFolder);
            String[] files = dir.list();
            if (files == null) {
                throw new RuntimeException("createZipArchive: No files found in directory: " + srcFolder);
            }
            Path rdfFilePath = null;
            for (String sd : files) {
                Path filePath = Paths.get(srcFolder, sd);
                if (sd.endsWith(".rdf")) {
                    rdfFilePath = filePath;
                    // the CombineArchive library does not allow to directly write to the /metadata.rdf file
                    // instead, we copy the file to /metadata.rdf later after the archive is closed
                    //
                    // archive.addEntry(
                    //		filePath.toFile(),
                    //		"./metadata.rdf",
                    //		new URI("http://identifiers.org/combine.specifications/omex-metadata"),
                    //		false
                    //	);
                }
                if (sd.endsWith(".png")) {
                    archive.addEntry(
                            filePath.toFile(),
                            "./" + sd,
                            new URI("http://purl.org/NET/mediatypes/image/png"),
                            false
                    );
                }
            }
            if (rdfFilePath != null) {
                // create temporary /metadata.rdf file so that an entry for /metadata.rdf is included in the Manifest
                OmexDescription omexDescription = new OmexDescription();
                omexDescription.setDescription("VCell Simulation Archive");
                omexDescription.modified.add(new Date());
                archive.addDescription(new OmexMetaDataObject(omexDescription));
            }

            archive.pack();
            archive.close();

            if (rdfFilePath != null) {
                // now that the OMEX archive is closed and written to disk, open it as a regular zip file
                // and replace the generated metadata.rdf file with the one we created.
                replaceMetadataRdfFileInArchive(omexFile.toPath(), rdfFilePath);
            }

            if (OperatingSystemInfo.getInstance().isWindows()) repairManifestEntry(omexFile.toPath());
            removeOtherFiles(srcFolder, files);

        } catch (Exception e) {
            throw new RuntimeException("createZipArchive threw exception: " + e.getMessage());
        }
        return true;
    }

    private static void replaceMetadataRdfFileInArchive(Path zipFilePath, Path newFilePath) throws IOException {
        String pathInZip = "./metadata.rdf";
        try (FileSystem fs = FileSystems.newFileSystem(zipFilePath)) {
            Path fileInsideZipPath = fs.getPath(pathInZip);
            Files.delete(fileInsideZipPath);
            Files.copy(newFilePath, fileInsideZipPath);
        }
    }

    private static void repairManifestEntry(Path zipFilePath) throws IOException {
        try (FileSystem fs = FileSystems.newFileSystem(zipFilePath)) {
            Path manifestPath = fs.getPath("/", "manifest.xml");
            if (!Files.exists(manifestPath))
                throw new IOException("The manifest file in " + zipFilePath + " is missing");

            List<String> rawLines, correctedLines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(Files.newBufferedReader(manifestPath))) {
                rawLines = reader.lines().toList();
            }
            for (String rawLine : rawLines) {
                correctedLines.add(rawLine.contains(".\\") ? rawLine.replace(".\\", "./") : rawLine);
            }
            Path tmpFilePath = Files.createTempFile("fixedManifest", "");
            try (BufferedWriter writer = new BufferedWriter(Files.newBufferedWriter(tmpFilePath))) {
                for (String line : correctedLines) writer.write(line + "\n");
            }
            Files.copy(tmpFilePath, manifestPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void removeOtherFiles(String outputDir, String[] files) {
        boolean isDeleted;
        for (String sd : files) {
            if (sd.endsWith(".sedml") || sd.endsWith(".sbml") || sd.endsWith("xml") || sd.endsWith(".vcml") || sd.endsWith(".rdf") || sd.endsWith(".png")) {
                isDeleted = Paths.get(outputDir, sd).toFile().delete();
                if (!isDeleted) {
                    throw new RuntimeException("Unable to remove intermediate file '" + sd + "'.");
                }
            }
        }
    }

    public static Map<String, String> getUnsupportedApplicationMap(BioModel bioModel, ModelFormat modelFormat) {
        HashMap<String, String> unsupportedApplicationMap = new HashMap<>();
        Arrays.stream(bioModel.getSimulationContexts()).forEach(simContext -> {
            if (modelFormat == ModelFormat.SBML) {
                try {
                    SBMLExporter.validateSimulationContextSupport(simContext);
                } catch (UnsupportedSbmlExportException e) {
                    unsupportedApplicationMap.put(simContext.getName(), e.getMessage());
                }
            }
        });
        return unsupportedApplicationMap;
    }

    public static class SEDMLExportException extends Exception {
        public SEDMLExportException(String message) {
            super(message);
        }

        public SEDMLExportException(String message, Exception cause) {
            super(message, cause);
        }
    }

    public static List<SEDMLTaskRecord> writeBioModel(BioModel bioModel,
                                                      Optional<PublicationMetadata> publicationMetadata,
                                                      File exportFileOrDirectory,
                                                      ModelFormat modelFormat,
                                                      Predicate<SimulationContext> simContextExportFilter,
                                                      boolean bHasPython,
                                                      boolean bValidation,
                                                      boolean bCreateOmexArchive
    ) throws SEDMLExportException, OmexPythonUtils.OmexValidationException, IOException {
        Predicate<Simulation> simulationExportFilter = s -> true;
        SEDMLEventLog sedmlEventLog = (String entry) -> {
        };
        Optional<File> jsonReportFile = Optional.empty();
        return writeBioModel(
                bioModel, publicationMetadata, jsonReportFile, exportFileOrDirectory, simulationExportFilter, simContextExportFilter,
                modelFormat, sedmlEventLog, bHasPython, bValidation, bCreateOmexArchive);
    }

    public static List<SEDMLTaskRecord> writeBioModel(File vcmlFilePath,
                                                      BioModelInfo bioModelInfo,
                                                      File outputDir,
                                                      Predicate<Simulation> simulationExportFilter,
                                                      ModelFormat modelFormat,
                                                      SEDMLEventLog eventLogWriter,
                                                      boolean bAddPublicationInfo,
                                                      boolean bSkipUnsupportedApps,
                                                      boolean bHasPython,
                                                      boolean bValidate
    ) throws SEDMLExportException, OmexPythonUtils.OmexValidationException, IOException {

        // get VCML name from VCML path
        String vcmlName = FilenameUtils.getBaseName(vcmlFilePath.getName());        // platform independent, strips extension too
        Optional<File> jsonReportFile = Optional.of(Paths.get(
                outputDir.getAbsolutePath(), "json_reports", vcmlName + ".json").toFile());
        File omexOutputFile = Paths.get(outputDir.getAbsolutePath(), vcmlName + ".omex").toFile();
        eventLogWriter.writeEntry(vcmlName);

        // Create biomodel
        BioModel bioModel;
        try {
            bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcmlFilePath));
            bioModel.updateAll(false);
            bioModel.refreshDependencies();
            eventLogWriter.writeEntry(vcmlName + ",VCML,SUCCEEDED\n");
        } catch (XmlParseException | MappingException e1) {
            String msg = vcmlName + " VCML failed to parse and generate math: " + e1.getMessage();
            logger.error(msg, e1);
            eventLogWriter.writeEntry(vcmlName + ",VCML,FAILED" + e1.getMessage() + "\n");
            throw new SEDMLExportException(msg, e1);
        }

        Predicate<SimulationContext> simContextExportFilter = sc -> true;
        if (bSkipUnsupportedApps) {
            Map<String, String> unsupportedApplications = SEDMLExporter.getUnsupportedApplicationMap(bioModel, modelFormat);
            simContextExportFilter = (SimulationContext sc) -> !unsupportedApplications.containsKey(sc.getName());
        }

        Optional<PublicationMetadata> publicationMetadata = Optional.empty();
        if (bioModelInfo != null && bioModelInfo.getPublicationInfos() != null && bioModelInfo.getPublicationInfos().length > 0) {
            if (bAddPublicationInfo) {
                publicationMetadata = Optional.of(PublicationMetadata.fromPublicationInfoAndWeb(bioModelInfo.getPublicationInfos()[0]));
            } else {
                publicationMetadata = Optional.of(PublicationMetadata.fromPublicationInfo(bioModelInfo.getPublicationInfos()[0]));
            }
        }

        boolean bCreateOmexArchive = true;
        return writeBioModel(
                bioModel, publicationMetadata, jsonReportFile, omexOutputFile, simulationExportFilter, simContextExportFilter,
                modelFormat, eventLogWriter, bHasPython, bValidate, bCreateOmexArchive);
    }

    private static List<SEDMLTaskRecord> writeBioModel(BioModel bioModel,
                                                       Optional<PublicationMetadata> publicationMetadata,
                                                       Optional<File> jsonReportFile,
                                                       File exportFileOrDirectory,
                                                       Predicate<Simulation> simulationExportFilter,
                                                       Predicate<SimulationContext> simContextExportFilter,
                                                       ModelFormat modelFormat,
                                                       SEDMLEventLog sedmlEventLog,
                                                       boolean bHasPython,
                                                       boolean bValidate,
                                                       boolean bCreateOmexArchive
    ) throws SEDMLExportException, OmexPythonUtils.OmexValidationException, IOException {
        try {
            // export the entire biomodel to a SEDML file (all supported applications)
            int sedmlLevel = 1;
            int sedmlVersion = 2;
            String sOutputDirPath = FileUtils.getFullPathNoEndSeparator(exportFileOrDirectory.getAbsolutePath());
            String sBaseFileName = FileUtils.getBaseName(exportFileOrDirectory.getAbsolutePath());

            List<Simulation> simsToExport = Arrays.stream(bioModel.getSimulations()).filter(simulationExportFilter).collect(Collectors.toList());

            // we replace the obsolete solver with the fully supported equivalent
            for (Simulation simulation : simsToExport) {
                if (simulation.getSolverTaskDescription().getSolverDescription().equals(SolverDescription.FiniteVolume)) {
                    try {
                        // try to replace with the fully supported equivalent (do we need to reset solver parameters?)
                        simulation.getSolverTaskDescription().setSolverDescription(SolverDescription.SundialsPDE);
                    } catch (PropertyVetoException e) {
                        String msg1 = "Failed to replace obsolete PDE solver '" + SolverDescription.FiniteVolume.name() + "' " +
                                "with fully supported equivalent PDE solver '" + SolverDescription.SundialsPDE.name() + "'";
                        logger.error(msg1, e);
                        try {
                            simulation.getSolverTaskDescription().setSolverDescription(SolverDescription.FiniteVolumeStandalone);
                        } catch (PropertyVetoException e1) {
                            String msg2 = "Failed to replace obsolete PDE solver '" + SolverDescription.FiniteVolume.name() + "' " +
                                    "with equivalent PDE solver '" + SolverDescription.FiniteVolumeStandalone.name() + "'";
                            logger.error(msg2, e1);
                            throw new RuntimeException(msg2, e1);
                        }
                    }
                }
            }

            // convert biomodel to vcml and save to file.
            String vcmlString = XmlHelper.bioModelToXML(bioModel);
            String vcmlFileName = Paths.get(sOutputDirPath, sBaseFileName + ".vcml").toString();
            File vcmlFile = new File(vcmlFileName);
            XmlUtil.writeXMLStringToFile(vcmlString, vcmlFile.getAbsolutePath(), true);

            String jsonReportPath = null;
            if (jsonReportFile.isPresent()) {
                jsonReportPath = jsonReportFile.get().getAbsolutePath();
            }
            SEDMLExporter sedmlExporter = new SEDMLExporter(sBaseFileName, bioModel, sedmlLevel, sedmlVersion, simsToExport, jsonReportPath);
            String sedmlString = sedmlExporter.getSEDMLDocument(sOutputDirPath, sBaseFileName, modelFormat, bValidate, simContextExportFilter).writeDocumentToString();

            if (bCreateOmexArchive) {

                String sedmlFileName = Paths.get(sOutputDirPath, sBaseFileName + ".sedml").toString();
                XmlUtil.writeXMLStringToFile(sedmlString, sedmlFileName, true);
                sedmlExporter.addSedmlFileToList(sBaseFileName + ".sedml");

                String diagramName = XmlRdfUtil.diagramBaseName + XmlRdfUtil.diagramExtension;
                Path diagramPath = Paths.get(sOutputDirPath, diagramName);
                XmlRdfUtil.writeModelDiagram(bioModel, diagramPath.toFile());

                Optional<Version> bioModelVersion = Optional.ofNullable(bioModel.getVersion());
                String rdfString = XmlRdfUtil.getMetadata(sBaseFileName, diagramPath.toFile(), bioModelVersion, publicationMetadata);
                XmlUtil.writeXMLStringToFile(rdfString, String.valueOf(Paths.get(sOutputDirPath, "metadata.rdf")), true);

                sedmlExporter.createOmexArchive(sOutputDirPath, sBaseFileName);

                if (bValidate && bHasPython) {
                    OmexPythonUtils.validateOmex(Paths.get(sOutputDirPath, sBaseFileName + ".omex"));
                }
            } else {
                XmlUtil.writeXMLStringToFile(sedmlString, exportFileOrDirectory.getAbsolutePath(), true);
            }
            return sedmlExporter.sedmlRecorder.getRecords();
        } catch (OmexPythonUtils.OmexValidationException e) {
            throw e;
        } catch (IOException e) {
            throw e;
        } catch (InterruptedException | XmlParseException e) {
            throw new SEDMLExportException("failed to export biomodel", e);
        }
    }

    public SedMLRecorder getSedmlLogger() {
        return this.sedmlRecorder;
    }
}


