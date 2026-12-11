package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;

import cbit.vcell.math.VariableType;
import cbit.vcell.solver.AnnotatedFunction;

/**
 * The checks of a query's own functions (docs/api-v2-field-values-mesh-design.md §2.6, §4.3; build step 7): every
 * {@code validation-failed} code with its field, the limits on count, size and depth (each also just under its limit,
 * so a check that refuses everything fails), the kinds inferred as the desktop infers them, and the order storage
 * binds them in. The HTTP behaviour and the equivalence with RPC are vcell-rest's {@code FieldValuesQueryResourceTest}.
 */
@Tag("Fast")
public class ClientFunctionsTest {

    /** A finite volume dataset: two compartments, a membrane, a region variable, a stored function, a post-processing one. */
    static final DatasetInfo INFO = new DatasetInfo("1", 0, "1", "v", true, ResultsFormat.FINITE_VOLUME,
            List.of(0.0, 1.0), List.of(
            variable("C_cyt", VariableKind.VOLUME, "cyt"),
            variable("C_ec", VariableKind.VOLUME, "ec"),
            variable("M_pm", VariableKind.MEMBRANE, "pm"),
            variable("R_cyt", VariableKind.VOLUME_REGION, "cyt"),
            new DatasetVariable("J_flux", "J_flux", VariableKind.MEMBRANE, "pm", true, false,
                    "(C_cyt_INSIDE - C_ec_OUTSIDE)", FunctionOrigin.PREDEFINED, null),
            variable("projectionZ", VariableKind.POST_PROCESSING, null)),
            new DatasetOutputs(false, false), 2, List.of(0.0, 0.0), List.of(1.0, 1.0), "um", List.of());

    static DatasetVariable variable(String name, VariableKind kind, String domain) {
        return new DatasetVariable(name, name, kind, domain, false, false, null, null, null);
    }

    static FieldValuesQuery query(String variable, FunctionDefinition... functions) {
        return new FieldValuesQuery(variable, 0, null, List.of(functions));
    }

    static FunctionDefinition f(String name, String expression) {
        return new FunctionDefinition(name, expression);
    }

    /** The one error of a query that {@link ClientFunctions#validateQuery} or {@link ClientFunctions#resolve} refuses. */
    static FieldError error(FieldValuesQuery q) {
        List<FieldError> errors = ClientFunctions.validateQuery(q);
        if (errors.isEmpty()) {
            errors = ClientFunctions.resolve(INFO, q).errors();
        }
        assertEquals(1, errors.size(), q + ": " + ClientFunctions.describe(errors));
        return errors.get(0);
    }

    static void assertError(FieldValuesQuery q, String field, String code) {
        FieldError e = error(q);
        assertEquals(field + ":" + code, e.field() + ":" + e.code(), e.message());
    }

    static ClientFunctions.Resolved valid(FieldValuesQuery q) {
        assertEquals(List.of(), ClientFunctions.validateQuery(q));
        ClientFunctions.Resolved r = ClientFunctions.resolve(INFO, q);
        assertEquals(List.of(), r.errors());
        return r;
    }

    // ------------------------------------------------------------------ what is accepted

    /** The negative control of every check below: the desktop's kinds of function all pass. */
    @Test
    public void theDesktopsFunctionsAreAccepted() {
        ClientFunctions.Resolved r = valid(query("total",
                f("total", "C_cyt + 2*t"),
                f("flux", "C_cyt_INSIDE - C_ec_OUTSIDE + J_flux"),
                f("perRegion", "R_cyt * 3"),
                f("onMembrane", "M_pm / vcRegionArea('pm')"),
                f("shape", "sin(x) * cos(y) + exp(-t) + (x > 0.5) * abs(z)"),
                f("spread", "vcRegionVolume('cyt') * C_cyt"),
                f("declared", "t"),
                new FunctionDefinition("onDomain", "C_cyt * 2", "cyt", VariableKind.VOLUME)));
        // kinds as the desktop's SimulationSymbolTable.getFunctionVariableType gives them without a domain
        assertEquals(VariableKind.VOLUME, kind(r, "total"));
        assertEquals(VariableKind.MEMBRANE, kind(r, "flux"));
        assertEquals(VariableKind.VOLUME_REGION, kind(r, "perRegion"));
        assertEquals(VariableKind.MEMBRANE, kind(r, "onMembrane"));
        assertEquals(VariableKind.VOLUME, kind(r, "declared"), "nothing tells: volume");
        assertEquals("cyt", r.info().variables().stream().filter(v -> v.name().equals("onDomain")).findFirst().orElseThrow().domain());
        assertTrue(r.defines("total"));
        assertTrue(!r.defines("C_cyt") && !r.defines("J_flux"), "the results' own are not the query's");
        // added after the results' own, as functions
        assertEquals(INFO.variables(), r.info().variables().subList(0, INFO.variables().size()));
        AnnotatedFunction[] out = r.outputFunctions();
        assertEquals(8, out.length);
        assertEquals(VariableType.MEMBRANE, Arrays.stream(out).filter(a -> a.getName().equals("flux")).findFirst()
                .orElseThrow().getFunctionType());
    }

