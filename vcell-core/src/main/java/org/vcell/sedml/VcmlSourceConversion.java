package org.vcell.sedml;

import cbit.vcell.biomodel.BioModel;
import cbit.vcell.biomodel.ModelUnitConverter;
import cbit.vcell.mapping.MappingException;
import cbit.vcell.mapping.SimulationContext;
import cbit.vcell.mapping.SpeciesContextSpec;
import cbit.vcell.mapping.StructureMapping;
import cbit.vcell.model.Membrane;
import cbit.vcell.model.ReactionStep;
import cbit.vcell.model.SpeciesContext;
import cbit.vcell.model.Structure;
import cbit.vcell.parser.Expression;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.parser.ExpressionMathMLParser;
import cbit.vcell.parser.SymbolTableEntry;
import cbit.vcell.units.VCUnitDefinition;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.xml.VCMLSupport;
import cbit.vcell.xml.XMLSource;
import cbit.vcell.xml.XmlHelper;
import cbit.vcell.xml.XmlParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jlibsedml.Libsedml;
import org.jlibsedml.SedMLDataContainer;
import org.jlibsedml.XPathTarget;
import org.jlibsedml.components.SId;
import org.jlibsedml.components.Variable;
import org.jlibsedml.components.dataGenerator.DataGenerator;
import org.jlibsedml.components.model.Change;
import org.jlibsedml.components.model.ChangeAttribute;
import org.jlibsedml.components.model.ComputeChange;
import org.jlibsedml.components.model.Model;
import org.jlibsedml.components.task.AbstractTask;
import org.jlibsedml.components.task.FunctionalRange;
import org.jlibsedml.components.task.Range;
import org.jlibsedml.components.task.RepeatedTask;
import org.jlibsedml.components.task.SetValue;
import org.jlibsedml.components.task.Task;
import org.jlibsedml.components.task.UniformRange;
import org.jlibsedml.components.task.VectorRange;
import org.jlibsedml.execution.IModelResolver;
import org.jlibsedml.execution.ModelResolver;
import org.jlibsedml.modelsupport.SBMLSupport;
import org.jlibsedml.modelsupport.SUPPORTED_LANGUAGE;
import org.jmathml.ASTNode;
import org.jmathml.FormulaFormatter;
import org.vcell.sbml.vcell.SBMLExporter;
import org.vcell.util.Pair;
import org.vcell.util.TokenMangler;
import org.w3c.dom.Document;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Rewrites SED-ML whose models are VCML BioModels into SED-ML over SBML, before import, so the rest of
 * SED-ML import (desktop and CLI) handles only SBML.
 *
 * <p>For each SED-ML model whose source is a VCML document, the application its source fragment selects
 * ({@code ...#/vcml:vcml/vcml:BioModel/vcml:SimulationSpec[@Name='app']}, or the only application) is
 * exported to SBML the same way {@link SEDMLExporter} exports it. The model then points at that SBML, and
 * every SED-ML target that addressed the VCML (model changes, computed-change and functional-range
 * variables, repeated-task {@code setValue}s, data generator variables) is rewritten to the SBML target
 * {@link SEDMLExporter} writes for the same VCell entity. All ids stay the same, so outputs still match
 * the archive.
 *
 * <p>Values are converted from VCell's units to the SBML export's units ({@link ModelUnitConverter}), by the
 * factor of the entity each value is for: {@code changeAttribute} values, {@code computeChange} and
 * {@code setValue} math (its variables now read SBML quantities), and the range a {@code setValue} takes
 * its value from. A converted document is therefore what the SBML export of the same simulations writes.
 * Data generator math is converted the other way, so reports keep the VCML units the author wrote them in
 * (e.g. molecules/um2 for a membrane species rather than umol/dm2). Output functions have no unit, and are
 * reported as computed.
 *
 * <p>Only references to VCell's SED-ML export payload are converted: a VCML document with no simulations
 * ({@code *_sedml.vcml}), whose SED-ML tasks define the simulations. A VCML document with simulations is a complete
 * VCell document; its models stay VCML, and {@link SedMLImporter} reads it as is and runs its own simulations, as it
 * did before this conversion existed. That keeps documents SBML cannot express (e.g. membrane potential) working.
 *
 * <p>Not supported, and reported as a {@link SEDMLImportException}: VCML MathModel sources, applications
 * SBML export rejects (rule-based, SpringSaLaD, membrane potential, ...), structural XML changes on VCML,
 * and targets that match no entity of the selected application.
 */
final class VcmlSourceConversion implements IModelResolver {
    private final static Logger logger = LogManager.getLogger(VcmlSourceConversion.class);

    /** Prefix of the sources given to converted models; nothing in an archive is served from here. */
    static final String CONVERTED_SOURCE_PREFIX = "vcell-converted-vcml/";
    private static final String SBML_URN = SUPPORTED_LANGUAGE.SBML_GENERIC.getURN();
    private static final Pattern MATH_MODEL_ROOT = Pattern.compile("<(\\w+:)?MathModel[\\s>]");

    private final SedMLDataContainer container;
    private final ModelResolver sourceResolver;
    private final Map<String, String> sbmlBySource = new LinkedHashMap<>();
    /** VCML document -> (as read, in VCell units; converted to SBML units) */
    private final Map<String, Pair<BioModel, BioModel>> bioModelByDocument = new HashMap<>();
    private final Map<Pair<BioModel, String>, ConvertedApplication> applications = new HashMap<>();
    private final Map<SId, ConvertedApplication> applicationByBaseModel = new LinkedHashMap<>();

    private VcmlSourceConversion(SedMLDataContainer container, ModelResolver sourceResolver) {
        this.container = container;
        this.sourceResolver = sourceResolver;
    }

    /**
     * Converts, in place, every model of {@code container} whose source is VCML.
     *
     * @param sourceResolver resolves the documents the models reference
     * @return a resolver serving the generated SBML, to be consulted before any other; or
     * {@code null} when no model is VCML and nothing changed
     */
    static IModelResolver convertVcmlSources(SedMLDataContainer container, ModelResolver sourceResolver) throws SEDMLImportException {
        VcmlSourceConversion conversion = new VcmlSourceConversion(container, sourceResolver);
        conversion.convertBaseModels();
        if (conversion.applicationByBaseModel.isEmpty()) return null;
        conversion.retargetModelChanges();
        conversion.retargetRepeatedTasks();
        conversion.retargetDataGenerators();
        return conversion;
    }

    static boolean isVcml(Model model) {
        String language = model.getLanguage();
        return null != language && language.toLowerCase(Locale.ROOT).contains("vcml");
    }

    @Override
    public String getModelXMLFor(URI modelURI) {
        String source = modelURI.toString();
        if (source.startsWith("./")) source = source.substring(2);
        return this.sbmlBySource.get(source);
    }

    // ----- models -----

    private void convertBaseModels() throws SEDMLImportException {
        for (Model model : this.container.getSedML().getModels()) {
            if (model.getSourceAsString().startsWith("#") || !VcmlSourceConversion.isVcml(model)) continue;
            ConvertedApplication application = this.getApplication(model);
            if (null == application) {
                logger.info("SED-ML model '{}' references a complete VCell document; left as VCML", model.getId().string());
                continue;
            }
            String newSource = CONVERTED_SOURCE_PREFIX + model.getId().string() + ".xml";
            this.sbmlBySource.put(newSource, application.sbml);
            model.setSource(newSource);
            model.setLanguage(SBML_URN);
            this.applicationByBaseModel.put(model.getId(), application);
            logger.info("SED-ML model '{}' converted from VCML application '{}' to SBML", model.getId().string(), application.application.getName());
        }
    }

    /** The model's application converted to SBML, or null when it references a complete VCell document. */
    private ConvertedApplication getApplication(Model model) throws SEDMLImportException {
        String source = model.getSourceAsString();
        int fragmentStart = source.indexOf('#');
        String document = fragmentStart < 0 ? source : source.substring(0, fragmentStart);
        String fragment = fragmentStart < 0 ? null : source.substring(fragmentStart + 1);

        Pair<BioModel, BioModel> bioModels = this.bioModelByDocument.get(document);
        if (null == bioModels) {
            bioModels = this.readBioModel(model, document);
            this.bioModelByDocument.put(document, bioModels);
        }
        if (null == bioModels.two) return null;
        BioModel bioModel = bioModels.two;
        SimulationContext application = VcmlSourceConversion.selectApplication(bioModel, fragment, model);
        Pair<BioModel, String> key = new Pair<>(bioModel, application.getName());
        ConvertedApplication converted = this.applications.get(key);
        if (null != converted) return converted;
        converted = new ConvertedApplication(bioModels.one.getSimulationContext(application.getName()), application, model);
        this.applications.put(key, converted);
        return converted;
    }

    /**
     * @return the document as read (VCell units), and converted to SBML units as SEDMLExporter does before exporting
     * SBML; the converted one is null for a complete VCell document (one with simulations), which is not converted
     */
    private Pair<BioModel, BioModel> readBioModel(Model model, String document) throws SEDMLImportException {
        String vcml = this.sourceResolver.getReferenceModelAsXMLString(model);
        if (null == vcml) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": could not find VCML document '" + document + "'");
        }
        if (MATH_MODEL_ROOT.matcher(vcml).find() && !vcml.contains("BioModel")) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": VCML MathModel sources are not supported");
        }
        try {
            BioModel bioModel = XmlHelper.XMLToBioModel(new XMLSource(vcml));
            if (0 != bioModel.getSimulations().length) return new Pair<>(bioModel, null);
            bioModel.updateAll(false);
            bioModel.refreshDependencies();
            return new Pair<>(bioModel, ModelUnitConverter.createBioModelWithSBMLUnitSystem(bioModel));
        } catch (XmlParseException | MappingException e) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": could not read VCML document '" + document + "': " + e.getMessage(), e);
        } catch (Exception e) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": could not convert VCML document '" + document + "' to SBML units: " + e.getMessage(), e);
        }
    }

    private static SimulationContext selectApplication(BioModel bioModel, String fragment, Model model) throws SEDMLImportException {
        SimulationContext[] candidates = bioModel.getSimulationContexts();
        boolean bNoFragment = null == fragment || fragment.isEmpty();
        if (bNoFragment && 1 == candidates.length) return candidates[0];
        if (bNoFragment) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": the VCML document has " + candidates.length
                    + " applications and the source names none (expected '#" + VCMLSupport.getXPathForSimContext("<application>") + "')");
        }
        String decoded = VcmlSourceConversion.decode(fragment);
        for (SimulationContext candidate : candidates) {
            if (VCMLSupport.getXPathForSimContext(candidate.getName()).equals(decoded)) return candidate;
        }
        throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": no application matches source fragment '" + decoded + "'");
    }

    private static String decode(String uriPart) {
        try {
            return new URI("x:x#" + uriPart.replace(" ", "%20")).getFragment();
        } catch (URISyntaxException e) {
            return uriPart;
        }
    }

    // ----- targets -----

    private void retargetModelChanges() throws SEDMLImportException {
        for (Model model : this.container.getSedML().getModels()) {
            ConvertedApplication application = this.applicationOfModel(model.getId());
            if (null == application) continue;
            model.setLanguage(SBML_URN);
            for (Change change : model.getChanges()) {
                this.retargetChange(change, model, application);
            }
        }
    }

    /** Converts a model change's value to SBML units, then points it (and its variables) at the SBML. */
    private void retargetChange(Change change, Model model, ConvertedApplication application) throws SEDMLImportException {
        String vcmlTarget = change.getTargetXPath().getTargetAsString();
        if (!(change instanceof ChangeAttribute || change instanceof ComputeChange)) {
            throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": " + change.getChangeKind()
                    + " on a VCML model is not supported (target " + vcmlTarget + ")");
        }
        double factor = application.changeFactor(vcmlTarget);
        if (change instanceof ChangeAttribute changeAttribute) {
            String context = VcmlSourceConversion.describe(model) + ", target " + vcmlTarget;
            changeAttribute.setNewValue(VcmlSourceConversion.scaleNumber(changeAttribute.getNewValue(), factor, context));
        }
        if (change instanceof ComputeChange computeChange) {
            Map<String, Double> variableFactors = this.variableFactors(computeChange.getVariables(), application, false);
            computeChange.setMath(VcmlSourceConversion.convertMath(computeChange.getMath(), factor, variableFactors, VcmlSourceConversion.describe(model)));
            this.retargetVariables(computeChange.getVariables(), model.getId(), application);
        }
        change.setTarget(application.changeTarget(vcmlTarget, model));
    }

    private void retargetRepeatedTasks() throws SEDMLImportException {
        for (AbstractTask task : this.container.getSedML().getTasks()) {
            if (!(task instanceof RepeatedTask repeatedTask)) continue;
            this.retargetRepeatedTask(repeatedTask);
        }
    }

    private void retargetRepeatedTask(RepeatedTask repeatedTask) throws SEDMLImportException {
        // values first, while variables still carry their VCML targets
        for (SetValue setValue : repeatedTask.getChanges()) {
            ConvertedApplication application = this.applicationOfModel(setValue.getModelReference());
            if (null == application) continue;
            this.convertSetValue(repeatedTask, setValue, application);
        }
        for (SetValue setValue : repeatedTask.getChanges()) {
            ConvertedApplication application = this.applicationOfModel(setValue.getModelReference());
            if (null == application) continue;
            Model model = this.container.findModelById(setValue.getModelReference());
            setValue.setTarget(application.changeTarget(setValue.getTargetXPath().getTargetAsString(), model));
            this.retargetVariables(setValue.getVariables(), setValue.getModelReference(), application);
        }
        SId defaultModel = repeatedTask.getChanges().isEmpty() ? null : repeatedTask.getChanges().get(0).getModelReference();
        ConvertedApplication defaultApplication = this.applicationOfModel(defaultModel);
        for (Range range : repeatedTask.getRanges()) {
            if (!(range instanceof FunctionalRange functionalRange)) continue;
            this.retargetVariables(functionalRange.getVariables(), defaultModel, defaultApplication);
        }
    }

    private void retargetDataGenerators() throws SEDMLImportException {
        for (DataGenerator dataGenerator : this.container.getSedML().getDataGenerators()) {
            this.retargetDataGenerator(dataGenerator);
        }
    }

    /** Reports keep the VCML quantities: each variable now reads an SBML quantity, so its factor is divided out. */
    private void retargetDataGenerator(DataGenerator dataGenerator) throws SEDMLImportException {
        String context = "data generator '" + dataGenerator.getId().string() + "'";
        Map<String, Double> factors = new HashMap<>();
        for (Variable variable : dataGenerator.getVariables()) {
            if (variable.isSymbol() || null == variable.getTarget()) continue;
            ConvertedApplication application = this.applicationOfModel(this.modelOfOutputVariable(variable));
            if (null == application) continue;
            factors.put(variable.getId().string(), application.outputFactor(variable.getTarget()));
        }
        dataGenerator.setMath(VcmlSourceConversion.convertMath(dataGenerator.getMath(), 1.0, factors, context));
        for (Variable variable : dataGenerator.getVariables()) {
            if (variable.isSymbol() || null == variable.getTarget()) continue;
            ConvertedApplication application = this.applicationOfModel(this.modelOfOutputVariable(variable));
            if (null == application) continue;
            variable.setTarget(application.outputTarget(variable.getTarget(), context));
        }
    }

    private SId modelOfOutputVariable(Variable variable) {
        if (null != variable.getModelReference()) return variable.getModelReference();
        if (null == variable.getTaskReference()) return null;
        Task baseTask = this.container.getBaseTask(variable.getTaskReference());
        if (null == baseTask) return null;
        return baseTask.getModelReference();
    }

    /** Unit factor of each variable (by id) that reads a converted model, from its VCML target. */
    private Map<String, Double> variableFactors(List<Variable> variables, ConvertedApplication defaultApplication, boolean outputsFirst) {
        Map<String, Double> factors = new HashMap<>();
        for (Variable variable : variables) {
            if (variable.isSymbol() || null == variable.getTarget()) continue;
            ConvertedApplication application = null == variable.getModelReference()
                    ? defaultApplication : this.applicationOfModel(variable.getModelReference());
            if (null == application) continue;
            double factor = outputsFirst ? application.outputFactor(variable.getTarget()) : application.changeFactor(variable.getTarget());
            factors.put(variable.getId().string(), factor);
        }
        return factors;
    }

    /**
     * Converts the value a setValue assigns. When its math is just a range, the range's values are converted
     * instead, so the import still sees a parameter scan over that range.
     */
    private void convertSetValue(RepeatedTask repeatedTask, SetValue setValue, ConvertedApplication application) throws SEDMLImportException {
        String context = "setValue of repeated task '" + repeatedTask.getId().string() + "'";
        double factor = application.changeFactor(setValue.getTargetXPath().getTargetAsString());
        Map<String, Double> variableFactors = this.variableFactors(setValue.getVariables(), application, false);
        if (VcmlSourceConversion.isIdentity(factor, variableFactors)) return;
        Range range = VcmlSourceConversion.bareRange(repeatedTask, setValue);
        long setValuesOfRange = repeatedTask.getChanges().stream()
                .filter(other -> VcmlSourceConversion.bareRange(repeatedTask, other) == range).count();
        if (null == range || 1 != setValuesOfRange) {
            setValue.setMath(VcmlSourceConversion.convertMath(setValue.getMath(), factor, variableFactors, context));
            return;
        }
        if (range instanceof UniformRange uniformRange) {
            uniformRange.scale(factor);
            return;
        }
        if (range instanceof VectorRange vectorRange) {
            vectorRange.scale(factor);
            return;
        }
        if (range instanceof FunctionalRange functionalRange) {
            Map<String, Double> rangeVariableFactors = this.variableFactors(functionalRange.getVariables(), application, false);
            functionalRange.setMath(VcmlSourceConversion.convertMath(functionalRange.getMath(), factor, rangeVariableFactors, context));
            return;
        }
        setValue.setMath(VcmlSourceConversion.convertMath(setValue.getMath(), factor, variableFactors, context));
    }

    /** The range a setValue's math consists of alone, or null. */
    private static Range bareRange(RepeatedTask repeatedTask, SetValue setValue) {
        if (null == setValue.getMath()) return null;
        String math = new FormulaFormatter().formulaToString(setValue.getMath()).trim();
        for (Range range : repeatedTask.getRanges()) {
            if (range.getId().string().equals(math)) return range;
        }
        return null;
    }

    private static boolean isIdentity(double factor, Map<String, Double> variableFactors) {
        return 1.0 == factor && variableFactors.values().stream().allMatch(variableFactor -> 1.0 == variableFactor);
    }

    private static String scaleNumber(String value, double factor, String context) throws SEDMLImportException {
        if (1.0 == factor) return value;
        try {
            return Double.toString(Double.parseDouble(value.trim()) * factor);
        } catch (NumberFormatException e) {
            throw new SEDMLImportException(context + ": cannot convert non-numeric value '" + value + "' to SBML units", e);
        }
    }

    /**
     * {@code factor * math}, with each variable {@code v} replaced by {@code v / factorOf(v)} (see
     * {@link ModelUnitConverter#convertValue}); the math itself when nothing changes.
     */
    private static ASTNode convertMath(ASTNode math, double factor, Map<String, Double> variableFactors, String context) throws SEDMLImportException {
        if (null == math) return null;
        if (VcmlSourceConversion.isIdentity(factor, variableFactors)) return math;
        try {
            Expression expression = new ExpressionMathMLParser(null).fromMathML(math, "t");
            Expression converted = ModelUnitConverter.convertValue(expression, factor,
                    symbol -> VcmlSourceConversion.dividedByFactor(symbol, variableFactors));
            return Libsedml.parseFormulaString(converted.infix());
        } catch (ExpressionException | RuntimeException e) {
            throw new SEDMLImportException(context + ": could not convert math to SBML units: " + e.getMessage(), e);
        }
    }

    /** {@code symbol / factor}, or null (keep the symbol) when its factor is unknown or 1. */
    private static Expression dividedByFactor(String symbol, Map<String, Double> variableFactors) {
        Double factor = variableFactors.get(symbol);
        if (null == factor || 1.0 == factor) return null;
        try {
            return Expression.div(new Expression(symbol), new Expression(factor));
        } catch (ExpressionException e) {
            throw new RuntimeException("invalid variable id '" + symbol + "'", e);
        }
    }

    /** Variables of a computed change, setValue or functional range: model quantities, or outputs. */
    private void retargetVariables(List<Variable> variables, SId defaultModel, ConvertedApplication defaultApplication) throws SEDMLImportException {
        String modelName = null == defaultModel ? "?" : defaultModel.string();
        for (Variable variable : variables) {
            if (variable.isSymbol() || null == variable.getTarget()) continue;
            ConvertedApplication application = null == variable.getModelReference()
                    ? defaultApplication : this.applicationOfModel(variable.getModelReference());
            if (null == application) continue;
            String context = "variable '" + variable.getId().string() + "' of model '" + modelName + "'";
            variable.setTarget(application.anyTarget(variable.getTarget(), context));
        }
    }

    private ConvertedApplication applicationOfModel(SId modelId) {
        if (null == modelId) return null;
        Model base = this.container.getBaseModel(modelId);
        if (null == base) return null;
        return this.applicationByBaseModel.get(base.getId());
    }

    private static String describe(Model model) {
        if (null == model) return "SED-ML model '?'";
        return "SED-ML model '" + model.getId().string() + "' (source '" + model.getSourceAsString() + "')";
    }

    /**
     * Canonical form for matching VCML targets: accepts the {@code @name} that VCMLSupport writes for model
     * parameters and the correct {@code @Name}, and FeatureMapping (as written) or MembraneMapping for membranes.
     */
    private static String canonical(String vcmlXPath) {
        return vcmlXPath.trim()
                .replace("[@name='", "[@Name='")
                .replace("/vcml:MembraneMapping[@Membrane='", "/vcml:FeatureMapping[@Feature='");
    }

    /** One VCML application exported to SBML, with its VCML-to-SBML target tables. */
    private static final class ConvertedApplication {
        final SimulationContext application;
        final String sbml;
        /** canonical VCML change target -> new value = old value * factor (VCell units to SBML units) */
        final Map<String, Double> changeFactors = new HashMap<>();
        /** canonical VCML output target (species) -> SBML quantity = VCML quantity * factor */
        final Map<String, Double> outputFactors = new HashMap<>();
        /** canonical VCML change target -> SBML change target */
        final Map<String, String> changeTargets = new HashMap<>();
        /** canonical VCML output target (species, output function) -> SBML target */
        final Map<String, String> outputTargets = new HashMap<>();
        private final Document sbmlDocument;
        private final XPath xpath;
        private final VCUnitDefinition dimensionless;
        private final cbit.vcell.model.Model.ReservedSymbol kmole;

        /**
         * @param original    the application as read, in VCell units
         * @param application the same application converted to SBML units, as exported
         */
        ConvertedApplication(SimulationContext original, SimulationContext application, Model model) throws SEDMLImportException {
            this.application = application;
            Pair<String, Map<Pair<String, String>, String>> exported = ConvertedApplication.exportSbml(application, model);
            this.sbml = exported.one;
            this.sbmlDocument = ConvertedApplication.parse(this.sbml);
            this.xpath = ConvertedApplication.sbmlXPath(this.sbmlDocument);
            this.dimensionless = application.getModel().getUnitSystem().getInstance_DIMENSIONLESS();
            this.kmole = application.getModel().getKMOLE();
            this.addChangeTargets(original, exported.two);
            this.addOutputTargets(original);
        }

        /** The application's SBML and its local-to-global kinetic parameter map, as SEDMLExporter writes them. */
        private static Pair<String, Map<Pair<String, String>, String>> exportSbml(SimulationContext application, Model model)
                throws SEDMLImportException {
            try {
                SBMLExporter.validateSimulationContextSupport(application);
            } catch (Exception e) {
                throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": VCML application '" + application.getName()
                        + "' cannot be converted to SBML: " + e.getMessage(), e);
            }
            try {
                boolean isSpatial = application.getGeometry().getDimension() > 0;
                return XmlHelper.exportSBMLwithMap(application.getBioModel(), 3, 2, 0, isSpatial, application, false);
            } catch (Exception e) {
                throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": SBML export of VCML application '"
                        + application.getName() + "' failed: " + e.getMessage(), e);
            }
        }

        /** VCML change target -> SBML change target, and the unit factor between the original and converted entity. */
        private void addChangeTargets(SimulationContext original, Map<Pair<String, String>, String> localToGlobal) {
            Set<String> initialAssignments = SEDMLExporter.readInitialAssignmentSymbols(this.sbml);
            Map<String, SymbolTableEntry> originalEntries = new HashMap<>();
            for (SymbolTableEntry entry : ConvertedApplication.changeableEntries(original)) {
                originalEntries.putIfAbsent(VcmlSourceConversion.canonical(SEDMLExporter.getVCMLTargetXPath(entry, original).getTargetAsString()), entry);
            }
            for (SymbolTableEntry entry : ConvertedApplication.changeableEntries(this.application)) {
                String vcmlTarget = VcmlSourceConversion.canonical(SEDMLExporter.getVCMLTargetXPath(entry, this.application).getTargetAsString());
                String sbmlTarget = SEDMLExporter.getSBMLTargetXPath(entry, localToGlobal, initialAssignments).getTargetAsString();
                if (null != this.changeTargets.putIfAbsent(vcmlTarget, sbmlTarget)) continue;
                this.changeFactors.put(vcmlTarget, this.conversionFactor(originalEntries.get(vcmlTarget), entry));
            }
        }

        /** VCML species and output function targets -> SBML targets; species also get their unit factor. */
        private void addOutputTargets(SimulationContext original) {
            SBMLSupport sbmlSupport = new SBMLSupport();
            for (SpeciesContextSpec spec : this.application.getReactionContext().getSpeciesContextSpecs()) {
                SpeciesContext species = spec.getSpeciesContext();
                String vcmlTarget = VcmlSourceConversion.canonical(VCMLSupport.getXPathForSpeciesContextSpec(this.application.getName(), species.getName()));
                this.outputTargets.put(vcmlTarget, sbmlSupport.getXPathForSpecies(TokenMangler.mangleToSName(species.getName())));
                this.outputFactors.put(vcmlTarget, this.conversionFactor(original.getModel().getSpeciesContext(species.getName()), species));
            }
            for (AnnotatedFunction function : this.application.getOutputFunctionContext().getOutputFunctionsList()) {
                String vcmlTarget = VcmlSourceConversion.canonical(VCMLSupport.getXPathForOutputFunction(this.application.getName(), function.getName()));
                this.outputTargets.put(vcmlTarget, sbmlSupport.getXPathForGlobalParameter(TokenMangler.mangleToSName(function.getName())));
            }
        }

        /** converted value = original value * factor; 1 when the original entity is unknown */
        private double conversionFactor(SymbolTableEntry originalEntry, SymbolTableEntry convertedEntry) {
            if (null == originalEntry) return 1.0;
            return ModelUnitConverter.getConversionFactor(originalEntry.getUnitDefinition(), convertedEntry.getUnitDefinition(),
                    this.dimensionless, this.kmole);
        }

        /** new value = old value * factor for a change on this target; 1 when unknown (reported when retargeted) */
        double changeFactor(String vcmlTarget) {
            return this.changeFactors.getOrDefault(VcmlSourceConversion.canonical(vcmlTarget), 1.0);
        }

        /** SBML quantity = VCML quantity * factor for an output on this target */
        double outputFactor(String vcmlTarget) {
            Double factor = this.outputFactors.get(VcmlSourceConversion.canonical(vcmlTarget));
            if (null != factor) return factor;
            return this.changeFactors.getOrDefault(VcmlSourceConversion.canonical(vcmlTarget), 1.0);
        }

        XPathTarget changeTarget(String vcmlTarget, Model model) throws SEDMLImportException {
            String sbmlTarget = this.changeTargets.get(VcmlSourceConversion.canonical(vcmlTarget));
            if (null == sbmlTarget) {
                throw new SEDMLImportException(VcmlSourceConversion.describe(model) + ": target matches no changeable entity of VCML application '"
                        + this.application.getName() + "': " + vcmlTarget);
            }
            return new XPathTarget(this.checkedInSbml(sbmlTarget, vcmlTarget));
        }

        String outputTarget(String vcmlTarget, String context) throws SEDMLImportException {
            String canonicalTarget = VcmlSourceConversion.canonical(vcmlTarget);
            String sbmlTarget = this.outputTargets.getOrDefault(canonicalTarget, this.changeTargets.get(canonicalTarget));
            if (null == sbmlTarget) {
                throw new SEDMLImportException(context + ": target matches no species, output function or parameter of VCML application '"
                        + this.application.getName() + "': " + vcmlTarget);
            }
            return this.checkedInSbml(sbmlTarget, vcmlTarget);
        }

        String anyTarget(String vcmlTarget, String context) throws SEDMLImportException {
            String canonicalTarget = VcmlSourceConversion.canonical(vcmlTarget);
            String sbmlTarget = this.changeTargets.getOrDefault(canonicalTarget, this.outputTargets.get(canonicalTarget));
            if (null == sbmlTarget) {
                throw new SEDMLImportException(context + ": target matches no entity of VCML application '"
                        + this.application.getName() + "': " + vcmlTarget);
            }
            return this.checkedInSbml(sbmlTarget, vcmlTarget);
        }

        /** The element a target addresses (attribute steps aside) must exist in the generated SBML. */
        private String checkedInSbml(String sbmlTarget, String vcmlTarget) throws SEDMLImportException {
            String element = sbmlTarget.replaceFirst("/@[\\w:]+$", "");
            org.w3c.dom.NodeList nodes;
            try {
                nodes = (org.w3c.dom.NodeList) this.xpath.evaluate(element, this.sbmlDocument, XPathConstants.NODESET);
            } catch (XPathExpressionException e) {
                throw new SEDMLImportException("invalid SBML target '" + sbmlTarget + "' for VCML target '" + vcmlTarget + "'", e);
            }
            if (nodes.getLength() > 0) return sbmlTarget;
            throw new SEDMLImportException("VCML target '" + vcmlTarget + "' converted to '" + sbmlTarget
                    + "', which is not in the SBML exported for application '" + this.application.getName() + "'");
        }

        /** Every entity {@link SEDMLExporter} writes a change target for. */
        private static List<SymbolTableEntry> changeableEntries(SimulationContext application) {
            List<SymbolTableEntry> entries = new ArrayList<>();
            cbit.vcell.model.Model model = application.getModel();
            Collections.addAll(entries, model.getModelParameters());
            for (SpeciesContextSpec spec : application.getReactionContext().getSpeciesContextSpecs()) {
                ConvertedApplication.addPresent(entries, spec.getParameterFromRole(SpeciesContextSpec.ROLE_InitialConcentration),
                        spec.getParameterFromRole(SpeciesContextSpec.ROLE_InitialCount),
                        spec.getParameterFromRole(SpeciesContextSpec.ROLE_DiffusionRate));
            }
            for (StructureMapping mapping : application.getGeometryContext().getStructureMappings()) {
                ConvertedApplication.addPresent(entries, mapping.getParameterFromRole(StructureMapping.ROLE_Size),
                        mapping.getParameterFromRole(StructureMapping.ROLE_AreaPerUnitArea),
                        mapping.getParameterFromRole(StructureMapping.ROLE_VolumePerUnitVolume));
            }
            for (ReactionStep reaction : model.getReactionSteps()) {
                Collections.addAll(entries, reaction.getKinetics().getKineticsParameters());
            }
            for (Structure structure : model.getStructures()) {
                if (!(structure instanceof Membrane membrane)) continue;
                entries.add(membrane.getMembraneVoltage());
            }
            return entries;
        }

        private static void addPresent(List<SymbolTableEntry> entries, SymbolTableEntry... candidates) {
            for (SymbolTableEntry candidate : candidates) {
                if (null == candidate) continue;
                entries.add(candidate);
            }
        }

        private static Document parse(String xml) throws SEDMLImportException {
            try {
                DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
                factory.setNamespaceAware(true);
                factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
                return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            } catch (Exception e) {
                throw new SEDMLImportException("could not read the SBML exported from VCML: " + e.getMessage(), e);
            }
        }

        private static XPath sbmlXPath(Document document) {
            XPath xpath = XPathFactory.newInstance().newXPath();
            xpath.setNamespaceContext(new SbmlNamespaceContext(document));
            return xpath;
        }
    }

    /** Resolves the {@code sbml:} prefix SED-ML targets use to the document's SBML namespace, and others as declared. */
    private record SbmlNamespaceContext(Document document) implements NamespaceContext {
        @Override
        public String getNamespaceURI(String prefix) {
            if ("sbml".equals(prefix)) return this.document.getDocumentElement().getNamespaceURI();
            String uri = this.document.getDocumentElement().lookupNamespaceURI(prefix);
            if (null == uri) return XMLConstants.NULL_NS_URI;
            return uri;
        }

        @Override
        public String getPrefix(String namespaceURI) {
            return null;
        }

        @Override
        public Iterator<String> getPrefixes(String namespaceURI) {
            return Collections.emptyIterator();
        }
    }
}
