package org.vcell.sedml;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.math.Constant;
import cbit.vcell.parser.Expression;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.Simulation;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.jlibsedml.SedMLDocument;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.sbml.vcell.SBMLExporter;

import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@Tag("Fast")
@ResourceLock("vcellGlobalConfig")
class SedMLImporterVCMLTest {
    @TempDir Path directory;

    @ParameterizedTest
    @EnumSource(value = ModelFormat.class, names = {"VCML", "SBML"})
    void roundTripNativeChangesAcrossApplications(ModelFormat format) throws Exception {
        exerciseRoundTrip(format, document -> {});
    }

    @Test
    void inheritsChangesThroughMultipleModelReferences() throws Exception {
        exerciseRoundTrip(ModelFormat.VCML, document -> {
            var sedml = document.getSedMLModel().getSedML();
            var derived = sedml.getModels().stream().filter(model -> !model.getChanges().isEmpty()).findFirst().orElseThrow();
            var parent = new org.jlibsedml.components.model.Model(new org.jlibsedml.components.SId("intermediate"),
                    "intermediate", derived.getLanguage(), derived.getSourceAsString());
            derived.getChanges().forEach(parent::addChange);
            var replacement = new org.jlibsedml.components.model.Model(new org.jlibsedml.components.SId("replacement"), derived.getName(),
                    derived.getLanguage(), "#intermediate");
            sedml.removeModel(derived);
            sedml.addModel(parent);
            sedml.addModel(replacement);
            for (var task : sedml.getTasks()) {
                if (task instanceof org.jlibsedml.components.task.Task standard
                        && standard.getModelReference().equals(derived.getId())) {
                    standard.setModelReference(replacement.getId());
                }
            }
        });
    }

    @Test
    void missingVCMLTargetReportsModelAndTarget() {
        RuntimeException error = assertThrows(RuntimeException.class, () -> exerciseRoundTrip(ModelFormat.VCML, document -> {
            var derived = document.getSedMLModel().getSedML().getModels().stream()
                    .filter(model -> !model.getChanges().isEmpty()).findFirst().orElseThrow();
            derived.addChange(new org.jlibsedml.components.model.ChangeAttribute(new org.jlibsedml.XPathTarget(
                    "/vcml:vcml/vcml:BioModel/vcml:Model/vcml:ModelParameters/vcml:Parameter[@name='missing_parameter']"), "1"));
        }));
        assertTrue(error.getMessage().contains("missing_parameter"));
        assertTrue(error.getMessage().contains("source: #"));
        assertFalse(error.getMessage().contains("sbmlMap"));
    }

