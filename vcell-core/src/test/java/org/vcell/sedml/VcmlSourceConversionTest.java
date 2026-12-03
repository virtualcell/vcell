package org.vcell.sedml;

import cbit.util.xml.VCLogger;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.ModelUnitConverter;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.math.Constant;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.solver.ConstantArraySpec;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.Simulation;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import org.jlibsedml.ArchiveComponents;
import org.jlibsedml.Libsedml;
import org.jlibsedml.SedMLDataContainer;
import org.jlibsedml.SedMLDocument;
import org.jlibsedml.XPathTarget;
import org.jlibsedml.components.Variable;
import org.jlibsedml.components.dataGenerator.DataGenerator;
import org.jlibsedml.components.SId;
import org.jlibsedml.components.model.Change;
import org.jlibsedml.components.model.ChangeAttribute;
import org.jlibsedml.components.model.Model;
import org.jlibsedml.components.task.Task;
import org.jlibsedml.modelsupport.SUPPORTED_LANGUAGE;
import org.jmathml.FormulaFormatter;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;
import org.vcell.sbml.vcell.SBMLExporter;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * SED-ML whose models reference VCML is converted to SBML before import ({@link VcmlSourceConversion}).
 *
 * <p>These tests export VCML OMEX archives with {@link SEDMLExporter} and import them. Imported models are in
 * SBML units, so each is compared with the original converted to SBML units ({@link ModelUnitConverter}): every
 * simulation, override and scan value, by name. The fixture has a membrane species whose initial density
 * override changes value between the unit systems, which is also checked against a value worked out by hand.
 */
@Tag("Fast")
public class VcmlSourceConversionTest {

    private static final String FIXTURE = "/org/vcell/sbml/vcml_published/biomodel_147699816.vcml";
    private static final String SBML_URN = SUPPORTED_LANGUAGE.SBML_GENERIC.getURN();

    @TempDir
    Path tempDir;

    @Test
    public void vcmlOmexRestoresSimulations() throws Exception {
        BioModel original = this.fixtureWithScan();
        ImportResult result = VcmlSourceConversionTest.importOmex(this.exportOmex(original, ModelFormat.VCML));
        ImportResult viaSbml = VcmlSourceConversionTest.importOmex(this.exportOmex(original, ModelFormat.SBML));
        BioModel expected = VcmlSourceConversionTest.inSbmlUnits(original);

        VcmlSourceConversionTest.assertSedmlAddressesSbml(result.sedml);
        Assertions.assertEquals(original.getSimulations().length,
                result.bioModels.stream().mapToInt(b -> b.getSimulations().length).sum(), "number of imported simulations");
        VcmlSourceConversionTest.assertSimulationsMatch(expected, result.bioModels);
        VcmlSourceConversionTest.assertSimulationsMatch(expected, viaSbml.bioModels);
        VcmlSourceConversionTest.assertSbmlMembraneDensity(result.bioModels);
        VcmlSourceConversionTest.assertSbmlMembraneDensity(viaSbml.bioModels);
        VcmlSourceConversionTest.assertReportsKeepVcmlUnits(result.sedml);
    }

    @Test
    public void unknownVcmlTargetIsReported() throws Exception {
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);
        SedMLDataContainer sedml = VcmlSourceConversionTest.readSedml(omex);
        Change change = sedml.getSedML().getModels().stream()
                .flatMap(m -> m.getChanges().stream()).findFirst()
                .orElseThrow(() -> new AssertionError("fixture export should contain a model change"));
        String bogus = "/vcml:vcml/vcml:BioModel/vcml:Model/vcml:ModelParameters/vcml:Parameter[@name='no_such_parameter']";
        change.setTarget(new XPathTarget(bogus));

