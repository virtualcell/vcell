package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.vcell.api.dto.data.FieldValues;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.MeshSubdomain;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.mapping.events.WireJson;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.PDEDataInfo;
import cbit.vcell.simdata.SimDataBlock;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import cbit.vcell.solvers.CartesianMeshMovingBoundary;

/**
 * {@link FieldValuesMapper} on the repository's fixtures (docs/api-v2-field-values-mesh-design.md §7.2, §7.3): every
 * variable of every finite volume, Chombo and moving boundary fixture at its first, a middle and its last time, as
 * RPC {@code getSimDataBlock} answers it, mapped to the wire with FM-5's and FM-8's missing values, through JSON, and
 * back with the desktop's fill. Stored variables come back bit-identical to RPC everywhere, functions inside their
 * domain; Chombo's sentinel is null on the wire and NaN again on the desktop. Each rule has a negative control.
 */
@Tag("Fast")
public class FieldValuesMapperTest {

    private static final ObjectMapper JSON = WireJson.MAPPER;
    private static final OutputContext NONE = new OutputContext(new AnnotatedFunction[0]);
    private static final Set<VariableKind> FIELD_KINDS = Set.of(VariableKind.VOLUME, VariableKind.MEMBRANE,
            VariableKind.VOLUME_REGION, VariableKind.MEMBRANE_REGION);

    @TempDir
    Path root;

    /** The variables RPC failed on in the last {@link #pairs} call (moving boundary functions only). */
    private final Set<String> rpcFailures = new TreeSet<>();

    static Stream<DataFixtures.Fixture> finiteVolume() {
        return DataFixtures.finiteVolume();
    }

    /** One RPC answer and what the desktop maps back from v2's answer for the same request. */
    record Pair(DataIdentifier variable, int timeIndex, SimDataBlock rpc, FieldValues wire, SimDataBlock v2, BitSet missing) {
    }

