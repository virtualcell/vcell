package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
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
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.data.TimeWindow;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataJobID;

import cbit.plot.PlotData;
import cbit.vcell.geometry.CurveSelectionInfo;
import cbit.vcell.geometry.PolyLine;
import cbit.vcell.math.Variable;
import cbit.vcell.math.VariableType;
import cbit.vcell.parser.Expression;
import cbit.vcell.simdata.DataIdentifier;
import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.simdata.OutputContext;
import cbit.vcell.simdata.SpatialSelection;
import cbit.vcell.simdata.SpatialSelectionVolume;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;
import org.vcell.util.Coordinate;

/**
 * Time series, region statistics and line scans against RPC on the finite-volume fixtures
 * (docs/api-v2-time-series-design.md §4.2, §7.2; build steps 2 and 3): the desktop's request mapped to a v2 query
 * (§4.1), the server's request built from it, run by the same controller ({@code DataSetControllerImpl}), its answer
 * through Arrow and back to the {@code TSJobResults*} RPC returns.
 *
 * <ul>
 *   <li><b>Values</b> are RPC's, bit for bit ({@code doubleToRawLongBits}), in one window and in several.</li>
 *   <li><b>Statistics</b> follow P-4 as written (§0, TS-7). Where RPC and P-4 agree (one region, every element in its
 *       variable's domain, no NaN) they are RPC's bit for bit. Where they do not, the test asserts the documented P-4
 *       result and that RPC's differs: (1) a region crossing its variable's domain, whose P-4 statistics are RPC's over
 *       the in-domain elements only; (2) NaN values, which P-4's min and max propagate and RPC's skip; (3) several
 *       regions in one request, whose P-4 statistics are each region's alone (RPC computes a later region's weighted
 *       statistics with the first region's weights on its indexed path, and its mean with the first region's count on
 *       its special path).</li>
 *   <li><b>Line scans</b> sampled on the client are RPC's {@code getLineScan}, distances and values.</li>
 * </ul>
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class TimeSeriesEquivalenceTest {

    @TempDir
    Path root;

    static Stream<DataFixtures.Fixture> fixtures() {
        return DataFixtures.finiteVolume();
    }

    static final VCDataJobID JOB = VCDataJobID.createVCDataJobID(DataFixtures.OWNER, false);

    record Dataset(DataFixtures.Server server, double[] times, List<Double> timeList, CartesianMesh mesh,
                   DataIdentifier[] identifiers) {
        DataSetControllerImpl controller() {
            return server.controller();
        }

        /** Stored field variables of {@code type}, not functions. */
        List<DataIdentifier> stored(VariableType type) {
            return Arrays.stream(identifiers).filter(d -> !d.isFunction() && d.getVariableType().equals(type)
                    && !d.getName().startsWith("vcRegion")).toList();
        }

        /** The first stored volume variable, else the first stored membrane variable (a membrane-only fixture). */
        DataIdentifier firstStored() {
            List<DataIdentifier> v = stored(VariableType.VOLUME);
            return v.isEmpty() ? stored(VariableType.MEMBRANE).get(0) : v.get(0);
        }

        int sizeOf(DataIdentifier di) {
            return TimeSeriesMapper.arraySize(mesh, DatasetVariableMapper.kindOf(di.getVariableType()));
        }
    }

    Dataset open(DataFixtures.Fixture f) throws Exception {
        DataFixtures.Server s = DataFixtures.install(f, root);
        double[] times = s.controller().getDataSetTimes(s.id());
        List<Double> list = new ArrayList<>();
        for (double t : times) {
            list.add(t);
        }
        Dataset dd = new Dataset(s, times, list, s.controller().getMesh(s.id()),
                s.controller().getDataIdentifiers(new OutputContext(new AnnotatedFunction[0]), s.id()));
        return dd;
    }

    static void assertBitEqual(double[] expected, double[] actual, String what) {
        assertEquals(expected.length, actual.length, what + ": length");
        for (int i = 0; i < expected.length; i++) {
            // NaN is any NaN: its payload depends on the platform's arithmetic (0/0 is 0xfff8... on x86, 0x7ff8... on ARM)
            if (Double.doubleToLongBits(expected[i]) != Double.doubleToLongBits(actual[i])) {
                throw new AssertionError(what + "[" + i + "]: RPC " + expected[i] + ", v2 " + actual[i]);
            }
        }
    }

    static boolean bitEqual(double[] a, double[] b) {
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (Double.doubleToRawLongBits(a[i]) != Double.doubleToRawLongBits(b[i])) {
                return false;
            }
        }
        return true;
    }

    static byte[] bytes(ArrowStream stream) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    /** Every {@code k}-th element of {@code n}, from {@code offset}. */
    static int[] every(int n, int k, int offset) {
        List<Integer> out = new ArrayList<>();
        for (int i = offset % n; i < n; i += k) {
            out.add(i);
        }
        return out.stream().mapToInt(Integer::intValue).toArray();
    }

    // ------------------------------------------------------------------ the v2 path, as the server and facade run it

    /** The facade's query, the server's request, the controller, Arrow, and the facade's mapping back. */
    static TSJobResultsNoStats v2Values(Dataset d, TimeSeriesJobSpec rpcSpec, OutputContext context, int timesPerWindow)
            throws Exception {
        int[][] indices = TimeSeriesMapper.indicesOf(rpcSpec);
        TimeWindow window = TimeSeriesMapper.windowOf(rpcSpec, d.times());
        List<TimeSeries> parts = new ArrayList<>();
        for (TimeWindow w : TimeSeriesMapper.slices(window, timesPerWindow)) {
            TimeSeriesQuery q = TimeSeriesMapper.timeSeriesQueryOf(rpcSpec, indices, w, "0", context);
            assertEquals(List.of(), TimeSeriesMapper.validateQuery(q));
            TimeSeriesJobSpec spec = TimeSeriesMapper.toJobSpec(q, d.timeList(), JOB);
            TSJobResultsNoStats r = (TSJobResultsNoStats) d.controller().getTimeSeriesValues(
                    context == null ? new OutputContext(new AnnotatedFunction[0]) : context, d.server().id(), spec,
                    DataSetControllerImpl.TimeSeriesRule.V2);
            List<VariableKind> kinds = new ArrayList<>();
            for (String name : rpcSpec.getVariableNames()) {
                kinds.add(VariableKind.VOLUME);   // the kinds travel with the answer; RPC's results do not carry them
            }
            TimeSeries ts = TimeSeriesMapper.toDto(r, "0", TimeSeriesMapper.timeIndexes(w), kinds);
            parts.add(TimeSeriesMapper.timeSeriesFromArrow(new ByteArrayInputStream(bytes(TimeSeriesMapper.toArrow(ts, 7)))));
        }
        return TimeSeriesMapper.toResults(TimeSeriesMapper.concat(parts), rpcSpec.getVariableNames(), indices);
    }

    /** As {@link #v2Values}, for statistics: the P-4 rule, each region restricted to its variable's domain. */
    static TSJobResultsSpaceStats v2Statistics(Dataset d, TimeSeriesJobSpec rpcSpec, OutputContext context,
                                               int timesPerWindow) throws Exception {
        int[][] indices = TimeSeriesMapper.indicesOf(rpcSpec);
        TimeWindow window = TimeSeriesMapper.windowOf(rpcSpec, d.times());
        String[] names = rpcSpec.getVariableNames();
        int[][] inDomain = new int[names.length][];
        for (int v = 0; v < names.length; v++) {
            inDomain[v] = TimeSeriesMapper.inDomain(indices[v], outside(d, names[v], context));
        }
        List<RegionStatistics> parts = new ArrayList<>();
        for (TimeWindow w : TimeSeriesMapper.slices(window, timesPerWindow)) {
            RegionStatisticsQuery q = TimeSeriesMapper.regionStatisticsQueryOf(rpcSpec, indices, w, "0", context);
            assertEquals(List.of(), TimeSeriesMapper.validateQuery(q));
            TimeSeriesJobSpec spec = TimeSeriesMapper.toStatisticsJobSpec(names, inDomain, w, d.timeList(), JOB);
            TSJobResultsSpaceStats r = (TSJobResultsSpaceStats) d.controller().getTimeSeriesValues(
                    context == null ? new OutputContext(new AnnotatedFunction[0]) : context, d.server().id(), spec,
                    DataSetControllerImpl.TimeSeriesRule.V2);
            int[] counts = new int[names.length];
            int[] missing = new int[names.length];
            List<VariableKind> kinds = new ArrayList<>();
            for (int v = 0; v < names.length; v++) {
                counts[v] = inDomain[v].length;
                missing[v] = indices[v].length - inDomain[v].length;
                kinds.add(VariableKind.VOLUME);
            }
            RegionStatistics rs = TimeSeriesMapper.toDto(r, "0", TimeSeriesMapper.timeIndexes(w), kinds, counts, missing);
            parts.add(TimeSeriesMapper.regionStatisticsFromArrow(new ByteArrayInputStream(bytes(TimeSeriesMapper.toArrow(rs, 5)))));
        }
        return TimeSeriesMapper.toResults(TimeSeriesMapper.concatStatistics(parts), names, indices);
    }

    /** FM-5's mask of {@code name}'s domain: the stored variable's, or the context's function's. */
    static BitSet outside(Dataset d, String name, OutputContext context) {
        for (DataIdentifier di : d.identifiers()) {
            if (di.getName().equals(name)) {
                return TimeSeriesMapper.missingElements(d.mesh(), DatasetVariableMapper.kindOf(di.getVariableType()),
                        di.getDomain() == null ? null : di.getDomain().getName(), chomboNoValue(d, name, di.isFunction(), context));
            }
        }
        if (context != null) {
            for (AnnotatedFunction f : context.getOutputFunctions()) {
                if (f.getName().equals(name)) {
                    return TimeSeriesMapper.missingElements(d.mesh(), DatasetVariableMapper.kindOf(f.getFunctionType()),
                            f.getDomain() == null ? null : f.getDomain().getName(), chomboNoValue(d, name, true, context));
                }
            }
        }
        throw new IllegalArgumentException(name);
    }

    /** As the server's {@code chomboNoValue}: null off Chombo; a stored variable's sentinel; a function's NaN (D15). */
    static BitSet chomboNoValue(Dataset d, String name, boolean function, OutputContext context) {
        if (!d.mesh().isChomboMesh()) {
            return null;
        }
        if (!function) {
            return FieldValuesMapper.chomboSentinel(stored(d, name, d.times()[0]));
        }
        try {
            double[] v = d.controller().getSimDataBlock(context == null ? new OutputContext(new AnnotatedFunction[0]) : context,
                    d.server().id(), name, d.times()[0]).getData();
            BitSet nan = new BitSet(v.length);
            for (int i = 0; i < v.length; i++) {
                if (Double.isNaN(v[i])) {
                    nan.set(i);
                }
            }
            return nan;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** A stored variable's values as stored (the server's {@code readField} of a non-function): the Chombo sentinel kept. */
    static double[] stored(Dataset d, String name, double time) {
        try {
            return d.controller().getVCData(d.server().id())
                    .getSimDataBlock(new OutputContext(new AnnotatedFunction[0]), name, time).getData();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    TSJobResultsNoStats rpcValues(Dataset d, TimeSeriesJobSpec spec, OutputContext context) throws Exception {
        return DataFixtures.overRpc((TSJobResultsNoStats) d.server().rpc().getTimeSeriesValues(
                context == null ? new OutputContext(new AnnotatedFunction[0]) : context, DataFixtures.OWNER, d.server().id(), spec));
    }

    TSJobResultsSpaceStats rpcStatistics(Dataset d, TimeSeriesJobSpec spec, OutputContext context) throws Exception {
        return DataFixtures.overRpc((TSJobResultsSpaceStats) d.server().rpc().getTimeSeriesValues(
                context == null ? new OutputContext(new AnnotatedFunction[0]) : context, DataFixtures.OWNER, d.server().id(), spec));
    }

    static void assertSameStatistics(TSJobResultsSpaceStats e, TSJobResultsSpaceStats a, int ev, int av, String what) {
        assertBitEqual(e.getMinimums()[ev], a.getMinimums()[av], what + " min");
        assertBitEqual(e.getMaximums()[ev], a.getMaximums()[av], what + " max");
        assertBitEqual(e.getUnweightedMean()[ev], a.getUnweightedMean()[av], what + " mean");
        assertBitEqual(e.getUnweightedSum()[ev], a.getUnweightedSum()[av], what + " sum");
        assertEquals(e.getWeightedMean() == null, a.getWeightedMean() == null, what + ": weights");
        if (e.getWeightedMean() != null) {
            assertBitEqual(e.getWeightedMean()[ev], a.getWeightedMean()[av], what + " weightedMean");
            assertBitEqual(e.getWeightedSum()[ev], a.getWeightedSum()[av], what + " integral");
            assertEquals(Double.doubleToRawLongBits(e.getTotalSpace()[ev]), Double.doubleToRawLongBits(a.getTotalSpace()[av]),
                    what + " regionSize");
        }
    }

    static AnnotatedFunction function(String name, String expression, String domain, VariableType type) throws Exception {
        return new AnnotatedFunction(name, new Expression(expression), domain == null ? null : new Variable.Domain(domain),
                null, type, AnnotatedFunction.FunctionCategory.OUTPUTFUNCTION);
    }

    // ------------------------------------------------------------------ values

    /**
     * C1/C2: one request with every field variable and stored function at their own index lists, a window not starting
     * at 0 with a step, in one window and in windows of two times. A stored variable's values are RPC's bit for bit. A
     * function's are its field values at each selected time (D15's, already v2), in every windowing; RPC's equal them
     * only from the first saved time with a step of 1 (TS-7 difference (4): RPC evaluates a function read point by point
     * at the i-th saved time instead of the i-th selected one).
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void valuesAreRpcs(DataFixtures.Fixture f) throws Exception {
        Dataset d = open(f);
        List<String> names = new ArrayList<>();
        List<int[]> lists = new ArrayList<>();
        List<Boolean> functions = new ArrayList<>();
        int k = 0;
        for (DataIdentifier di : d.identifiers()) {
            int size = TimeSeriesMapper.arraySize(d.mesh(), DatasetVariableMapper.kindOf(di.getVariableType()));
            if (size <= 0 || di.getVariableType().equals(VariableType.POSTPROCESSING) || names.size() >= 6
                    || di.getName().startsWith("vcRegion")) {
                continue;
            }
            names.add(di.getName());
            lists.add(every(size, Math.max(1, size / 7), k++ % 3));
            functions.add(di.isFunction());
        }
        assertFalse(names.isEmpty(), f + " has field variables");
        int last = d.times().length - 1;
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        for (int[] startStep : new int[][]{{Math.min(1, last), 2}, {0, 1}}) {
            TimeSeriesJobSpec spec = new TimeSeriesJobSpec(names.toArray(new String[0]), lists.toArray(new int[0][]), null,
                    d.times()[startStep[0]], startStep[1], d.times()[last], JOB);
            boolean fromFirst = startStep[0] == 0 && startStep[1] == 1;
            TSJobResultsNoStats rpc = rpcValues(d, spec, null);
            for (int window : new int[]{1000, 2}) {
                TSJobResultsNoStats v2 = v2Values(d, spec, null, window);
                assertBitEqual(rpc.getTimes(), v2.getTimes(), f + " times");
                for (int v = 0; v < names.size(); v++) {
                    double[][] e = rpc.getTimesAndValues(v);
                    double[][] a = v2.getTimesAndValues(v);
                    assertEquals(e.length, a.length, names.get(v) + ": points + 1");
                    String what = f + " " + names.get(v) + " from " + startStep[0] + " step " + startStep[1] + ", windows of " + window;
                    for (int t = 0; t < v2.getTimes().length; t++) {
                        double[] field = d.controller().getSimDataBlock(none, d.server().id(), names.get(v), v2.getTimes()[t]).getData();
                        for (int p = 0; p < lists.get(v).length; p++) {
                            double truth = field[lists.get(v)[p]];
                            if (Double.doubleToRawLongBits(truth) != Double.doubleToRawLongBits(a[p + 1][t])) {
                                throw new AssertionError(what + ": v2 at point " + p + ", time " + t + " is " + a[p + 1][t]
                                        + ", the field " + truth);
                            }
                        }
                    }
                    if (!functions.get(v) || fromFirst) {
                        for (int p = 0; p < e.length; p++) {
                            assertBitEqual(e[p], a[p], what + " row " + p);
                        }
                    }
                }
            }
        }
    }

    /**
     * TS-7 difference (4), its negative control: a stored function of t (the laser of fv_956955326) from the second
     * saved time. RPC evaluates the first selected time at the first saved time's t, v2 at its own.
     */
    @Test
    public void functionsOfTimeAreEvaluatedAtTheirOwnTime() throws Exception {
        Dataset d = open(DataFixtures.FV_3D_MEMBRANE);
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        int[] idx = {1155};
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{"J_bleaching1_mem"}, new int[][]{idx}, null,
                d.times()[1], 1, d.times()[d.times().length - 1], JOB);
        double field = d.controller().getSimDataBlock(none, d.server().id(), "J_bleaching1_mem", d.times()[1]).getData()[idx[0]];
        double rpc = rpcValues(d, spec, null).getTimesAndValues(0)[1][0];
        double v2 = v2Values(d, spec, null, 1000).getTimesAndValues(0)[1][0];
        assertEquals(field, v2, 0.0, "v2: the field at that time");
        assertTrue(field != rpc, "negative control: RPC's value at the second saved time is not the field's (" + rpc + ")");
    }

    /** C3: a volume variable and an output function of it with crossings, the request's one series: RPC's values. */
    @Test
    public void crossingsAndFunctionsAreRpcs() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        DataIdentifier volume = d.stored(VariableType.VOLUME).get(0);
        String domain = volume.getDomain() == null ? null : volume.getDomain().getName();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("tw", volume.getName() + " * 2 + t", domain, VariableType.VOLUME)});
        // points beside membranes, each with the membrane crossed there (the desktop's time plot of a point at a
        // membrane), and two without
        cbit.vcell.solvers.MembraneElement[] membranes = d.mesh().getMembraneElements();
        assertTrue(membranes.length > 10, "the fixture has membranes");
        int[] sampled = new int[7];
        int[] crossing = new int[7];
        for (int i = 0; i < 5; i++) {
            int m = i * (membranes.length / 5);
            sampled[i] = membranes[m].getInsideVolumeIndex();
            crossing[i] = m;
        }
        sampled[5] = 0;
        crossing[5] = -1;
        sampled[6] = membranes[1].getOutsideVolumeIndex();
        crossing[6] = 1;
        TimeSeriesJobSpec uncrossed = new TimeSeriesJobSpec(new String[]{volume.getName()}, new int[][]{sampled}, null,
                d.times()[0], 1, d.times()[d.times().length - 1], JOB);
        TimeSeriesJobSpec crossed = new TimeSeriesJobSpec(new String[]{volume.getName()}, new int[][]{sampled},
                new int[][]{crossing}, d.times()[0], 1, d.times()[d.times().length - 1], JOB);
        assertFalse(bitEqual(rpcValues(d, uncrossed, context).getTimesAndValues(0)[1],
                        rpcValues(d, crossed, context).getTimesAndValues(0)[1]),
                "negative control: the crossings change the values at a membrane");
        for (String name : new String[]{volume.getName(), "tw"}) {
            TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{name}, new int[][]{sampled},
                    new int[][]{crossing}, d.times()[0], 1, d.times()[d.times().length - 1], JOB);
            TSJobResultsNoStats rpc = rpcValues(d, spec, context);
            TSJobResultsNoStats v2 = v2Values(d, spec, context, 3);
            for (int p = 0; p < rpc.getTimesAndValues(0).length; p++) {
                assertBitEqual(rpc.getTimesAndValues(0)[p], v2.getTimesAndValues(0)[p], name + " row " + p);
            }
        }
    }

    /**
     * Review of #2511, finding 2: on the controller's special path (here 3,007 of 10,201 elements, over a fifth) the
     * crossing adjustment of a function of t evaluates each selected time at that time under V2, so the job read from
     * the second saved time is the same in one window as in windows of one time; and from the first saved time it is
     * RPC's.
     */
    @Test
    public void crossingsOnTheSpecialPathAreAtTheirOwnTimes() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        DataIdentifier volume = d.stored(VariableType.VOLUME).get(0);
        String domain = volume.getDomain() == null ? null : volume.getDomain().getName();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("tw", volume.getName() + " * 2 + t", domain, VariableType.VOLUME)});
        cbit.vcell.solvers.MembraneElement[] membranes = d.mesh().getMembraneElements();
        int extra = 3000;
        int[] sampled = new int[5 + extra];
        int[] crossing = new int[5 + extra];
        for (int i = 0; i < 5; i++) {
            int m = i * (membranes.length / 5);
            sampled[i] = membranes[m].getInsideVolumeIndex();
            crossing[i] = m;
        }
        for (int i = 0; i < extra; i++) {
            sampled[5 + i] = i;
            crossing[5 + i] = -1;
        }
        assertTrue(5L * sampled.length > d.mesh().getNumVolumeElements(), "the special path");
        int last = d.times().length - 1;
        TimeSeriesJobSpec fromSecond = new TimeSeriesJobSpec(new String[]{"tw"}, new int[][]{sampled},
                new int[][]{crossing}, d.times()[1], 1, d.times()[last], JOB);
        TSJobResultsNoStats whole = v2Values(d, fromSecond, context, 1000);
        TSJobResultsNoStats windowed = v2Values(d, fromSecond, context, 1);
        for (int p = 0; p < 6; p++) {
            assertBitEqual(whole.getTimesAndValues(0)[p], windowed.getTimesAndValues(0)[p], "tw row " + p);
        }
        TimeSeriesJobSpec fromFirst = new TimeSeriesJobSpec(new String[]{"tw"}, new int[][]{sampled},
                new int[][]{crossing}, d.times()[0], 1, d.times()[last], JOB);
        TSJobResultsNoStats rpc = rpcValues(d, fromFirst, context);
        TSJobResultsNoStats v2 = v2Values(d, fromFirst, context, 1000);
        for (int p = 0; p < 6; p++) {
            assertBitEqual(rpc.getTimesAndValues(0)[p], v2.getTimesAndValues(0)[p], "from the first time, tw row " + p);
        }
    }

    /**
     * Review of #2511, finding 3: crossings the controller cannot match are refused by validation (a 400) instead of
     * failing in it (a 500): a membrane not beside its sample, crossings on a volume-region variable; all -1 is no
     * crossing. Negative control: the controller itself fails on the unmatched one.
     */
    @Test
    public void crossingsTheControllerCannotMatchAreRefused() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        DataIdentifier volume = d.stored(VariableType.VOLUME).get(0);
        cbit.vcell.solvers.MembraneElement m = d.mesh().getMembraneElements()[3];
        int beside = m.getInsideVolumeIndex();
        int far = beside == 0 ? 1 : 0;
        assertTrue(m.getOutsideVolumeIndex() != far && m.getInsideVolumeIndex() != far);
        String at = "series[0].points.crossingMembraneIndices";
        assertNull(TimeSeriesMapper.crossingsError(d.mesh(), VariableKind.VOLUME, volume.getName(), List.of(beside),
                List.of(3), at));
        FieldError notBeside = TimeSeriesMapper.crossingsError(d.mesh(), VariableKind.VOLUME, volume.getName(),
                List.of(far), List.of(3), at);
        assertEquals(FieldError.INVALID_VALUE, notBeside.code());
        assertEquals(FieldValuesMapper.WRONG_DOMAIN, TimeSeriesMapper.crossingsError(d.mesh(), VariableKind.VOLUME_REGION,
                volume.getName(), List.of(0), List.of(3), at).code());
        assertNull(TimeSeriesMapper.crossingsOrNull(List.of(-1, -1)));
        assertArrayEquals(new int[]{-1, 3}, TimeSeriesMapper.crossingsOrNull(List.of(-1, 3)));
        TimeSeriesJobSpec unmatched = new TimeSeriesJobSpec(new String[]{volume.getName()}, new int[][]{{far}},
                new int[][]{{3}}, d.times()[0], 1, d.times()[d.times().length - 1], JOB);
        assertThrows(Exception.class, () -> rpcValues(d, unmatched, null), "negative control: the controller fails");
    }

    // ------------------------------------------------------------------ statistics (TS-7)

    /**
     * Where RPC and P-4 agree: one variable, its region its whole domain (or every element when it has none), on the
     * indexed path (a small region) and the special path (the whole domain), in one window and several.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void statisticsInTheDomainAreRpcs(DataFixtures.Fixture f) throws Exception {
        Dataset d = open(f);
        DataIdentifier v = d.firstStored();
        int size = d.sizeOf(v);
        BitSet outside = outside(d, v.getName(), null);
        BitSet whole = new BitSet();
        whole.set(0, size);
        whole.andNot(outside);
        BitSet small = new BitSet();
        for (int i = whole.nextSetBit(0), n = 0; i >= 0 && n < Math.max(1, size / 50); i = whole.nextSetBit(i + 1), n++) {
            small.set(i);
        }
        for (BitSet roi : new BitSet[]{small, whole}) {
            TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{roi}, d.times()[0], 1,
                    d.times()[d.times().length - 1], true, false, JOB);
            TSJobResultsSpaceStats rpc = rpcStatistics(d, spec, null);
            for (int window : new int[]{1000, 3}) {
                assertSameStatistics(rpc, v2Statistics(d, spec, null, window), 0, 0,
                        f + " " + v.getName() + " (" + roi.cardinality() + " elements, windows of " + window + ")");
            }
        }
    }

    /**
     * TS-7 difference (1): a region over every volume element of a variable with a domain. P-4 uses only the elements
     * in the domain: its statistics are RPC's for the in-domain elements, and differ from RPC's for the whole region.
     */
    @Test
    public void aRegionAcrossTheDomainUsesItsInDomainElements() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        DataIdentifier v = d.stored(VariableType.VOLUME).stream().filter(di -> di.getDomain() != null).findFirst().orElseThrow();
        int size = d.mesh().getNumVolumeElements();
        BitSet all = new BitSet();
        all.set(0, size);
        BitSet in = (BitSet) all.clone();
        in.andNot(outside(d, v.getName(), null));
        assertTrue(in.cardinality() > 0 && in.cardinality() < size, "the domain is part of the mesh");
        TimeSeriesJobSpec across = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{all}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TimeSeriesJobSpec inside = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{in}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TSJobResultsSpaceStats v2 = v2Statistics(d, across, null, 1000);
        assertSameStatistics(rpcStatistics(d, inside, null), v2, 0, 0, "P-4 = RPC over the in-domain elements");
        TSJobResultsSpaceStats rpcAcross = rpcStatistics(d, across, null);
        assertFalse(bitEqual(rpcAcross.getUnweightedMean()[0], v2.getUnweightedMean()[0]),
                "negative control: RPC's mean over every element is not P-4's");
        assertFalse(bitEqual(rpcAcross.getTotalSpace(), v2.getTotalSpace()), "nor its region size");
    }

    /**
     * TS-7 difference (2): NaN at some elements (an output function that is NaN where x is below the middle). P-4's min
     * and max are NaN at every time; RPC's skip the NaN; the means and sums, NaN in both, agree.
     */
    @Test
    public void nanMakesMinAndMaxNaN() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        DataIdentifier v = d.stored(VariableType.VOLUME).get(0);
        double middle = d.mesh().getCoordinateFromVolumeIndex(d.mesh().getNumVolumeElements() / 2).getX();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("halfnan", "1e300 * (x > " + middle + ") * 1e300 - 1e300 * (x > " + middle + ") * 1e300 + "
                        + v.getName(), null, VariableType.VOLUME)});
        BitSet all = new BitSet();
        all.set(0, d.mesh().getNumVolumeElements());
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{"halfnan"}, new BitSet[]{all}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TSJobResultsSpaceStats rpc = rpcStatistics(d, spec, context);
        TSJobResultsSpaceStats v2 = v2Statistics(d, spec, context, 1000);
        for (int t = 0; t < rpc.getTimes().length; t++) {
            assertTrue(Double.isNaN(v2.getMinimums()[0][t]) && Double.isNaN(v2.getMaximums()[0][t]), "P-4: NaN at " + t);
            assertFalse(Double.isNaN(rpc.getMinimums()[0][t]) || Double.isNaN(rpc.getMaximums()[0][t]),
                    "negative control: RPC skips NaN at " + t);
        }
        assertBitEqual(rpc.getUnweightedMean()[0], v2.getUnweightedMean()[0], "mean (NaN in both)");
        assertBitEqual(rpc.getUnweightedSum()[0], v2.getUnweightedSum()[0], "sum (NaN in both)");
    }

    /**
     * TS-7 difference (3): several regions of different sizes in one request (C5, C7). P-4's statistics of each are its
     * own, as if asked alone; the first region's agree with RPC's in the same request, a later one's may not.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void severalRegionsAreEachTheirOwn(DataFixtures.Fixture f) throws Exception {
        Dataset d = open(f);
        DataIdentifier a = d.firstStored();
        List<DataIdentifier> same = d.stored(a.getVariableType());
        DataIdentifier b = same.get(same.size() - 1);
        int size = d.sizeOf(a);
        BitSet inA = new BitSet();
        inA.set(0, size);
        inA.andNot(outside(d, a.getName(), null));
        BitSet inB = new BitSet();
        inB.set(0, size);
        inB.andNot(outside(d, b.getName(), null));
        // a small region of a's domain and a larger one of b's: the indexed path (under 20 % and 10,000 indices)
        BitSet ra = new BitSet();
        for (int i = inA.nextSetBit(0), n = 0; i >= 0 && n < Math.max(1, size / 40); i = inA.nextSetBit(i + 1), n++) {
            ra.set(i);
        }
        BitSet rb = new BitSet();
        for (int i = inB.nextSetBit(0), n = 0; i >= 0 && n < Math.max(2, size / 12); i = inB.nextSetBit(i + 1), n++) {
            rb.set(i);
        }
        String[] names = {a.getName(), b.getName()};
        TimeSeriesJobSpec both = new TimeSeriesJobSpec(names, new BitSet[]{ra, rb}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TSJobResultsSpaceStats v2 = v2Statistics(d, both, null, 1000);
        for (int r = 0; r < 2; r++) {
            TimeSeriesJobSpec alone = new TimeSeriesJobSpec(new String[]{names[r]}, new BitSet[]{r == 0 ? ra : rb},
                    d.times()[0], 1, d.times()[d.times().length - 1], true, false, JOB);
            assertSameStatistics(rpcStatistics(d, alone, null), v2, 0, r, f + " region " + r + " as if alone");
        }
        // RPC's answer to the same request: it fails outright when the regions differ in length (a later region read
        // with the first one's arrays), or answers a later region with the first one's weights
        TSJobResultsSpaceStats rpc;
        try {
            rpc = rpcStatistics(d, both, null);
        } catch (org.vcell.util.DataAccessException e) {
            assertTrue(e.getMessage().contains("out of bounds"), f + ": RPC's failure is its index bug: " + e.getMessage());
            return;
        }
        assertSameStatistics(rpc, v2, 0, 0, f + " region 0 agrees with RPC in the same request");
        if (rpc.getWeightedMean() != null && ra.cardinality() != rb.cardinality()) {
            assertFalse(bitEqual(rpc.getTotalSpace(), v2.getTotalSpace()),
                    f + ": negative control, RPC's region sizes in one request are not each region's own");
        }
    }

    // ------------------------------------------------------------------ line scans (D4, TS-4)

    /**
     * A polyline as a volume selection, sampled on the client's mesh, its values from {@code getLineScanValues}: RPC
     * {@code getLineScan}'s {@code PlotData}, distances and values, for every stored volume variable and a function.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    public void lineScansAreRpcs(DataFixtures.Fixture f) throws Exception {
        Dataset d = open(f);
        org.junit.jupiter.api.Assumptions.assumeFalse(d.stored(VariableType.VOLUME).isEmpty(), f + " has no volume variable");
        CartesianMesh mesh = d.mesh();
        Coordinate first = mesh.getCoordinateFromVolumeIndex(0);
        Coordinate lastC = mesh.getCoordinateFromVolumeIndex(mesh.getNumVolumeElements() - 1);
        Coordinate mid = new Coordinate((first.getX() + lastC.getX()) / 2, lastC.getY(), (first.getZ() + lastC.getZ()) / 2);
        DataIdentifier v = d.stored(VariableType.VOLUME).get(0);
        String domain = v.getDomain() == null ? null : v.getDomain().getName();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("lf", v.getName() + " * 3 - x", domain, VariableType.VOLUME)});
        double time = d.times()[d.times().length - 1];
        for (String name : new String[]{v.getName(), "lf"}) {
            SpatialSelectionVolume selection = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(
                    new Coordinate[]{first, mid, lastC})), VariableType.VOLUME, mesh);
            PlotData rpc = DataFixtures.overRpc(d.server().rpc().getLineScan(context, DataFixtures.OWNER, d.server().id(),
                    name, time, selection));
            // the facade: sample on its mesh, send indexes and crossings
            SpatialSelection.SSHelper h = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(
                    new Coordinate[]{first, mid, lastC})), VariableType.VOLUME, mesh).getIndexSamples(0, 1);
            LineScanMapper.checkSelection(VariableType.VOLUME, h.getVariableType());
            var q = LineScanMapper.toQuery("0", d.times().length - 1, name, true, h, TimeSeriesMapper.functionsOf(context));
            assertEquals(List.of(), LineScanMapper.validateQuery(q));
            double[] values = d.controller().getLineScanValues(context, d.server().id(), name, time,
                    LineScanMapper.volumeSelection(q), LineScanMapper.selectionType(VariableKind.VOLUME),
                    LineScanMapper.sampledIndexes(q), LineScanMapper.crossings(q));
            assertNotNull(values);
            assertBitEqual(rpc.getIndependent(), h.getWorldCoordinateLengths(), f + " " + name + " distances");
            assertBitEqual(rpc.getDependent(), values, f + " " + name + " values");
        }
    }

    /** No crossings on a membrane-free mesh: the query leaves them out, as RPC's sampler gives none. */
    @Test
    public void noCrossingsWhereNoMembranes() throws Exception {
        Dataset d = open(DataFixtures.FV_2D_101);
        SpatialSelection.SSHelper h = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(new Coordinate[]{
                d.mesh().getCoordinateFromVolumeIndex(0), d.mesh().getCoordinateFromVolumeIndex(100)})),
                VariableType.VOLUME, d.mesh()).getIndexSamples(0, 1);
        var q = LineScanMapper.toQuery("0", 0, "x", true, h, null);
        if (h.getMembraneIndexesInOut() == null || Arrays.stream(h.getMembraneIndexesInOut()).allMatch(c -> c < 0)) {
            assertTrue(q.samples().crossingMembraneIndices() == null
                    || q.samples().crossingMembraneIndices().stream().allMatch(c -> c < 0));
        }
        assertNull(q.functions());
        assertArrayEquals(h.getSampledIndexes(), LineScanMapper.sampledIndexes(q));
    }


    // ------------------------------------------------------------------ Chombo (FM-8) and moving boundary (design §0.1 (a))

    /** Every 7th element of each stored volume variable: the indexed path (under 20 %), where RPC keeps the sentinel. */
    static TimeSeriesJobSpec sparse(Dataset d, List<DataIdentifier> variables, int start, int step) {
        String[] names = variables.stream().map(DataIdentifier::getName).toArray(String[]::new);
        int[][] lists = variables.stream().map(v -> every(d.sizeOf(v), 7, 0)).toArray(int[][]::new);
        return new TimeSeriesJobSpec(names, lists, null, d.times()[start], step, d.times()[d.times().length - 1], JOB);
    }

    /**
     * Chombo, values: v2 is the field values (D15, the sentinel NaN) at every point and time, in every windowing; RPC's
     * indexed read returns the sentinel itself there (TS-7 difference, RPC inconsistent with its own D15) and equals v2
     * everywhere else. Negative control: RPC does return the raw sentinel on this fixture.
     */
    @Test
    public void chomboValuesAreTheFieldsWithTheSentinelNaN() throws Exception {
        Dataset d = open(DataFixtures.CHOMBO);
        List<DataIdentifier> variables = d.stored(VariableType.VOLUME);
        TimeSeriesJobSpec spec = sparse(d, variables, 0, 1);
        TSJobResultsNoStats rpc = rpcValues(d, spec, null);
        int sentinels = 0;
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        for (int window : new int[]{1000, 2}) {
            TSJobResultsNoStats v2 = v2Values(d, spec, null, window);
            assertBitEqual(rpc.getTimes(), v2.getTimes(), "times");
            for (int v = 0; v < variables.size(); v++) {
                String name = variables.get(v).getName();
                int[] list = spec.getIndices()[v];
                double[][] e = rpc.getTimesAndValues(v);
                double[][] a = v2.getTimesAndValues(v);
                for (int t = 0; t < v2.getTimes().length; t++) {
                    double[] field = d.controller().getSimDataBlock(none, d.server().id(), name, v2.getTimes()[t]).getData();
                    for (int p = 0; p < list.length; p++) {
                        String what = name + " point " + p + " time " + t + " windows of " + window;
                        assertEquals(Double.doubleToLongBits(field[list[p]]), Double.doubleToLongBits(a[p + 1][t]), what + ": the field");
                        if (e[p + 1][t] == DataSetControllerImpl.CHOMBO_SENTINEL) {
                            assertTrue(Double.isNaN(a[p + 1][t]), what + ": the sentinel is NaN");
                            sentinels++;
                        } else {
                            assertEquals(Double.doubleToLongBits(e[p + 1][t]), Double.doubleToLongBits(a[p + 1][t]), what + ": RPC's");
                        }
                    }
                }
            }
        }
        assertTrue(sentinels > 0, "negative control: RPC returns the raw sentinel on this fixture");
    }

    /**
     * Chombo, region statistics: the sentinel elements are missing (left out, counted in missingCount), so v2's
     * statistics of a region are RPC's of its elements that hold values. The sentinel elements are the same at every
     * time (the embedded boundary does not move), which is what lets the server read them once. Negative control: RPC's
     * statistics of the same region, sentinel elements included, differ.
     */
    @Test
    public void chomboStatisticsLeaveOutTheSentinel() throws Exception {
        Dataset d = open(DataFixtures.CHOMBO);
        DataIdentifier v = d.firstStored();
        int size = d.sizeOf(v);
        BitSet sentinel = FieldValuesMapper.chomboSentinel(stored(d, v.getName(), d.times()[0]));
        assertTrue(sentinel.cardinality() > 0 && sentinel.cardinality() < size, "the fixture has sentinel elements");
        for (double t : d.times()) {
            assertEquals(sentinel, FieldValuesMapper.chomboSentinel(stored(d, v.getName(), t)), "the same sentinel at " + t);
        }
        // a sparse region, so RPC reads it indexed (the sentinel raw) as the desktop's small ROIs are
        BitSet roi = new BitSet();
        for (int i : every(size, 7, 0)) {
            roi.set(i);
        }
        BitSet held = (BitSet) roi.clone();
        held.andNot(sentinel);
        assertTrue(held.cardinality() < roi.cardinality(), "the region has sentinel elements");
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{roi}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TimeSeriesJobSpec heldOnly = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{held}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        TSJobResultsSpaceStats rpcHeld = rpcStatistics(d, heldOnly, null);
        for (int window : new int[]{1000, 3}) {
            assertSameStatistics(rpcHeld, v2Statistics(d, spec, null, window), 0, 0, "chombo region, windows of " + window);
        }
        TSJobResultsSpaceStats rpcAll = rpcStatistics(d, spec, null);
        assertFalse(bitEqual(rpcAll.getUnweightedSum()[0], rpcHeld.getUnweightedSum()[0]),
                "negative control: RPC sums the sentinel elements in");
    }

    /** Chombo, line scans: RPC's (which already turns NaN into 0), on an axis-aligned line through the middle. */
    @Test
    public void chomboLineScansAreRpcs() throws Exception {
        Dataset d = open(DataFixtures.CHOMBO);
        CartesianMesh mesh = d.mesh();
        Coordinate a = mesh.getCoordinateFromVolumeIndex(0);
        Coordinate b = mesh.getCoordinateFromVolumeIndex(mesh.getNumVolumeElements() - 1);
        double y = (a.getY() + b.getY()) / 2 + 1e-3;
        double z = (a.getZ() + b.getZ()) / 2 + 1e-3;
        Coordinate[] line = {new Coordinate(a.getX(), y, z), new Coordinate(b.getX(), y, z)};
        for (DataIdentifier v : d.stored(VariableType.VOLUME)) {
            for (double time : new double[]{d.times()[0], d.times()[d.times().length - 1]}) {
                PlotData rpc = DataFixtures.overRpc(d.server().rpc().getLineScan(null, DataFixtures.OWNER, d.server().id(),
                        v.getName(), time, new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(line)),
                                VariableType.VOLUME, mesh)));
                double[] values = v2LineScan(d, v.getName(), time, line);
                assertBitEqual(rpc.getDependent(), values, "chombo " + v.getName() + " at " + time);
            }
        }
    }

    /** The facade's sampling and the server's {@code getLineScanValues}, as {@link #lineScansAreRpcs} runs them. */
    static double[] v2LineScan(Dataset d, String name, double time, Coordinate[] line) throws Exception {
        SpatialSelection.SSHelper h = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(line)),
                VariableType.VOLUME, d.mesh()).getIndexSamples(0, 1);
        int timeIndex = d.timeList().indexOf(time);
        var q = LineScanMapper.toQuery("0", timeIndex, name, true, h, List.of());
        assertEquals(List.of(), LineScanMapper.validateQuery(q));
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        return d.controller().getLineScanValues(none, d.server().id(), name, time, LineScanMapper.volumeSelection(q),
                LineScanMapper.selectionType(VariableKind.VOLUME), LineScanMapper.sampledIndexes(q), LineScanMapper.crossings(q));
    }

    /**
     * Moving boundary: RPC's D16 fails for it whenever it reads indexed, below a fifth of the mesh
     * (SimulationData.getSimDataTimeSeries0 opens the results by a bare file name), the negative control here; above
     * that RPC reads whole blocks and answers, and v2 equals it. v2 reads it a whole block at a time: its values are the field values at
     * every point and time, in every windowing; its statistics are those of the field values.
     */
    @Test
    public void movingBoundaryIsServedWhereRpcFails() throws Exception {
        Dataset d = open(DataFixtures.MOVING_BOUNDARY);
        List<DataIdentifier> variables = d.stored(VariableType.VOLUME);
        assertFalse(variables.isEmpty(), "MB has volume variables");
        TimeSeriesJobSpec spec = sparse(d, variables, Math.min(1, d.times().length - 1), 1);
        org.vcell.util.DataAccessException rpcFails = assertThrows(org.vcell.util.DataAccessException.class,
                () -> rpcValues(d, spec, null));
        assertTrue(rpcFails.getMessage().contains("No such file"), rpcFails.getMessage());
        OutputContext none = new OutputContext(new AnnotatedFunction[0]);
        TSJobResultsNoStats whole = null;
        for (int window : new int[]{1000, 2}) {
            TSJobResultsNoStats v2 = v2Values(d, spec, null, window);
            for (int v = 0; v < variables.size(); v++) {
                int[] list = spec.getIndices()[v];
                double[][] a = v2.getTimesAndValues(v);
                for (int t = 0; t < v2.getTimes().length; t++) {
                    double[] field = d.controller().getSimDataBlock(none, d.server().id(), variables.get(v).getName(),
                            v2.getTimes()[t]).getData();
                    for (int p = 0; p < list.length; p++) {
                        assertEquals(Double.doubleToLongBits(field[list[p]]), Double.doubleToLongBits(a[p + 1][t]),
                                "MB " + variables.get(v).getName() + " point " + p + " time " + t + " windows of " + window);
                    }
                }
            }
            if (whole == null) {
                whole = v2;
            } else {
                for (int v = 0; v < variables.size(); v++) {
                    for (int p = 0; p < whole.getTimesAndValues(v).length; p++) {
                        assertBitEqual(whole.getTimesAndValues(v)[p], v2.getTimesAndValues(v)[p], "windows equal whole");
                    }
                }
            }
        }
        // statistics: those of the field values over the region (unweighted ones computed here)
        DataIdentifier v = variables.get(0);
        BitSet roi = new BitSet();
        for (int i : every(d.sizeOf(v), 5, 0)) {
            roi.set(i);
        }
        roi.andNot(outside(d, v.getName(), null));
        TimeSeriesJobSpec stats = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{roi}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        // over a fifth of the mesh RPC reads whole blocks too, and answers: v2 is its answer bit for bit
        TSJobResultsSpaceStats s = v2Statistics(d, stats, null, 1000);
        assertSameStatistics(rpcStatistics(d, stats, null), s, 0, 0, "MB statistics of a large region");
        // a small region RPC reads indexed, and fails
        BitSet small = new BitSet();
        for (int i : every(d.sizeOf(v), 9, 0)) {
            small.set(i);
        }
        small.andNot(outside(d, v.getName(), null));
        TimeSeriesJobSpec smallStats = new TimeSeriesJobSpec(new String[]{v.getName()}, new BitSet[]{small}, d.times()[0], 1,
                d.times()[d.times().length - 1], true, false, JOB);
        assertThrows(org.vcell.util.DataAccessException.class, () -> rpcStatistics(d, smallStats, null),
                "RPC fails for a small region");
        v2Statistics(d, smallStats, null, 1000);
        for (int t = 0; t < d.times().length; t++) {
            double[] field = d.controller().getSimDataBlock(none, d.server().id(), v.getName(), d.times()[t]).getData();
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY, sum = 0;
            for (int i = roi.nextSetBit(0); i >= 0; i = roi.nextSetBit(i + 1)) {
                min = Math.min(min, field[i]);
                max = Math.max(max, field[i]);
                sum += field[i];
            }
            assertEquals(min, s.getMinimums()[0][t], 0.0, "min at " + t);
            assertEquals(max, s.getMaximums()[0][t], 0.0, "max at " + t);
            assertEquals(sum, s.getUnweightedSum()[0][t], Math.abs(sum) * 1e-12, "sum at " + t);
        }
        // line scans: RPC's D4 reads a whole block and works; v2 equals it and the field values
        CartesianMesh mesh = d.mesh();
        Coordinate a = mesh.getCoordinateFromVolumeIndex(0);
        Coordinate b = mesh.getCoordinateFromVolumeIndex(mesh.getNumVolumeElements() - 1);
        double y = (a.getY() + b.getY()) / 2 + 1e-3;
        Coordinate[] line = {new Coordinate(a.getX(), y, a.getZ()), new Coordinate(b.getX(), y, a.getZ())};
        double time = d.times()[d.times().length - 1];
        PlotData rpcScan = DataFixtures.overRpc(d.server().rpc().getLineScan(null, DataFixtures.OWNER, d.server().id(),
                v.getName(), time, new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(line)), VariableType.VOLUME, mesh)));
        double[] scan = v2LineScan(d, v.getName(), time, line);
        assertBitEqual(rpcScan.getDependent(), scan, "MB line scan: RPC's (D4 reads a whole block)");
        SpatialSelection.SSHelper h = new SpatialSelectionVolume(new CurveSelectionInfo(new PolyLine(line)),
                VariableType.VOLUME, mesh).getIndexSamples(0, 1);
        double[] field = d.controller().getSimDataBlock(none, d.server().id(), v.getName(), time).getData();
        for (int i = 0; i < scan.length; i++) {
            assertEquals(Double.doubleToLongBits(field[h.getSampledIndexes()[i]]), Double.doubleToLongBits(scan[i]), "sample " + i);
        }
    }

    /**
     * Chombo functions (review of the Chombo/MB follow-up, finding 1): a stored function of the sentinel (J_flux0 =
     * 2*(RanC_cyt - RanC_nuc), 2*(S-S) = 0 on the indexed path) and a desktop function are their field values (D15),
     * NaN where their arguments have no value, on a sparse request RPC reads indexed. Negative control: RPC's are not
     * (a plausible 0.0 or an infinity there). Their region statistics leave the NaN elements out (missing).
     */
    @Test
    public void chomboFunctionsAreTheirFieldValues() throws Exception {
        Dataset d = open(DataFixtures.CHOMBO);
        DataIdentifier stored = d.firstStored();
        String domain = stored.getDomain() == null ? null : stored.getDomain().getName();
        OutputContext context = new OutputContext(new AnnotatedFunction[]{
                function("twice", stored.getName() + " * 2", domain, VariableType.VOLUME)});
        List<String> names = new ArrayList<>();
        for (DataIdentifier di : d.identifiers()) {
            if (di.isFunction() && di.getVariableType().equals(VariableType.VOLUME)) {
                names.add(di.getName());
            }
        }
        names.add("twice");
        boolean rpcDiffers = false;
        for (String name : names) {
            int size = d.mesh().getNumVolumeElements();
            TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{name}, new int[][]{every(size, 7, 0)}, null,
                    d.times()[0], 1, d.times()[d.times().length - 1], JOB);
            TSJobResultsNoStats v2 = v2Values(d, spec, context, 1000);
            TSJobResultsNoStats rpc = rpcValues(d, spec, context);
            int[] list = spec.getIndices()[0];
            for (int t = 0; t < v2.getTimes().length; t++) {
                double[] field = d.controller().getSimDataBlock(context, d.server().id(), name, v2.getTimes()[t]).getData();
                for (int p = 0; p < list.length; p++) {
                    assertEquals(Double.doubleToLongBits(field[list[p]]), Double.doubleToLongBits(v2.getTimesAndValues(0)[p + 1][t]),
                            name + " point " + p + " time " + t);
                    rpcDiffers |= Double.doubleToLongBits(field[list[p]]) != Double.doubleToLongBits(rpc.getTimesAndValues(0)[p + 1][t]);
                }
            }
            // statistics: the elements with a value, as the server masks them
            BitSet roi = new BitSet();
            for (int i : list) {
                roi.set(i);
            }
            BitSet held = (BitSet) roi.clone();
            held.andNot(outside(d, name, context));
            if (held.isEmpty()) {
                continue;
            }
            TimeSeriesJobSpec stats = new TimeSeriesJobSpec(new String[]{name}, new BitSet[]{roi}, d.times()[0], 1,
                    d.times()[d.times().length - 1], true, false, JOB);
            TSJobResultsSpaceStats s = v2Statistics(d, stats, context, 1000);
            for (int t = 0; t < d.times().length; t++) {
                double[] field = d.controller().getSimDataBlock(context, d.server().id(), name, d.times()[t]).getData();
                double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
                for (int i = held.nextSetBit(0); i >= 0; i = held.nextSetBit(i + 1)) {
                    min = Math.min(min, field[i]);
                    max = Math.max(max, field[i]);
                }
                assertEquals(min, s.getMinimums()[0][t], 0.0, name + " min at " + t);
                assertEquals(max, s.getMaximums()[0][t], 0.0, name + " max at " + t);
            }
        }
        assertTrue(rpcDiffers, "negative control: RPC's indexed read of a Chombo function is not its field values");
    }
}
