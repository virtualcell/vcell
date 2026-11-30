package org.vcell.sedml;

import cbit.util.xml.VCLogger;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.ModelUnitConverter;
import cbit.vcell.mapping.SimulationContext;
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
import org.jlibsedml.components.model.Change;
import org.jlibsedml.components.model.Model;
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
    public void vcmlOmexImportRestoresOriginalSimulations() throws Exception {
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);

        ImportResult result = importOmex(omex);
        ImportResult viaSbml = importOmex(this.exportOmex(original, ModelFormat.SBML));
        BioModel expected = inSbmlUnits(original);

        for (Model model : result.sedml.getSedML().getModels()) {
            Assertions.assertEquals(SBML_URN, model.getLanguage(), "model " + model.getId() + " should now be SBML");
        }
        for (DataGenerator dataGenerator : result.sedml.getSedML().getDataGenerators()) {
            for (Variable variable : dataGenerator.getVariables()) {
                if (variable.isSymbol()) continue;
                Assertions.assertTrue(variable.getTarget().startsWith("/sbml:sbml/"),
                        "data generator target should address SBML: " + variable.getTarget());
            }
        }
        Assertions.assertEquals(original.getSimulations().length,
                result.bioModels.stream().mapToInt(b -> b.getSimulations().length).sum(), "number of imported simulations");
        assertSimulationsMatch(expected, result.bioModels);
        assertSimulationsMatch(expected, viaSbml.bioModels);

        // '10x Ras' overrides GTP_Ras (a membrane species) to 270000 molecules/um2; in SBML units (umol/dm2) that is
        // 270000 molecules/um2 * 1e10 um2/dm2 / 6.02214179e17 molecules/umol
        double expectedDensity = 270000.0 * 1e10 / 6.02214179e17;
        for (ImportResult route : List.of(result, viaSbml)) {
            Simulation tenfoldRas = simulationNamed(route.bioModels, "10x Ras");
            double density = evaluate(tenfoldRas.getMathOverrides().getActualExpression("GTP_Ras_init_umol_dm_2", MathOverrides.ScanIndex.ZERO));
            Assertions.assertEquals(expectedDensity, density, 1e-12 * expectedDensity, "GTP_Ras initial density in umol/dm2");
        }

        // reports keep VCML units: a data generator over a membrane species divides out the SBML conversion
        FormulaFormatter formatter = new FormulaFormatter();
        boolean sawMembraneSpecies = false;
        for (DataGenerator dataGenerator : result.sedml.getSedML().getDataGenerators()) {
            for (Variable variable : dataGenerator.getVariables()) {
                if (variable.isSymbol() || !variable.getTarget().endsWith("sbml:species[@id='GTP_Ras']")) continue;
                sawMembraneSpecies = true;
                Assertions.assertNotEquals(variable.getId().string(), formatter.formulaToString(dataGenerator.getMath()).trim(),
                        "data generator '" + dataGenerator.getId().string() + "' should convert GTP_Ras back to molecules/um2");
            }
        }
        Assertions.assertTrue(sawMembraneSpecies, "fixture export should report GTP_Ras");
    }

    @Test
    public void unknownVcmlTargetIsReportedWithModelAndTarget() throws Exception {
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);
        SedMLDataContainer sedml = readSedml(omex);
        Change change = sedml.getSedML().getModels().stream()
                .flatMap(m -> m.getChanges().stream()).findFirst()
                .orElseThrow(() -> new AssertionError("fixture export should contain a model change"));
        String bogus = "/vcml:vcml/vcml:BioModel/vcml:Model/vcml:ModelParameters/vcml:Parameter[@name='no_such_parameter']";
        change.setTarget(new XPathTarget(bogus));

        SedMLImporter importer = newImporter();
        SEDMLImportException e = Assertions.assertThrows(SEDMLImportException.class, () -> importer.initialize(omex, sedml));
        Assertions.assertTrue(e.getMessage().contains("no_such_parameter"), e.getMessage());
        Assertions.assertTrue(e.getMessage().contains("SED-ML model"), e.getMessage());
    }

    @Test
    public void correctlyCasedModelParameterTargetsAlsoMatch() throws Exception {
        // VCMLSupport writes @name for model parameters while VCML uses Name; both must resolve.
        BioModel original = this.fixtureWithScan();
        File omex = this.exportOmex(original, ModelFormat.VCML);
        SedMLDataContainer sedml = readSedml(omex);
        int rewritten = 0;
        for (Model model : sedml.getSedML().getModels()) {
            for (Change change : model.getChanges()) {
                String target = change.getTargetXPath().getTargetAsString();
                if (!target.contains("vcml:Parameter[@name='")) continue;
                change.setTarget(new XPathTarget(target.replace("[@name='", "[@Name='")));
                rewritten++;
            }
        }
        Assertions.assertTrue(rewritten > 0, "fixture export should target model parameters");
        SedMLImporter importer = newImporter();
        importer.initialize(omex, sedml);
        assertSimulationsMatch(inSbmlUnits(original), importer.getBioModels());
    }

    /**
     * The archive from issue #2284 (not in the repository). Run with
     * {@code -Dvcell.test.leeOmex=/path/to/Lee_2026_EGFR_RAS_RAF_ERK_pathway.omex}.
     */
    @Test
    @EnabledIfSystemProperty(named = "vcell.test.leeOmex", matches = ".+")
    public void leeArchiveRestoresEmbeddedVcmlSimulations() throws Exception {
        File omex = new File(System.getProperty("vcell.test.leeOmex"));
        BioModel embedded;
        try (ZipFile zip = new ZipFile(omex)) {
            ZipEntry entry = zip.stream()
                    .filter(e -> e.getName().endsWith(".vcml") && !e.getName().endsWith("_sedml.vcml"))
                    .findFirst().orElseThrow(() -> new AssertionError("archive has no complete VCML document"));
            try (InputStream in = zip.getInputStream(entry)) {
                embedded = XmlHelper.XMLToBioModel(new XMLSource(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
            }
        }
        embedded.updateAll(false);
        ImportResult result = importOmex(omex);
        Assertions.assertEquals(embedded.getSimulations().length,
                result.bioModels.stream().mapToInt(b -> b.getSimulations().length).sum());
        assertSimulationsMatch(inSbmlUnits(embedded), result.bioModels);
    }

    // ----- helpers -----

    private BioModel fixtureWithScan() throws Exception {
        BioModel bioModel;
        try (InputStream in = Objects.requireNonNull(getClass().getResourceAsStream(FIXTURE))) {
            bioModel = XmlHelper.XMLToBioModel(new XMLSource(new String(in.readAllBytes(), StandardCharsets.UTF_8)));
        }
        bioModel.updateAll(false);
        // keep only applications SBML export supports, as the conversion requires
        for (SimulationContext application : bioModel.getSimulationContexts()) {
            try {
                SBMLExporter.validateSimulationContextSupport(application);
            } catch (Exception e) {
                bioModel.removeSimulationContext(application);
            }
        }
        Simulation scanned = Arrays.stream(bioModel.getSimulations())
                .filter(s -> s.getMathOverrides().getOverridenConstantNames().length > 0)
                .findFirst().orElseThrow(() -> new AssertionError("fixture should have a simulation with overrides"));
        MathOverrides overrides = scanned.getMathOverrides();
        String scannedName = overrides.getOverridenConstantNames()[0];
        double value = overrides.getActualExpression(scannedName, MathOverrides.ScanIndex.ZERO).evaluateConstant();
        overrides.putConstantArraySpec(ConstantArraySpec.createIntervalSpec(scannedName,
                Double.toString(value / 2), Double.toString(value * 2), 3, false));
        return bioModel;
    }

    private File exportOmex(BioModel bioModel, ModelFormat format) throws Exception {
        File omex = this.tempDir.resolve("fixture_" + format + ".omex").toFile();
        BioModel copy = XmlHelper.cloneBioModel(bioModel);
        copy.updateAll(false);  // a clone has no generated math, which export needs
        SEDMLExporter.writeBioModel(copy, Optional.empty(), omex, format, sc -> true, false, false, true);
        return omex;
    }

    private record ImportResult(SedMLDataContainer sedml, Set<BioModel> bioModels) {}

    private static ImportResult importOmex(File omex) throws Exception {
        SedMLImporter importer = newImporter();
        SedMLDataContainer sedml = importer.initialize(omex, readSedml(omex));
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

    /** Every simulation of {@code original} is imported, by name, with the same overrides and scans. */
    private static void assertSimulationsMatch(BioModel original, Collection<BioModel> imported) throws ExpressionException {
        Map<String, Simulation> importedByName = new HashMap<>();
        for (BioModel bioModel : imported) {
            for (Simulation simulation : bioModel.getSimulations()) importedByName.put(simulation.getName(), simulation);
        }
        for (Simulation expected : original.getSimulations()) {
            Simulation actual = importedByName.get(expected.getName());
            Assertions.assertNotNull(actual, "simulation '" + expected.getName() + "' was not imported; got " + importedByName.keySet());
            MathOverrides want = expected.getMathOverrides();
            MathOverrides got = actual.getMathOverrides();
            Assertions.assertEquals(new TreeSet<>(Arrays.asList(want.getOverridenConstantNames())),
                    new TreeSet<>(Arrays.asList(got.getOverridenConstantNames())), "overridden constants of '" + expected.getName() + "'");
            for (String name : want.getOverridenConstantNames()) {
                String where = "'" + name + "' in simulation '" + expected.getName() + "'";
                Assertions.assertEquals(want.isScan(name), got.isScan(name), "scan status of " + where);
                if (want.isScan(name)) {
                    assertValuesClose(scanValues(want.getConstantArraySpec(name)), scanValues(got.getConstantArraySpec(name)), where);
                } else {
                    assertValuesClose(List.of(evaluate(want.getActualExpression(name, MathOverrides.ScanIndex.ZERO))),
                            List.of(evaluate(got.getActualExpression(name, MathOverrides.ScanIndex.ZERO))), where);
                }
            }
        }
    }

    private static List<Double> scanValues(ConstantArraySpec spec) throws ExpressionException {
        List<Double> values = new ArrayList<>();
        for (var constant : spec.getConstants()) values.add(evaluate(constant.getExpression()));
        return values;
    }

    /** Unit conversion may leave KMOLE in a value; it is a fixed number. */
    private static double evaluate(Expression expression) throws ExpressionException {
        Expression numeric = new Expression(expression);
        numeric.substituteInPlace(new Expression("KMOLE"), new Expression(1.0 / 602.214179));
        return numeric.evaluateConstant();
    }

    private static void assertValuesClose(List<Double> want, List<Double> got, String where) {
        Assertions.assertEquals(want.size(), got.size(), "number of values of " + where);
        for (int i = 0; i < want.size(); i++) {
            double tolerance = 1e-12 * Math.max(1.0, Math.abs(want.get(i)));
            Assertions.assertEquals(want.get(i), got.get(i), tolerance, "value " + i + " of " + where);
        }
    }

    private static final class QuietLogger extends VCLogger {
        @Override public boolean hasMessages() { return false; }
        @Override public void sendAllMessages() { }
        @Override public void sendMessage(Priority p, ErrorType et, String message) { }
    }
}
