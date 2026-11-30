package org.vcell.sbml;

import cbit.util.xml.XmlUtil;
import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.ModelUnitConverter;
import cbit.vcell.mapping.MathSymbolMapping;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.math.MathCompareResults;
import cbit.vcell.math.Constant;
import cbit.vcell.math.MathDescription;
import cbit.vcell.math.Variable;
import cbit.vcell.model.Model;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.SymbolTableEntry;
import cbit.vcell.resource.PropertyLoader;
import cbit.vcell.solver.MathOverrides;
import cbit.vcell.solver.Simulation;
import cbit.vcell.solver.SimulationSymbolTable;
import cbit.vcell.solver.SolverDescription;
import cbit.vcell.units.VCUnitDefinition;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import com.google.common.io.Files;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeAll;
import org.vcell.sbml.vcell.SBMLExporter;
import org.vcell.sedml.*;

import java.io.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

public abstract class SEDMLExporterCommon {
    private static final Logger logger = LogManager.getLogger(SEDMLExporterCommon.class);

	record UnsupportedApplication(String filename, String applicationName, String reason) {
	}

	static class TestCase {
		public final String filename;
		public final ModelFormat modelFormat;

		public TestCase(String filename, ModelFormat modelFormat){
			this.filename = filename;
			this.modelFormat = modelFormat;
		}

        @Override
        public String toString(){
            return String.format("[%s] %s (%s)", this.getClass().getSimpleName(), this.filename, this.modelFormat);
        }
	}


	private static boolean bDebug = false;

	//
	// save state for zero side-effect
	//
	private static String previousInstalldirPropertyValue;
	private static String previousWorkingdirPropertyValue;
	private static boolean previousWriteDebugFiles;

	public enum FAULT {
		EXPRESSIONS_DIFFERENT,
		EQUATION_REMOVED,
		EXPRESSION_BINDING,
		MATH_GENERATION_FAILURE,
		MATHOVERRIDES_INVALID,
		MATHOVERRIDES_SurfToVol,
		MATHOVERRIDES_A_FUNCTION,
		UNITS_EXCEPTION,
		TOO_SLOW,
		GEOMETRYSPEC_DIFFERENT,
		NULL_POINTER_EXCEPTION,
		UNKNOWN_IDENTIFIER,
		SBML_IMPORT_FAILURE,
		DIVIDE_BY_ZERO,
		UNSUPPORTED_NONSPATIAL_STOCH_HISTOGRAM,
		SEDML_UNSUPPORTED_ENTITY
	};

	/**
	 * Whether two simulations override the same constants with the same values: each value is evaluated in its own
	 * simulation (KMOLE and the other constants it uses substituted), and the original's is converted to the unit of
	 * the round-tripped constant's model entity.
	 */
	static boolean overridesEqualInValue(Simulation original, Simulation roundTripped) throws ExpressionException {
		MathOverrides want = original.getMathOverrides();
		MathOverrides got = roundTripped.getMathOverrides();
		Set<String> names = new TreeSet<>(Arrays.asList(want.getOverridenConstantNames()));
		if (!names.equals(new TreeSet<>(Arrays.asList(got.getOverridenConstantNames())))) return false;
		Model roundTrippedModel = ((SimulationContext) roundTripped.getSimulationOwner()).getModel();
		for (String name : names) {
			if (want.isScan(name) != got.isScan(name)) return false;
			double factor = SEDMLExporterCommon.conversionFactor(SEDMLExporterCommon.unitOf(original, name),
					SEDMLExporterCommon.unitOf(roundTripped, name), roundTrippedModel);
			List<Double> wantValues = SEDMLExporterCommon.overrideValues(want, name);
			List<Double> gotValues = SEDMLExporterCommon.overrideValues(got, name);
			if (wantValues.size() != gotValues.size()) return false;
			for (int valueIndex = 0; valueIndex < wantValues.size(); valueIndex++) {
				double expected = wantValues.get(valueIndex) * factor;
				double tolerance = 1e-9 * Math.max(Math.abs(expected), Double.MIN_NORMAL);
				if (Math.abs(expected - gotValues.get(valueIndex)) > tolerance) return false;
			}
		}
		return true;
	}

