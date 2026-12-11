package org.vcell.api.messaging;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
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

        @Override
        public Answer<PostProcessingInfo> getPostProcessingInfo(String s, int j) throws ApiException {
            pp.add("P1 " + s + "/" + j);
            return reply(ppInfo.apply(s), null);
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
}
