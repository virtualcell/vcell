package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetOutputs;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FunctionOrigin;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.util.document.ExternalDataIdentifier;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.User;

import cbit.vcell.math.Variable.Domain;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solver.AnnotatedFunction.FunctionCategory;

/**
 * DB-free round trips of {@link DatasetInfoMapper} and {@link DatasetVariableMapper} (style §2.1 rule 4;
 * docs/api-v2-dataset-metadata-design.md §6.1): RPC answers to the wire and back, the wire to RPC answers and back,
 * every variable kind and function origin, a hidden name, and values an old client does not know.
 */
@Tag("Fast")
public class DatasetInfoMapperTest {

    /** Every domain variable type, with the kind it maps to. */
    private static final Object[][] TYPES = {
            {VariableType.VOLUME, VariableKind.VOLUME},
            {VariableType.MEMBRANE, VariableKind.MEMBRANE},
            {VariableType.CONTOUR, VariableKind.CONTOUR},
            {VariableType.VOLUME_REGION, VariableKind.VOLUME_REGION},
            {VariableType.MEMBRANE_REGION, VariableKind.MEMBRANE_REGION},
            {VariableType.CONTOUR_REGION, VariableKind.CONTOUR_REGION},
            {VariableType.NONSPATIAL, VariableKind.NONSPATIAL},
            {VariableType.POINT_VARIABLE, VariableKind.POINT},
            {VariableType.POSTPROCESSING, VariableKind.POSTPROCESSING},
            {VariableType.UNKNOWN, VariableKind.UNDETERMINED},
    };

    private static final double[] TIMES = {0.0, 0.1, 0.2, 0.30000000000000004, 1.0e-12, 12345.678901234567};

    /** RPC's D1 answer for a spatial dataset: variables, a region variable, a hidden name, and functions. */
    private static DataIdentifier[] identifiers() {
        return new DataIdentifier[]{
                new DataIdentifier("Ca_cyt", VariableType.VOLUME, new Domain("cyt"), false, "Ca_cyt"),
                new DataIdentifier("IP3R_pm", VariableType.MEMBRANE, new Domain("pm"), false, "IP3R_pm"),
                new DataIdentifier("vcRegionVolume", VariableType.VOLUME_REGION, null, false, "vcRegionVolume"),
                new DataIdentifier("zzz_IF_phi", VariableType.VOLUME, new Domain("cyt"), false, "zzz_IF_phi"),
                new DataIdentifier("J_flux0", VariableType.MEMBRANE, new Domain("pm"), true, "J flux0"),
                new DataIdentifier("Ca_total", VariableType.VOLUME, null, true, "Ca_total"),
                new DataIdentifier("fieldFn", VariableType.VOLUME, new Domain("cyt"), true, "fieldFn"),
                new DataIdentifier("pp_image", VariableType.POSTPROCESSING, null, true, "pp_image"),
        };
    }

    /** RPC's D3 answer for the same dataset, every function category. */
    private static AnnotatedFunction[] functions() throws Exception {
        return new AnnotatedFunction[]{
                new AnnotatedFunction("J_flux0", new Expression("(2.0 * Ca_cyt) - IP3R_pm"), new Domain("pm"), "J flux0",
                        null, VariableType.MEMBRANE, FunctionCategory.PREDEFINED),
                new AnnotatedFunction("Ca_total", new Expression("Ca_cyt * vcRegionVolume"), null, "Ca_total",
                        null, VariableType.VOLUME, FunctionCategory.OUTPUTFUNCTION),
                new AnnotatedFunction("fieldFn", new Expression("Ca_cyt + 1.0"), new Domain("cyt"), "fieldFn",
                        "could not bind 'x'", VariableType.VOLUME, FunctionCategory.OLDUSERDEFINED),
                new AnnotatedFunction("pp_image", new Expression("0.0"), null, "pp_image",
                        null, VariableType.POSTPROCESSING, FunctionCategory.POSTPROCESSFUNCTION),
        };
    }

    private static DatasetInfo info() throws Exception {
        return DatasetInfoMapper.toDto("301234567", 2, "301234500", "v1", true, ResultsFormat.FINITE_VOLUME, TIMES,
                identifiers(), functions(), true, false);
    }

    // ------------------------------------------------------------------ domain -> wire -> domain

