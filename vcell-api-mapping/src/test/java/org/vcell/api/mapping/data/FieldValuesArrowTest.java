package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.arrow.ShortArrowStreamException;

import cbit.vcell.math.VariableType;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;

/**
 * The field values' Arrow form read back, and the {@code field-values} query's validation
 * (docs/api-v2-field-values-mesh-design.md §2.3, §2.5, §2.6; build step 6): {@link FieldValuesMapper#fromArrow} gives
 * the JSON form's record for every value a field can hold (NaN, ±Infinity, missing, none) across record batches, and
 * on the finite volume fixtures the desktop's mapping of it ({@code toSimDataBlock}) is the block RPC
 * {@code getSimDataBlock} answers, bit for bit, for every stored variable. Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class FieldValuesArrowTest {

    @TempDir
    Path root;

    static byte[] bytes(ArrowStream stream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    static FieldValues viaArrow(String variable, VariableKind kind, String domain, String subdomain, double[] values,
                                BitSet missing, int batch) throws Exception {
        return FieldValuesMapper.fromArrow(new ByteArrayInputStream(bytes(FieldValuesMapper.toArrow(variable, kind, domain,
                3, 0.25, "0", subdomain, "v1", values, missing, batch))));
    }

    // ------------------------------------------------------------------ the record read back

    @Test
    public void everyKindOfValueReadsBackAsTheJsonFormsRecord() throws Exception {
        double[] values = {1.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, 0.0, -0.0, 7.25,
                Double.MIN_VALUE, Double.MAX_VALUE};
        BitSet missing = new BitSet();
        missing.set(4);
        missing.set(6);
        for (int batch : new int[]{1, 2, 4, ArrowStream.DEFAULT_BATCH_VALUES}) {
            FieldValues arrow = viaArrow("C_cyt", VariableKind.VOLUME, "cyt", "cyt", values, missing, batch);
            FieldValues json = FieldValuesMapper.toDto("C_cyt", VariableKind.VOLUME, "cyt", 3, 0.25, "0", "cyt", "v1",
                    values, missing);
            assertEquals(json, arrow, "batch " + batch);
            assertNull(arrow.values().get(4), "missing is null");
            assertTrue(Double.isNaN(arrow.values().get(1)), "NaN is a number, not missing");
            assertEquals(Double.doubleToRawLongBits(-0.0), Double.doubleToRawLongBits(arrow.values().get(5)));
        }
        // the optional metadata: no domain, no subdomain
        FieldValues whole = viaArrow("J", VariableKind.MEMBRANE, null, null, new double[]{1, 2}, null, 1 << 20);
        assertNull(whole.domain());
        assertNull(whole.subdomain());
        assertEquals(VariableKind.MEMBRANE, whole.kind());
        assertEquals(3, whole.timeIndex());
        assertEquals(0.25, whole.time());
        assertEquals("v1", whole.valuesVersion());
        // no values
        assertEquals(List.of(), viaArrow("C", VariableKind.VOLUME, null, null, new double[0], null, 8).values());
    }

    /** The reader checks the declared row count: a stream cut at a batch boundary is not a shorter field. */
    @Test
    public void aShortStreamIsRefused() throws Exception {
        double[] values = new double[64];
        Arrays.fill(values, 2.0);
        byte[] whole = bytes(FieldValuesMapper.toArrow("C", VariableKind.VOLUME, null, 0, 0, "0", null, "v", values, null, 16));
        // the stream without its last two batches and end marker: find the cut by trying shorter prefixes
        boolean refused = false;
        for (int cut = whole.length - 8; cut > whole.length / 2 && !refused; cut -= 8) {
            byte[] prefix = Arrays.copyOf(whole, cut);
            try {
                FieldValues f = FieldValuesMapper.fromArrow(new ByteArrayInputStream(prefix));
                assertEquals(64, f.values().size(), "a prefix that reads must be the whole field");
            } catch (ShortArrowStreamException e) {
                refused = true;
            } catch (IOException e) {
                // cut inside a message: malformed, also refused
            }
        }
        assertTrue(refused, "some cut at a batch boundary reads as short and is refused");
    }

    @Test
    public void aStreamThatIsNotAFieldIsRefused() throws Exception {
        // an element table has no value column
        byte[] table = bytes(MeshMapper.volumeElementsToArrow(new int[]{0, 1, 1}, "0", "m", 8));
        assertThrows(IOException.class, () -> FieldValuesMapper.fromArrow(new ByteArrayInputStream(table)));
        // a float64 value column without a field's metadata
        byte[] bare = bytes(ArrowStream.float64Column(FieldValuesMapper.VALUE_COLUMN, new double[]{1}, null,
                new java.util.HashMap<>(), 8));
        IOException e = assertThrows(IOException.class, () -> FieldValuesMapper.fromArrow(new ByteArrayInputStream(bare)));
        assertTrue(e.getMessage().contains(FieldValuesMapper.META_VARIABLE), e.getMessage());
    }

    // ------------------------------------------------------------------ the desktop's block (§2.5, §7.3 D15)

    static Stream<DataFixtures.Fixture> finiteVolume() {
        return DataFixtures.finiteVolume();
    }

    /**
     * Every stored variable at its first and last time, as v2 sends it (FM-5's missing outside the domain) through Arrow
     * and mapped back by the desktop with {@link FieldValuesMapper#fillFor}, is RPC's block bit for bit.
     */
    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void theDesktopsBlockFromArrowIsRpcsBlock(DataFixtures.Fixture fixture) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root);
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        CartesianMesh mesh = DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        int compared = 0;
        int masked = 0;
        for (DataIdentifier d : s.rpc().getDataIdentifiers(none, DataFixtures.OWNER, s.id())) {
            VariableType type = d.getVariableType();
            VariableKind kind = DatasetVariableMapper.kindOf(type);
            if (d.isFunction() || !FieldValuesMapper.FIELD_KINDS.contains(kind)) {
                continue;
            }
            String domain = d.getDomain() == null ? null : d.getDomain().getName();
            for (int ti : List.of(0, times.length - 1)) {
                SimDataBlock rpc = DataFixtures.overRpc(s.rpc().getSimDataBlock(none, DataFixtures.OWNER, s.id(), d.getName(), times[ti]));
                BitSet outside = FieldValuesMapper.outsideDomain(mesh, kind, domain);
                FieldValues v2 = FieldValuesMapper.fromArrow(new ByteArrayInputStream(bytes(FieldValuesMapper.toArrow(
                        d.getName(), kind, domain, ti, times[ti], "0", null, "v", rpc.getData(), outside, 1 << 20))));
                SimDataBlock desktop = FieldValuesMapper.toSimDataBlock(v2, DataFixtures.OWNER, s.id().getID(), 1L,
                        FieldValuesMapper.fillFor(org.vcell.api.dto.data.ResultsFormat.FINITE_VOLUME));
                assertNull(bitDifference(rpc.getData(), desktop.getData()), fixture + " " + d.getName() + " at " + ti);
                assertEquals(rpc.getVariableType(), desktop.getVariableType());
                compared++;
                masked += outside.cardinality();
            }
        }
        assertTrue(compared > 0, fixture + ": compared some variables");
        if (fixture.simKey().equals("1771409053")) {
            assertTrue(masked > 0, "the 2D fixture masks values outside their domain (not vacuous)");
        }
    }

    /** Null when the arrays are bit-identical, else the first difference. */
    static String bitDifference(double[] expected, double[] actual) {
        if (expected.length != actual.length) {
            return "length " + actual.length + " vs " + expected.length;
        }
        for (int i = 0; i < expected.length; i++) {
            if (Double.doubleToRawLongBits(expected[i]) != Double.doubleToRawLongBits(actual[i])) {
                return "element " + i + ": " + actual[i] + " vs " + expected[i];
            }
        }
        return null;
    }

    /**
     * Negative controls of the comparison (§7.3): values with their bytes reversed (a big-endian writer), values
     * ordered y-fastest, and missing values sent as NaN instead of null (no validity bitmap) all fail it.
     */
    @Test
    public void theComparisonFailsOnBrokenWriters() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.FV_2D_101, root);
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        CartesianMesh mesh = DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
        DataIdentifier state = Arrays.stream(s.rpc().getDataIdentifiers(none, DataFixtures.OWNER, s.id()))
                .filter(d -> !d.isFunction() && d.getVariableType().equals(VariableType.VOLUME) && d.getDomain() != null)
                .findFirst().orElseThrow();
        double[] rpc = s.rpc().getSimDataBlock(none, DataFixtures.OWNER, s.id(), state.getName(), times[times.length - 1]).getData();
        // big-endian
        double[] swapped = new double[rpc.length];
        for (int i = 0; i < rpc.length; i++) {
            swapped[i] = Double.longBitsToDouble(Long.reverseBytes(Double.doubleToRawLongBits(rpc[i])));
        }
        assertNotEquals(null, bitDifference(rpc, swapped), "big-endian");
        // y-fastest
        int nx = mesh.getSizeX();
        int ny = mesh.getSizeY();
        double[] transposed = new double[rpc.length];
        for (int y = 0; y < ny; y++) {
            for (int x = 0; x < nx; x++) {
                transposed[y + ny * x] = rpc[x + nx * y];
            }
        }
        assertNotEquals(null, bitDifference(rpc, transposed), "y-fastest");
        // no validity bitmap: missing travels as NaN, and the desktop's fill never applies
        BitSet outside = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, state.getDomain().getName());
        assertFalse(outside.isEmpty());
        double[] nanForMissing = rpc.clone();
        for (int i = outside.nextSetBit(0); i >= 0; i = outside.nextSetBit(i + 1)) {
            nanForMissing[i] = Double.NaN;
        }
        FieldValues noBitmap = FieldValuesMapper.fromArrow(new ByteArrayInputStream(bytes(FieldValuesMapper.toArrow(
                state.getName(), VariableKind.VOLUME, null, 0, 0, "0", null, "v", nanForMissing, null, 1 << 20))));
        SimDataBlock desktop = FieldValuesMapper.toSimDataBlock(noBitmap, DataFixtures.OWNER, s.id().getID(), 1L, 0.0);
        assertNotEquals(null, bitDifference(rpc, desktop.getData()), "no validity bitmap");
    }

    // ------------------------------------------------------------------ the query's validation (§2.6)

    @Test
    public void theQueryParametersAreValidatedBeforeAnythingIsRead() {
        assertEquals(List.of(), FieldValuesMapper.validateQuery("C_cyt", "0", null));
        assertEquals(List.of(), FieldValuesMapper.validateQuery("C_cyt", "12", "cyt"));
        // a negative index is a whole number: out of range against the dataset, not malformed
        assertEquals(List.of(), FieldValuesMapper.validateQuery("C_cyt", "-1", null));
        assertCodes(FieldValuesMapper.validateQuery((String) null, null, null),
                FieldValuesMapper.VARIABLE_PARAM + ":" + FieldError.REQUIRED, FieldValuesMapper.TIME_INDEX_PARAM + ":" + FieldError.REQUIRED);
        assertCodes(FieldValuesMapper.validateQuery("", "", null),
                FieldValuesMapper.VARIABLE_PARAM + ":" + FieldError.REQUIRED, FieldValuesMapper.TIME_INDEX_PARAM + ":" + FieldError.REQUIRED);
        for (String bad : List.of("abc", "1.5", "0x1", "1e3", " 1", "99999999999", "+1")) {
            assertCodes(FieldValuesMapper.validateQuery("C", bad, null), FieldValuesMapper.TIME_INDEX_PARAM + ":" + FieldError.INVALID_VALUE);
        }
        assertCodes(FieldValuesMapper.validateQuery("C", "0", ""), FieldValuesMapper.SUBDOMAIN_PARAM + ":" + FieldError.INVALID_VALUE);
        // every occurrence of each parameter, as the request sent them: a repeated one is refused, whatever its values
        assertEquals(List.of(), FieldValuesMapper.validateQuery(List.of("C"), List.of("0"), List.of()));
        assertCodes(FieldValuesMapper.validateQuery(List.of("C", "C"), List.of("0", "1"), List.of("a", "b")),
                FieldValuesMapper.VARIABLE_PARAM + ":" + FieldError.INVALID_VALUE,
                FieldValuesMapper.TIME_INDEX_PARAM + ":" + FieldError.INVALID_VALUE,
                FieldValuesMapper.SUBDOMAIN_PARAM + ":" + FieldError.INVALID_VALUE);
        assertCodes(FieldValuesMapper.validateQuery(List.of(), List.of("x"), List.of()),
                FieldValuesMapper.VARIABLE_PARAM + ":" + FieldError.REQUIRED, FieldValuesMapper.TIME_INDEX_PARAM + ":" + FieldError.INVALID_VALUE);
        assertEquals(Integer.valueOf(7), FieldValuesMapper.timeIndexOf("7"));
        assertEquals(Integer.valueOf(-1), FieldValuesMapper.timeIndexOf("-1"));
        assertNull(FieldValuesMapper.timeIndexOf("2147483648"));
    }

    private static void assertCodes(List<FieldError> errors, String... fieldCodes) {
        List<String> actual = new ArrayList<>();
        for (FieldError e : errors) {
            actual.add(e.field() + ":" + e.code());
        }
        assertEquals(List.of(fieldCodes), actual);
    }
}
