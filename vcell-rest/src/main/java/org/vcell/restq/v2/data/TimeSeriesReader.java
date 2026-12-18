package org.vcell.restq.v2.data;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.ElementRanges;
import org.vcell.api.dto.data.FunctionDefinition;
import org.vcell.api.dto.data.LineScan;
import org.vcell.api.dto.data.LineScanQuery;
import org.vcell.api.dto.data.MeshSummary;
import org.vcell.api.dto.data.RegionStatistics;
import org.vcell.api.dto.data.RegionStatisticsQuery;
import org.vcell.api.dto.data.RegionStatisticsRequest;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.TimeSeries;
import org.vcell.api.dto.data.TimeSeriesQuery;
import org.vcell.api.dto.data.TimeSeriesRequest;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.LineScanMapper;
import org.vcell.api.mapping.data.TimeSeriesMapper;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TSJobResultsSpaceStats;
import org.vcell.util.document.TimeSeriesJobResults;
import org.vcell.util.document.TimeSeriesJobSpec;

import cbit.vcell.simdata.DataSetControllerImpl;
import cbit.vcell.solver.AnnotatedFunction;
import cbit.vcell.solvers.CartesianMesh;

/**
 * Time series, region statistics and line scans (docs/api-v2-time-series-design.md §3, §5; RPC D16 and D4): the
 * request checked against the dataset's {@code info} and mesh, every cap checked, the response's memory reserved, all
 * before anything is read; then {@code DataSetControllerImpl} on a storage worker, as the field reads run.
 *
 * <p><b>Caps</b> (§0, TS-6; all {@code 413 too-large} before reading): the answer's values ({@code result-max-values},
 * 2^24), the values the read takes from storage ({@code work-max-values}, 2^27, a quarter for anonymous readers),
 * RPC's own 20 MB job rule on the controller's indexed path, and the JSON form's {@code json-max-values}. The body's
 * own limits (1 MB, 64 series, 65,536 points) are checked before resolution ({@link TimeSeriesMapper#validateQuery}).
 *
 * <p><b>Statistics</b> are P-4 as written (TS-7): only the elements of a region in its variable's domain are used
 * ({@code count}, {@code missingCount}), and the controller computes them with {@code TimeSeriesRule.V2}. A region with
 * no element in its variable's domain is {@code 400 wrong-domain}.
 *
 * <p><b>D-20</b>: an anonymous read is debited by the larger of the bytes it held and the bytes it read
 * ({@link ByteReservations.Reservation#countRead}).
 *
 * <p>Finite-volume, Chombo and moving-boundary results are served (design §0.1 (a)); other formats are {@code 400
 * unsupported-format}. Chombo (FM-8): the sentinel is NaN in values and missing in region statistics. Moving boundary:
 * read a whole block at a time ({@code TimeSeriesRule.V2}), where RPC's indexed read fails (design §4.2a).
 */
public final class TimeSeriesReader {

    /** The formats served: those whose field values are (FieldValuesMapper), design §0.1 (a). */
    static final java.util.Set<ResultsFormat> SERVED_FORMATS =
            java.util.EnumSet.of(ResultsFormat.FINITE_VOLUME, ResultsFormat.CHOMBO, ResultsFormat.MOVING_BOUNDARY);

    private static final Logger lg = LogManager.getLogger(TimeSeriesReader.class);

    /** Heap bytes a value of the JSON form holds: a boxed double and its slot. */
    static final long JSON_BYTES_PER_VALUE = 24;

    /** Reserved besides the values: the request's arrays, the controller's bookkeeping, an Arrow batch's least buffer. */
    static final long OVERHEAD_BYTES = 256 << 10;

    /** The statistics a region has per time (min, max, mean, weighted mean, sum, integral). */
    static final int STATISTICS = 6;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final long maxValues;
    private final long maxWork;
    private final long jsonMaxValues;
    private final int maxTimes;
    private final int batchValues;