    @Test
    public void rpcAnswersSurviveTheWire() throws Exception {
        DatasetInfo info = info();
        assertEquals("301234567", info.simulationId());
        assertEquals(2, info.jobIndex());
        assertEquals("301234500", info.dataSimulationId());
        assertEquals("v1", info.resultsVersion());
        assertTrue(info.resultsFinal());
        assertEquals(ResultsFormat.FINITE_VOLUME, info.format());
        assertEquals(new DatasetOutputs(true, false), info.outputs());

        // D2 / D24: bit for bit
        assertArrayEquals(TIMES, DatasetInfoMapper.toTimes(info));
        // D1: the same identifiers in the same order
        assertIdentifiersEqual(identifiers(), DatasetInfoMapper.toDataIdentifiers(info));
        // D3: the same functions in the same order
        assertFunctionsEqual(functions(), DatasetInfoMapper.toFunctions(info));
        // D14
        assertTrue(DatasetInfoMapper.particleDataExists(info));
    }

    /**
     * Field-values step 7's review: {@code X_INSIDE}/{@code X_OUTSIDE} entries a binding added to the dataset's shared
     * identifier list are not variables of the results and are not listed; a name with the suffix whose base the
     * results do not have is an ordinary variable (the negative control: the filter is not by suffix alone).
     */
    @Test
    public void besideMembraneNamesOfListedVariablesAreNotVariables() {
        DataIdentifier[] ids = {
                new DataIdentifier("C_cyt", VariableType.VOLUME, new Domain("cyt"), false, "C_cyt"),
                new DataIdentifier("C_cyt_INSIDE", VariableType.VOLUME, new Domain("cyt"), false, "C_cyt_INSIDE"),
                new DataIdentifier("C_cyt_OUTSIDE", VariableType.VOLUME, new Domain("cyt"), false, "C_cyt_OUTSIDE"),
                new DataIdentifier("Lone_INSIDE", VariableType.VOLUME, new Domain("cyt"), false, "Lone_INSIDE")};
        List<String> names = DatasetInfoMapper.variablesToDto(ids, null).stream().map(DatasetVariable::name).toList();
        assertEquals(List.of("C_cyt", "Lone_INSIDE"), names);
    }

    @Test
    public void everyVariableTypeRoundTrips() {
        for (Object[] row : TYPES) {
            VariableType type = (VariableType) row[0];
            VariableKind kind = (VariableKind) row[1];
            assertEquals(kind, DatasetVariableMapper.kindOf(type), type.getTypeName());
            assertEquals(type, DatasetVariableMapper.toVariableType(kind), kind.value());
        }
        // every kind the server sends is covered
        for (VariableKind kind : VariableKind.values()) {
            if (kind != VariableKind.UNKNOWN) {
                assertEquals(kind, DatasetVariableMapper.kindOf(DatasetVariableMapper.toVariableType(kind)), kind.value());
            }
        }
    }

    @Test
    public void particleTypesAreTheirVolumeAndMembraneKinds() {
        assertEquals(VariableKind.VOLUME, DatasetVariableMapper.kindOf(VariableType.getVariableTypeFromInteger(8)));
        assertEquals(VariableKind.MEMBRANE, DatasetVariableMapper.kindOf(VariableType.getVariableTypeFromInteger(9)));
    }

    @Test
    public void everyFunctionCategoryRoundTrips() {
        for (FunctionCategory c : FunctionCategory.values()) {
            assertEquals(c, DatasetVariableMapper.toCategory(DatasetVariableMapper.originOf(c)), c.name());
        }
        for (FunctionOrigin o : FunctionOrigin.values()) {
            if (o != FunctionOrigin.UNKNOWN) {
                assertEquals(o, DatasetVariableMapper.originOf(DatasetVariableMapper.toCategory(o)), o.value());
            }
        }
    }

    @Test
    public void variablesCarryWhatTheWireNeeds() throws Exception {
        List<DatasetVariable> v = info().variables();
        assertEquals(8, v.size());
        DatasetVariable ca = v.get(0);
        assertEquals(new DatasetVariable("Ca_cyt", "Ca_cyt", VariableKind.VOLUME, "cyt", false, false, null, null, null), ca);
        assertNull(v.get(2).domain(), "a region variable without a domain has none on the wire");
        assertTrue(v.get(3).hidden(), "zzz_IF_ names are hidden");
        assertFalse(v.get(4).hidden());
        DatasetVariable flux = v.get(4);
        assertEquals("J flux0", flux.displayName());
        assertEquals(FunctionOrigin.PREDEFINED, flux.functionOrigin());
        assertEquals(functions()[0].getExpression().infix(), flux.expression());
        assertNull(flux.error());
        assertEquals("could not bind 'x'", v.get(6).error());
        assertEquals(FunctionOrigin.LEGACY_USER_DEFINED, v.get(6).functionOrigin());
        assertEquals(FunctionOrigin.OUTPUT_FUNCTION, v.get(5).functionOrigin());
        assertEquals(FunctionOrigin.POST_PROCESSING, v.get(7).functionOrigin());
    }

