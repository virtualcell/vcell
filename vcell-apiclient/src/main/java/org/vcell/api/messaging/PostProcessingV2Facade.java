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
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesColumn;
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
 *   {@code ==}, as the reader finds it, or every time for an all-times request (VirtualFRAP's import), then P2 for each
 *   (in parallel); each image cut to the {@code DataIndexHelper}'s plane or indexes with the reader's own
 *   {@code Hdf5DataProcessingReaderPure.selected}. The request's helpers are echoed.</li>
 *   <li><b>Time series</b> ({@code DataProcessingOutputTimeSeriesOP}): the reader's selection (P1's times in
 *   {@code [start, end]}; every {@code step}-th; a step below 1 the first only) as P3 windows: the variables and indices
 *   in as many calls as P3's caps need (16 variables, 65,536 indices, a 64 KB body), each over windows of whole times
 *   within the work and answer sizes of the time series' windows, put back together. An empty selection, and a
 *   variable without indices, are answered without a request, as the reader answers them. A background job's completion or failure is delivered as a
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

    /** P3's caps on one call (its body validation and the body filter): what a call is split within. */
    public static final int MAX_VARIABLES = PostProcessingMapper.MAX_VARIABLES;
    public static final int MAX_INDICES = PostProcessingMapper.MAX_INDICES;
    /** The body's size cap with a quarter to spare, and what a body has besides its names and indices. */
    public static final int MAX_BODY_BYTES = org.vcell.api.mapping.data.ClientFunctions.MAX_BODY_BYTES * 3 / 4;
    static final int BODY_OVERHEAD = 256;

    private volatile int maxVariables = MAX_VARIABLES;
    private volatile int maxIndices = MAX_INDICES;
    private volatile int maxBodyBytes = MAX_BODY_BYTES;
    /** Per call, the values read and answered the facade aims at: those of the time series' windows (§6.2). */
    private volatile long windowWork = SimulationDataV2Facade.WINDOW_WORK;
    private volatile long windowValues = SimulationDataV2Facade.WINDOW_RESULT_VALUES;

    /** For tests: other caps on one P3 call (variables, indices, body bytes, values read, values answered). */
    public void setTimeSeriesLimitsForTesting(int variables, int indices, int bodyBytes, long work, long values) {
        maxVariables = variables;
        maxIndices = indices;
        maxBodyBytes = bodyBytes;
        windowWork = work;
        windowValues = values;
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
        PostProcessingInfo dto = withStatistics(id);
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
        // every post-processing time (LoadFRAPData, FrapDataUtils), or each time asked for found by the reader's ==
        boolean allTimes = op.getTimePointHelper().isAllTimePoints();
        double[] requested = allTimes ? new double[0] : op.getTimePointHelper().getTimePoints();
        int[] indexes = new int[allTimes ? dto.times().size() : requested.length];
        for (int i = 0; i < indexes.length && allTimes; i++) {
            indexes[i] = i;
        }
        for (int i = 0; i < indexes.length && !allTimes; i++) {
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
        PostProcessingImage image = PostProcessingMapper.imageOf(dto, variable);
        int planes = image == null ? 1 : Math.max(1, image.sizeZ());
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
                    // the whole image, one z plane or the indexes asked for, cut as the reader cuts them
                    values[i] = cbit.vcell.simdata.Hdf5DataProcessingReaderPure.selected(reads.get(i - start).join(),
                            planes, op.getDataIndexHelper());
                } catch (CompletionException | java.util.concurrent.CancellationException e) {
                    reads.forEach(f -> f.cancel(true));
                    Throwable cause = e.getCause() == null ? e : e.getCause();
                    if (cause instanceof DataAccessException d) {
                        throw d;
                    }
                    throw new DataAccessException("Reading post-processing image " + variable + " of " + describe(id)
                            + " failed: " + cause, cause);
                } catch (RuntimeException e) {
                    // a slice or index the image does not have (RPC's message, wrapped as RPC wraps it): stop the rest
                    reads.forEach(f -> f.cancel(true));
                    throw e;
                }
            }
        }
        if (indexes.length > 1) {
            // RPC reads the file once; several P2 reads must have read one run (a re-run with the same times passes
            // each read's check of its time): the results' version after the last read is the one P1 was read at
            PostProcessingInfo after = requireCatalogue(id);
            if (!java.util.Objects.equals(after.postProcessingVersion(), dto.postProcessingVersion())) {
                throw changed(id);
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
        double[] times = new double[selected.size()];
        for (int k = 0; k < times.length; k++) {
            times[k] = dto.times().get(selected.get(k));
        }
        // the reader's answer: row 0 of each variable is the one times array; a variable without indices is that row
        // alone (the reader still reads its image, so a name that is no image fails, as there)
        double[][][] values = new double[variables.length][][];
        for (int v = 0; v < variables.length; v++) {
            values[v] = new double[indices[v].length + 1][];
            values[v][0] = times;
            if (indices[v].length == 0 && PostProcessingMapper.imageOf(dto, variables[v]) == null) {
                throw new DataAccessException("Reading the post-processing time series of " + describe(id)
                        + " failed: " + variables[v] + " is not a post-processing image");
            }
        }
        // one or more P3 calls: the query's variables and indices in pieces within P3's caps, each over windows of
        // whole times within the work and result sizes (as the time series' windows), put back together in place
        long[] pixels = new long[variables.length];
        for (int v = 0; v < variables.length; v++) {
            PostProcessingImage image = PostProcessingMapper.imageOf(dto, variables[v]);
            pixels[v] = image == null ? 1 : PostProcessingMapper.pixelCount(image);
        }
        // windows that do not start at the selection's first time are re-selected by the server by value, which gives
        // back the same indexes only for strictly increasing times; otherwise each call reads the whole selection (over
        // the server's work cap that call is refused: an error rather than another selection's values)
        boolean increasing = true;
        for (int k = 1; k < times.length; k++) {
            increasing &= times[k] > times[k - 1];
        }
        int calls = 0;
        for (List<Piece> request : requests(variables, indices, pixels)) {
            long workPerTime = 0;
            long valuesPerTime = 0;
            for (Piece piece : request) {
                PostProcessingImage image = PostProcessingMapper.imageOf(dto, variables[piece.variable()]);
                workPerTime += image == null ? 1 : PostProcessingMapper.pixelCount(image);
                valuesPerTime += piece.to() - piece.from();
            }
            int perWindow = !increasing ? selected.size() : (int) Math.max(1, Math.min(selected.size(),
                    Math.min(windowWork / Math.max(1, workPerTime), windowValues / Math.max(1, valuesPerTime))));
            for (int k0 = 0; k0 < selected.size(); k0 += perWindow) {
                int k1 = Math.min(selected.size(), k0 + perWindow);
                read(id, dto, variables, indices, request, selected.subList(k0, k1), step, k0, values);
                calls++;
            }
        }
        if (calls > 1) {
            // RPC reads the file once; several calls must have read one run: the results' version after the last call
            // is the one P1 was read at (a re-run with the same times would pass every call's check of the times)
            PostProcessingInfo after = requireCatalogue(id);
            if (!java.util.Objects.equals(after.postProcessingVersion(), dto.postProcessingVersion())) {
                throw changed(id);
            }
        }
        return new DataOperationResults.DataProcessingOutputTimeSeriesValues(id,
                new TSJobResultsNoStats(variables, indices, times, values));
    }

    /** A variable's indices {@code [from, to)} in one P3 call. */
    record Piece(int variable, int from, int to) {
    }

    /**
     * The query in P3 calls: variables in order, each one's indices in order, a call closed when another piece would
     * take it past {@link #maxVariables} variables, {@link #maxIndices} indices or {@link #maxBodyBytes} of body
     * (counted as the body's JSON, with room to spare), or another variable past {@link #windowWork} pixels per time. Variables without indices are answered locally.
     */
    List<List<Piece>> requests(String[] variables, int[][] indices, long[] pixels) {
        List<List<Piece>> requests = new ArrayList<>();
        List<Piece> current = new ArrayList<>();
        long bytes = BODY_OVERHEAD;
        long work = 0;
        int count = 0;
        // a call always takes at least one index: a single name too long for the body (thousands of characters) is
        // sent and refused by the server, which no image name is
        for (int v = 0; v < variables.length; v++) {
            int from = 0;
            for (int i = 0; i < indices[v].length; i++) {
                long more = String.valueOf(indices[v][i]).length() + 1;
                boolean opening = i == from;   // this index opens the variable's piece in the call
                long opened = opening ? variables[v].length() * 6L + 16 : 0;   // a name, quoted and escaped at worst
                // a call reads each of its variables' whole images per time: within windowWork for one time, so that
                // a window of one time is never over the server's work cap (a single image over it cannot be split)
                if (count > 0 && (count + 1 > maxIndices || bytes + more + opened > maxBodyBytes
                        || (opening && (current.size() + 1 > maxVariables || work + pixels[v] > windowWork)))) {
                    if (i > from) {
                        current.add(new Piece(v, from, i));
                    }
                    requests.add(current);
                    current = new ArrayList<>();
                    bytes = BODY_OVERHEAD;
                    count = 0;
                    work = 0;
                    from = i;
                    opened = variables[v].length() * 6L + 16;
                }
                if (opened > 0) {
                    work += pixels[v];
                }
                bytes += more + opened;
                count++;
            }
            if (indices[v].length > from) {
                current.add(new Piece(v, from, indices[v].length));
            }
        }
        if (!current.isEmpty()) {
            requests.add(current);
        }
        return requests;
    }

    /** One P3 call: {@code request}'s pieces at the selected times {@code window}, into {@code values} from time k0. */
    private void read(VCSimulationDataIdentifier id, PostProcessingInfo dto, String[] variables, int[][] indices,
                      List<Piece> request, List<Integer> window, int step, int k0, double[][][] values)
            throws DataAccessException {
        List<String> vars = new ArrayList<>(request.size());
        List<List<Integer>> idx = new ArrayList<>(request.size());
        for (Piece piece : request) {
            vars.add(variables[piece.variable()]);
            List<Integer> l = new ArrayList<>(piece.to() - piece.from());
            for (int i = piece.from(); i < piece.to(); i++) {
                l.add(indices[piece.variable()][i]);
            }
            idx.add(l);
        }
        PostProcessingTimeSeriesQuery query = new PostProcessingTimeSeriesQuery(vars, idx, window.get(0),
                window.get(window.size() - 1), window.size() == 1 ? null : step);
        SimulationDataClient.Answer<PostProcessingTimeSeries> answer;
        try {
            answer = v2.queryPostProcessingTimeSeries(id.getSimulationKey().toString(), id.getJobIndex(), query,
                    PostProcessingMapper::timeSeriesFromArrow);
        } catch (ApiException e) {
            throw noOutputOr(id, e, "Reading the post-processing time series of " + describe(id) + " failed");
        }
        PostProcessingTimeSeries body = answer.body();
        if (body != null && (!window.equals(body.timeIndexes())
                || !window.stream().map(dto.times()::get).toList().equals(body.times()))) {
            // the post-processing file changed between P1 and P3 (a re-run)
            throw changed(id);
        }
        int c = 0;
        for (Piece piece : request) {
            for (int i = piece.from(); i < piece.to(); i++, c++) {
                PostProcessingTimeSeriesColumn col = body == null || c >= body.columns().size() ? null : body.columns().get(c);
                if (col == null || !variables[piece.variable()].equals(col.variable()) || col.index() != indices[piece.variable()][i]
                        || col.values() == null || col.values().size() != window.size()) {
                    throw new DataAccessException("Reading the post-processing time series of " + describe(id)
                            + " failed: the answer could not be read (column " + c + " is "
                            + (col == null ? "missing" : col.variable() + "[" + col.index() + "]") + ")");
                }
                double[] row = values[piece.variable()][1 + i];
                if (row == null) {
                    row = values[piece.variable()][1 + i] = new double[values[piece.variable()][0].length];
                }
                for (int k = 0; k < window.size(); k++) {
                    row[k0 + k] = col.values().get(k);
                }
            }
        }
        if (body != null && c != body.columns().size()) {
            throw new DataAccessException("Reading the post-processing time series of " + describe(id)
                    + " failed: the answer could not be read (more columns than the query)");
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

    /**
     * P1 without the statistics (the times and images; values and time series need no more), or null for results
     * without a post-processing file ({@code 400 no-output}).
     */
    private PostProcessingInfo catalogue(VCSimulationDataIdentifier id) throws DataAccessException {
        return page(id, Integer.MAX_VALUE);
    }

    /** P1 with the statistics' values from time index {@code from} (a page), or null without a post-processing file. */
    private PostProcessingInfo page(VCSimulationDataIdentifier id, int from) throws DataAccessException {
        try {
            return v2.getPostProcessingInfo(id.getSimulationKey().toString(), id.getJobIndex(), from).body();
        } catch (ApiException e) {
            if (isNoOutput(e)) {
                return null;
            }
            throw SimulationDataV2Facade.failure("Reading the post-processing results of " + describe(id) + " failed", e);
        }
    }

    /**
     * P1 with every statistic value, a page at a time (#2557: one response carries json-max-values; RPC answers a run
     * of any size): the pages' values put together, every page of the same results' version; null without the file.
     */
    private PostProcessingInfo withStatistics(VCSimulationDataIdentifier id) throws DataAccessException {
        PostProcessingInfo first = page(id, 0);
        if (first == null || first.statistics() == null || first.statistics().isEmpty()) {
            return first;
        }
        int times = first.times().size();
        List<List<Double>> values = new ArrayList<>();
        for (var st : first.statistics()) {
            values.add(new ArrayList<>(st.values()));
        }
        int from = first.statistics().get(0).values().size();
        while (from < times) {
            PostProcessingInfo next = page(id, from);
            if (next == null || !java.util.Objects.equals(next.postProcessingVersion(), first.postProcessingVersion())
                    || next.statistics().size() != values.size()) {
                throw changed(id);
            }
            int n = next.statistics().get(0).values().size();
            if (n == 0) {
                throw new DataAccessException("Reading the post-processing results of " + describe(id) + " failed: "
                        + "the page at time index " + from + " has no statistic values");
            }
            for (int c = 0; c < values.size(); c++) {
                values.get(c).addAll(next.statistics().get(c).values());
            }
            from += n;
        }
        List<org.vcell.api.dto.data.PostProcessingStatistic> statistics = new ArrayList<>(values.size());
        for (int c = 0; c < values.size(); c++) {
            var st = first.statistics().get(c);
            statistics.add(new org.vcell.api.dto.data.PostProcessingStatistic(st.name(), st.unit(), values.get(c)));
        }
        return new PostProcessingInfo(first.postProcessingVersion(), first.times(), statistics, first.images());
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