        SedMLImporter importer = VcmlSourceConversionTest.newImporter();
        SEDMLImportException e = Assertions.assertThrows(SEDMLImportException.class, () -> importer.initialize(omex, sedml));
        Assertions.assertTrue(e.getMessage().contains("no_such_parameter"), e.getMessage());
        Assertions.assertTrue(e.getMessage().contains("SED-ML model"), e.getMessage());
    }

    @Test
    public void correctlyCasedTargetsMatch() throws Exception {
        // VCMLSupport writes @name for model parameters while VCML uses Name; both must resolve.
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);
        SedMLDataContainer sedml = VcmlSourceConversionTest.readSedml(omex);
        int rewritten = 0;
        for (Change change : sedml.getSedML().getModels().stream().flatMap(m -> m.getChanges().stream()).toList()) {
            String target = change.getTargetXPath().getTargetAsString();
            if (!target.contains("vcml:Parameter[@name='")) continue;
            change.setTarget(new XPathTarget(target.replace("[@name='", "[@Name='")));
            rewritten++;
        }
        Assertions.assertTrue(rewritten > 0, "fixture export should target model parameters");
        SedMLImporter importer = VcmlSourceConversionTest.newImporter();
        importer.initialize(omex, sedml);
        VcmlSourceConversionTest.assertSimulationsMatch(VcmlSourceConversionTest.inSbmlUnits(original), importer.getBioModels());
    }

    @Test
    public void modelChainChangesAllApply() throws Exception {
        // VCell writes one level of derivation (application <- "modified" model). Add a third model deriving from a
        // "modified" one, and point its task at it: the task must see both levels' changes, the child's last.
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);
        SedMLDataContainer sedml = VcmlSourceConversionTest.readSedml(omex);
        Model derived = sedml.getSedML().getModels().stream()
                .filter(m -> m.getSourceAsString().startsWith("#") && m.getChanges().size() >= 2
                        && m.getChanges().stream().allMatch(c -> c instanceof ChangeAttribute))
                .findFirst().orElseThrow(() -> new AssertionError("fixture export should have a derived model with 2+ changes"));
        Task task = sedml.getSedML().getTasks().stream()
                .filter(t -> t instanceof Task candidate && candidate.getModelReference().equals(derived.getId()))
                .map(Task.class::cast).findFirst().orElseThrow();
        ChangeAttribute first = (ChangeAttribute) derived.getChanges().get(0);
        double doubled = 2 * Double.parseDouble(first.getNewValue());
        Model grandchild = new Model(new SId(derived.getId().string() + "_child"), "child", derived.getLanguage(), "#" + derived.getId().string());
        grandchild.addChange(new ChangeAttribute(first.getTargetXPath(), Double.toString(doubled)));
        sedml.getSedML().addModel(grandchild);
        task.setModelReference(grandchild.getId());

        SedMLImporter importer = VcmlSourceConversionTest.newImporter();
        importer.initialize(omex, sedml);
        MathOverrides got = VcmlSourceConversionTest.simulationNamed(importer.getBioModels(), task.getName()).getMathOverrides();
        BioModel expected = VcmlSourceConversionTest.inSbmlUnits(original);
        MathOverrides want = VcmlSourceConversionTest.simulationNamed(List.of(expected), task.getName()).getMathOverrides();
        Assertions.assertEquals(new TreeSet<>(Arrays.asList(want.getOverridenConstantNames())),
                new TreeSet<>(Arrays.asList(got.getOverridenConstantNames())), "the parent's changes should apply too");
        int changed = 0;
        for (String name : want.getOverridenConstantNames()) {
            double wantValue = VcmlSourceConversionTest.evaluate(want.getActualExpression(name, MathOverrides.ScanIndex.ZERO), want);
            double gotValue = VcmlSourceConversionTest.evaluate(got.getActualExpression(name, MathOverrides.ScanIndex.ZERO), got);
            if (VcmlSourceConversionTest.isDoubled(wantValue, gotValue)) {
                changed++;
                continue;
            }
            Assertions.assertEquals(wantValue, gotValue, 1e-12 * Math.max(1, Math.abs(wantValue)), "'" + name + "' should keep the parent's value");
        }
        Assertions.assertEquals(1, changed, "exactly the grandchild's change should double one override");
    }

    /**
     * The archive from issue #2284 (not in the repository). Run with
     * {@code -Dvcell.test.leeOmex=/path/to/Lee_2026_EGFR_RAS_RAF_ERK_pathway.omex}.
     */
    @Test
    @EnabledIfSystemProperty(named = "vcell.test.leeOmex", matches = ".+")
    public void leeArchiveMatchesItsVcml() throws Exception {
        File omex = new File(System.getProperty("vcell.test.leeOmex"));
        BioModel embedded = VcmlSourceConversionTest.readCompleteVcml(omex);
        embedded.updateAll(false);
        ImportResult result = VcmlSourceConversionTest.importOmex(omex);
        Assertions.assertEquals(embedded.getSimulations().length,
                result.bioModels.stream().mapToInt(b -> b.getSimulations().length).sum());
        VcmlSourceConversionTest.assertSimulationsMatch(VcmlSourceConversionTest.inSbmlUnits(embedded), result.bioModels);
    }

    // ----- helpers -----

    private BioModel fixtureWithScan() throws Exception {
        BioModel bioModel;
        try (InputStream in = Objects.requireNonNull(this.getClass().getResourceAsStream(FIXTURE))) {
            bioModel = XmlHelper.XMLToBioModel(new XMLSource(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
        bioModel.updateAll(false);
        VcmlSourceConversionTest.removeNonSbmlApplications(bioModel);
        Simulation scanned = Arrays.stream(bioModel.getSimulations())
                .filter(s -> s.getMathOverrides().getOverridenConstantNames().length > 0)
                .findFirst().orElseThrow(() -> new AssertionError("fixture should have a simulation with overrides"));
        MathOverrides overrides = scanned.getMathOverrides();
        String scannedName = overrides.getOverridenConstantNames()[0];
        double value = overrides.getActualExpression(scannedName, MathOverrides.ScanIndex.ZERO).evaluateConstant();
        overrides.putConstantArraySpec(ConstantArraySpec.createIntervalSpec(scannedName,
                Double.toString(value / 2), Double.toString(value * 2), 3, false));
        // an override computed from another: exported as a computeChange, which must set kiR1f, not kiR1r
        VcmlSourceConversionTest.simulationNamed(List.of(bioModel), "Fitted binding").getMathOverrides()
                .putConstant(new Constant("kiR1f", new Expression("0.5 * kiR1r")));
        return bioModel;
    }

    /** The conversion requires applications SBML export supports. */
    private static void removeNonSbmlApplications(BioModel bioModel) throws Exception {
        for (SimulationContext application : bioModel.getSimulationContexts()) {
            if (VcmlSourceConversionTest.isSbmlExportable(application)) continue;
            bioModel.removeSimulationContext(application);
        }
    }

    private static boolean isSbmlExportable(SimulationContext application) {
        try {
            SBMLExporter.validateSimulationContextSupport(application);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private File exportOmex(BioModel bioModel, ModelFormat format) throws Exception {
        File omex = this.tempDir.resolve("fixture_" + format + ".omex").toFile();
        BioModel copy = XmlHelper.cloneBioModel(bioModel);
        copy.updateAll(false);  // a clone has no generated math, which export needs
        SEDMLExporter.writeBioModel(copy, Optional.empty(), omex, format, sc -> true, false, false, true);
        return omex;
    }

    /** The archive's complete VCell document (with simulations), as opposed to its *_sedml.vcml payload. */
    private static BioModel readCompleteVcml(File omex) throws Exception {
        try (ZipFile zip = new ZipFile(omex)) {
            ZipEntry entry = zip.stream()
                    .filter(e -> e.getName().endsWith(".vcml") && !e.getName().endsWith("_sedml.vcml"))
                    .findFirst().orElseThrow(() -> new AssertionError("archive has no complete VCML document"));
            try (InputStream in = zip.getInputStream(entry)) {
                return XmlHelper.XMLToBioModel(new XMLSource(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
    }

    private record ImportResult(SedMLDataContainer sedml, Set<BioModel> bioModels) {}

    private static ImportResult importOmex(File omex) throws Exception {
        SedMLImporter importer = VcmlSourceConversionTest.newImporter();
        SedMLDataContainer sedml = importer.initialize(omex, VcmlSourceConversionTest.readSedml(omex));
        return new ImportResult(sedml, importer.getBioModels());
    }

    private static SedMLDataContainer readSedml(File omex) throws Exception {
        try (FileInputStream in = new FileInputStream(omex)) {
            ArchiveComponents archive = Libsedml.readSEDMLArchive(in);
            List<SedMLDocument> documents = archive.getSedmlDocuments();
            Assertions.assertEquals(1, documents.size());
            return documents.get(0).getSedMLModel();
        }
    }

    private static SedMLImporter newImporter() {
        return new SedMLImporter(new QuietLogger(), new SedMLImporter.StrictnessPolicy(true,
                SedMLImporter.StrictnessPolicy.MultipleSubTaskPolicy.CONDENSE_ELSE_REMOVE,
                SedMLImporter.StrictnessPolicy.SolverMatchPolicy.SUNDIALS_AS_LAST_RESORT));
    }

    /** Imports produce SBML units; this is what the original's simulations should become. */
    private static BioModel inSbmlUnits(BioModel bioModel) throws Exception {
        return ModelUnitConverter.createBioModelWithSBMLUnitSystem(bioModel);
    }

    private static Simulation simulationNamed(Collection<BioModel> bioModels, String name) {
        return bioModels.stream().flatMap(b -> Arrays.stream(b.getSimulations()))
                .filter(s -> s.getName().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError("no simulation '" + name + "'"));
    }

    private static boolean isDoubled(double original, double value) {
        return 0 != original && Math.abs(value - 2 * original) <= 1e-12 * Math.abs(2 * original);
    }

    /** After conversion, every model is SBML and every data generator variable addresses SBML. */
    private static void assertSedmlAddressesSbml(SedMLDataContainer sedml) {
        for (Model model : sedml.getSedML().getModels()) {
            Assertions.assertEquals(SBML_URN, model.getLanguage(), "model " + model.getId() + " should now be SBML");
        }
        for (Variable variable : sedml.getSedML().getDataGenerators().stream().flatMap(d -> d.getVariables().stream()).toList()) {
            if (variable.isSymbol()) continue;
            Assertions.assertTrue(variable.getTarget().startsWith("/sbml:sbml/"),
                    "data generator target should address SBML: " + variable.getTarget());
        }
    }

    /**
     * '10x Ras' overrides GTP_Ras (a membrane species) to 270000 molecules/um2; in SBML units (umol/dm2) that is
     * 270000 molecules/um2 * 1e10 um2/dm2 / 6.02214179e17 molecules/umol.
     */
    private static void assertSbmlMembraneDensity(Collection<BioModel> imported) throws ExpressionException {
        double expectedDensity = 270000.0 * 1e10 / 6.02214179e17;
        MathOverrides overrides = VcmlSourceConversionTest.simulationNamed(imported, "10x Ras").getMathOverrides();
        Expression density = overrides.getActualExpression("GTP_Ras_init_umol_dm_2", MathOverrides.ScanIndex.ZERO);
        Assertions.assertEquals(expectedDensity, VcmlSourceConversionTest.evaluate(density, overrides), 1e-12 * expectedDensity,
                "GTP_Ras initial density in umol/dm2");
    }

    /** Reports keep VCML units: a data generator over a membrane species divides out the SBML conversion. */
    private static void assertReportsKeepVcmlUnits(SedMLDataContainer sedml) {
        FormulaFormatter formatter = new FormulaFormatter();
        boolean sawMembraneSpecies = false;
        for (DataGenerator dataGenerator : sedml.getSedML().getDataGenerators()) {
            Variable variable = dataGenerator.getVariables().stream()
                    .filter(v -> !v.isSymbol() && v.getTarget().endsWith("sbml:species[@id='GTP_Ras']"))
                    .findFirst().orElse(null);
            if (null == variable) continue;
            sawMembraneSpecies = true;
            Assertions.assertNotEquals(variable.getId().string(), formatter.formulaToString(dataGenerator.getMath()).trim(),
                    "data generator '" + dataGenerator.getId().string() + "' should convert GTP_Ras back to molecules/um2");
        }
        Assertions.assertTrue(sawMembraneSpecies, "fixture export should report GTP_Ras");
    }

    /** Every simulation of {@code original} is imported, by name, with the same application, overrides and scans. */
    private static void assertSimulationsMatch(BioModel original, Collection<BioModel> imported) throws ExpressionException {
        Map<String, Simulation> importedByName = new HashMap<>();
        for (Simulation simulation : imported.stream().flatMap(b -> Arrays.stream(b.getSimulations())).toList()) {
            importedByName.put(simulation.getName(), simulation);
        }
        Set<String> importedTaskIds = new HashSet<>();
        for (Simulation expected : original.getSimulations()) {
            Simulation actual = importedByName.get(expected.getName());
            Assertions.assertNotNull(actual, "simulation '" + expected.getName() + "' was not imported; got " + importedByName.keySet());
            Assertions.assertTrue(importedTaskIds.add(actual.getImportedTaskID()),
                    "imported task id of '" + expected.getName() + "' should be set and distinct: " + actual.getImportedTaskID());
            VcmlSourceConversionTest.assertSimulationMatches(expected, actual);
        }
    }

    private static void assertSimulationMatches(Simulation expected, Simulation actual) throws ExpressionException {
        Assertions.assertEquals(expected.getSimulationOwner().getName(), actual.getSimulationOwner().getName(),
                "application of simulation '" + expected.getName() + "'");
        MathOverrides want = expected.getMathOverrides();
        MathOverrides got = actual.getMathOverrides();
        Assertions.assertEquals(new TreeSet<>(Arrays.asList(want.getOverridenConstantNames())),
                new TreeSet<>(Arrays.asList(got.getOverridenConstantNames())), "overridden constants of '" + expected.getName() + "'");
        for (String name : want.getOverridenConstantNames()) {
            String where = "'" + name + "' in simulation '" + expected.getName() + "'";
            Assertions.assertEquals(want.isScan(name), got.isScan(name), "scan status of " + where);
            VcmlSourceConversionTest.assertValuesClose(VcmlSourceConversionTest.overrideValues(want, name),
                    VcmlSourceConversionTest.overrideValues(got, name), where);
        }
    }

    /** A scan's values, or an override's single value. */
    private static List<Double> overrideValues(MathOverrides overrides, String name) throws ExpressionException {
        if (!overrides.isScan(name)) {
            return List.of(VcmlSourceConversionTest.evaluate(overrides.getActualExpression(name, MathOverrides.ScanIndex.ZERO), overrides));
        }
        List<Double> values = new ArrayList<>();
        for (Constant constant : overrides.getConstantArraySpec(name).getConstants()) {
            values.add(VcmlSourceConversionTest.evaluate(constant.getExpression(), overrides));
        }
        return values;
    }

    /**
     * The value of an override in its simulation: other constants it uses take their (overridden or default)
     * values there. Unit conversion may leave KMOLE in a value; it is a fixed number.
     */
    private static double evaluate(Expression expression, MathOverrides overrides) throws ExpressionException {
        Expression numeric = new Expression(expression);
        for (int depth = 0; depth < 10; depth++) {
            numeric.substituteInPlace(new Expression("KMOLE"), new Expression(1.0 / 602.214179));
            String[] symbols = numeric.getSymbols();
            if (null == symbols || 0 == symbols.length) break;
            VcmlSourceConversionTest.substituteConstants(numeric, symbols, overrides);
        }
        return numeric.evaluateConstant();
    }

    private static void substituteConstants(Expression expression, String[] symbols, MathOverrides overrides) throws ExpressionException {
        for (String symbol : symbols) {
            if ("KMOLE".equals(symbol)) continue;
            expression.substituteInPlace(new Expression(symbol), new Expression(overrides.getActualExpression(symbol, MathOverrides.ScanIndex.ZERO)));
        }
    }

    private static void assertValuesClose(List<Double> want, List<Double> got, String where) {
        Assertions.assertEquals(want.size(), got.size(), "number of values of " + where);
        for (int valueIndex = 0; valueIndex < want.size(); valueIndex++) {
            double tolerance = 1e-12 * Math.max(1.0, Math.abs(want.get(valueIndex)));
            Assertions.assertEquals(want.get(valueIndex), got.get(valueIndex), tolerance, "value " + valueIndex + " of " + where);
        }
    }

    private static final class QuietLogger extends VCLogger {
        @Override public boolean hasMessages() { return false; }
        @Override public void sendAllMessages() { }
        @Override public void sendMessage(Priority p, ErrorType et, String message) { }
    }
}