    private static VariableKind kind(ClientFunctions.Resolved r, String name) {
        return r.info().variables().stream().filter(v -> v.name().equals(name)).findFirst().orElseThrow().kind();
    }

    /** Storage binds the functions one after the other, so each comes after those it uses, whatever the body's order. */
    @Test
    public void functionsAreOrderedAfterThoseTheyUse() {
        ClientFunctions.Resolved r = valid(query("c", f("c", "b * 2"), f("b", "a + 1"), f("a", "C_cyt")));
        assertEquals(List.of("a", "b", "c"), Arrays.stream(r.outputFunctions()).map(AnnotatedFunction::getName).toList());
        assertEquals(VariableKind.VOLUME, kind(r, "c"), "inferred through the functions it uses");
    }

    /** The operations counted with functions substituted: one node replaced by the function's whole tree per use. */
    @Test
    public void operationsCountSubstitutedFunctions() {
        ClientFunctions.Resolved r = valid(query("g", f("f", "C_cyt + 2*t"), f("g", "f * f")));
        assertEquals(5, r.operations("f"), "C_cyt + 2 * t");
        assertEquals(3 + 2 * 4, r.operations("g"), "f * f, each f replaced by its 5 nodes");
        // a stored function is substituted too: J_flux is C_cyt_INSIDE - C_ec_OUTSIDE
        assertEquals(1 + 2 + 2, valid(query("h", f("h", "J_flux + 1"))).operations("h"));
        assertEquals(0, r.operations("C_cyt"));
    }

    /**
     * Step 7's review: what storage evaluates is the requested function alone, every function it uses (the query's
     * and the results' own) substituted all the way down, so it names only stored variables: nothing is looked up by
     * name while it is evaluated. Its version is of that expansion, so a changed nested function changes it.
     */
    @Test
    public void theEvaluatedFunctionIsExpandedToStoredVariables() {
        ClientFunctions.Resolved r = valid(query("h", f("h", "k * 2"), f("k", "g + 0"), f("g", "C_cyt * 3 + J_flux")));
        AnnotatedFunction h = r.evaluated("h");
        assertEquals("h", h.getName());
        assertEquals(List.of("C_cyt", "C_cyt_INSIDE", "C_ec_OUTSIDE"),
                Arrays.stream(h.getExpression().getSymbols()).sorted().toList());
        // the nested functions as sent are still what the negative control evaluates
        assertEquals("(k * 2.0)", Arrays.stream(r.outputFunctions()).filter(a -> a.getName().equals("h")).findFirst()
                .orElseThrow().getExpression().infix());
        String version = r.version("h");
        assertEquals(version, valid(query("h", f("h", "k * 2"), f("k", "g + 0"), f("g", "C_cyt * 3 + J_flux"))).version("h"));
        assertNotEquals(version, valid(query("h", f("h", "k * 2"), f("k", "g + 0"), f("g", "C_cyt * 4 + J_flux"))).version("h"),
                "a nested function changed: h's text is the same, its values are not");
    }

    /** {@link #INFO} with a stored function that reads field data, as the desktop saves one ({@code vcField}). */
    static final String FIELD_CALL = "vcField('img', 'C', 0.0, 'Volume')";
    static final DatasetInfo WITH_FIELD_DATA = withStoredFunction(new DatasetVariable("fieldFn", "fieldFn",
            VariableKind.VOLUME, "cyt", true, false, "(" + FIELD_CALL + " * C_cyt)", FunctionOrigin.PREDEFINED, null));

