package org.vcell.api.mapping.data;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.vcell.api.dto.data.ElementRanges;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.IndexPoints;
import org.vcell.api.dto.data.LineScanQuery;
import org.vcell.api.dto.data.LineScanSelection;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.RegionStatisticsRequest;
import org.vcell.api.dto.data.RegionStatisticsValues;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.data.TimeSeriesRequest;
import org.vcell.api.dto.data.TimeSeriesValues;
import org.vcell.api.dto.data.TimeWindow;
import org.vcell.api.dto.data.UnknownPointSpec;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.events.WireJson;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

import cbit.vcell.math.VariableType;

/**
 * The time-series mappers without data (docs/api-v2-time-series-design.md §3, §4.1, build step 3): the queries' checks
 * with their codes, windows to time indexes and back from RPC's times, element ranges keeping order and repeats, P-4's
 * domain rule, the answers through Arrow and back (NaN and infinities, absent weights, row counts), windows split and
 * joined exactly, and an answer back to the {@code TSJobResults*} RPC returned. Each rule has a negative control.
 */
@Tag("Fast")
@ResourceLock("arrowAllocator")
public class TimeSeriesMapperTest {

    static final TimeWindow ALL = new TimeWindow(0, 4, 1);

    static TimeSeriesQuery query(TimeWindow w, TimeSeriesRequest... series) {
        return new TimeSeriesQuery("0", w, List.of(series), null);
    }

    static TimeSeriesRequest series(String variable, Integer... indices) {
        return new TimeSeriesRequest(variable, new IndexPoints(Arrays.asList(indices)));
    }

    static List<String> codes(List<FieldError> errors) {
        return errors.stream().map(e -> e.field() + ":" + e.code()).toList();
    }

    static byte[] bytes(ArrowStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream.writeTo(out);
        return out.toByteArray();
    }