	/** new value = old value * factor, from {@code oldUnit} to {@code newUnit}; 1 when either is unknown or TBD. */
	private static double conversionFactor(VCUnitDefinition oldUnit, VCUnitDefinition newUnit, Model model) throws ExpressionException {
		if (null == oldUnit || null == newUnit || oldUnit.isTBD() || newUnit.isTBD() || oldUnit.isEquivalent(newUnit)) return 1.0;
		Expression factor = new Expression(ModelUnitConverter.getDimensionlessScaleFactor(newUnit.divideBy(oldUnit),
				model.getUnitSystem().getInstance_DIMENSIONLESS(), model.getKMOLE()));
		factor.substituteInPlace(new Expression("KMOLE"), new Expression(1.0 / 602.214179));
		return factor.evaluateConstant();
	}

	/** The unit of the model entity a math constant stands for, or null when unknown. */
	private static VCUnitDefinition unitOf(Simulation simulation, String constantName) {
		MathDescription math = ((SimulationContext) simulation.getSimulationOwner()).getMathDescription();
		Variable variable = math.getVariable(constantName);
		if (!(math.getSourceSymbolMapping() instanceof MathSymbolMapping mapping) || null == variable) return null;
		SymbolTableEntry[] entries = mapping.getBiologicalSymbol(variable);
		if (null == entries || 0 == entries.length) return null;
		return entries[0].getUnitDefinition();
	}

	/** A scan's values, or an override's single value, evaluated in its simulation. */
	private static List<Double> overrideValues(MathOverrides overrides, String name) throws ExpressionException {
		if (!overrides.isScan(name)) {
			return List.of(SEDMLExporterCommon.evaluate(overrides.getActualExpression(name, MathOverrides.ScanIndex.ZERO), overrides));
		}
		List<Double> values = new ArrayList<>();
		for (Constant constant : overrides.getConstantArraySpec(name).getConstants()) {
			values.add(SEDMLExporterCommon.evaluate(constant.getExpression(), overrides));
		}
		return values;
	}

	/** The value of an expression in a simulation: KMOLE and the constants it uses replaced by their values. */
	private static double evaluate(Expression expression, MathOverrides overrides) throws ExpressionException {
		Expression numeric = new Expression(expression);
		for (int depth = 0; depth < 10; depth++) {
			numeric.substituteInPlace(new Expression("KMOLE"), new Expression(1.0 / 602.214179));
			String[] symbols = numeric.getSymbols();
			if (null == symbols || 0 == symbols.length) break;
			SEDMLExporterCommon.substituteConstants(numeric, symbols, overrides);
		}
		return numeric.evaluateConstant();
	}

	private static void substituteConstants(Expression expression, String[] symbols, MathOverrides overrides) throws ExpressionException {
		for (String symbol : symbols) {
			if ("KMOLE".equals(symbol)) continue;
			expression.substituteInPlace(new Expression(symbol), new Expression(overrides.getActualExpression(symbol, MathOverrides.ScanIndex.ZERO)));
		}
	}

	public enum SEDML_FAULT {
		DIFF_NUMBER_OF_BIOMODELS,
		OMEX_PARSER_ERRORS,
		OMEX_VALIDATION_ERRORS,
		NO_MODELS_IN_OMEX,
		ERROR_CONSTRUCTING_SIMCONTEXT,
		NONSPATIAL_STOCH_HISTOGRAM,
		MATH_OVERRIDE_NOT_EQUIVALENT,
		MATH_OVERRIDE_NAMES_DIFFERENT,
		SIMCONTEXT_NOT_FOUND_BY_NAME,
		MATH_DIFFERENT,
		SIMULATION_NOT_FOUND_BY_NAME
	};

	@BeforeAll
	public static void setup(){
		previousInstalldirPropertyValue = PropertyLoader.getProperty(PropertyLoader.installationRoot, null);
		PropertyLoader.setProperty(PropertyLoader.installationRoot, "..");
		previousWorkingdirPropertyValue = PropertyLoader.getProperty(PropertyLoader.cliWorkingDir, null);
		PropertyLoader.setProperty(PropertyLoader.cliWorkingDir, "../vcell-cli-utils");
		previousWriteDebugFiles = SBMLExporter.bWriteDebugFiles;
		SBMLExporter.bWriteDebugFiles = bDebug;
	}

	@AfterAll
	public static void teardown() throws IOException {
		if (previousInstalldirPropertyValue!=null) {
			PropertyLoader.setProperty(PropertyLoader.installationRoot, previousInstalldirPropertyValue);
		}
		if (previousWorkingdirPropertyValue!=null) {
			PropertyLoader.setProperty(PropertyLoader.cliWorkingDir, previousWorkingdirPropertyValue);
		}
		SBMLExporter.bWriteDebugFiles = previousWriteDebugFiles;
	}