    private void exerciseRoundTrip(ModelFormat format, java.util.function.Consumer<SedMLDocument> edit) throws Exception {
        String previous = System.getProperty(PropertyLoader.installationRoot);
        PropertyLoader.setProperty(PropertyLoader.installationRoot, "..");
        try {
            BioModel original = XmlHelper.XMLToBioModel(new XMLSource(
                    new String(getClass().getResourceAsStream("/cbit/vcell/biomodel/Biomodel_issue_554_r0.vcml").readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
            SimulationContext first = original.getSimulationContext(0);
            first.setName("-sorafenib");
            original.updateAll(false);
            Simulation firstSimulation = original.getSimulation(0);
            firstSimulation.setName("control");
            // Both kinetic and species-initial-value targets are native VCML
            // element paths, not SBML SIds or XML attributes.
            firstSimulation.getMathOverrides().putConstant(new Constant("s0_init_uM", new Expression(11.0)));
            SimulationContext second = SimulationContext.copySimulationContext(first, "+sorafenib", false,
                    SimulationContext.Application.NETWORK_DETERMINISTIC);
            original.addSimulationContext(second);
            original.updateAll(false);
            Simulation secondSimulation = new Simulation(second.getMathDescription(), second);
            secondSimulation.setName("treated");
            original.addSimulation(secondSimulation);
            secondSimulation.getMathOverrides().putConstant(new Constant("J_r0", new Expression(30.0)));
            Simulation anotherControl = new Simulation(first.getMathDescription(), first);
            anotherControl.setName("control2");
            original.addSimulation(anotherControl);
            // Exercise computeChange as well as numeric changeAttribute: its
            // referenced species must not replace the kinetic change target.
            anotherControl.getMathOverrides().putConstant(new Constant("J_r0", new Expression("5 * s0_init_uM")));

            SEDMLExporter exporter = new SEDMLExporter("vcml-regression", original, 1, 2, List.of());
            SedMLDocument document = exporter.getSEDMLDocument(directory.toString(), "native", format,
                    false, application -> true);
            edit.accept(document);
            File sedml = directory.resolve("native.sedml").toFile();
            document.writeDocument(sedml);
            // Reparse the serialized SED-ML, as an actual file/archive import
            // does, rather than sharing the exporter's in-memory object graph.
            var container = org.jlibsedml.Libsedml.readDocument(sedml).getSedMLModel();
            SedMLImporter importer = new SedMLImporter(new SBMLExporter.MemoryVCLogger(), policy());
            importer.initialize(sedml, container);
            Set<BioModel> imported = importer.getBioModels();
            List<Simulation> simulations = new ArrayList<>();
            for (BioModel model : imported) simulations.addAll(List.of(model.getSimulations()));
            assertEquals(3, simulations.size(), "Tasks must be reconstructed from simulation-free VCML");
            Simulation control = simulations.stream().filter(sim -> sim.getName().equals("control")).findFirst().orElseThrow();
            Simulation treated = simulations.stream().filter(sim -> sim.getName().equals("treated")).findFirst().orElseThrow();
            assertEquals("-sorafenib", ((SimulationContext) control.getSimulationOwner()).getName());
            assertEquals("+sorafenib", ((SimulationContext) treated.getSimulationOwner()).getName());
            assertEquals(20.0, control.getMathOverrides().getActualExpression("J_r0", MathOverrides.ScanIndex.ZERO).evaluateConstant());
            SimulationContext controlApplication = (SimulationContext) control.getSimulationOwner();
            var initialCondition = controlApplication.getReactionContext().getSpeciesContextSpec(
                    controlApplication.getModel().getSpeciesContext("s0")).getInitialConditionParameter();
            String initialConstant = controlApplication.getMathDescription().getSourceSymbolMapping()
                    .getVariable(initialCondition).getName();
            assertEquals(11.0, constantValue(control, initialConstant));
            assertEquals(30.0, treated.getMathOverrides().getActualExpression("J_r0", MathOverrides.ScanIndex.ZERO).evaluateConstant());
            Simulation control2 = simulations.stream().filter(sim -> sim.getName().equals("control2")).findFirst().orElseThrow();
            assertEquals(40.0, constantValue(control2, "J_r0"));
            assertNotNull(control.getImportedTaskID());
            assertNotEquals(control.getImportedTaskID(), treated.getImportedTaskID());
        } finally {
            if (previous == null) System.clearProperty(PropertyLoader.installationRoot);
            else PropertyLoader.setProperty(PropertyLoader.installationRoot, previous);
        }
    }

    @Test
    @EnabledIfSystemProperty(named = "vcell.test.leeOmex", matches = ".+")
    void importExternalLeeArchive() throws Exception {
        String previous = System.getProperty(PropertyLoader.installationRoot);
        PropertyLoader.setProperty(PropertyLoader.installationRoot, "..");
        File archive = new File(System.getProperty("vcell.test.leeOmex"));
        try {
            List<BioModel> models = XmlHelper.readOmex(archive, new SBMLExporter.MemoryVCLogger());
            List<Simulation> actual = models.stream().flatMap(model -> java.util.Arrays.stream(model.getSimulations())).toList();
            assertEquals(8, actual.size());
            // The original model is an independent oracle for both simulation
            // ownership and parameter values, not just an import-count check.
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(archive)) {
                String entry = zip.stream().map(java.util.zip.ZipEntry::getName)
                        .filter(name -> name.endsWith(".vcml") && !name.endsWith("_sedml.vcml"))
                        .findFirst().orElseThrow();
                BioModel expected = XmlHelper.XMLToBioModel(new XMLSource(new String(
                        zip.getInputStream(zip.getEntry(entry)).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
                expected.updateAll(false);
                for (Simulation original : expected.getSimulations()) {
                    Simulation restored = actual.stream().filter(sim -> sim.getName().equals(original.getName())
                            && ((SimulationContext) sim.getSimulationOwner()).getName()
                            .equals(((SimulationContext) original.getSimulationOwner()).getName())).findFirst().orElseThrow();
                    for (String parameter : original.getMathOverrides().getOverridenConstantNames()) {
                        double expectedValue = constantValue(original, parameter);
                        assertEquals(expectedValue, constantValue(restored, parameter),
                                Math.max(1e-10, Math.abs(expectedValue) * 1e-9), original.getName() + ": " + parameter);
                    }
                }
            }
        } finally {
            if (previous == null) System.clearProperty(PropertyLoader.installationRoot);
            else PropertyLoader.setProperty(PropertyLoader.installationRoot, previous);
        }
    }

    private static double constantValue(Simulation simulation, String parameter) throws Exception {
        Expression value = simulation.getMathOverrides().getActualExpression(parameter, MathOverrides.ScanIndex.ZERO);
        assertNotNull(value, parameter);
        return cbit.vcell.math.MathUtilities.substituteFunctions(value,
                new cbit.vcell.solver.SimulationSymbolTable(simulation, MathOverrides.ScanIndex.ZERO)).flattenSafe().evaluateConstant();
    }

    private static SedMLImporter.StrictnessPolicy policy() {
        return new SedMLImporter.StrictnessPolicy(true,
                SedMLImporter.StrictnessPolicy.MultipleSubTaskPolicy.CONDENSE_ELSE_REMOVE,
                SedMLImporter.StrictnessPolicy.SolverMatchPolicy.SUNDIALS_AS_LAST_RESORT);
    }
}