    static void assertBitEqual(List<Double> expected, List<Double> actual, String what) {
        assertEquals(expected.size(), actual.size(), what + ": size");
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(Double.doubleToRawLongBits(expected.get(i)), Double.doubleToRawLongBits(actual.get(i)),
                    what + "[" + i + "]: " + expected.get(i) + " vs " + actual.get(i));
        }
    }

    // ------------------------------------------------------------------ the body's checks

    @Test
    public void aValidQueryHasNoErrors() {
        assertEquals(List.of(), TimeSeriesMapper.validateQuery(query(ALL, series("C", 0, 1, 2))));
    }

    @Test
    public void theBodyIsCheckedField_byField() {
        assertEquals(List.of("meshId:required", "window:required", "series:required"),
                codes(TimeSeriesMapper.validateQuery(new TimeSeriesQuery(null, null, List.of(), null))));
        assertEquals(List.of("window.toTimeIndex:out-of-range"),
                codes(TimeSeriesMapper.validateQuery(query(new TimeWindow(3, 2, 1), series("C", 0)))));
        assertEquals(List.of("window.every:invalid-value"),
                codes(TimeSeriesMapper.validateQuery(query(new TimeWindow(0, 2, 0), series("C", 0)))));
        assertEquals(List.of("series[0].points.indices[1]:invalid-value"),
                codes(TimeSeriesMapper.validateQuery(query(ALL, series("C", 0, -1)))));
        assertEquals(List.of("series[0].points.kind:invalid-value"),
                codes(TimeSeriesMapper.validateQuery(query(ALL, new TimeSeriesRequest("C", new UnknownPointSpec("line"))))));
        // crossings: one series only, one per index
        TimeSeriesRequest crossed = new TimeSeriesRequest("C", new IndexPoints(IndexPoints.KIND, List.of(0, 1), List.of(-1, 3)));
        assertEquals(List.of(), TimeSeriesMapper.validateQuery(query(ALL, crossed)));
        assertEquals(List.of("series[0].points.crossingMembraneIndices:invalid-value",
                        "series[1].points.crossingMembraneIndices:invalid-value"),
                codes(TimeSeriesMapper.validateQuery(query(ALL, crossed, crossed))));
        assertEquals(List.of("series[0].points.crossingMembraneIndices:invalid-value"), codes(TimeSeriesMapper.validateQuery(
                query(ALL, new TimeSeriesRequest("C", new IndexPoints(IndexPoints.KIND, List.of(0, 1), List.of(-1)))))));
    }

    @Test
    public void theRequestCapsAreTooMany() {
        TimeSeriesRequest[] many = new TimeSeriesRequest[TimeSeriesMapper.MAX_SERIES + 1];
        Arrays.fill(many, series("C", 0));
        assertEquals(List.of("series:too-many"), codes(TimeSeriesMapper.validateQuery(query(ALL, many))));
        // negative control: at the limit
        assertEquals(List.of(), TimeSeriesMapper.validateQuery(query(ALL, Arrays.copyOf(many, TimeSeriesMapper.MAX_SERIES))));
        List<Integer> points = Collections.nCopies(TimeSeriesMapper.MAX_POINTS + 1, 0);
        assertEquals(List.of("series[0].points.indices:too-many"), codes(TimeSeriesMapper.validateQuery(
                query(ALL, new TimeSeriesRequest("C", new IndexPoints(points))))));
        assertEquals(List.of(), TimeSeriesMapper.validateQuery(
                query(ALL, new TimeSeriesRequest("C", new IndexPoints(points.subList(1, points.size()))))));
    }

    @Test
    public void regionsAreRangePairs() {
        RegionStatisticsQuery ok = new RegionStatisticsQuery("0", ALL, List.of(new RegionStatisticsRequest("C",
                new ElementRanges(ElementRanges.KIND, List.of(List.of(0, 3), List.of(7, 7))))), null);
        assertEquals(List.of(), TimeSeriesMapper.validateQuery(ok));
        RegionStatisticsQuery backwards = new RegionStatisticsQuery("0", ALL, List.of(new RegionStatisticsRequest("C",
                new ElementRanges(ElementRanges.KIND, List.of(List.of(3, 0))))), null);
        assertEquals(List.of("regions[0].region.ranges[0]:invalid-value"), codes(TimeSeriesMapper.validateQuery(backwards)));
        RegionStatisticsQuery triple = new RegionStatisticsQuery("0", ALL, List.of(new RegionStatisticsRequest("C",
                new ElementRanges(ElementRanges.KIND, List.of(List.of(0, 1, 2))))), null);
        assertEquals(List.of("regions[0].region.ranges[0]:invalid-value"), codes(TimeSeriesMapper.validateQuery(triple)));
    }

    @Test
    public void functionsAreCheckedAsForFieldValues() {
        TimeSeriesQuery q = new TimeSeriesQuery("0", ALL, List.of(series("f", 0)),
                List.of(new FunctionDefinition("f", "C *")));
        assertEquals(List.of("functions[0].expression:expression-rejected"), codes(TimeSeriesMapper.validateQuery(q)));
    }

    @Test
    public void lineScanBodies() {
        IndexPoints samples = new IndexPoints(IndexPoints.KIND, List.of(0, 1, 2), List.of(-1, 4, -1));
        assertEquals(List.of(), LineScanMapper.validateQuery(new LineScanQuery("0", 1, "C", LineScanSelection.VOLUME, samples, null)));
        assertEquals(List.of("samples.crossingMembraneIndices:invalid-value"), codes(LineScanMapper.validateQuery(
                new LineScanQuery("0", 1, "C", LineScanSelection.MEMBRANE, samples, null))));
        assertEquals(List.of("selection:invalid-value"), codes(LineScanMapper.validateQuery(
                new LineScanQuery("0", 1, "C", LineScanSelection.UNKNOWN, samples, null))));
        assertEquals(List.of("timeIndex:required", "variable:required", "selection:required", "samples:required"),
                codes(LineScanMapper.validateQuery(new LineScanQuery("0", null, null, null, null, null))));
    }

    @Test
    public void unknownKindsAreReadAsUnknown() throws Exception {
        TimeSeriesQuery q = WireJson.MAPPER.readValue("{\"meshId\":\"0\",\"window\":{\"fromTimeIndex\":0,\"toTimeIndex\":1},"
                + "\"series\":[{\"variable\":\"C\",\"points\":{\"kind\":\"coordinates\",\"xyz\":[1,2,3]}}]}", TimeSeriesQuery.class);
        assertTrue(q.series().get(0).points() instanceof UnknownPointSpec);
        assertEquals(List.of("series[0].points.kind:invalid-value"), codes(TimeSeriesMapper.validateQuery(q)));
        LineScanQuery l = WireJson.MAPPER.readValue("{\"meshId\":\"0\",\"timeIndex\":0,\"variable\":\"C\","
                + "\"selection\":\"contour\",\"samples\":{\"kind\":\"indices\",\"indices\":[0]}}", LineScanQuery.class);
        assertEquals(LineScanSelection.UNKNOWN, l.selection());
    }

    // ------------------------------------------------------------------ windows, ranges, domains

    @Test
    public void windowsSelectAlignedIndexes() {
        assertArrayEquals(new int[]{2, 5, 8}, TimeSeriesMapper.timeIndexes(new TimeWindow(2, 9, 3)));
        assertArrayEquals(new int[]{4}, TimeSeriesMapper.timeIndexes(new TimeWindow(4, 4, null)));
    }

    @Test
    public void rpcTimesMapToTheWindowRpcSelects() {
        double[] times = {0, 0.1, 0.2, 0.30000000000000004, 0.4, 0.5};
        assertEquals(new TimeWindow(1, 5, 2), TimeSeriesMapper.windowOf(spec(0.1, 2, 0.55), times));
        assertEquals(new TimeWindow(1, 3, 2), TimeSeriesMapper.windowOf(spec(0.1, 2, 0.45), times));
        assertEquals(new TimeWindow(2, 2, 1), TimeSeriesMapper.windowOf(spec(0.2, 0, 0.5), times), "step 0: the start alone");
        // RPC compares the start time with ==: 0.3 is not the saved 0.30000000000000004
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> TimeSeriesMapper.windowOf(spec(0.3, 1, 0.5), times));
        assertEquals("Couldn't find startTime 0.3", e.getMessage());
    }

    static TimeSeriesJobSpec spec(double start, int step, double end) {
        return new TimeSeriesJobSpec(new String[]{"C"}, new int[][]{{0}}, null, start, step, end,
                VCDataJobID.createVCDataJobID(new User("u", new KeyValue("1")), false));
    }

    @Test
    public void rangesKeepOrderAndRepeats() {
        int[] indices = {5, 6, 7, 2, 3, 3, 9, 0};
        List<List<Integer>> ranges = TimeSeriesMapper.ranges(indices);
        assertEquals(List.of(List.of(5, 7), List.of(2, 3), List.of(3, 3), List.of(9, 9), List.of(0, 0)), ranges);
        assertArrayEquals(indices, TimeSeriesMapper.indices(new ElementRanges(ElementRanges.KIND, ranges)));
        assertEquals(8, TimeSeriesMapper.elementCount(new ElementRanges(ElementRanges.KIND, ranges)));
    }

    @Test
    public void roiSetsBecomeTheirBitsAscending() {
        BitSet roi = new BitSet();
        roi.set(3, 9);
        roi.set(20);
        TimeSeriesJobSpec spec = new TimeSeriesJobSpec(new String[]{"C"}, new BitSet[]{roi}, 0, 1, 1, true, false,
                VCDataJobID.createVCDataJobID(new User("u", new KeyValue("1")), false));
        assertArrayEquals(new int[]{3, 4, 5, 6, 7, 8, 20}, TimeSeriesMapper.indicesOf(spec)[0]);
        assertNull(spec.getIndices(), "the caller's request is not changed");
        assertEquals(List.of(List.of(3, 8), List.of(20, 20)), TimeSeriesMapper.ranges(TimeSeriesMapper.indicesOf(spec)[0]));
    }

    @Test
    public void p4KeepsOnlyTheVariablesDomain() {
        BitSet outside = new BitSet();
        outside.set(2);
        outside.set(5);
        assertArrayEquals(new int[]{1, 3, 1, 6}, TimeSeriesMapper.inDomain(new int[]{1, 2, 3, 5, 1, 6}, outside));
        int[] all = {4, 1};
        assertTrue(all == TimeSeriesMapper.inDomain(all, new BitSet()), "nothing outside: the indexes as given");
    }

    @Test
    public void slicesJoinToTheWindow() {
        TimeWindow w = new TimeWindow(1, 20, 3);   // 1, 4, ..., 19: 7 times
        List<TimeWindow> slices = TimeSeriesMapper.slices(w, 3);
        assertEquals(List.of(new TimeWindow(1, 7, 3), new TimeWindow(10, 16, 3), new TimeWindow(19, 19, 3)), slices);
        List<Integer> joined = new ArrayList<>();
        for (TimeWindow s : slices) {
            for (int i : TimeSeriesMapper.timeIndexes(s)) {
                joined.add(i);
            }
        }
        assertEquals(Arrays.stream(TimeSeriesMapper.timeIndexes(w)).boxed().toList(), joined);
        assertEquals(List.of(new TimeWindow(1, 19, 3)),
                TimeSeriesMapper.slices(new TimeWindow(1, 19, 3), 100));
    }

    // ------------------------------------------------------------------ answers through Arrow and back to RPC's

    static final List<Double> ODD = List.of(1.5, Double.NaN, Double.POSITIVE_INFINITY, -0.0, Double.NEGATIVE_INFINITY,
            Double.MIN_VALUE, 0.30000000000000004, -7.0);

    static TimeSeries timeSeries() {
        // two series, 2 points x 4 times and 1 point x 4 times
        List<Double> a = new ArrayList<>(ODD);
        List<Double> b = List.of(10.0, 11.0, 12.0, 13.0);
        return new TimeSeries("0", List.of(0, 2, 4, 6), List.of(0.0, 0.2, 0.4, 0.6000000000000001),
                List.of(new TimeSeriesValues("C", VariableKind.VOLUME, 2, a), new TimeSeriesValues("M", VariableKind.MEMBRANE, 1, b)));
    }

    @Test
    public void timeSeriesThroughArrow() throws Exception {
        TimeSeries ts = timeSeries();
        for (int batch : new int[]{1, 3, 1000}) {
            TimeSeries back = TimeSeriesMapper.timeSeriesFromArrow(new ByteArrayInputStream(bytes(TimeSeriesMapper.toArrow(ts, batch))));
            assertEquals(ts.meshId(), back.meshId());
            assertEquals(ts.timeIndexes(), back.timeIndexes());
            assertBitEqual(ts.times(), back.times(), "times");
            for (int s = 0; s < 2; s++) {
                assertEquals(ts.series().get(s).variable(), back.series().get(s).variable());
                assertEquals(ts.series().get(s).kind(), back.series().get(s).kind());
                assertEquals(ts.series().get(s).pointCount(), back.series().get(s).pointCount());
                assertBitEqual(ts.series().get(s).values(), back.series().get(s).values(), "series " + s + ", batch " + batch);
            }
        }
    }

    @Test
    public void aTruncatedTimeSeriesStreamIsRefused() throws Exception {
        byte[] whole = bytes(TimeSeriesMapper.toArrow(timeSeries(), 4));
        byte[] cut = Arrays.copyOf(whole, whole.length - 200);
        assertThrows(IOException.class, () -> TimeSeriesMapper.timeSeriesFromArrow(new ByteArrayInputStream(cut)));
    }

    static RegionStatistics statistics(boolean weighted) {
        List<Double> t3 = List.of(1.0, Double.NaN, 3.0);
        return new RegionStatistics("0", List.of(0, 1, 2), List.of(0.0, 0.5, 1.0), List.of(
                new RegionStatisticsValues("C", VariableKind.VOLUME, 10, 2, weighted ? 4.5 : null, t3,
                        List.of(2.0, Double.NaN, Double.POSITIVE_INFINITY), t3, weighted ? List.of(-0.0, 1.0, 2.0) : null,
                        List.of(5.0, 6.0, 7.0), weighted ? List.of(8.0, 9.0, Double.NEGATIVE_INFINITY) : null),
                new RegionStatisticsValues("M", VariableKind.MEMBRANE, 3, 0, weighted ? 0.25 : null, t3, t3, t3,
                        weighted ? t3 : null, t3, weighted ? t3 : null)));
    }

    @Test
    public void regionStatisticsThroughArrow() throws Exception {
        for (boolean weighted : new boolean[]{true, false}) {
            RegionStatistics rs = statistics(weighted);
            for (int batch : new int[]{1, 4, 100}) {
                RegionStatistics back = TimeSeriesMapper.regionStatisticsFromArrow(
                        new ByteArrayInputStream(bytes(TimeSeriesMapper.toArrow(rs, batch))));
                assertEquals(rs.timeIndexes(), back.timeIndexes());
                for (int r = 0; r < 2; r++) {
                    RegionStatisticsValues e = rs.regions().get(r);
                    RegionStatisticsValues a = back.regions().get(r);
                    assertEquals(e.variable(), a.variable());
                    assertEquals(e.count(), a.count());
                    assertEquals(e.missingCount(), a.missingCount());
                    assertEquals(e.regionSize(), a.regionSize());
                    assertBitEqual(e.min(), a.min(), "min");
                    assertBitEqual(e.max(), a.max(), "max");
                    assertBitEqual(e.mean(), a.mean(), "mean");
                    assertBitEqual(e.sum(), a.sum(), "sum");
                    if (weighted) {
                        assertBitEqual(e.weightedMean(), a.weightedMean(), "weightedMean");
                        assertBitEqual(e.integral(), a.integral(), "integral");
                    } else {
                        assertNull(a.weightedMean(), "absent weights stay absent");
                        assertNull(a.integral());
                    }
                }
            }
        }
    }

    @Test
    public void answersBackToRpcsResults() {
        TimeSeries ts = timeSeries();
        int[][] indices = {{3, 4}, {7}};
        TSJobResultsNoStats r = TimeSeriesMapper.toResults(ts, new String[]{"C", "M"}, indices);
        double[][] c = r.getTimesAndValuesForVariable("C");
        assertArrayEquals(new double[]{0.0, 0.2, 0.4, 0.6000000000000001}, c[0]);
        assertArrayEquals(new double[]{1.5, Double.NaN, Double.POSITIVE_INFINITY, -0.0}, c[1]);
        assertArrayEquals(new double[]{Double.NEGATIVE_INFINITY, Double.MIN_VALUE, 0.30000000000000004, -7.0}, c[2]);
        // and back again: the server's mapping of these results is the same answer
        TimeSeries again = TimeSeriesMapper.toDto(r, "0", new int[]{0, 2, 4, 6}, List.of(VariableKind.VOLUME, VariableKind.MEMBRANE));
        assertBitEqual(ts.series().get(0).values(), again.series().get(0).values(), "round trip");

        TSJobResultsSpaceStats s = TimeSeriesMapper.toResults(statistics(true), new String[]{"C", "M"}, indices);
        assertArrayEquals(new double[]{4.5, 0.25}, s.getTotalSpace());
        assertArrayEquals(new double[]{5.0, 6.0, 7.0}, s.getUnweightedSum()[0]);
        TSJobResultsSpaceStats none = TimeSeriesMapper.toResults(statistics(false), new String[]{"C", "M"}, indices);
        assertNull(none.getWeightedMean(), "no weights: RPC's null weighted results");
        assertNull(none.getTotalSpace());
    }

    @Test
    public void windowsJoinExactly() {
        TimeSeries ts = timeSeries();
        // split into two windows of two times each, by hand, and joined
        TimeSeries first = new TimeSeries("0", List.of(0, 2), List.of(0.0, 0.2), List.of(
                new TimeSeriesValues("C", VariableKind.VOLUME, 2, List.of(ODD.get(0), ODD.get(1), ODD.get(4), ODD.get(5))),
                new TimeSeriesValues("M", VariableKind.MEMBRANE, 1, List.of(10.0, 11.0))));
        TimeSeries second = new TimeSeries("0", List.of(4, 6), List.of(0.4, 0.6000000000000001), List.of(
                new TimeSeriesValues("C", VariableKind.VOLUME, 2, List.of(ODD.get(2), ODD.get(3), ODD.get(6), ODD.get(7))),
                new TimeSeriesValues("M", VariableKind.MEMBRANE, 1, List.of(12.0, 13.0))));
        TimeSeries joined = TimeSeriesMapper.concat(List.of(first, second));
        assertEquals(ts.timeIndexes(), joined.timeIndexes());
        assertBitEqual(ts.series().get(0).values(), joined.series().get(0).values(), "joined");
        // negative control: the other order is not the answer
        TimeSeries swapped = TimeSeriesMapper.concat(List.of(second, first));
        assertTrue(!swapped.timeIndexes().equals(ts.timeIndexes()));
    }

    // ------------------------------------------------------------------ line scans

    @Test
    public void selectionsAreCheckedAsRpcChecksThem() {
        LineScanMapper.checkSelection(VariableType.VOLUME, VariableType.VOLUME);
        LineScanMapper.checkSelection(VariableType.VOLUME, VariableType.POSTPROCESSING);
        LineScanMapper.checkSelection(VariableType.MEMBRANE_REGION, VariableType.MEMBRANE_REGION);
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> LineScanMapper.checkSelection(VariableType.VOLUME_REGION, VariableType.VOLUME));
        assertEquals("cbit.vcell.simdata.SpatialSelection$SSHelper.initializeValues_VOLUMEREGION Unsupported VariableType="
                + VariableType.VOLUME.getTypeName(), e.getMessage());
    }

    /**
     * The indexed path's measure per saved time (design §5.2, 2026-12-17): a stored variable's headers' page and its
     * points' pages; a function's arguments at most two pages per point each; two passes more for crossings; never
     * more than the whole-field measure.
     */
    @Test
    public void indexedReadsAreMeasuredInPages() {
        long page = cbit.vcell.simdata.SimDataReader.PAGE_VALUES;
        assertEquals(2 * page, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{0, 10, 50}, 132_651, new long[0], 0, 10));
        assertEquals(4 * page, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{0, 50_000, 132_000}, 132_651,
                new long[0], 0, 10));
        // a function of two arguments at three points: the headers' page and at most 2 x 3 pages of each argument
        assertEquals(page + 2 * 6 * page, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{0, 10, 50}, 132_651,
                new long[]{132_651, 132_651}, 0, 10));
        // crossings: two passes more, each the headers' page and at most two pages per crossing of the variable
        assertEquals(2 * page + 2 * (page + 2 * page), TimeSeriesMapper.indexedValuesReadPerTime(new int[]{5}, 132_651,
                new long[0], 1, 10));
        // a small mesh: never more than the whole field (and its arguments')
        assertEquals(8, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{1}, 8, new long[0], 0, 10));
        assertEquals(24, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{1}, 8, new long[]{8, 8}, 0, 10));
        // 200 variables: 27 KB of headers, four pages a pass
        assertEquals(5 * page, TimeSeriesMapper.indexedValuesReadPerTime(new int[]{5}, 132_651, new long[0], 0, 200));
        assertEquals(0, TimeSeriesMapper.crossingCount(null));
        assertEquals(2, TimeSeriesMapper.crossingCount(new int[]{-1, 4, -1, 0}));
    }
}