    @Test
    public void aNullDisplayNameIsTheName() {
        DataIdentifier di = new DataIdentifier("A", VariableType.NONSPATIAL, null, false, null);
        assertEquals("A", DatasetVariableMapper.toDto(di, null).displayName());
    }

    // ------------------------------------------------------------------ wire -> domain -> wire

    @Test
    public void theWireSurvivesTheRpcAnswers() throws Exception {
        List<DatasetVariable> variables = new ArrayList<>();
        int i = 0;
        for (Object[] row : TYPES) {
            VariableKind kind = (VariableKind) row[1];
            String domain = kind == VariableKind.NONSPATIAL || kind == VariableKind.POSTPROCESSING ? null : "d" + i;
            variables.add(new DatasetVariable("v" + i, "V " + i, kind, domain, false, false, null, null, null));
            i++;
        }
        for (FunctionOrigin o : FunctionOrigin.values()) {
            if (o != FunctionOrigin.UNKNOWN) {
                variables.add(new DatasetVariable("f" + i, "f" + i, VariableKind.MEMBRANE, "pm", true, false,
                        "(v0 + v1)", o, o == FunctionOrigin.OUTPUT_FUNCTION ? "an error" : null));
                i++;
            }
        }
        variables.add(new DatasetVariable("zzz_IF_x", "zzz_IF_x", VariableKind.VOLUME, "cyt", false, true, null, null, null));
        DatasetInfo wire = new DatasetInfo("11", 0, "11", "v7", false, ResultsFormat.CHOMBO, List.of(0.0, 0.5, 1.0),
                List.copyOf(variables), new DatasetOutputs(false, true), null, null, null, null, null);

        DatasetInfo back = DatasetInfoMapper.toDto(wire.simulationId(), wire.jobIndex(), wire.dataSimulationId(),
                wire.resultsVersion(), wire.resultsFinal(), wire.format(), DatasetInfoMapper.toTimes(wire),
                DatasetInfoMapper.toDataIdentifiers(wire), DatasetInfoMapper.toFunctions(wire),
                DatasetInfoMapper.particleDataExists(wire), wire.outputs().nfsimMolecularConfigurations());
        assertEquals(wire, back);
    }

    // ------------------------------------------------------------------ old clients

    @Test
    public void valuesAnOldClientDoesNotKnowMapToWhatItHandles() throws Exception {
        DatasetVariable future = new DatasetVariable("f", "f", VariableKind.UNKNOWN, null, true, false, "1.0",
                FunctionOrigin.UNKNOWN, null);
        assertEquals(VariableType.UNKNOWN, DatasetVariableMapper.toDataIdentifier(future).getVariableType());
        AnnotatedFunction f = DatasetVariableMapper.toFunction(future);
        assertEquals(VariableType.UNKNOWN, f.getFunctionType());
        assertEquals(FunctionCategory.PREDEFINED, f.getFunctionCatogery());
        // a function without an origin (none sent) is read as predefined too
        assertEquals(FunctionCategory.PREDEFINED, DatasetVariableMapper.toCategory(null));
        // the format is not part of any RPC answer, so an unknown format does not stop the desktop
        DatasetInfo info = new DatasetInfo("1", 0, "1", "v", true, ResultsFormat.UNKNOWN, List.of(0.0),
                List.of(future), new DatasetOutputs(false, false), null, null, null, null, null);
        assertEquals(1, DatasetInfoMapper.toDataIdentifiers(info).length);
    }

    // ------------------------------------------------------------------ server-side checks