    /**
     * @param maxValues     {@code vcell.api.data.time-series-max-values}: the most values one answer may carry
     * @param maxWork       {@code vcell.api.data.time-series-max-work}: the most values one request may read (a quarter
     *                      for anonymous readers)
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}
     * @param maxTimes      {@code vcell.api.data.time-series.max-times}: the most saved times one time-series or
     *                      region-statistics request may read, counted after the window's {@code every}
     * @param batchValues   values per Arrow record batch
     */
    public TimeSeriesReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                            Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxValues,
                            long maxWork, long jsonMaxValues, int maxTimes, int batchValues) {
        if (maxValues < 1 || maxWork < 1 || jsonMaxValues < 0 || maxTimes < 1 || batchValues < 1) {
            throw new IllegalArgumentException("time-series limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.maxValues = maxValues;
        this.maxWork = maxWork;
        this.jsonMaxValues = jsonMaxValues;
        this.maxTimes = maxTimes;
        this.batchValues = batchValues;
    }

    /** The work cap of a read of {@code share}: a quarter for anonymous readers (TS-6). */
    long maxWork(DataShare share) {
        return share.anonymous() ? Math.max(1, maxWork / 4) : maxWork;
    }

    // ------------------------------------------------------------------ time series (D16 values)

    /**
     * The heap a region element takes while its statistics are computed: its decoded index and in-domain copy (4 + 4),
     * the controller's weight (8) and, on its special path, a one-value array per element (~24).
     */
    static final long REGION_BYTES_PER_ELEMENT = 40;

    /** A time series for a response in {@code form}, holding its memory reservation. */
    public HeldRead<TimeSeries> timeSeries(ResolvedDataset dataset, TimeSeriesQuery query, BulkRepresentations.Form form)
            throws DataAccessException {
        String what = "time series of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                long started = System.nanoTime();
                Prepared p = prepare(dataset, query.meshId(), query.functions());
                List<FieldError> errors = TimeSeriesMapper.validate(p.info, p.mesh, query);
                if (!errors.isEmpty()) {
                    throw invalid(errors);
                }
                int[] timeIndexes = TimeSeriesMapper.timeIndexes(query.window());
                requireTimesWithin(timeIndexes.length);
                long values = 0;
                List<String> variables = new ArrayList<>();
                List<VariableKind> kinds = new ArrayList<>();
                for (TimeSeriesRequest s : query.series()) {
                    values += (long) ((org.vcell.api.dto.data.IndexPoints) s.points()).indices().size() * timeIndexes.length;
                    variables.add(s.variable());
                    kinds.add(FieldValuesMapper.variableOf(p.info, s.variable()).kind());
                }
                requireResultWithin(values, form);
                TimeSeriesJobSpec spec = TimeSeriesMapper.toJobSpec(query, p.info.times(),
                        TimeSeriesMapper.jobId(dataset.dataIdentifier().getOwner()));
                long read = plan(dataset, p, spec, variables, timeIndexes.length, reservation);
                reservation.resize(heldBytes(values, form) + p.planMemory);
                TimeSeriesJobResults results = storage.get().timeSeries(dataset.dataIdentifier(), spec, p.functions,
                        DataSetControllerImpl.TimeSeriesRule.V2);
                abandoned(reservation);
                if (!(results instanceof TSJobResultsNoStats r)) {
                    throw new DataAccessException("the time series of " + dataset + " came back as "
                            + (results == null ? "nothing" : results.getClass().getSimpleName()));
                }
                TimeSeries ts = TimeSeriesMapper.toDto(r, query.meshId(), timeIndexes, kinds);
                reservation.countRead(8 * read);
                reservation.resize(heldBytes(values, form));
                lg.info("time series of {}: {} series x {} times, {} values, {} values read, {} ({} ms)", dataset,
                        variables.size(), timeIndexes.length, values, read, form,
                        (System.nanoTime() - started) / 1_000_000);
                return new HeldRead<>(ts, reservation, "this time series' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ region statistics (D16 space statistics)

    /** Region statistics for a response in {@code form}, holding its memory reservation. */
    public HeldRead<RegionStatistics> regionStatistics(ResolvedDataset dataset, RegionStatisticsQuery query,
                                                       BulkRepresentations.Form form) throws DataAccessException {
        String what = "region statistics of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                long started = System.nanoTime();
                Prepared p = prepare(dataset, query.meshId(), query.functions());
                List<FieldError> errors = TimeSeriesMapper.validate(p.info, p.mesh, query);
                if (!errors.isEmpty()) {
                    throw invalid(errors);
                }
                int[] timeIndexes = TimeSeriesMapper.timeIndexes(query.window());
                requireTimesWithin(timeIndexes.length);
                int n = query.regions().size();
                String[] names = new String[n];
                int[][] indices = new int[n][];
                int[] counts = new int[n];
                int[] missing = new int[n];
                List<String> variables = new ArrayList<>();
                List<VariableKind> kinds = new ArrayList<>();
                // the work cap and the decoded regions' memory before any region is decoded: a ~1 KB body of 64 whole
                // ranges is 64 arrays of the mesh's size, each read once per time (the controller reads per region)
                long perTime = 0;
                long elements = 0;
                for (RegionStatisticsRequest r : query.regions()) {
                    perTime = saturatingAdd(perTime, valuesReadPerTime(p, FieldValuesMapper.variableOf(p.info, r.variable())));
                    elements = saturatingAdd(elements, TimeSeriesMapper.elementCount((ElementRanges) r.region()));
                }
                // FM-8: on Chombo results each variable's no-value elements are read once per request, at the window's
                // first time: a stored variable's sentinel, from storage (the cached block has NaN there); a function's
                // NaN, from its field values (D15: evaluated from arguments whose sentinel is NaN). One array is held at
                // a time; only its mask is kept.
                boolean chombo = p.info.format() == ResultsFormat.CHOMBO;
                java.util.Set<String> noValueVariables = new java.util.HashSet<>();
                long noValueRead = 0;
                long largest = 0;
                if (chombo) {
                    for (RegionStatisticsRequest r : query.regions()) {
                        DatasetVariable v = FieldValuesMapper.variableOf(p.info, r.variable());
                        if (noValueVariables.add(v.name())) {
                            long size = valuesReadPerTime(p, v);
                            noValueRead = saturatingAdd(noValueRead, size);
                            largest = Math.max(largest, size);
                        }
                    }
                }
                requireWorkWithin(saturatingAdd(saturatingMultiply(perTime, timeIndexes.length), noValueRead),
                        dataset.share());
                reservation.resize(saturatingAdd(saturatingMultiply(REGION_BYTES_PER_ELEMENT, elements),
                        saturatingMultiply(8, largest)));
                java.util.Map<String, BitSet> noValue = new java.util.HashMap<>();
                double firstTime = p.info.times().get(timeIndexes[0]);
                // P-4's domain rule (TS-7), counted before the region is decoded: a region is at most its array's size
                for (int i = 0; i < n; i++) {
                    RegionStatisticsRequest r = query.regions().get(i);
                    DatasetVariable v = FieldValuesMapper.variableOf(p.info, r.variable());
                    ElementRanges ranges = (ElementRanges) r.region();
                    int[] all = TimeSeriesMapper.indices(ranges);
                    BitSet noValueOfV = null;
                    if (chombo) {
                        noValueOfV = noValue.get(v.name());
                        if (noValueOfV == null) {
                            noValueOfV = chomboNoValue(dataset, p, v, firstTime);
                            noValue.put(v.name(), noValueOfV);
                        }
                    }
                    BitSet outside = TimeSeriesMapper.missingElements(p.mesh, v.kind(), v.domain(), noValueOfV);
                    indices[i] = TimeSeriesMapper.inDomain(all, outside);
                    counts[i] = indices[i].length;
                    missing[i] = all.length - counts[i];
                    if (counts[i] == 0) {
                        throw invalid(List.of(TimeSeriesMapper.fieldError(TimeSeriesMapper.REGIONS + "[" + i + "].region",
                                FieldValuesMapper.WRONG_DOMAIN, "None of the region's " + all.length + " elements is in '"
                                + r.variable() + "''s domain" + (v.domain() == null ? "" : " (" + v.domain() + ")")
                                + "; statistics use only those that are.")));
                    }
                    names[i] = r.variable();
                    variables.add(r.variable());
                    kinds.add(v.kind());
                }
                noValue.clear();
                // the masks' arrays are gone: only the regions' memory is held through the read
                reservation.resize(saturatingMultiply(REGION_BYTES_PER_ELEMENT, elements));
                long values = (long) STATISTICS * n * timeIndexes.length;
                requireResultWithin(values, form);
                TimeSeriesJobSpec spec = TimeSeriesMapper.toStatisticsJobSpec(names, indices, query.window(),
                        p.info.times(), TimeSeriesMapper.jobId(dataset.dataIdentifier().getOwner()));
                long read = plan(dataset, p, spec, variables, timeIndexes.length, reservation);
                reservation.resize(heldBytes(values, form) + p.planMemory
                        + saturatingMultiply(REGION_BYTES_PER_ELEMENT, elements));
                TimeSeriesJobResults results = storage.get().timeSeries(dataset.dataIdentifier(), spec, p.functions,
                        DataSetControllerImpl.TimeSeriesRule.V2);
                abandoned(reservation);
                if (!(results instanceof TSJobResultsSpaceStats r)) {
                    throw new DataAccessException("the region statistics of " + dataset + " came back as "
                            + (results == null ? "nothing" : results.getClass().getSimpleName()));
                }
                RegionStatistics rs = TimeSeriesMapper.toDto(r, query.meshId(), timeIndexes, kinds, counts, missing);
                reservation.countRead(8 * saturatingAdd(read, noValueRead));
                reservation.resize(heldBytes(values, form));
                lg.info("region statistics of {}: {} regions x {} times, {} values read, {} ({} ms)", dataset, n,
                        timeIndexes.length, read, form, (System.nanoTime() - started) / 1_000_000);
                return new HeldRead<>(rs, reservation, "these region statistics' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ line scans (D4)

    /** A line scan (JSON only), holding its memory reservation. */
    public HeldRead<LineScan> lineScan(ResolvedDataset dataset, LineScanQuery query) throws DataAccessException {
        String what = "line scan of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                Prepared p = prepare(dataset, query.meshId(), query.functions());
                List<FieldError> errors = LineScanMapper.validate(p.info, p.mesh, query);
                if (!errors.isEmpty()) {
                    throw invalid(errors);
                }
                // at most MAX_POINTS samples (65,536), refused 413 before this (TS-6). The reply is JSON only, so it is
                // also held to json-max-values: unreachable at the default (100,000), reachable if a site lowers it; a
                // reply-size cap, so 413 too-large (CD-42, CD-106; it was 400 too-many)
                int samples = query.samples().indices().size();
                if (samples > jsonMaxValues) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "A line scan's reply has at most " + jsonMaxValues
                            + " samples; this one has " + samples + ". Ask for fewer samples.");
                }
                DatasetVariable v = FieldValuesMapper.variableOf(p.info, query.variable());
                // the block is read whole (a function evaluated over the whole field, its arguments' blocks besides)
                long read = valuesReadPerTime(p, v);
                requireWorkWithin(read, dataset.share());
                reservation.resize(8 * read + heldBytes(samples, BulkRepresentations.Form.JSON)
                        + resamplingBytes(dataset, p, List.of(query.variable())));
                double time = p.info.times().get(query.timeIndex());
                double[] values = storage.get().lineScan(dataset.dataIdentifier(), query.variable(), time,
                        LineScanMapper.volumeSelection(query), LineScanMapper.selectionType(v.kind()),
                        LineScanMapper.sampledIndexes(query), LineScanMapper.crossings(query), p.functions);
                abandoned(reservation);
                if (values == null) {
                    throw new ProblemException(ProblemType.NOT_FOUND, dataset.describe() + " has no values of '"
                            + query.variable() + "' at time index " + query.timeIndex() + ".");
                }
                reservation.countRead(8 * read);
                reservation.resize(heldBytes(samples, BulkRepresentations.Form.JSON));
                return new HeldRead<>(LineScanMapper.toDto(query.variable(), v.kind(), query.timeIndex(), time, values),
                        reservation, "this line scan's response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ shared steps

    /** The dataset's view with the query's functions, its mesh, and what storage evaluates. */
    private static final class Prepared {
        DatasetInfo info;
        CartesianMesh mesh;
        AnnotatedFunction[] functions;
        ClientFunctions.Resolved resolved;
        long planMemory;
    }

    /**
     * Step 1: the dataset's format, its mesh id, the query's functions resolved into its view (and their domains on
     * the mesh), and the mesh.
     */
    private Prepared prepare(ResolvedDataset dataset, String meshId, List<FunctionDefinition> functions)
            throws DataAccessException {
        Prepared p = new Prepared();
        DatasetInfo info = infos.info(dataset);
        if (!SERVED_FORMATS.contains(info.format())) {
            String code = info.format() == ResultsFormat.NONSPATIAL ? FieldValuesMapper.NOT_SPATIAL
                    : org.vcell.api.mapping.data.VtuMapper.UNSUPPORTED_FORMAT;
            throw invalid(List.of(TimeSeriesMapper.fieldError("simulationId", code, "Time series, region statistics and line scans "
                    + "are served for finite-volume, Chombo and moving-boundary results; these are " + info.format().value()
                    + ".")));
        }
        if (info.meshes() == null || info.meshes().stream().map(MeshSummary::meshId).noneMatch(meshId::equals)) {
            throw new ProblemException(ProblemType.NOT_FOUND, dataset.describe() + " has no mesh '" + meshId
                    + "' (info.meshes lists them).");
        }
        if (functions != null && !functions.isEmpty()) {
            ClientFunctions.Resolved resolved = ClientFunctions.resolve(info, functions);
            if (!resolved.errors().isEmpty()) {
                throw invalid(resolved.errors());
            }
            p.resolved = resolved;
            info = resolved.info();
        }
        p.info = info;
        p.mesh = storage.get().mesh(dataset.dataIdentifier());
        if (p.resolved != null) {
            List<FieldError> domainErrors = TimeSeriesMapper.validateFunctionDomains(p.mesh, p.resolved, functions);
            if (!domainErrors.isEmpty()) {
                throw invalid(domainErrors);
            }
            List<AnnotatedFunction> evaluated = new ArrayList<>();
            for (FunctionDefinition f : functions) {
                evaluated.add(p.resolved.evaluated(f.name()));
            }
            p.functions = evaluated.toArray(new AnnotatedFunction[0]);
        } else {
            p.functions = new AnnotatedFunction[0];
        }
        return p;
    }

    /**
     * Step 2, from metadata only: the values the read takes from storage within {@code work-max-values}, and on the
     * controller's indexed path RPC's 20 MB rule; sets {@link Prepared#planMemory}. Returns the values read.
     */
    private long plan(ResolvedDataset dataset, Prepared p, TimeSeriesJobSpec spec, List<String> variables, int times,
                      ByteReservations.Reservation reservation) throws DataAccessException {
        // the controller's path first (metadata only, nothing read): the work is measured by the path it takes
        DatasetStorage.TimeSeriesPlan plan;
        try {
            plan = storage.get().timeSeriesPlan(dataset.dataIdentifier(), spec, times, p.functions);
        } catch (DatasetStorage.ClientFunctionException e) {
            throw invalid(List.of(ClientFunctions.notEvaluable("functions", e.getMessage())));
        }
        // per series, not per distinct variable: the controller reads each series' variable itself (no block cache).
        // The special path reads whole fields; the indexed path pages around the requested elements (design §5.2)
        // field data's zips are compressed (written by a ZipOutputStream): an indexed read inflates every value before
        // the element asked for, so only the whole-field measure bounds it
        boolean fieldData = dataset.dataIdentifier() instanceof org.vcell.util.document.ExternalDataIdentifier;
        long wholePerTime = 0;
        long perTime = 0;
        for (int i = 0; i < variables.size(); i++) {
            DatasetVariable v = FieldValuesMapper.variableOf(p.info, variables.get(i));
            long whole = valuesReadPerTime(p, v);
            wholePerTime = saturatingAdd(wholePerTime, whole);
            perTime = saturatingAdd(perTime, plan.special() || fieldData ? whole
                    : indexedValuesReadPerTime(p, v, spec, i));
        }
        Set<String> distinct = new LinkedHashSet<>(variables);
        long read = saturatingMultiply(perTime, times);
        requireWorkWithin(read, dataset.share());
        if (!plan.special() && plan.memory() > DataSetControllerImpl.MAX_TIME_SERIES_MEMORY) {
            boolean functions = false;
            for (String name : distinct) {
                functions |= FieldValuesMapper.variableOf(p.info, name).function();
            }
            throw new ProblemException(ProblemType.TOO_LARGE,
                    DataSetControllerImpl.timeSeriesTooLargeMessage(functions, plan.memory()));
        }
        // the special path holds a whole field per variable at a time besides the answer; the indexed path RPC's estimate
        p.planMemory = plan.special() ? saturatingMultiply(8, wholePerTime) : plan.memory();
        p.planMemory = saturatingAdd(p.planMemory, resamplingBytes(dataset, p, distinct));
        return read;
    }

    /**
     * FM-8: the elements of {@code v} with no value on Chombo results, at {@code time}: a stored variable's sentinel in
     * its stored values (read from storage, a new array), a function's NaN in its field values (D15, whose arguments'
     * sentinel is NaN). The embedded boundary does not move and the mesh is one for all times, so one time tells them.
     */
    private BitSet chomboNoValue(ResolvedDataset dataset, Prepared p, DatasetVariable v, double time)
            throws DataAccessException {
        if (!v.function()) {
            return FieldValuesMapper.chomboSentinel(storage.get().readField(dataset.dataIdentifier(), v.name(), time, false)
                    .values());
        }
        double[] values;
        try {
            values = storage.get().readField(dataset.dataIdentifier(), v.name(), time, p.functions).values();
        } catch (DatasetStorage.ClientFunctionException e) {
            throw invalid(List.of(ClientFunctions.notEvaluable(v.name(), e.getMessage())));
        }
        BitSet nan = new BitSet(values.length);
        for (int i = 0; i < values.length; i++) {
            if (Double.isNaN(values[i])) {
                nan.set(i);
            }
        }
        return nan;
    }

    /**
     * CD-19: the bytes of the field data sets the functions among {@code names} read whose resampled file is missing:
     * evaluation resamples each (on the first time it reads) and holds the set's block beside the resampled array, which
     * {@link #valuesReadPerTime} counts.
     */
    private long resamplingBytes(ResolvedDataset dataset, Prepared p, java.util.Collection<String> names)
            throws DataAccessException {
        List<cbit.vcell.field.FieldFunctionArguments> calls = new ArrayList<>();
        for (String name : names) {
            for (cbit.vcell.field.FieldFunctionArguments call : FieldReader.fieldDataCalls(p.info,
                    FieldValuesMapper.variableOf(p.info, name))) {
                if (!calls.contains(call)) {
                    calls.add(call);
                }
            }
        }
        long values = FieldReader.fieldDataInputs(storage.get(), dataset.dataIdentifier(), calls).resamplingValues();
        return saturatingMultiply(8, values);
    }

    /**
     * The values one saved time of series {@code i} ({@code v}) reads on the controller's indexed path: pages around its
     * points (and a function's arguments' and the crossings'), {@link TimeSeriesMapper#indexedValuesReadPerTime}. On
     * Chombo results the indexed read copies each saved time's whole HDF5 file and reads the variable's whole dataset
     * ({@code ChomboSimDataReader}): counted, as before, as one whole field, which is less than that copy (design §7.3).
     */
    private static long indexedValuesReadPerTime(Prepared p, DatasetVariable v, TimeSeriesJobSpec spec, int i) {
        if (p.info.format() != ResultsFormat.FINITE_VOLUME) {
            return valuesReadPerTime(p, v);
        }
        int whole = Math.max(TimeSeriesMapper.arraySize(p.mesh, v.kind()), 0);
        long[] arguments = v.function() ? FieldReader.argumentSizes(p.info, v, p.mesh, whole) : new long[0];
        int[][] crossings = spec.getCrossingMembraneIndices();
        int crossed = crossings == null || i >= crossings.length ? 0 : TimeSeriesMapper.crossingCount(crossings[i]);
        return TimeSeriesMapper.indexedValuesReadPerTime(spec.getIndices()[i], whole, arguments, crossed,
                storedVariables(p.info));
    }

    /** The blocks of a saved time's file: the stored variables (region sizes included). */
    static int storedVariables(DatasetInfo info) {
        int n = 0;
        for (DatasetVariable v : info.variables()) {
            n += v.function() ? 0 : 1;
        }
        return n;
    }

    /** The values one saved time of {@code v} reads: its whole block, and for a function each argument's block. */
    private static long valuesReadPerTime(Prepared p, DatasetVariable v) {
        int whole = Math.max(TimeSeriesMapper.arraySize(p.mesh, v.kind()), 0);
        long read = whole;
        if (v.function()) {
            for (long a : FieldReader.argumentSizes(p.info, v, p.mesh, whole)) {
                read = saturatingAdd(read, Math.max(a, 0));
            }
        }
        return read;
    }

    private void requireWorkWithin(long read, DataShare share) {
        long cap = maxWork(share);
        if (read > cap) {
            throw new ProblemException(ProblemType.TOO_LARGE, "This request reads about " + read + " values from storage, "
                    + "more than the " + cap + " one request may read" + (share.anonymous() ? " for visitors who are not "
                    + "signed in" : "") + ". Ask for fewer saved times per request (the window) or fewer variables.");
        }
    }

    /**
     * The saved-time cap (design §5.2, decided 2026-12-18): a request reads at most {@link #maxTimes} saved times, one
     * results file each, counted after the window's {@code every}; above it {@code 413 too-large} with the cap as
     * {@code maxTimes}, so a client can size its windows. Checked before anything of the window is read: cold storage
     * takes 25-35 ms a file (§7.3), so a request inside the cap stays inside the 30 s storage timeout.
     */
    private void requireTimesWithin(int times) {
        if (times > maxTimes) {
            throw ProblemException.tooManyTimes("This request reads " + times + " saved times, more than the " + maxTimes
                    + " one request may read. Split the window into requests of at most " + maxTimes + " saved times, "
                    + "or read every n-th time (the window's 'every').", maxTimes);
        }
    }

    private void requireResultWithin(long values, BulkRepresentations.Form form) {
        if (values > maxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The answer would have " + values + " values, more than the "
                    + maxValues + " one response may carry. Ask for fewer saved times per request (the window), or "
                    + "fewer points.");
        }
        if (form == BulkRepresentations.Form.JSON && values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The answer would have " + values + " values, over the JSON "
                    + "limit of " + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
    }

    /** The bytes the response holds: the answer's doubles, and the JSON form's boxed values or an Arrow batch. */
    long heldBytes(long values, BulkRepresentations.Form form) {
        long answer = 8 * values + OVERHEAD_BYTES;
        if (form == BulkRepresentations.Form.JSON) {
            return answer + JSON_BYTES_PER_VALUE * values;
        }
        return answer + FieldReader.arrowVectorBytes(values, batchValues, 8);
    }

    private static void abandoned(ByteReservations.Reservation reservation) {
        if (reservation.isClosed()) {
            throw new ServiceUnavailableException("The read was abandoned. Try again later.",
                    SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, null);
        }
    }

    static ProblemException invalid(List<FieldError> errors) {
        return TimeSeriesResource.validationFailed(errors);
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        try {
            return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what, () -> store.onPrimary(id) ? read.call() : w.onSecondary(what, read)));
        } catch (DatasetStorage.ClientFunctionException e) {
            // an expression storage could not evaluate: the client's, so 400, as field-values/query answers it
            throw invalid(List.of(ClientFunctions.notEvaluable("functions", e.getMessage())));
        }
    }

    private static long saturatingAdd(long a, long b) {
        long r = a + b;
        return r < 0 ? Long.MAX_VALUE : r;
    }

    private static long saturatingMultiply(long a, long b) {
        if (a <= 0 || b <= 0) {
            return 0;
        }
        return a > Long.MAX_VALUE / b ? Long.MAX_VALUE : a * b;
    }
}