    /** Every field variable at the first, a middle and the last time, both ways; RPC failures are skipped. */
    private List<Pair> pairs(DataFixtures.Fixture fixture, ResultsFormat format) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root);
        CartesianMesh mesh = DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        List<Pair> pairs = new ArrayList<>();
        rpcFailures.clear();
        for (DataIdentifier di : s.rpc().getDataIdentifiers(NONE, DataFixtures.OWNER, s.id())) {
            VariableKind kind = DatasetVariableMapper.kindOf(di.getVariableType());
            if (!FIELD_KINDS.contains(kind)) {
                continue;
            }
            if (format == ResultsFormat.CHOMBO && di.isFunction()) {
                continue;   // the sentinel is read from stored blocks; Chombo functions are the data store's (step 4)
            }
            String domain = di.getDomain() == null ? null : di.getDomain().getName();
            for (int ti : new TreeSet<>(List.of(0, times.length / 2, times.length - 1))) {
                SimDataBlock rpc;
                try {
                    rpc = DataFixtures.overRpc(s.rpc().getSimDataBlock(NONE, DataFixtures.OWNER, s.id(), di.getName(), times[ti]));
                } catch (Exception e) {
                    // only the moving boundary functions fail on RPC today (§1.4); anything else is a failure
                    if (format != ResultsFormat.MOVING_BOUNDARY || !di.isFunction()) {
                        throw new AssertionError("RPC failed on " + di.getName() + " at time index " + ti, e);
                    }
                    rpcFailures.add(di.getName());
                    continue;
                }
                BitSet missing = format == ResultsFormat.CHOMBO
                        ? FieldValuesMapper.chomboSentinel(rawChombo(fixture, di.getName(), times[ti]))
                        : FieldValuesMapper.outsideDomain(mesh, kind, domain);
                FieldValues wire = MeshMapperTest.viaJson(FieldValuesMapper.toDto(
                        format == ResultsFormat.CHOMBO ? rawBlock(fixture, di.getName(), times[ti]) : rpc,
                        kind, domain, ti, MeshMapper.MESH_ID, "v1", missing), FieldValues.class);
                SimDataBlock v2 = FieldValuesMapper.toSimDataBlock(wire, DataFixtures.OWNER, s.id().getID(),
                        rpc.getPDEDataInfo().getTimeStamp(), FieldValuesMapper.fillFor(format));
                pairs.add(new Pair(di, ti, rpc, wire, v2, missing));
            }
        }
        return pairs;
    }

    /** The Chombo block as stored, before RPC turns the sentinel into NaN: a server of its own, so no cache is shared. */
    private SimDataBlock rawBlock(DataFixtures.Fixture fixture, String variable, double time) throws Exception {
        DataFixtures.Server raw = DataFixtures.install(fixture, root.resolve("raw"));
        return raw.controller().getVCData(raw.id()).getSimDataBlock(NONE, variable, time);
    }

    private double[] rawChombo(DataFixtures.Fixture fixture, String variable, double time) throws Exception {
        return rawBlock(fixture, variable, time).getData().clone();
    }

    /** The first index in {@code compared} (all when null) where the two arrays' bits differ; -1 when none. */
    static int firstDifference(double[] expected, double[] actual, BitSet compared) {
        if (expected.length != actual.length) {
            return Math.min(expected.length, actual.length);
        }
        for (int i = 0; i < expected.length; i++) {
            if ((compared == null || compared.get(i))
                    && Double.doubleToRawLongBits(expected[i]) != Double.doubleToRawLongBits(actual[i])) {
                return i;
            }
        }
        return -1;
    }

    private static BitSet inside(BitSet missing, int length) {
        BitSet in = new BitSet(length);
        in.set(0, length);
        in.andNot(missing);
        return in;
    }

    // ------------------------------------------------------------------ finite volume

    @ParameterizedTest
    @MethodSource("finiteVolume")
    public void finiteVolumeValuesComeBackAsRpcAnswersThem(DataFixtures.Fixture fixture) throws Exception {
        List<Pair> pairs = pairs(fixture, ResultsFormat.FINITE_VOLUME);
        assertFalse(pairs.isEmpty(), "no field variable read");
        for (Pair p : pairs) {
            String what = p.variable().getName() + " at time index " + p.timeIndex();
            double[] rpc = p.rpc().getData();
            double[] v2 = p.v2().getData();
            assertEquals(rpc.length, v2.length, what);
            if (p.variable().isFunction()) {
                // functions are evaluated outside their domain too; v2 calls those values missing (FM-5)
                assertEquals(-1, firstDifference(rpc, v2, inside(p.missing(), rpc.length)), what);
            } else {
                // FM-5's premise: finite volume stores 0.0 outside a state variable's domain ...
                for (int i = p.missing().nextSetBit(0); i >= 0; i = p.missing().nextSetBit(i + 1)) {
                    assertEquals(0L, Double.doubleToRawLongBits(rpc[i]), what + " outside its domain at " + i);
                }
                // ... so the desktop's fill makes the whole block bit-identical
                assertEquals(-1, firstDifference(rpc, v2, null), what);
            }
            // missing on the wire exactly where outside the domain
            for (int i = 0; i < rpc.length; i++) {
                assertEquals(p.missing().get(i), p.wire().values().get(i) == null, what + " at " + i);
            }
            PDEDataInfo a = p.rpc().getPDEDataInfo(), b = p.v2().getPDEDataInfo();
            assertEquals(a.getVarName(), b.getVarName());
            assertEquals(Double.doubleToRawLongBits(a.getSimTime()), Double.doubleToRawLongBits(b.getSimTime()), what);
            assertEquals(a, b, what);   // owner, id, name, time and time stamp: the desktop's cache key
            assertEquals(p.rpc().getVariableType(), p.v2().getVariableType(), what);
        }
    }

    /** The masking is not vacuous: in the fixtures with several compartments, some values are outside their domain. */
    @Test
    public void someValuesAreOutsideTheirDomain() throws Exception {
        List<Pair> pairs = pairs(DataFixtures.FV_2D_101, ResultsFormat.FINITE_VOLUME);
        Pair cyt = pairs.stream().filter(p -> p.variable().getName().equals("C_cyt")).findFirst().orElseThrow();
        assertTrue(cyt.missing().cardinality() > 0);
        assertTrue(cyt.missing().cardinality() < cyt.rpc().getData().length);
        // the measured case of §1.3: a function evaluated where its domain is not, which RPC returns
        Pair function = pairs.stream().filter(p -> p.variable().getName().equals("RanC_cyt_init_uM")).findFirst().orElseThrow();
        assertTrue(function.variable().isFunction());
        boolean nonZeroOutside = false;
        for (int i = function.missing().nextSetBit(0); i >= 0; i = function.missing().nextSetBit(i + 1)) {
            nonZeroOutside |= function.rpc().getData()[i] != 0.0;
        }
        assertTrue(nonZeroOutside, "RanC_cyt_init_uM has values outside its domain on RPC");
    }

    @Test
    public void membraneValuesOfThe3dFixture() throws Exception {
        List<Pair> pairs = pairs(DataFixtures.FV_3D_MEMBRANE, ResultsFormat.FINITE_VOLUME);
        Pair membrane = pairs.stream().filter(p -> p.wire().kind() == VariableKind.MEMBRANE).findFirst().orElseThrow();
        assertEquals(1158, membrane.wire().values().size());
        assertEquals(-1, firstDifference(membrane.rpc().getData(), membrane.v2().getData(), inside(membrane.missing(), 1158)));
    }

    // ------------------------------------------------------------------ Chombo and moving boundary

    @Test
    public void chomboSentinelIsMissingOnTheWireAndNanOnTheDesktop() throws Exception {
        List<Pair> pairs = pairs(DataFixtures.CHOMBO, ResultsFormat.CHOMBO);
        assertFalse(pairs.isEmpty());
        boolean sawSentinel = false;
        for (Pair p : pairs) {
            String what = p.variable().getName() + " at time index " + p.timeIndex();
            assertEquals(-1, firstDifference(p.rpc().getData(), p.v2().getData(), null), what);
            for (int i = 0; i < p.rpc().getData().length; i++) {
                assertEquals(p.missing().get(i), p.wire().values().get(i) == null, what + " at " + i);
                if (p.missing().get(i)) {
                    assertTrue(Double.isNaN(p.rpc().getData()[i]), "RPC has NaN where the sentinel was");
                }
            }
            sawSentinel |= p.missing().cardinality() > 0;
        }
        assertTrue(sawSentinel, "the Chombo fixture stores its sentinel somewhere");
    }

    /**
     * Why step 4 must not read Chombo blocks through {@code DataSetControllerImpl.getSimDataBlock}: it turns the
     * sentinel into NaN in the block's own array, and that block is the one its cache ({@code cacheTable0}) keeps,
     * so after one RPC read no later read of the cached block holds the sentinel and FM-8's mask finds nothing.
     * Reading the stored block ({@code VCData.getSimDataBlock}) still finds it.
     */
    @Test
    public void aChomboBlockReadThroughRpcHasLostItsSentinel() throws Exception {
        DataFixtures.Server s = DataFixtures.install(DataFixtures.CHOMBO, root);
        double[] times = s.rpc().getDataSetTimes(DataFixtures.OWNER, s.id());
        double time = times[times.length - 1];
        String variable = null;
        BitSet stored = null;
        for (DataIdentifier di : s.rpc().getDataIdentifiers(NONE, DataFixtures.OWNER, s.id())) {
            if (!di.isFunction() && di.getVariableType().equals(VariableType.VOLUME)) {
                BitSet m = FieldValuesMapper.chomboSentinel(
                        s.controller().getVCData(s.id()).getSimDataBlock(NONE, di.getName(), time).getData());
                if (m.cardinality() > 0) {
                    variable = di.getName();
                    stored = m;
                    break;
                }
            }
        }
        assertTrue(variable != null, "a stored Chombo variable holds the sentinel");
        SimDataBlock first = s.controller().getSimDataBlock(NONE, s.id(), variable, time);
        SimDataBlock cached = s.controller().getSimDataBlock(NONE, s.id(), variable, time);
        assertTrue(first == cached, "the second read is the cached block");
        assertEquals(0, FieldValuesMapper.chomboSentinel(cached.getData()).cardinality(),
                "the cached block holds NaN, not the sentinel");
        for (int i = stored.nextSetBit(0); i >= 0; i = stored.nextSetBit(i + 1)) {
            assertTrue(Double.isNaN(cached.getData()[i]));
        }
        // the stored block, read again, still has it
        assertEquals(stored, FieldValuesMapper.chomboSentinel(
                s.controller().getVCData(s.id()).getSimDataBlock(NONE, variable, time).getData()));
    }

    @Test
    public void movingBoundaryValuesComeBackAsRpcAnswersThem() throws Exception {
        List<Pair> pairs = pairs(DataFixtures.MOVING_BOUNDARY, ResultsFormat.MOVING_BOUNDARY);
        assertFalse(pairs.isEmpty());
        // the functions §1.4 records as failing on RPC today, and no other variable
        assertTrue(rpcFailures.contains("Size_c0") && rpcFailures.contains("Size_m0"), rpcFailures.toString());
        for (Pair p : pairs) {
            assertEquals(0, p.missing().cardinality(), "a moving boundary mesh cannot tell domains");
            assertEquals(-1, firstDifference(p.rpc().getData(), p.v2().getData(), null), p.variable().getName());
        }
    }

    // ------------------------------------------------------------------ the wire

    @Test
    public void nonFiniteValuesAreStringsAndMissingIsNull() throws Exception {
        double[] values = {1.5, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -0.0,
                Double.MIN_VALUE, Double.MAX_VALUE, 42.0};
        BitSet missing = new BitSet();
        missing.set(7);
        FieldValues dto = FieldValuesMapper.toDto("u", VariableKind.VOLUME, "cyt", 2, 0.30000000000000004, "0", null,
                "v", values, missing);
        String text = JSON.writeValueAsString(dto);
        JsonNode node = JSON.readTree(text).get("values");
        assertEquals("NaN", node.get(1).asText());
        assertTrue(node.get(1).isTextual());
        assertEquals("Infinity", node.get(2).asText());
        assertEquals("-Infinity", node.get(3).asText());
        assertTrue(node.get(7).isNull());
        assertFalse(text.contains(":NaN") || text.contains(",NaN") || text.contains("[NaN"), "never the bare token");
        FieldValues read = JSON.readValue(text, FieldValues.class);
        assertNull(read.values().get(7));
        double[] back = FieldValuesMapper.toSimDataBlock(read, DataFixtures.OWNER, "1", 0L, -7.0).getData();
        assertEquals(-7.0, back[7]);
        values[7] = -7.0;
        assertEquals(-1, firstDifference(values, back, null));
        assertEquals(Double.doubleToRawLongBits(0.30000000000000004), Double.doubleToRawLongBits(read.time()));
        assertFalse(JSON.readTree(text).has("subdomain"), "null is absent");
    }

    @Test
    public void emptyValues() throws Exception {
        FieldValues dto = MeshMapperTest.viaJson(FieldValuesMapper.toDto("r", VariableKind.MEMBRANE_REGION, null, 0, 0.0,
                "0", null, "v", new double[0], new BitSet()), FieldValues.class);
        assertEquals(List.of(), dto.values());
        assertEquals(0, FieldValuesMapper.toSimDataBlock(dto, DataFixtures.OWNER, "1", 0L, 0.0).getData().length);
        assertEquals(VariableType.MEMBRANE_REGION,
                FieldValuesMapper.toSimDataBlock(dto, DataFixtures.OWNER, "1", 0L, 0.0).getVariableType());
    }

    @Test
    public void theWireRoundTripsThroughTheDomain() throws Exception {
        FieldValues dto = FieldValuesMapper.toDto("u", VariableKind.VOLUME, "cyt", 2, 0.25, "0", null, "v",
                new double[]{1.0, 2.0, 3.0}, null);
        SimDataBlock block = FieldValuesMapper.toSimDataBlock(dto, DataFixtures.OWNER, "SimID_5_0_", 9L, 0.0);
        assertEquals(dto, FieldValuesMapper.toDto(block, VariableKind.VOLUME, "cyt", 2, "0", "v", null));
    }

    @Test
    public void refusals() {
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.toDto("u", VariableKind.VOLUME, null, 0,
                0.0, "0", null, "v", new double[2], bits(2)));
        FieldValues sub = FieldValuesMapper.toDto("u", VariableKind.VOLUME, "cyt", 0, 0.0, "0", "cyt", "v",
                new double[2], null);
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.toSimDataBlock(sub, DataFixtures.OWNER,
                "1", 0L, 0.0));
    }

    @Test
    public void theDesktopFillIsWhatRpcReturnsThere() {
        assertEquals(0.0, FieldValuesMapper.fillFor(ResultsFormat.FINITE_VOLUME));
        assertEquals(0.0, FieldValuesMapper.fillFor(ResultsFormat.MOVING_BOUNDARY));
        assertTrue(Double.isNaN(FieldValuesMapper.fillFor(ResultsFormat.CHOMBO)));
    }

    @Test
    public void theQueryCarriesTheDesktopsFunctions() throws Exception {
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                new AnnotatedFunction("total", new Expression("C_cyt + 2.0*t"), null, null, VariableType.VOLUME,
                        AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION),
                // with its domain and type, which the server evaluates it by (build step 7)
                new AnnotatedFunction("flux", new Expression("C_cyt_INSIDE - C_ec_OUTSIDE"),
                        new cbit.vcell.math.Variable.Domain("pm"), null, VariableType.MEMBRANE,
                        AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION)});
        FieldValuesQuery q = MeshMapperTest.viaJson(FieldValuesMapper.queryOf("total", 3, null, context),
                FieldValuesQuery.class);
        assertEquals(new FieldValuesQuery("total", 3, null, List.of(
                new FunctionDefinition("total", "(C_cyt + (2.0 * t))", null, VariableKind.VOLUME),
                new FunctionDefinition("flux", "(C_cyt_INSIDE - C_ec_OUTSIDE)", "pm", VariableKind.MEMBRANE))), q);
        assertEquals(List.of(), FieldValuesMapper.queryOf("C_cyt", 0, "cyt", null).functions());
    }

    // ------------------------------------------------------------------ FM-5 masks and subdomains

    @Test
    public void masksFollowEachKindsElements() throws Exception {
        CartesianMesh mesh = fixtureMesh(DataFixtures.FV_2D_101);
        int[] volumeRegions = CartesianMeshFactory.volumeElementRegions(mesh);
        List<CartesianMeshFactory.VolumeRegion> regions = CartesianMeshFactory.volumeRegions(mesh);
        for (CartesianMeshFactory.VolumeRegion r : regions) {
            BitSet out = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, r.subdomain());
            for (int i = 0; i < volumeRegions.length; i++) {
                assertEquals(!r.subdomain().equals(regions.get(volumeRegions[i]).subdomain()), out.get(i));
            }
            BitSet outRegions = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME_REGION, r.subdomain());
            for (int j = 0; j < regions.size(); j++) {
                assertEquals(!r.subdomain().equals(regions.get(j).subdomain()), outRegions.get(j));
            }
        }
        String membrane = MeshMapper.toDto(mesh, "0", "v").membraneRegions().get(0).membrane();
        assertEquals(0, FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE, membrane).cardinality(),
                "one membrane: every membrane element is on it");
        assertEquals(0, FieldValuesMapper.outsideDomain(mesh, VariableKind.MEMBRANE_REGION, membrane).cardinality());
        assertEquals(0, FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, null).cardinality(), "no domain");
    }

    @Test
    public void masksRefuseWhatTheyCannotAnswer() throws Exception {
        CartesianMesh mesh = fixtureMesh(DataFixtures.FV_2D_101);
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, "nowhere"));
        String membrane = MeshMapper.toDto(mesh, "0", "v").membraneRegions().get(0).membrane();
        // a membrane is not a volume variable's domain
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, membrane));
        for (VariableKind k : List.of(VariableKind.POST_PROCESSING, VariableKind.CONTOUR, VariableKind.NONSPATIAL,
                VariableKind.POINT, VariableKind.UNDETERMINED, VariableKind.UNKNOWN)) {
            assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.outsideDomain(mesh, k, "cyt"), k.value());
        }
        // a mesh that cannot tell masks nothing: moving boundary, and results without subdomain names
        CartesianMesh mb = CartesianMeshMovingBoundary.create(2, new org.vcell.util.ISize(3, 3, 1),
                new org.vcell.util.Origin(0, 0, 0.5), new org.vcell.util.Extent(1, 1, 0.5));
        assertEquals(0, FieldValuesMapper.outsideDomain(mb, VariableKind.VOLUME, "cyt").cardinality());
        CartesianMesh unnamed = CartesianMeshFactory.create(mesh.getISize(), mesh.getOrigin(), mesh.getExtent(),
                CartesianMeshFactory.volumeRegions(mesh), CartesianMeshFactory.membraneRegions(mesh),
                CartesianMeshFactory.volumeElementRegions(mesh), mesh.getMembraneElements(),
                CartesianMeshFactory.membraneElementRegions(mesh), null);
        assertEquals(0, FieldValuesMapper.outsideDomain(unnamed, VariableKind.VOLUME, "subdomain1").cardinality());
    }

    @Test
    public void aSubdomainsValuesAreTheWholeAnswerFilteredByTheRegionMap() throws Exception {
        CartesianMesh mesh = fixtureMesh(DataFixtures.FV_2D_101);
        List<Pair> pairs = pairs(DataFixtures.FV_2D_101, ResultsFormat.FINITE_VOLUME);
        Pair p = pairs.stream().filter(x -> x.wire().kind() == VariableKind.VOLUME && x.wire().domain() != null)
                .findFirst().orElseThrow();
        int[] elements = FieldValuesMapper.elementsOf(mesh, VariableKind.VOLUME, p.wire().domain());
        int[] regions = CartesianMeshFactory.volumeElementRegions(mesh);
        List<CartesianMeshFactory.VolumeRegion> vr = CartesianMeshFactory.volumeRegions(mesh);
        int[] expected = java.util.stream.IntStream.range(0, regions.length)
                .filter(i -> p.wire().domain().equals(vr.get(regions[i]).subdomain())).toArray();
        assertArrayEquals(expected, elements);
        FieldValues sub = FieldValuesMapper.toDto(p.wire().variable(), p.wire().kind(), p.wire().domain(),
                p.timeIndex(), p.wire().time(), "0", p.wire().domain(), "v",
                FieldValuesMapper.select(p.rpc().getData(), elements), FieldValuesMapper.select(p.missing(), elements));
        assertFalse(sub.values().contains(null), "no value of the subdomain is outside the variable's domain");
        for (int i = 0; i < elements.length; i++) {
            assertEquals(p.wire().values().get(elements[i]), sub.values().get(i));
        }
        // a membrane named for a volume variable is the wrong sort of subdomain
        String membrane = MeshMapper.toDto(mesh, "0", "v").subdomains().stream().filter(s -> s.handle() == null)
                .map(MeshSubdomain::name).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> FieldValuesMapper.elementsOf(mesh, VariableKind.VOLUME, membrane));
        assertEquals(mesh.getNumMembraneElements(),
                FieldValuesMapper.elementsOf(mesh, VariableKind.MEMBRANE, membrane).length);
    }

    private CartesianMesh fixtureMesh(DataFixtures.Fixture fixture) throws Exception {
        DataFixtures.Server s = DataFixtures.install(fixture, root.resolve("mesh"));
        return DataFixtures.overRpc(s.rpc().getMesh(DataFixtures.OWNER, s.id()));
    }

    // ------------------------------------------------------------------ negative controls

    /** A desktop that filled missing values with NaN would not be bit-identical to RPC for state variables. */
    @Test
    public void aWrongFillIsDetected() throws Exception {
        Pair p = pairs(DataFixtures.FV_2D_101, ResultsFormat.FINITE_VOLUME).stream()
                .filter(x -> !x.variable().isFunction() && x.missing().cardinality() > 0).findFirst().orElseThrow();
        SimDataBlock nanFilled = FieldValuesMapper.toSimDataBlock(p.wire(), DataFixtures.OWNER, "1", 0L, Double.NaN);
        assertNotEquals(-1, firstDifference(p.rpc().getData(), nanFilled.getData(), null));
    }

    /** Masking by another compartment's name loses values inside the variable's domain. */
    @Test
    public void maskingByTheWrongDomainIsDetected() throws Exception {
        CartesianMesh mesh = fixtureMesh(DataFixtures.FV_2D_101);
        Pair p = pairs(DataFixtures.FV_2D_101, ResultsFormat.FINITE_VOLUME).stream()
                .filter(x -> x.variable().getName().equals("C_cyt") && x.timeIndex() > 0).findFirst().orElseThrow();
        String other = CartesianMeshFactory.volumeRegions(mesh).stream().map(CartesianMeshFactory.VolumeRegion::subdomain)
                .filter(n -> !n.equals(p.wire().domain())).findFirst().orElseThrow();
        BitSet wrong = FieldValuesMapper.outsideDomain(mesh, VariableKind.VOLUME, other);
        SimDataBlock back = FieldValuesMapper.toSimDataBlock(FieldValuesMapper.toDto(p.rpc(), VariableKind.VOLUME,
                p.wire().domain(), p.timeIndex(), "0", "v", wrong), DataFixtures.OWNER, "1", 0L, 0.0);
        assertNotEquals(-1, firstDifference(p.rpc().getData(), back.getData(), null));
    }

    /** A server that passed the Chombo sentinel on as NaN would send "NaN" where the value is missing. */
    @Test
    public void anUnmaskedChomboSentinelIsDetected() throws Exception {
        Pair p = pairs(DataFixtures.CHOMBO, ResultsFormat.CHOMBO).stream().filter(x -> x.missing().cardinality() > 0)
                .findFirst().orElseThrow();
        FieldValues unmasked = FieldValuesMapper.toDto(p.rpc(), p.wire().kind(), p.wire().domain(), p.timeIndex(), "0",
                "v", null);
        assertNotEquals(p.wire().values(), unmasked.values());
        assertTrue(JSON.writeValueAsString(unmasked).contains("\"NaN\""));
    }

    /** Values one element late (an off-by-one writer) are not the field RPC answers. */
    @Test
    public void shiftedValuesAreDetected() throws Exception {
        Pair p = pairs(DataFixtures.FV_3D_MEMBRANE, ResultsFormat.FINITE_VOLUME).stream()
                .filter(x -> !x.variable().isFunction() && x.timeIndex() > 0
                        && Arrays.stream(x.rpc().getData()).distinct().count() > 1).findFirst().orElseThrow();
        List<Double> shifted = new ArrayList<>(p.wire().values());
        java.util.Collections.rotate(shifted, 1);
        FieldValues broken = new FieldValues(p.wire().variable(), p.wire().kind(), p.wire().domain(), p.timeIndex(),
                p.wire().time(), "0", null, "v", shifted);
        assertNotEquals(-1, firstDifference(p.rpc().getData(),
                FieldValuesMapper.toSimDataBlock(broken, DataFixtures.OWNER, "1", 0L, 0.0).getData(), null));
    }

    private static BitSet bits(int... set) {
        BitSet b = new BitSet();
        for (int i : set) b.set(i);
        return b;
    }
}
