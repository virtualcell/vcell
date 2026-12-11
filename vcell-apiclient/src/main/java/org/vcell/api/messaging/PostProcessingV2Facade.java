package org.vcell.api.messaging;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.Problem;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.PostProcessingMapper;
import org.vcell.restclient.ApiException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobSpec;
import org.vcell.util.document.VCDataIdentifier;
import org.vcell.util.document.VCDataJobID;

import cbit.rmi.event.DataJobEvent;
import cbit.rmi.event.MessageEvent;
import cbit.vcell.parser.ExpressionException;
import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperationResults;
import cbit.vcell.simdata.SimulationData;
import cbit.vcell.solver.VCSimulationDataIdentifier;

/**
 * RPC D18 {@code doDataOperation} over API v2 (docs/api-v2-exports-postprocessing-design.md §6; PP-7): the three
 * post-processing operations as P1, P2 and P3, answered as the classes RPC answers, behind their own switch
 * {@value #PROPERTY} (default off: RPC). Only an exact {@link VCSimulationDataIdentifier} goes over v2; any other
 * identifier (merged results, field data, none) stays on RPC, which answers those without the post-processing file.
 *
 * <ul>
 *   <li><b>Info</b> ({@code DataProcessingOutputInfoOP}): P1, rebuilt with the request's {@code OutputContext}
 *   ({@link PostProcessingMapper#toInfo}, the reader's own function map). Statistics are included whatever the
 *   request asks, as the reader does. Results without a post-processing file: {@code null}, as RPC answers.</li>
 *   <li><b>Data values</b> ({@code DataProcessingOutputDataValuesOP}): each requested time found in P1's times by
 *   {@code ==}, as the reader finds it, then P2 for each (in parallel: VirtualFRAP asks for every time); the whole
 *   image whatever the {@code DataIndexHelper}, as the reader answers. The request's helpers are echoed.</li>
 *   <li><b>Time series</b> ({@code DataProcessingOutputTimeSeriesOP}): the reader's selection (P1's times in
 *   {@code [start, end]}; every {@code step}-th; a step below 1 the first only) as a P3 window; an empty selection is
 *   answered without a request, as the reader answers it. A background job's completion or failure is delivered as a
 *   {@code DataJobEvent}, as the data service fired it.</li>
 * </ul>
 *
 * Results without a post-processing file answer the data values and time series with RPC's
 * {@code DataAccessException} ("has no post-processing output"); every other v2 failure is
 * {@link SimulationDataV2Facade#failure}'s.
 */
public final class PostProcessingV2Facade {

    private static final Logger lg = LogManager.getLogger(PostProcessingV2Facade.class);

    /** The post-processing group's switch: {@code true} sends D18 over v2; anything else (the default) keeps it on RPC. */
    public static final String PROPERTY = "vcell.desktop.dataV2.postProcessing";

    /** P2 requests in flight for one data-values call. */
    static final int PARALLEL_IMAGES = 4;