    static DatasetInfo withStoredFunction(DatasetVariable function) {
        List<DatasetVariable> variables = new ArrayList<>(INFO.variables());
        variables.add(function);
        return new DatasetInfo(INFO.simulationId(), INFO.jobIndex(), INFO.dataSimulationId(), INFO.resultsVersion(),
                INFO.resultsFinal(), INFO.format(), INFO.times(), variables, INFO.outputs(), INFO.dimension(),
                INFO.origin(), INFO.extent(), INFO.lengthUnit(), INFO.meshes());
    }

    private static List<FieldError> errorsWithFieldData(FieldValuesQuery q) {
        List<FieldError> errors = ClientFunctions.validateQuery(q);
        return errors.isEmpty() ? ClientFunctions.resolve(WITH_FIELD_DATA, q).errors() : errors;
    }

    /**
     * Decision A (2026-12-03): field data a function stored with the results reads ({@code vcField}) may enter a query's
     * function through that stored function's expansion, directly or through another of the query's functions; the
     * expansion then calls {@code vcField}, which storage resolves as it does for the stored function (#7).
     */
    @Test
    public void storedFieldDataFunctionsMayBeUsed() {
        FieldValuesQuery q = query("k", f("h", "fieldFn * 2"), f("k", "h + C_cyt"), f("twice", "fieldFn + h"));
        assertEquals(List.of(), errorsWithFieldData(q));
        ClientFunctions.Resolved r = ClientFunctions.resolve(WITH_FIELD_DATA, q);
        for (String name : List.of("h", "k", "twice")) {
            String expanded = r.evaluated(name).getExpression().infix();
            assertTrue(expanded.contains("vcField('img', 'C', 0.0, 'Volume')"), name + " = " + expanded);
            assertTrue(!expanded.contains("fieldFn"), name + " is expanded to stored variables: " + expanded);
        }
        assertNotEquals(r.version("h"), r.version("twice"));
    }

    /**
     * Decision A: a field data function written in any function of the body is still refused, on that function, also
     * when it is used only through another of the body's functions, and also beside the stored function that reads
     * field data. Negative control: the same queries with the call replaced by the stored function are accepted.
     */
    @Test
    public void fieldDataFunctionsWrittenInTheBodyAreStillRefused() {
        Object[][] cases = {
                {query("g", f("g", FIELD_CALL + " * 2")), "functions[0].expression"},
                {query("h", f("h", "g * 2"), f("g", FIELD_CALL)), "functions[1].expression"},
                {query("k", f("k", "h + 1"), f("h", "g * 2"), f("g", "field(img, C, 0.0)")), "functions[2].expression"},
                {query("g", f("g", "fieldFn + " + FIELD_CALL)), "functions[0].expression"},
        };
        for (Object[] c : cases) {
            FieldValuesQuery q = (FieldValuesQuery) c[0];
            List<FieldError> errors = errorsWithFieldData(q);
            assertEquals(1, errors.size(), q + ": " + ClientFunctions.describe(errors));
            assertEquals(c[1] + ":" + ClientFunctions.EXPRESSION_REJECTED, errors.get(0).field() + ":" + errors.get(0).code());
            assertTrue(errors.get(0).message().contains("Field data functions"), errors.get(0).message());
            String control = q.functions().toString().replace(FIELD_CALL, "fieldFn").replace("field(img, C, 0.0)", "fieldFn");
            List<FunctionDefinition> replaced = q.functions().stream().map(d -> f(d.name(),
                    d.expression().replace(FIELD_CALL, "fieldFn").replace("field(img, C, 0.0)", "fieldFn"))).toList();
            assertEquals(List.of(), errorsWithFieldData(new FieldValuesQuery(q.variable(), 0, null, replaced)), control);
        }
    }