	/**
	 * each file in largeFileSet is > 500K on disk and is not included in the test suite.
	 * @return
	 */
	public static Set<String> largeFileSet() {
		Set<String> largeFiles = new HashSet<>();
		largeFiles.add("biomodel_101963252.vcml");
		return largeFiles;
	}

	/**
	 * each file in the knownFaultsMap hold known problems in the current software
	 */
	abstract Map<String, FAULT> knownFaults();


	abstract Map<String, SEDML_FAULT> knownSEDMLFaults();

	abstract Set<UnsupportedApplication> unsupportedApplications();


	void sedml_roundtrip_common(TestCase testCase) throws Exception {
		String test_case_name = testCase.modelFormat+"."+testCase.filename;
		InputStream testFileInputStream = VcmlTestSuiteFiles.getVcmlTestCase(testCase.filename);
		String vcmlStr = new BufferedReader(new InputStreamReader(testFileInputStream))
				.lines().collect(Collectors.joining("\n"));

		BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcmlStr));

		bioModel.updateAll(false);

		Predicate<Simulation> simulationExportFilter = sim -> true;
		List<Simulation> simsToExport = Arrays.stream(bioModel.getSimulations()).filter(simulationExportFilter).toList();

		// we replace the obsolete solver with the fully supported equivalent
		for (Simulation simulation : simsToExport) {
			if (simulation.getSolverTaskDescription().getSolverDescription().equals(SolverDescription.FiniteVolume)) {
				simulation.getSolverTaskDescription().setSolverDescription(SolverDescription.SundialsPDE);
			}
		}
		File outputDir = Files.createTempDir();
		String jsonFullyQualifiedName = new File(outputDir, test_case_name + ".json").getAbsolutePath();
		logger.info(jsonFullyQualifiedName);

		boolean bHasPython = true;
		boolean bRoundTripSBMLValidation = true;
		boolean bWriteOmexArchive = true;
		File omexFile = new File(outputDir, test_case_name + ".omex");
		Optional<PublicationMetadata> publicationMetadata = Optional.empty();
		Set<UnsupportedApplication> unsupportedApplications = SEDMLExporter.getUnsupportedApplicationMap(bioModel, testCase.modelFormat)
				.entrySet().stream().map(e -> new UnsupportedApplication(testCase.filename, e.getKey(), e.getValue())).collect(Collectors.toSet());
		Set<UnsupportedApplication> declaredUnsupportedApplications = unsupportedApplications().stream()
				.filter(ua -> ua.filename.equals(testCase.filename)).collect(Collectors.toSet());
		if (!declaredUnsupportedApplications.equals(unsupportedApplications)){
            StringBuilder errMsg = new StringBuilder();
			for (UnsupportedApplication ua : unsupportedApplications){
                errMsg.append(String.format("unsupportedApplications.add(new UnsupportedApplication(\"%s\",\"%s\",\"%s\"\n\t", ua.filename, ua.applicationName,ua.reason));
			}
            logger.error("declared unsupported applications for model "+test_case_name+" do not match actual, add the following to unsupportedApplications():\n\t" +  errMsg.toString());
			assertEquals(declaredUnsupportedApplications, unsupportedApplications,
					"declared unsupported applications for model "+test_case_name+" do not match actual:\ndeclared:\n"+declaredUnsupportedApplications+"\nfound\n"+unsupportedApplications);
		}
		assertEquals(declaredUnsupportedApplications, unsupportedApplications,
				"declared unsupported applications for model "+test_case_name+" do not match actual:\ndeclared:\n"+declaredUnsupportedApplications+"\nfound\n"+unsupportedApplications);
		Predicate<SimulationContext> simContextFilter = (SimulationContext sc) -> unsupportedApplications.stream().noneMatch(ua -> ua.applicationName.equals(sc.getName()));
		try {
			List<SEDMLTaskRecord> sedmlTaskRecords = SEDMLExporter.writeBioModel(
					bioModel, publicationMetadata, omexFile, testCase.modelFormat, simContextFilter, bHasPython, bRoundTripSBMLValidation, bWriteOmexArchive);

			boolean bAnyFailures = false;
			for (SEDMLTaskRecord sedmlTaskRecord : sedmlTaskRecords) {
				boolean bFailed = false;
				switch (sedmlTaskRecord.getTaskType()) {
					case BIOMODEL: {
						break;
					}
					case SIMCONTEXT: {
						bFailed = sedmlTaskRecord.getTaskResult() == TaskResult.FAILED &&
								(sedmlTaskRecord.getException() == null || !sedmlTaskRecord.getException().getClass().equals(UnsupportedSbmlExportException.class));
						break;
					}
					case UNITS:
					case SIMULATION: {
						bFailed = sedmlTaskRecord.getTaskResult() == TaskResult.FAILED;
						break;
					}
				}
				bAnyFailures |= bFailed;
				if (!knownFaults().containsKey(testCase.filename)) {
					// skip assert if the model is known to have a problem
					assertFalse(bFailed, sedmlTaskRecord.getCSV());
				}
			}
			FAULT knownFault = knownFaults().get(testCase.filename);
			if (knownFault != null){
				// if in the knownFaults list, the model should fail
				// this is how we can keep track of our list of known problems
				// if we fix a model without removing it from the knownFaults map, then this test will fail
                assertTrue(bAnyFailures, "expecting fault " + knownFault.name() + " in " + test_case_name + " but it passed, Please remove from SEDMLExporterTest.knownFaults()");
			}

			if (testCase.modelFormat == ModelFormat.VCML){
				logger.warn("skipping re-importing SEDML for this test case, not yet supported for VCML");
				return;
			}
			SBMLExporter.MemoryVCLogger memoryVCLogger = new SBMLExporter.MemoryVCLogger();
			List<BioModel> bioModels = XmlHelper.readOmex(omexFile, memoryVCLogger);
            Assertions.assertTrue(memoryVCLogger.highPriority.size() == 0);

			File tempDir = Files.createTempDir();
			String origVcmlPath = new File(tempDir, "orig.vcml").getAbsolutePath();
			XmlUtil.writeXMLStringToFile(XmlHelper.bioModelToXML(bioModel), origVcmlPath, true);

			if (bDebug) {
				SBMLExporter.bWriteDebugFiles=true;
				for (int i = 0; i < bioModels.size(); i++) {
					String rereadVcmlPath = new File(tempDir, "reread_" + i + ".vcml").getAbsolutePath();
					XmlUtil.writeXMLStringToFile(XmlHelper.bioModelToXML(bioModels.get(i)), rereadVcmlPath, true);
				}
                logger.debug("wrote original and final BioModel VCML files to {}", tempDir.getAbsolutePath());
			}

			assertEquals(1, bioModels.size(), "expecting 1 biomodel in round trip");
			BioModel importedBioModel = bioModels.get(0);

			boolean hasAnyOverrides = Arrays.stream(bioModel.getSimulations()).anyMatch(s -> s.getMathOverrides().getSize() > 0);
			if (testCase.modelFormat == ModelFormat.SBML && hasAnyOverrides){
				importedBioModel = ModelUnitConverter.createBioModelWithNewUnitSystem(importedBioModel, bioModel.getModel().getUnitSystem());
			}

			//
			// compare Math Overrides for each simulation
			//
			for (Simulation simToExport : simsToExport){
				SimulationContext simContextToExport = bioModel.getSimulationContext(simToExport);
				String simContextName = simContextToExport.getName();
				String simName = simToExport.getName();
				SimulationContext simContextRoundTripped = importedBioModel.getSimulationContext(simContextName);
				assertNotNull(simContextRoundTripped, "roundtripped simulationContext not found with name '" + simContextName + "'");
				Simulation simRoundTripped = simContextRoundTripped.getSimulation(simName);
				assertNotNull(simRoundTripped, "roundtripped simulation not found with name '" + simName + "'");
				boolean mathOverrideEquiv = simToExport.getMathOverrides().compareEquivalent(simRoundTripped.getMathOverrides());
				if (!mathOverrideEquiv){
					// overrides can differ in form but not in value: unit conversion may leave KMOLE in a value, and a
					// parameter may come back from SBML declared in other units (e.g. a kinetic constant in dm2/umol)
					mathOverrideEquiv = SEDMLExporterCommon.overridesEqualInValue(simToExport, simRoundTripped);
				}
				if (simToExport.getNumTrials()>1){
					throw new SEDMLExporter.SEDMLExportException("trials not suppported for SEDML export");
				}
				if (!mathOverrideEquiv){
					//
					// math overrides didn't compare as equivalent, if overridden names are different, try substituting into math and comparing math
					//
					List<String> oldOverrideNames = Arrays.stream(simToExport.getMathOverrides().getOverridenConstantNames()).sorted().collect(Collectors.toList());
					List<String> newOverrideNames = Arrays.stream(simRoundTripped.getMathOverrides().getOverridenConstantNames()).sorted().collect(Collectors.toList());
					if (!oldOverrideNames.equals(newOverrideNames) && (simToExport.getScanCount() == simRoundTripped.getScanCount())){
						// simulation scan counts are the same, but overridden constants have different names, try substituting them into the math and compare the maths.
						logger.info("old names: "+oldOverrideNames+", new names: "+newOverrideNames);
						for (int scan = 0; scan < simToExport.getScanCount(); scan++){
							MathOverrides.ScanIndex scanIndex = new MathOverrides.ScanIndex(scan);
							MathDescription oldMathDescription = new SimulationSymbolTable(simToExport, scanIndex).getMathDescription();
							MathDescription newMathDescription = new SimulationSymbolTable(simRoundTripped, scanIndex).getMathDescription();
							MathCompareResults subCompareResults = MathDescription.testEquivalency(
									SimulationSymbolTable.createMathSymbolTableFactory(), oldMathDescription, newMathDescription);
                            assertTrue(subCompareResults.isEquivalent(), "math overrides names not equivalent for simulation '" + simName + "' " +
                                    "in simContext '" + simContextName + "'");
							mathOverrideEquiv = true;
						}
					}
				}
                assertTrue(mathOverrideEquiv, "math overrides not equivalent for simulation '" + simName + "' in simContext '" + simContextName + "'");
			}

			assertNull(knownSEDMLFaults().get(testCase.filename), "file " + test_case_name + " passed SEDML Round trip, but knownSEDMLFault was set");
		}catch (Exception | AssertionError e){
			if (e instanceof OmexPythonUtils.OmexValidationException){
				OmexPythonUtils.OmexValidationException validationException = (OmexPythonUtils.OmexValidationException) e;
				if (validationException.errors.stream()
						.anyMatch(err -> err.type == OmexPythonUtils.OmexValidationErrorType.OMEX_PARSE_ERROR)){
					if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.OMEX_PARSER_ERRORS) {
                        logger.info("Expected error: {}", e.getMessage());
						return;
					}else{
                        logger.error("add SEDML_FAULT.OMEX_PARSER_ERRORS to {}: {}", test_case_name, e.getMessage());
					}
				}
				if (validationException.errors.stream()
						.anyMatch(err -> err.type == OmexPythonUtils.OmexValidationErrorType.OMEX_VALIDATION_ERROR)){
					if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.OMEX_VALIDATION_ERRORS) {
                        logger.info("Expected error: {}", e.getMessage());
						return;
					}else{
                        logger.error("add SEDML_FAULT.OMEX_VALIDATION_ERRORS to {}: {}", test_case_name, e.getMessage());
					}
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("There are no models in ")){
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.NO_MODELS_IN_OMEX) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				}else{
                    logger.error("add SEDML_FAULT.NO_MODELS_IN_OMEX to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("expecting 1 biomodel in round trip")){
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.DIFF_NUMBER_OF_BIOMODELS) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				}else{
                    logger.error("add SEDML_FAULT.DIFF_NUMBER_OF_BIOMODELS to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("Error constructing a new simulation context")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.ERROR_CONSTRUCTING_SIMCONTEXT) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.ERROR_CONSTRUCTING_SIMCONTEXT to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("non-spatial stochastic simulation with histogram option to SEDML not supported")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.NONSPATIAL_STOCH_HISTOGRAM) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.NONSPATIAL_STOCH_HISTOGRAM to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("math overrides not equivalent for simulation")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.MATH_OVERRIDE_NOT_EQUIVALENT) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.MATH_OVERRIDE_NOT_EQUIVALENT to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("math overrides names not equivalent for simulation")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.MATH_OVERRIDE_NAMES_DIFFERENT) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.MATH_OVERRIDE_NAMES_DIFFERENT to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("roundtripped simulationContext not found with name")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.SIMCONTEXT_NOT_FOUND_BY_NAME) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.SIMCONTEXT_NOT_FOUND_BY_NAME to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("roundtripped simulation not found with name")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.SIMULATION_NOT_FOUND_BY_NAME) {
                    logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.SIMULATION_NOT_FOUND_BY_NAME to {}", test_case_name);
				}
			}
			if (e.getMessage()!=null && e.getMessage().contains("could not be exported to SBML :MathDescriptions not equivalent after VCML->SBML->VCML")) {
				if (knownSEDMLFaults().get(testCase.filename) == SEDML_FAULT.MATH_DIFFERENT) {
					logger.info("Expected error: {}", e.getMessage());
					return;
				} else {
                    logger.error("add SEDML_FAULT.MATH_DIFFERENT to {}", test_case_name);
				}
			}
			throw e;
		}
	}

}