    /** Threads for the P2 reads; each call keeps at most {@link #PARALLEL_IMAGES} of its own in flight. */
    private static final ExecutorService IMAGES = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "post-processing-v2");
        t.setDaemon(true);
        return t;
    });

    /** RPC's {@code doDataOperation}. */
    @FunctionalInterface
    public interface Legacy {
        DataOperationResults doDataOperation(DataOperation operation) throws DataAccessException;
    }

    private final Legacy rpc;
    private final SimulationDataClient v2;
    private final BooleanSupplier arrowAvailable;
    private final BooleanSupplier enabled;
    private volatile Consumer<DataJobEvent> dataJobEvents;

    /** The facade of a connection: on with {@value #PROPERTY} {@code true} and the measurement switch not off. */
    public PostProcessingV2Facade(Legacy rpc, SimulationDataClient v2) {
        this(rpc, v2, ArrowStream::available,
                () -> Boolean.parseBoolean(System.getProperty(SimulationDataV2Facade.SWITCH_PROPERTY, "true"))
                        && Boolean.parseBoolean(System.getProperty(PROPERTY, "false")));
    }

    /** For tests: Arrow's availability and the switch as given (tests must not set a JVM-wide property). */
    public PostProcessingV2Facade(Legacy rpc, SimulationDataClient v2, BooleanSupplier arrowAvailable,
                                  BooleanSupplier enabled) {
        this.rpc = rpc;
        this.v2 = v2;
        this.arrowAvailable = arrowAvailable;
        this.enabled = enabled;
    }

    /** Where a background time-series job's completion goes (the session's AsynchMessageManager). */
    public void setDataJobEvents(Consumer<DataJobEvent> sink) {
        this.dataJobEvents = sink;
    }

    public DataOperationResults doDataOperation(DataOperation operation) throws DataAccessException {
        VCDataIdentifier id = operation == null ? null : operation.getVCDataIdentifier();
        boolean postProcessing = operation instanceof DataOperation.DataProcessingOutputInfoOP
                || operation instanceof DataOperation.DataProcessingOutputDataValuesOP
                || operation instanceof DataOperation.DataProcessingOutputTimeSeriesOP;
        if (!postProcessing || !enabled.getAsBoolean() || id == null || id.getClass() != VCSimulationDataIdentifier.class) {
            return rpc.doDataOperation(operation);
        }
        VCSimulationDataIdentifier sim = (VCSimulationDataIdentifier) id;
        long started = System.nanoTime();
        String what = operation.getClass().getSimpleName() + " " + describe(sim);
        DataOperationResults answer;
        try {
            answer = overV2(sim, operation);
        } catch (RuntimeException e) {
            // as DataSetControllerImpl.doDataOperation wraps what is not a DataAccessException
            throw new DataAccessException("Datasetcontrollerimpl.doDataOperation error: " + e.getMessage(), e);
        }
        Level level = Boolean.getBoolean(SimulationDataV2Facade.TIMING_PROPERTY) ? Level.INFO : Level.DEBUG;
        if (lg.isEnabled(level)) {
            lg.log(level, "data v2 {}: {} ms", what, (System.nanoTime() - started) / 1_000_000);
        }
        return answer;
    }

    private DataOperationResults overV2(VCSimulationDataIdentifier sim, DataOperation operation) throws DataAccessException {
        DataOperationResults answer;
        if (operation instanceof DataOperation.DataProcessingOutputInfoOP infoOp) {
            answer = info(sim, infoOp);
        } else if (operation instanceof DataOperation.DataProcessingOutputDataValuesOP valuesOp) {
            requireArrow();
            answer = values(sim, valuesOp);
        } else if (operation instanceof DataOperation.DataProcessingOutputTimeSeriesOP tsOp) {
            VCDataJobID job = tsOp.getTimeSeriesJobSpec() == null ? null : tsOp.getTimeSeriesJobSpec().getVcDataJobID();
            try {
                requireArrow();
                answer = timeSeries(sim, tsOp);
            } catch (DataAccessException | RuntimeException e) {
                fire(job, MessageEvent.DATA_FAILURE, sim);
                throw e;
            }
            fire(job, MessageEvent.DATA_COMPLETE, sim);
        } else {
            throw new IllegalStateException("not a post-processing operation: " + operation.getClass().getName());
        }
        return answer;
    }

    // ------------------------------------------------------------------ the three operations

    private DataOperationResults.DataProcessingOutputInfo info(VCSimulationDataIdentifier id,
                                                                 DataOperation.DataProcessingOutputInfoOP op)
            throws DataAccessException {
        PostProcessingInfo dto = catalogue(id);
        if (dto == null) {
            return null;   // RPC's answer for results without a post-processing file
        }
        try {
            return PostProcessingMapper.toInfo(dto, id, op.getOutputContext());
        } catch (ExpressionException e) {
            // the reader fails the same way: a post-processing function it cannot flatten
            throw new DataAccessException("Datasetcontrollerimpl.doDataOperation error: " + e.getMessage(), e);
        }
    }

    private DataOperationResults.DataProcessingOutputDataValues values(VCSimulationDataIdentifier id,
                                                                         DataOperation.DataProcessingOutputDataValuesOP op)
            throws DataAccessException {
        PostProcessingInfo dto = requireCatalogue(id);
        double[] requested;
        try {
            requested = op.getTimePointHelper().getTimePoints();
        } catch (RuntimeException e) {
            // an all-times helper: the reader fails the same way (LoadFRAPData's request; RPC answers this failure too)
            throw new DataAccessException("Datasetcontrollerimpl.doDataOperation error: " + e.getMessage(), e);
        }
        int[] indexes = new int[requested.length];
        for (int i = 0; i < requested.length; i++) {
            indexes[i] = -1;
            for (int j = 0; j < dto.times().size(); j++) {
                if (dto.times().get(j) == requested[i]) {   // the reader's ==
                    indexes[i] = j;
                    break;
                }
            }
            if (indexes[i] == -1) {
                throw new DataAccessException("Datasetcontrollerimpl.doDataOperation error: Time point not found in "
                        + "postprocessing data: " + requested[i]);
            }
        }
        String variable = op.getVariableName();
        double[][] values = new double[indexes.length][];
        // at most PARALLEL_IMAGES of this call's reads in flight; another call does not wait behind them
        for (int start = 0; start < indexes.length; start += PARALLEL_IMAGES) {
            int end = Math.min(indexes.length, start + PARALLEL_IMAGES);
            List<CompletableFuture<double[]>> reads = new ArrayList<>(end - start);
            for (int i = start; i < end; i++) {
                int timeIndex = indexes[i];
                double expectedTime = dto.times().get(timeIndex);
                reads.add(CompletableFuture.supplyAsync(() -> {
                    try {
                        return image(id, variable, timeIndex, expectedTime);
                    } catch (DataAccessException e) {
                        throw new CompletionException(e);
                    }
                }, IMAGES));
            }
            for (int i = start; i < end; i++) {
                try {
                    values[i] = reads.get(i - start).join();
                } catch (CompletionException | java.util.concurrent.CancellationException e) {
                    reads.forEach(f -> f.cancel(true));
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (cause instanceof DataAccessException d) {
                        throw d;
                    }
                    throw new DataAccessException("Reading post-processing image " + variable + " of " + describe(id)
                            + " failed: " + cause, cause);
                }
            }
        }
        return new DataOperationResults.DataProcessingOutputDataValues(id, variable, op.getTimePointHelper(),
                op.getDataIndexHelper(), values);
    }

    private double[] image(VCSimulationDataIdentifier id, String variable, int timeIndex, double expectedTime)
            throws DataAccessException {
        SimulationDataClient.Answer<PostProcessingImageValues> answer;
        try {
            answer = v2.getPostProcessingImage(id.getSimulationKey().toString(), id.getJobIndex(), variable, timeIndex,
                    PostProcessingMapper::imageValuesFromArrow);
        } catch (ApiException e) {
            throw noOutputOr(id, e, "Reading post-processing image " + variable + " of " + describe(id) + " failed");
        }
        PostProcessingImageValues v = answer.body();
        if (v != null && variable.equals(v.variable()) && v.timeIndex() == timeIndex
                && Double.compare(v.time(), expectedTime) != 0) {
            // the post-processing file changed between P1 and P2 (a re-run): the index names another time now
            throw changed(id);
        }
        if (v == null || !variable.equals(v.variable()) || v.timeIndex() != timeIndex) {
            throw new DataAccessException("Reading post-processing image " + variable + " of " + describe(id)
                    + " failed: the server answered " + (v == null ? "nothing" : v.variable() + " at " + v.timeIndex()));
        }
        double[] out = new double[v.values().size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = v.values().get(i);
        }
        return out;
    }

    private DataOperationResults.DataProcessingOutputTimeSeriesValues timeSeries(VCSimulationDataIdentifier id,
                                                                                   DataOperation.DataProcessingOutputTimeSeriesOP op)
            throws DataAccessException {
        TimeSeriesJobSpec spec = op.getTimeSeriesJobSpec();
        String[] variables = spec.getVariableNames();
        int[][] indices = spec.getIndices();
        PostProcessingInfo dto = requireCatalogue(id);
        List<Integer> selected = selection(dto.times(), spec.getStartTime(), spec.getEndTime(), spec.getStep());
        if (selected.isEmpty()) {
            // the reader's answer for a window with no post-processing time, without a request
            // (row 0 of each variable is the one times array, as the reader shares it)
            double[] none = new double[0];
            double[][][] values = new double[variables.length][][];
            for (int v = 0; v < variables.length; v++) {
                values[v] = new double[indices[v].length + 1][0];
                values[v][0] = none;
            }
            return new DataOperationResults.DataProcessingOutputTimeSeriesValues(id,
                    new TSJobResultsNoStats(variables, indices, none, values));
        }
        int from = selected.get(0);
        int to = selected.get(selected.size() - 1);
        int step = spec.getStep() < 1 ? 1 : spec.getStep();
        for (int i = 0; i < selected.size(); i++) {
            if (selected.get(i) != from + i * step) {
                // post-processing times that are not increasing: no window of indexes selects what the reader would
                throw new DataAccessException("Reading the post-processing time series of " + describe(id)
                        + " failed: its post-processing times are not in increasing order");
            }
        }
        List<String> vars = List.of(variables);
        List<List<Integer>> idx = new ArrayList<>(indices.length);
        for (int[] list : indices) {
            List<Integer> l = new ArrayList<>(list.length);
            for (int i : list) {
                l.add(i);
            }
            idx.add(l);
        }
        PostProcessingTimeSeriesQuery query = new PostProcessingTimeSeriesQuery(vars, idx, from, to,
                selected.size() == 1 ? null : step);
        SimulationDataClient.Answer<PostProcessingTimeSeries> answer;
        try {
            answer = v2.queryPostProcessingTimeSeries(id.getSimulationKey().toString(), id.getJobIndex(), query,
                    PostProcessingMapper::timeSeriesFromArrow);
        } catch (ApiException e) {
            throw noOutputOr(id, e, "Reading the post-processing time series of " + describe(id) + " failed");
        }
        PostProcessingTimeSeries body = answer.body();
        if (body != null && (!selected.equals(body.timeIndexes())
                || !selected.stream().map(dto.times()::get).toList().equals(body.times()))) {
            // the post-processing file changed between P1 and P3 (a re-run)
            throw changed(id);
        }
        try {
            return new DataOperationResults.DataProcessingOutputTimeSeriesValues(id,
                    PostProcessingMapper.toResults(body, variables, indices));
        } catch (IllegalArgumentException | NullPointerException e) {
            throw new DataAccessException("Reading the post-processing time series of " + describe(id)
                    + " failed: the answer could not be read (" + e.getMessage() + ")", e);
        }
    }

    /**
     * The post-processing time indexes the reader reads for {@code [start, end]} and {@code step}
     * ({@code Hdf5DataProcessingReaderPure}): the times in the window by value, every {@code step}-th, the first only for
     * a step below 1.
     */
    static List<Integer> selection(List<Double> times, double start, double end, int step) {
        List<Integer> in = new ArrayList<>();
        for (int i = 0; i < times.size(); i++) {
            if (times.get(i) >= start && times.get(i) <= end) {
                in.add(i);
            }
        }
        if (step < 1) {
            return in.isEmpty() ? in : List.of(in.get(0));
        }
        if (step == 1) {
            return in;
        }
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < in.size(); i += step) {
            out.add(in.get(i));
        }
        return out;
    }

    // ------------------------------------------------------------------ shared

    /** P1, or null for results without a post-processing file ({@code 400 no-output}). */
    private PostProcessingInfo catalogue(VCSimulationDataIdentifier id) throws DataAccessException {
        try {
            return v2.getPostProcessingInfo(id.getSimulationKey().toString(), id.getJobIndex()).body();
        } catch (ApiException e) {
            if (isNoOutput(e)) {
                return null;
            }
            throw SimulationDataV2Facade.failure("Reading the post-processing results of " + describe(id) + " failed", e);
        }
    }

    private PostProcessingInfo requireCatalogue(VCSimulationDataIdentifier id) throws DataAccessException {
        PostProcessingInfo dto = catalogue(id);
        if (dto == null) {
            throw noOutput(id);
        }
        return dto;
    }

    static boolean isNoOutput(ApiException e) {
        if (e.getCode() != 400) {
            return false;
        }
        Problem problem = SimulationControllerV2Facade.problemOf(e);
        if (problem == null || problem.errors() == null) {
            return false;
        }
        for (FieldError error : problem.errors()) {
            if (NfsimSpeciesMapper.NO_OUTPUT.equals(error.code())) {
                return true;
            }
        }
        return false;
    }

    private static DataAccessException noOutputOr(VCSimulationDataIdentifier id, ApiException e, String what) {
        return isNoOutput(e) ? noOutput(id) : SimulationDataV2Facade.failure(what, e);
    }

    /** The post-processing results changed while one operation read them (RPC reads the file once). */
    static DataAccessException changed(VCSimulationDataIdentifier id) {
        return new DataAccessException("Reading the post-processing results of " + describe(id) + " failed: they "
                + "changed while being read (the simulation was run again); try again");
    }

    /** RPC's answer for data values or a time series of results without a post-processing file. */
    static DataAccessException noOutput(VCSimulationDataIdentifier id) {
        return new DataAccessException("Simulation '" + id.getID() + "' has no post-processing output ('"
                + SimulationData.createCanonicalPostProcessFileName(id) + "' not found)");
    }

    private void requireArrow() throws DataAccessException {
        if (!arrowAvailable.getAsBoolean()) {
            lg.error(SimulationDataV2Facade.ARROW_MISSING);
            throw new DataAccessException(SimulationDataV2Facade.ARROW_MISSING);
        }
    }

    private void fire(VCDataJobID job, int type, VCSimulationDataIdentifier id) {
        Consumer<DataJobEvent> sink = dataJobEvents;
        if (job == null || !job.isBackgroundTask() || sink == null) {
            return;
        }
        sink.accept(new DataJobEvent(job, type, id.getDataKey(), id.getID(), 0.0));
    }

    private static String describe(VCSimulationDataIdentifier id) {
        return "simulation " + id.getSimulationKey() + " job " + id.getJobIndex();
    }
}
