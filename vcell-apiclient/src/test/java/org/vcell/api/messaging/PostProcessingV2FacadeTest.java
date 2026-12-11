package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesColumn;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.mapping.data.PostProcessingMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.KeyValue;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.User;
import org.vcell.util.document.VCDataJobID;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperationResults;
import cbit.vcell.solver.VCSimulationDataIdentifier;
import cbit.vcell.solver.VCSimulationIdentifier;

/** {@link PostProcessingV2Facade} against a fake v2 client and a recording RPC (the HTTP equivalence is in vcell-rest). */
@Tag("Fast")
public class PostProcessingV2FacadeTest {

    static final User OWNER = new User("owner", new KeyValue("7"));
    static final VCSimulationDataIdentifier ID =
            new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("42"), OWNER), 0);
    static final List<Double> TIMES = List.of(0.0, 0.5, 1.0, 1.5, 2.0);
    static final PostProcessingInfo INFO = new PostProcessingInfo("v1", TIMES, List.of(),
            List.of(new PostProcessingImage("fluor", 2, 2, 1, 0, 0, 0, 1, 1, 1)));

    final List<String> rpcCalls = new CopyOnWriteArrayList<>();
    final DataOperationResults rpcAnswer = new DataOperationResults.DataProcessingOutputTimeSeriesValues(ID,
            new TSJobResultsNoStats(new String[0], new int[0][], new double[0], new double[0][][]));
    final PostProcessingV2Facade.Legacy rpc = op -> {
        rpcCalls.add(op.getClass().getSimpleName());
        return rpcAnswer;
    };
    final Fake v2 = new Fake();

    static class Fake extends SimulationDataV2FacadeTest.FakeV2 {
        final List<String> pp = new CopyOnWriteArrayList<>();
        final List<PostProcessingTimeSeriesQuery> ppQueries = new CopyOnWriteArrayList<>();
        Function<String, Object> ppInfo = req -> INFO;
        Function<Integer, Object> ppImage = t -> new PostProcessingImageValues("fluor", t, TIMES.get(t), "iv",
                List.of(t + 0.0, t + 0.1, t + 0.2, t + 0.3));
        Function<PostProcessingTimeSeriesQuery, Object> ppSeries = Fake::series;

        static Object series(PostProcessingTimeSeriesQuery q) {
            List<Integer> idx = new ArrayList<>();
            int step = q.step() == null ? 1 : q.step();
            for (int i = q.fromTimeIndex(); i <= q.toTimeIndex(); i += step) {
                idx.add(i);
            }
            List<Double> times = idx.stream().map(TIMES::get).toList();
            List<PostProcessingTimeSeriesColumn> cols = new ArrayList<>();
            for (int v = 0; v < q.variables().size(); v++) {
                for (int index : q.indices().get(v)) {
                    cols.add(new PostProcessingTimeSeriesColumn(q.variables().get(v), index,
                            idx.stream().map(i -> i * 10.0 + index).toList()));
                }
            }
            return new PostProcessingTimeSeries(idx, times, cols);
        }

        @SuppressWarnings("unchecked")
        private static <T> SimulationDataClient.Answer<T> reply(Object o, Decoder<T> d) throws ApiException {
            if (o instanceof ApiException e) {
                throw e;
            }
            if (d == null) {
                return new SimulationDataClient.Answer<>((T) o, null, 10);
            }
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                (o instanceof PostProcessingImageValues v ? PostProcessingMapper.toArrow(v, 3)
                        : PostProcessingMapper.toArrow((PostProcessingTimeSeries) o, 4)).writeTo(out);
                return new SimulationDataClient.Answer<>(d.read(new ByteArrayInputStream(out.toByteArray())), null,
                        out.size());
            } catch (IOException e) {
                throw new ApiException(0, "unreadable: " + e.getMessage());
            }
        }

        /** Statistic times per P1 page (the server's json-max-values over the statistics). */
        int ppStatisticTimesPerPage = Integer.MAX_VALUE;
        final List<Integer> ppFroms = new CopyOnWriteArrayList<>();

        @Override
        public Answer<PostProcessingInfo> getPostProcessingInfo(String s, int j) throws ApiException {
            return getPostProcessingInfo(s, j, null);
        }

        @Override
        public Answer<PostProcessingInfo> getPostProcessingInfo(String s, int j, Integer from) throws ApiException {
            pp.add("P1 " + s + "/" + j);
            ppFroms.add(from == null ? -1 : from);
            Object o = ppInfo.apply(s);
            if (from != null && o instanceof PostProcessingInfo info && info.statistics() != null) {
                List<org.vcell.api.dto.data.PostProcessingStatistic> page = new ArrayList<>();
                for (var st : info.statistics()) {
                    int a = Math.min(from, st.values().size());
                    int b = (int) Math.min(st.values().size(), (long) a + ppStatisticTimesPerPage);
                    page.add(new org.vcell.api.dto.data.PostProcessingStatistic(st.name(), st.unit(),
                            st.values().subList(a, b)));
                }
                o = new PostProcessingInfo(info.postProcessingVersion(), info.times(), page, info.images());
            }
            return reply(o, null);
        }

        @Override
        public <T> Answer<T> getPostProcessingImage(String s, int j, String v, int t, Decoder<T> d) throws ApiException {
            pp.add("P2 " + v + "@" + t);
            return reply(ppImage.apply(t), d);
        }

        @Override
        public <T> Answer<T> queryPostProcessingTimeSeries(String s, int j, PostProcessingTimeSeriesQuery q, Decoder<T> d)
                throws ApiException {
            pp.add("P3");
            ppQueries.add(q);
            return reply(ppSeries.apply(q), d);
        }
    }

    static ApiException noOutput() {
        return new ApiException(400, "HTTP 400", null, "{\"type\":\"/api/problems/validation-failed\",\"title\":\"t\","
                + "\"status\":400,\"errors\":[{\"field\":\"simulationId\",\"code\":\"no-output\",\"message\":\"m\"}]}");
    }

    PostProcessingV2Facade facade(boolean on) {
        return new PostProcessingV2Facade(rpc, v2, () -> true, () -> on);
    }

    static DataOperation.DataProcessingOutputTimeSeriesOP series(double start, int step, double end, VCDataJobID job) {
        return new DataOperation.DataProcessingOutputTimeSeriesOP(ID,
                new TimeSeriesJobSpec(new String[] {"fluor"}, new int[][] {{0, 3}}, null, start, step, end, job), null,
                new double[0]);
    }

    @Test
    public void switchedOffOrAnotherIdentifierIsRpcs() throws Exception {
        DataOperation op = new DataOperation.DataProcessingOutputInfoOP(ID, false, null);
        assertSame(rpcAnswer, facade(false).doDataOperation(op));
        DataOperation merged = new DataOperation.DataProcessingOutputInfoOP(
                new VCSimulationDataIdentifier(new VCSimulationIdentifier(new KeyValue("42"), OWNER), 0) {
                }, false, null);
        assertSame(rpcAnswer, facade(true).doDataOperation(merged));
        assertEquals(List.of("DataProcessingOutputInfoOP", "DataProcessingOutputInfoOP"), rpcCalls);
        assertTrue(v2.pp.isEmpty());
    }

    @Test
    public void infoIsP1AndNoOutputIsNullAsRpcAnswers() throws Exception {
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                facade(true).doDataOperation(new DataOperation.DataProcessingOutputInfoOP(ID, true, null));
        assertArrayEquals(new double[] {0, 0.5, 1, 1.5, 2}, info.getVariableTimePoints());
        assertEquals(List.of("P1 42/0"), v2.pp);
        v2.ppInfo = req -> noOutput();
        assertNull(facade(true).doDataOperation(new DataOperation.DataProcessingOutputInfoOP(ID, true, null)));
        assertTrue(rpcCalls.isEmpty());
    }

    @Test
    public void valuesFindEachTimeByEqualityAndReadEachImage() throws Exception {
        DataOperationResults.DataProcessingOutputDataValues values = (DataOperationResults.DataProcessingOutputDataValues)
                facade(true).doDataOperation(new DataOperation.DataProcessingOutputDataValuesOP(ID, "fluor",
                        TimePointHelper.createSpecificTimePointHelper(new double[] {2.0, 0.5}),
                        DataIndexHelper.createSliceDataIndexHelper(0), null, null));
        assertArrayEquals(new double[] {4, 4.1, 4.2, 4.3}, values.getDataValues()[0]);
        assertArrayEquals(new double[] {1, 1.1, 1.2, 1.3}, values.getDataValues()[1]);
        // the negative control: a time not stored exactly
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(
                new DataOperation.DataProcessingOutputDataValuesOP(ID, "fluor",
                        TimePointHelper.createSingleTimeTimePointHelper(0.5000001),
                        DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null)));
        assertEquals("Datasetcontrollerimpl.doDataOperation error: Time point not found in postprocessing data: 0.5000001",
                e.getMessage());
    }

    @Test
    public void valuesAndSeriesOfResultsWithoutTheFileAreRpcsMessage() {
        v2.ppInfo = req -> noOutput();
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(
                new DataOperation.DataProcessingOutputDataValuesOP(ID, "fluor",
                        TimePointHelper.createSingleTimeTimePointHelper(0.0),
                        DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null)));
        assertEquals(PostProcessingV2Facade.noOutput(ID).getMessage(), e.getMessage());
        assertTrue(e.getMessage().contains("has no post-processing output"), e.getMessage());
        assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(series(0, 1, 2, null)));
    }

    @Test
    public void theSelectionIsTheReaders() {
        assertEquals(List.of(1, 2, 3), PostProcessingV2Facade.selection(TIMES, 0.5, 1.5, 1));
        assertEquals(List.of(1, 3), PostProcessingV2Facade.selection(TIMES, 0.5, 2.0, 2));
        assertEquals(List.of(1), PostProcessingV2Facade.selection(TIMES, 0.5, 2.0, 0));
        assertEquals(List.of(), PostProcessingV2Facade.selection(TIMES, 3, 4, 1));
    }

    @Test
    public void aSeriesIsOneP3WindowAndAnEmptyOneNoRequest() throws Exception {
        DataOperationResults.DataProcessingOutputTimeSeriesValues ts = (DataOperationResults.DataProcessingOutputTimeSeriesValues)
                facade(true).doDataOperation(series(0.5, 2, 2.0, null));
        assertEquals(new PostProcessingTimeSeriesQuery(List.of("fluor"), List.of(List.of(0, 3)), 1, 3, 2), v2.ppQueries.get(0));
        TSJobResultsNoStats r = (TSJobResultsNoStats) ts.getTimeSeriesJobResults();
        assertArrayEquals(new double[] {0.5, 1.5}, r.getTimes());
        assertArrayEquals(new double[] {13, 33}, r.getTimesAndValues(0)[2]);
        v2.pp.clear();
        TSJobResultsNoStats empty = (TSJobResultsNoStats) ((DataOperationResults.DataProcessingOutputTimeSeriesValues)
                facade(true).doDataOperation(series(5, 1, 6, null))).getTimeSeriesJobResults();
        assertEquals(0, empty.getTimes().length);
        assertSame(empty.getTimes(), empty.getTimesAndValues(0)[0]);
        assertEquals(List.of("P1 42/0"), v2.pp);
    }

    @Test
    public void aBackgroundSeriesDeliversItsDataJobEvent() throws Exception {
        List<DataJobEvent> events = new CopyOnWriteArrayList<>();
        PostProcessingV2Facade f = facade(true);
        f.setDataJobEvents(events::add);
        VCDataJobID background = new VCDataJobID(1L, OWNER, true);
        f.doDataOperation(series(0, 1, 2, background));
        f.doDataOperation(series(0, 1, 2, new VCDataJobID(2L, OWNER, false)));
        f.doDataOperation(series(0, 1, 2, null));
        assertEquals(1, events.size());
        assertEquals(MessageEvent.DATA_COMPLETE, events.get(0).getEventTypeID());
        v2.ppSeries = q -> new ApiException(503, "HTTP 503", null, null);
        assertThrows(DataAccessException.class, () -> f.doDataOperation(series(0, 1, 2, background)));
        assertEquals(2, events.size());
        assertEquals(MessageEvent.DATA_FAILURE, events.get(1).getEventTypeID());
    }

    /** Review finding 1: a re-run between P1 and P2 or P3 is detected, not answered under the old times. */
    @Test
    public void resultsChangedBetweenRequestsAreAFailure() {
        v2.ppImage = t -> new PostProcessingImageValues("fluor", t, TIMES.get(t) + 0.25, "iv", List.of(1.0, 2.0, 3.0, 4.0));
        DataAccessException values = assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(
                new DataOperation.DataProcessingOutputDataValuesOP(ID, "fluor",
                        TimePointHelper.createSingleTimeTimePointHelper(0.5),
                        DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null)));
        assertTrue(values.getMessage().contains("changed while being read"), values.getMessage());
        v2.ppSeries = q -> {
            PostProcessingTimeSeries ts = (PostProcessingTimeSeries) Fake.series(q);
            return new PostProcessingTimeSeries(ts.timeIndexes(), ts.times().stream().map(t -> t + 1).toList(), ts.columns());
        };
        DataAccessException series = assertThrows(DataAccessException.class,
                () -> facade(true).doDataOperation(series(0, 1, 2, null)));
        assertTrue(series.getMessage().contains("changed while being read"), series.getMessage());
    }

    /** Review finding 5: an unchecked failure is a DataAccessException, as DataSetControllerImpl wraps it. */
    @Test
    public void anUncheckedFailureIsWrappedAsRpcWrapsIt() {
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(
                new DataOperation.DataProcessingOutputTimeSeriesOP(ID, null, null, new double[0])));
        assertTrue(e.getMessage().startsWith("Datasetcontrollerimpl.doDataOperation error: "), e.getMessage());
    }

    @Test
    public void withoutArrowTheBulkReadsFail() {
        PostProcessingV2Facade f = new PostProcessingV2Facade(rpc, v2, () -> false, () -> true);
        DataAccessException e = assertThrows(DataAccessException.class, () -> f.doDataOperation(series(0, 1, 2, null)));
        assertEquals(SimulationDataV2Facade.ARROW_MISSING, e.getMessage());
        assertTrue(rpcCalls.isEmpty());
    }

    /**
     * P3's caps: the query in calls that each stay within the variables, indices and body bytes, with every index in
     * exactly one call, in order (so the columns go back in place); a variable split across calls; variables without
     * indices in none. The body counted as the generated client sends it (Jackson).
     */
    @Test
    public void aQueryOverP3sCapsIsSplitIntoCallsWithinThem() throws Exception {
        PostProcessingV2Facade facade = new PostProcessingV2Facade(op -> null, new Fake(), () -> true, () -> true);
        com.fasterxml.jackson.databind.ObjectMapper json = new com.fasterxml.jackson.databind.ObjectMapper();
        java.util.Random random = new java.util.Random(7);
        for (int[] caps : new int[][] {{16, 65_536, PostProcessingV2Facade.MAX_BODY_BYTES}, {2, 5, 400}, {1, 3, 10_000}}) {
            facade.setTimeSeriesLimitsForTesting(caps[0], caps[1], caps[2], Long.MAX_VALUE, Long.MAX_VALUE);
            for (int round = 0; round < 20; round++) {
                int n = 1 + random.nextInt(20);
                String[] variables = new String[n];
                int[][] indices = new int[n][];
                for (int v = 0; v < n; v++) {
                    // names the body escapes too: quotes, backslashes, control characters, non-ASCII
                    variables[v] = random.nextInt(3) == 0 ? "im\"a\\ge\u0001\u00e9\u4e2d" + random.nextInt(40)
                            : "image" + random.nextInt(40);
                    indices[v] = random.ints(random.nextInt(4) == 0 ? 0 : random.nextInt(caps[1] * 3 + 1), 0, 10_000_000)
                            .toArray();
                }
                long[] pixels = new long[n];
                java.util.Arrays.fill(pixels, 1);
                List<List<PostProcessingV2Facade.Piece>> requests = facade.requests(variables, indices, pixels);
                int v = 0, i = 0;
                for (List<PostProcessingV2Facade.Piece> request : requests) {
                    assertTrue(!request.isEmpty() && request.size() <= caps[0], "variables " + request);
                    List<String> names = new ArrayList<>();
                    List<List<Integer>> idx = new ArrayList<>();
                    for (PostProcessingV2Facade.Piece piece : request) {
                        while (v < n && i == indices[v].length) {   // the next index in order
                            v++;
                            i = 0;
                        }
                        assertEquals(v, piece.variable());
                        assertEquals(i, piece.from());
                        assertTrue(piece.to() > piece.from());
                        i = piece.to();
                        names.add(variables[piece.variable()]);
                        List<Integer> l = new ArrayList<>();
                        for (int k = piece.from(); k < piece.to(); k++) {
                            l.add(indices[piece.variable()][k]);
                        }
                        idx.add(l);
                    }
                    assertTrue(idx.stream().mapToInt(List::size).sum() <= caps[1], "indices");
                    byte[] body = json.writeValueAsBytes(new PostProcessingTimeSeriesQuery(names, idx, 123456, 234567, 7));
                    assertTrue(body.length <= caps[2], "body " + body.length + " > " + caps[2]);
                }
                while (v < n && i == indices[v].length) {
                    v++;
                    i = 0;
                }
                assertEquals(n, v, "every index in a call");
            }
        }
        // the negative control: P3's real caps refuse a query over them, which is what the split avoids
        String[] variables = new String[17];
        int[][] indices = new int[17][];
        java.util.Arrays.fill(variables, "fluor");
        java.util.Arrays.fill(indices, new int[] {1});
        facade.setTimeSeriesLimitsForTesting(PostProcessingV2Facade.MAX_VARIABLES, PostProcessingV2Facade.MAX_INDICES,
                PostProcessingV2Facade.MAX_BODY_BYTES, Long.MAX_VALUE, Long.MAX_VALUE);
        long[] ones = new long[17];
        java.util.Arrays.fill(ones, 1);
        assertEquals(2, facade.requests(variables, indices, ones).size());
        // the pixels a call reads per time: a variable that would take it past the work per call opens another call
        facade.setTimeSeriesLimitsForTesting(16, 65_536, PostProcessingV2Facade.MAX_BODY_BYTES, 10, Long.MAX_VALUE);
        long[] fours = new long[17];
        java.util.Arrays.fill(fours, 4);
        List<List<PostProcessingV2Facade.Piece>> byWork = facade.requests(variables, indices, fours);
        assertEquals(9, byWork.size(), "two variables of 4 pixels per call within 10");
        assertTrue(byWork.stream().allMatch(r -> r.size() <= 2));
        assertFalse(org.vcell.api.mapping.data.PostProcessingMapper.validateQuery(new PostProcessingTimeSeriesQuery(
                List.of(variables), java.util.Collections.nCopies(17, List.of(1)), 0, 0, null)).isEmpty());
    }

    /**
     * #2557: the info operation reads the statistics a page at a time and puts them together (RPC answers a run whose
     * statistics one response cannot carry); values and time series read P1 without statistics. Pages of another
     * results' version are a failure. The comparison is with every value at once, which one page alone does not have.
     */
    @Test
    public void theInfoReadsTheStatisticsAPageAtATime() throws Exception {
        List<Double> a = new ArrayList<>(), b = new ArrayList<>();
        for (int t = 0; t < TIMES.size(); t++) {
            a.add(t + 0.5);
            b.add(-t - 0.25);
        }
        PostProcessingInfo stats = new PostProcessingInfo("v1", TIMES, List.of(
                new org.vcell.api.dto.data.PostProcessingStatistic("Ca_average", "uM", a),
                new org.vcell.api.dto.data.PostProcessingStatistic("Ca_total", null, b)), INFO.images());
        v2.ppInfo = req -> stats;
        v2.ppStatisticTimesPerPage = 2;
        PostProcessingV2Facade f = facade(true);
        DataOperationResults.DataProcessingOutputInfo info = (DataOperationResults.DataProcessingOutputInfo)
                f.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(ID, true, null));
        DataOperationResults.DataProcessingOutputInfo whole = PostProcessingMapper.toInfo(stats, ID, null);
        assertArrayEquals(serialized(whole), serialized(info));
        int times = stats.times().size();
        assertTrue(times > 2, "more times than one page");
        assertEquals(java.util.stream.IntStream.iterate(0, i -> i < times, i -> i + 2).boxed().toList(), v2.ppFroms);

        v2.ppFroms.clear();
        f.doDataOperation(series(0, 1, 100, null));
        assertEquals(List.of(Integer.MAX_VALUE), v2.ppFroms, "values and time series read no statistics");

        // a page of another version: the results changed between pages
        int[] calls = {0};
        v2.ppInfo = req -> calls[0]++ == 0 ? stats : new PostProcessingInfo("other", stats.times(), stats.statistics(),
                stats.images());
        DataAccessException e = assertThrows(DataAccessException.class,
                () -> f.doDataOperation(new DataOperation.DataProcessingOutputInfoOP(ID, true, null)));
        assertTrue(e.getMessage().contains("changed"), e.getMessage());
    }

    /**
     * Several P2 reads for one data-values call must have read one run: a re-run with the same times between them is a
     * failure, as it is for P3's calls (the version read after the last read differs). One time: no second P1.
     */
    @Test
    public void imagesOfARunThatChangedMidwayAreAFailure() throws Exception {
        int[] calls = {0};
        v2.ppInfo = req -> calls[0]++ == 0 ? INFO : new PostProcessingInfo("v2", INFO.times(), INFO.statistics(),
                INFO.images());
        DataOperation op = new DataOperation.DataProcessingOutputDataValuesOP(ID, "fluor",
                TimePointHelper.createAllTimeTimePointHelper(), DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null);
        DataAccessException e = assertThrows(DataAccessException.class, () -> facade(true).doDataOperation(op));
        assertTrue(e.getMessage().contains("changed"), e.getMessage());
        // the negative control: the same run throughout answers
        v2.ppInfo = req -> INFO;
        assertEquals(TIMES.size(), ((DataOperationResults.DataProcessingOutputDataValues) facade(true).doDataOperation(op))
                .getDataValues().length);
    }

    static byte[] serialized(Object o) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (java.io.ObjectOutputStream oos = new java.io.ObjectOutputStream(bos)) {
            oos.writeObject(o);
        }
        return bos.toByteArray();
    }
}