    /** {@code _INSIDE}/{@code _OUTSIDE} only of a stored volume variable (RPC cannot substitute them of a function). */
    @Test
    public void besideMembraneNamesAreOnlyOfStoredVolumeVariables() {
        assertError(query("g", f("g", "J_flux_INSIDE * 2")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        assertError(query("g", f("g", "M_pm_INSIDE * 2")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        assertError(query("g", f("k", "C_cyt"), f("g", "k_INSIDE * 2")), "functions[1].expression", ClientFunctions.EXPRESSION_REJECTED);
        valid(query("g", f("g", "C_cyt_INSIDE + R_cyt_OUTSIDE")));
    }

    @Test
    public void theVersionIsTheFunctions() {
        String a = valid(query("f", f("f", "C_cyt + 1"))).version("f");
        assertEquals(a, valid(query("f", f("f", "C_cyt + 1"))).version("f"));
        assertEquals(a, valid(query("f", f("f", "C_cyt+1"))).version("f"), "the parsed expression, not its spacing");
        assertNotEquals(a, valid(query("f", f("f", "C_cyt + 2"))).version("f"));
        assertNotEquals(a, valid(query("f", new FunctionDefinition("f", "C_cyt + 1", "cyt", null))).version("f"));
        assertNotEquals(a, valid(query("f", new FunctionDefinition("f", "C_cyt + 1", null, VariableKind.VOLUME_REGION))).version("f"));
    }

    // ------------------------------------------------------------------ refused before resolution

    @Test
    public void theQueryItselfIsChecked() {
        assertError(new FieldValuesQuery(null, 0, null, null), "variable", FieldError.REQUIRED);
        assertError(new FieldValuesQuery("", 0, null, null), "variable", FieldError.REQUIRED);
        assertError(new FieldValuesQuery("C_cyt", null, null, null), "timeIndex", FieldError.REQUIRED);
        assertError(new FieldValuesQuery("C_cyt", 0, "", null), "subdomain", FieldError.INVALID_VALUE);
        assertEquals(List.of(), ClientFunctions.validateQuery(new FieldValuesQuery("C_cyt", 0, "cyt", null)));
        assertEquals("variable", ClientFunctions.validateQuery(null).get(0).field());
    }

    @Test
    public void eachFunctionIsChecked() {
        Object[][] cases = {
                {new FunctionDefinition(null, "1"), "functions[0].name", FieldError.REQUIRED},
                {new FunctionDefinition("", "1"), "functions[0].name", FieldError.REQUIRED},
                {f("2fast", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("a-b", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("t", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("sin", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("vcRegionVolume", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("C_cyt_INSIDE", "1"), "functions[0].name", FieldError.INVALID_VALUE},
                {f("g", null), "functions[0].expression", FieldError.REQUIRED},
                {f("g", "  "), "functions[0].expression", FieldError.REQUIRED},
                {f("g", "C_cyt +"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {f("g", "C_cyt $ 2"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {f("g", "java.lang.Runtime.getRuntime()"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {f("g", "vcField('secret', 'v', 0.0, 'Volume')"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {f("g", "field(secret, v, 0.0)"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {f("g", "exec('rm -rf /')"), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED},
                {new FunctionDefinition("g", "1", "", null), "functions[0].domain", FieldError.INVALID_VALUE},
                {new FunctionDefinition("g", "1", null, VariableKind.POST_PROCESSING), "functions[0].kind", FieldError.INVALID_VALUE},
                {new FunctionDefinition("g", "1", null, VariableKind.NONSPATIAL), "functions[0].kind", FieldError.INVALID_VALUE},
        };
        for (Object[] c : cases) {
            assertError(query("g", (FunctionDefinition) c[0]), (String) c[1], (String) c[2]);
        }
        assertError(new FieldValuesQuery("g", 0, null, Arrays.asList(f("g", "1"), null)), "functions[1]", FieldError.REQUIRED);
        assertError(query("g", f("g", "1"), f("g", "2")), "functions[1].name", FieldError.DUPLICATE);
    }

    /** §4.3: at most 50 functions; 50 is accepted. */
    @Test
    public void atMostFiftyFunctions() {
        List<FunctionDefinition> fifty = new ArrayList<>();
        for (int i = 0; i < ClientFunctions.MAX_FUNCTIONS; i++) {
            fifty.add(f("f" + i, "C_cyt + " + i));
        }
        valid(new FieldValuesQuery("f0", 0, null, fifty));
        List<FunctionDefinition> more = new ArrayList<>(fifty);
        more.add(f("f50", "1"));
        assertError(new FieldValuesQuery("f0", 0, null, more), "functions", ClientFunctions.TOO_MANY);
    }

    /** A parser that recurses too deep is refused as not parsing, never a StackOverflowError (a 500). */
    @Test
    public void deepNestingIsRefusedNotOverflowed() {
        String deep = "(".repeat(20_000) + "C_cyt" + ")".repeat(20_000);
        assertError(query("g", f("g", deep)), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        String powers = "C_cyt" + "^C_cyt".repeat(20_000);
        assertError(query("g", f("g", powers)), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        // parsed, but deeper than evaluation may recurse
        String nested = "(".repeat(300) + "C_cyt" + " + 1)".repeat(300);
        assertError(query("g", f("g", nested)), "functions[0].expression", ClientFunctions.TOO_MANY);
        // just under the limit is accepted
        String fine = "(".repeat(100) + "C_cyt" + " + 1)".repeat(100);
        valid(query("g", f("g", fine)));
    }

    /** One expression's own size: over {@value ClientFunctions#MAX_NODES} operations is refused before resolution. */
    @Test
    public void aLargeExpressionIsRefused() {
        String big = "C_cyt" + " + C_cyt".repeat(ClientFunctions.MAX_NODES);
        assertError(query("g", f("g", big)), "functions[0].expression", ClientFunctions.TOO_MANY);
        valid(query("g", f("g", "C_cyt" + " + C_cyt".repeat(ClientFunctions.MAX_NODES / 2 - 1))));
    }

    // ------------------------------------------------------------------ refused against the dataset

    @Test
    public void namesAndSymbolsAreTheDatasets() {
        assertError(query("C_cyt", f("C_cyt", "1")), "functions[0].name", FieldError.DUPLICATE);
        assertError(query("J_flux", f("J_flux", "1")), "functions[0].name", FieldError.DUPLICATE);
        assertError(query("g", f("g", "no_such + 1")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        assertError(query("g", f("g", "no_such_INSIDE + 1")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        assertError(query("g", f("g", "projectionZ * 2")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
        // a path or a class name is a name like any other: not one the results have
        assertError(query("g", f("g", "etc_passwd + 1")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
    }

    @Test
    public void cyclesAreRefused() {
        assertError(query("a", f("a", "b + 1"), f("b", "c + 1"), f("c", "a + 1")), "functions[0].expression",
                ClientFunctions.EXPRESSION_REJECTED);
        assertError(query("a", f("a", "a + 1")), "functions[0].expression", ClientFunctions.EXPRESSION_REJECTED);
    }

    /**
     * Substitution doubles a function that uses the one before it twice: 40 such functions would be 2^40 operations,
     * counted without being built (fast) and refused; 10 of them (about 5,000) are accepted.
     */
    @Test
    public void substitutionCannotExplode() {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            FieldError e = error(doubling(40));
            assertEquals(ClientFunctions.TOO_MANY, e.code(), e.message());
            assertTrue(e.field().startsWith("functions["), e.field());
        });
        ClientFunctions.Resolved ten = valid(doubling(10));
        assertTrue(ten.operations("f10") > 2_000 && ten.operations("f10") <= ClientFunctions.MAX_NODES,
                "f10: " + ten.operations("f10"));
    }

    private static FieldValuesQuery doubling(int n) {
        List<FunctionDefinition> fs = new ArrayList<>();
        fs.add(f("f0", "C_cyt + C_cyt"));
        for (int i = 1; i <= n; i++) {
            fs.add(f("f" + i, "f" + (i - 1) + " + f" + (i - 1)));
        }
        return new FieldValuesQuery("f" + n, 0, null, fs);
    }

    /** Substitution also deepens: 50 functions each nesting the one before are deeper than evaluation may go. */
    @Test
    public void substitutionCannotNestTooDeep() {
        List<FunctionDefinition> fs = new ArrayList<>();
        fs.add(f("d0", "C_cyt"));
        for (int i = 1; i <= 50; i++) {
            fs.add(f("d" + i, "((d" + (i - 1) + " + 1) * 2) ^ 1"));
        }
        assertEquals(ClientFunctions.TOO_MANY, error(new FieldValuesQuery("d50", 0, null, fs)).code());
        valid(new FieldValuesQuery("d20", 0, null, fs.subList(0, 21)));
    }
}