    @Test
    public void nonFiniteTimesAreRefused() {
        for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.toDto("1", 0, "1", "v", true,
                    ResultsFormat.NONSPATIAL, new double[]{0.0, bad}, new DataIdentifier[0], new AnnotatedFunction[0],
                    false, false));
        }
    }

    @Test
    public void noSavedTimesIsAnEmptyList() {
        DatasetInfo info = DatasetInfoMapper.toDto("1", 0, "1", "v", false, ResultsFormat.NONSPATIAL, null, null, null,
                false, false);
        assertEquals(List.of(), info.times());
        assertEquals(List.of(), info.variables());
        assertEquals(0, DatasetInfoMapper.toTimes(info).length);
    }

    @Test
    public void aFunctionMissingFromTheStoredFunctionsIsRefused() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.toDto("1", 0, "1", "v", true,
                ResultsFormat.FINITE_VOLUME, TIMES, identifiers(), new AnnotatedFunction[]{functions()[0]}, false, false));
    }

    @Test
    public void theServerAlwaysNamesTheFormat() {
        assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.toDto("1", 0, "1", "v", true,
                ResultsFormat.UNKNOWN, TIMES, null, null, false, false));
    }

    @Test
    public void theFormatFollowsWhatTheResultsReport() {
        assertEquals(ResultsFormat.FINITE_VOLUME, DatasetInfoMapper.formatOf(false, false, false, false));
        assertEquals(ResultsFormat.NONSPATIAL, DatasetInfoMapper.formatOf(true, false, false, false));
        assertEquals(ResultsFormat.CHOMBO, DatasetInfoMapper.formatOf(false, true, false, false));
        assertEquals(ResultsFormat.MOVING_BOUNDARY, DatasetInfoMapper.formatOf(false, false, true, false));
        assertEquals(ResultsFormat.COMSOL, DatasetInfoMapper.formatOf(false, false, false, true));
    }

    @Test
    public void fieldDataIsFinalFiniteVolumeJobZeroWithoutFunctions() {
        ExternalDataIdentifier fd = new ExternalDataIdentifier(new KeyValue("8123"), new User("jdoe", new KeyValue("4567")), "cellImage");
        DataIdentifier[] ids = {new DataIdentifier("channel0", VariableType.VOLUME, new Domain("cell"), false, "channel0")};
        DatasetInfo info = DatasetInfoMapper.toFieldDataDto(fd, "fv1", new double[]{0.0}, ids);
        assertEquals(new DatasetInfo("8123", 0, "8123", "fv1", true, ResultsFormat.FINITE_VOLUME, List.of(0.0),
                List.of(new DatasetVariable("channel0", "channel0", VariableKind.VOLUME, "cell", false, false, null, null, null)),
                new DatasetOutputs(false, false), null, null, null, null, null), info);
        assertIdentifiersEqual(ids, DatasetInfoMapper.toDataIdentifiers(info));
        DataIdentifier[] withFunction = {new DataIdentifier("f", VariableType.VOLUME, null, true, "f")};
        assertThrows(IllegalArgumentException.class, () -> DatasetInfoMapper.toFieldDataDto(fd, "fv1", null, withFunction));
    }

    // ------------------------------------------------------------------ helpers

    /** {@link DataIdentifier#equals} ignores type, display name and the function flag; compare them all. */
    static void assertIdentifiersEqual(DataIdentifier[] expected, DataIdentifier[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            DataIdentifier e = expected[i];
            DataIdentifier a = actual[i];
            String at = "identifier " + i + " (" + e.getName() + ")";
            assertEquals(e.getName(), a.getName(), at);
            assertEquals(e.getDisplayName(), a.getDisplayName(), at);
            assertEquals(e.getVariableType(), a.getVariableType(), at);
            assertEquals(domainName(e.getDomain()), domainName(a.getDomain()), at);
            assertEquals(e.isFunction(), a.isFunction(), at);
        }
    }

    /** Name, infix expression, domain, display name, error, type and category. */
    static void assertFunctionsEqual(AnnotatedFunction[] expected, AnnotatedFunction[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            AnnotatedFunction e = expected[i];
            AnnotatedFunction a = actual[i];
            String at = "function " + i + " (" + e.getName() + ")";
            assertEquals(e.getName(), a.getName(), at);
            assertEquals(e.getExpression().infix(), a.getExpression().infix(), at);
            assertEquals(domainName(e.getDomain()), domainName(a.getDomain()), at);
            assertEquals(e.getDisplayName(), a.getDisplayName(), at);
            assertEquals(e.getErrorString(), a.getErrorString(), at);
            assertEquals(e.getFunctionType(), a.getFunctionType(), at);
            assertEquals(e.getFunctionCatogery(), a.getFunctionCatogery(), at);
        }
    }

    private static String domainName(Domain d) {
        return d == null ? null : d.getName();
    }
}
