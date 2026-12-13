package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.PostProcessingImage;
import org.vcell.api.dto.data.PostProcessingImageValues;
import org.vcell.api.dto.data.PostProcessingInfo;
import org.vcell.api.dto.data.PostProcessingTimeSeries;
import org.vcell.api.dto.data.PostProcessingTimeSeriesQuery;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.PostProcessingMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.util.document.TSJobResultsNoStats;
import org.vcell.util.document.TimeSeriesJobResults;

import cbit.vcell.simdata.DataOperation;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.DataIndexHelper;
import cbit.vcell.simdata.DataOperation.DataProcessingOutputDataValuesOP.TimePointHelper;
import cbit.vcell.simdata.DataOperationResults;

/**
 * A job's post-processing results, thin v2 (docs/api-v2-exports-postprocessing-design.md §5; RPC D18
 * {@code doDataOperation}): P1 the catalogue, P2 an image at a post-processing time, P3 values at pixels over
 * post-processing times. Every read is RPC's own ({@link DatasetStorage#postProcessing}, which is
 * {@code DataSetControllerImpl.doDataOperation}) on a storage worker, so v2 answers what RPC answers by construction; the
 * mapper only changes the form.
 *
 * <p><b>Limits</b> (§5.3; all {@code 413 too-large}): P1 at most {@code json-max-values} statistic values (it has no
 * Arrow form); P2 at most {@code field-max-values} pixels, and {@code json-max-values} in JSON; P3 at most
 * {@code field-max-values} values answered (and {@code json-max-values} in JSON), and at most
 * {@code timeseries-max-work} values read (a quarter for anonymous readers, as the time series' TS-6), counted as whole
 * images, which is how the reader reads them. Memory is reserved from the data area's budget before each read: the
 * catalogue as a read of unknown size (as VD-5's post-processing field values), then the answer's own size.
 *
 * <p><b>No output</b>: a dataset whose {@code info.outputs.postProcessing} is false is {@code 400 validation-failed},
 * code {@code no-output}, before storage is read again.
 */
public final class PostProcessingReader {

    private static final Logger lg = LogManager.getLogger(PostProcessingReader.class);

    private static final String INFO_VERSION = "post-processing-info-v1";
    private static final String IMAGE_VERSION = "post-processing-image-v1";

    /** Reserved besides the values: the reader's own objects, an Arrow batch's least buffer. */
    static final long OVERHEAD_BYTES = 256 << 10;

    /** Heap bytes a value of the JSON form holds: a boxed double and its slot. */
    static final long JSON_BYTES_PER_VALUE = 24;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final long maxValues;
    private final long maxWork;
    private final long jsonMaxValues;

    /**
     * @param maxValues     {@code vcell.api.data.field-max-values}: the most values one answer may carry
     * @param maxWork       {@code vcell.api.data.timeseries-max-work}: the most values P3 may read (a quarter anonymous)
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}
     */
    public PostProcessingReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                                Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxValues,
                                long maxWork, long jsonMaxValues) {
        if (maxValues < 1 || maxWork < 1 || jsonMaxValues < 0) {
            throw new IllegalArgumentException("post-processing limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.maxValues = maxValues;
        this.maxWork = maxWork;
        this.jsonMaxValues = jsonMaxValues;
    }

    // ------------------------------------------------------------------ P1

    /** P1: the catalogue (JSON only), holding its memory reservation. */
    public HeldRead<PostProcessingInfo> info(ResolvedDataset dataset) throws DataAccessException {
        return info(dataset, null);
    }

    /**
     * P1 with {@code statisticsFromTimeIndex}: the statistics' values from that time, as many whole times as fit within
     * {@code json-max-values}; at or past the last time, none. {@code from} null: every value, {@code 413} over the limit.
     */
    public HeldRead<PostProcessingInfo> info(ResolvedDataset dataset, Integer from) throws DataAccessException {
        String what = "post-processing info of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                long started = System.nanoTime();
                requireOutput(dataset);
                String fingerprint = storage.get().postProcessingFingerprint(dataset.dataIdentifier());
                reservation.resize(unknownSize(reservation));
                // the caps first, from the catalogue (no statistic's values: one dataset per time, the costly part):
                // a request over them answers the same 413 without reading the values (PP-9)
                DataOperationResults.DataProcessingOutputInfo catalogue = readInfo(dataset, false);
                int catalogueChannels = PostProcessingMapper.statisticCount(catalogue);
                int catalogueTimes = catalogue.getVariableTimePoints() == null ? 0 : catalogue.getVariableTimePoints().length;
                refuseOverCaps(from, catalogueChannels, catalogueTimes, (long) catalogueChannels * catalogueTimes,
                        reservation);
                DataOperationResults.DataProcessingOutputInfo info = readInfo(dataset, true);
                abandoned(reservation);
                long values = PostProcessingMapper.statisticValueCount(info);
                PostProcessingInfo dto;
                int channels = PostProcessingMapper.statisticCount(info);
                int times = info.getVariableTimePoints() == null ? 0 : info.getVariableTimePoints().length;
                // again from what was read: the file may have changed since (statistics longer than the times are refused
                // here; shorter ones fail the length check below, or toDto)
                refuseOverCaps(from, channels, times, values, reservation);
                if (from == null) {
                    dto = PostProcessingMapper.toDto(info, infoVersion(dataset, fingerprint));
                } else {
                    for (String name : info.getVariableNames()) {
                        double[] v = info.getVariableStatValues() == null ? null : info.getVariableStatValues().get(name);
                        if (v != null && v.length != times) {
                            throw new DataAccessException("post-processing statistic " + name + " has " + v.length
                                    + " values for " + times + " times");
                        }
                    }
                    int perPage = PostProcessingMapper.statisticTimesPerPage(channels, jsonMaxValues - times);
                    dto = PostProcessingMapper.toDto(info, infoVersion(dataset, fingerprint), from,
                            (int) Math.min(Integer.MAX_VALUE, (long) from + perPage));
                    values = times;
                    for (var st : dto.statistics()) {
                        values += st.values().size();
                    }
                }
                reservation.countRead(8 * values);
                reservation.resize(OVERHEAD_BYTES + (8 + JSON_BYTES_PER_VALUE) * values);
                lg.info("post-processing info of {}: {} statistics, {} images, {} times ({} ms)", dataset,
                        dto.statistics().size(), dto.images().size(), dto.times().size(),
                        (System.nanoTime() - started) / 1_000_000);
                return new HeldRead<>(dto, reservation, "this post-processing info's response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** P1's {@code ETag}, from {@code stat}s: after the check that the dataset has post-processing results. */
    public String infoVersion(ResolvedDataset dataset) throws DataAccessException {
        return onStorage(dataset, "post-processing info version of " + dataset, () -> {
            requireOutput(dataset);
            return infoVersion(dataset, storage.get().postProcessingFingerprint(dataset.dataIdentifier()));
        });
    }

    // ------------------------------------------------------------------ P2

    /** P2: one image at one post-processing time for a response in {@code form}, holding its memory reservation. */
    public HeldRead<PostProcessingImageValues> image(ResolvedDataset dataset, String variable, int timeIndex,
                                                     BulkRepresentations.Form form) throws DataAccessException {
        String what = "post-processing image " + variable + " at time index " + timeIndex + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                long started = System.nanoTime();
                requireOutput(dataset);
                String fingerprint = storage.get().postProcessingFingerprint(dataset.dataIdentifier());
                reservation.resize(unknownSize(reservation));
                PostProcessingInfo catalogue = PostProcessingMapper.catalogueOf(readInfo(dataset, false));
                List<FieldError> errors = PostProcessingMapper.validateImage(catalogue, variable, timeIndex);
                if (!errors.isEmpty()) {
                    throw invalid(errors);
                }
                long pixels = PostProcessingMapper.pixelCount(PostProcessingMapper.imageOf(catalogue, variable));
                requireResultWithin(pixels, form);
                reservation.resize(heldBytes(pixels, form, FieldReader.arrowBatchBytes(pixels, ArrowStream.DEFAULT_BATCH_VALUES)));
                double time = catalogue.times().get(timeIndex);
                DataOperationResults r = storage.get().postProcessing(dataset.dataIdentifier(),
                        new DataOperation.DataProcessingOutputDataValuesOP(dataset.dataIdentifier(), variable,
                                TimePointHelper.createSingleTimeTimePointHelper(time),
                                DataIndexHelper.createAllDataIndexesDataIndexHelper(), null, null));
                abandoned(reservation);
                if (!(r instanceof DataOperationResults.DataProcessingOutputDataValues values)
                        || values.getDataValues() == null || values.getDataValues().length != 1) {
                    throw new DataAccessException("the post-processing values of " + variable + " at " + time + " in "
                            + dataset + " came back as " + (r == null ? "nothing" : r.getClass().getSimpleName()));
                }
                double[] v = values.getDataValues()[0];
                if (v.length != pixels) {
                    throw new DataAccessException("the post-processing image " + variable + " at " + time + " in " + dataset
                            + " has " + v.length + " values, not its " + pixels + " pixels");
                }
                PostProcessingImageValues dto = PostProcessingMapper.toDto(variable, timeIndex, time,
                        imageVersion(dataset, fingerprint, variable, timeIndex, form), v);
                reservation.countRead(8 * pixels);
                lg.info("post-processing image {} at time index {} of {}: {} values, {} ({} ms)", variable, timeIndex,
                        dataset, pixels, form, (System.nanoTime() - started) / 1_000_000);
                return new HeldRead<>(dto, reservation, "this post-processing image's response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * P2's {@code ETag}, from {@code stat}s: after the check that the dataset has post-processing results. The variable
     * and time index are not checked against the file (a version never issued never matches).
     */
    public String imageVersion(ResolvedDataset dataset, String variable, int timeIndex, BulkRepresentations.Form form)
            throws DataAccessException {
        return onStorage(dataset, "post-processing image version of " + dataset, () -> {
            requireOutput(dataset);
            return imageVersion(dataset, storage.get().postProcessingFingerprint(dataset.dataIdentifier()), variable,
                    timeIndex, form);
        });
    }

    // ------------------------------------------------------------------ P3

    /** P3: values at pixels over post-processing times, for a response in {@code form}, holding its reservation. */
    public HeldRead<PostProcessingTimeSeries> timeSeries(ResolvedDataset dataset, PostProcessingTimeSeriesQuery query,
                                                         BulkRepresentations.Form form) throws DataAccessException {
        String what = "post-processing time series of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                long started = System.nanoTime();
                requireOutput(dataset);
                reservation.resize(unknownSize(reservation));
                PostProcessingInfo catalogue = PostProcessingMapper.catalogueOf(readInfo(dataset, false));
                List<FieldError> errors = PostProcessingMapper.validate(catalogue, query);
                if (!errors.isEmpty()) {
                    throw invalid(errors);
                }
                int times = PostProcessingMapper.timeIndexes(query).length;
                long values = PostProcessingMapper.valueCount(query);
                requireResultWithin(values, form);
                // the reader reads each variable's whole image at each time; it holds one image (and its copy) at a time
                long read = 0;
                long largest = 0;
                for (String variable : query.variables()) {
                    long pixels = PostProcessingMapper.pixelCount(PostProcessingMapper.imageOf(catalogue, variable));
                    read = saturatingAdd(read, saturatingMultiply(pixels, times));
                    largest = Math.max(largest, pixels);
                }
                long cap = dataset.share().anonymous() ? Math.max(1, maxWork / 4) : maxWork;
                if (read > cap) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "This request reads about " + read + " values "
                            + "from storage, more than the " + cap + " one request may read"
                            + (dataset.share().anonymous() ? " for visitors who are not signed in" : "")
                            + ". Ask for fewer post-processing times (the window or step) or fewer variables.");
                }
                long arrowBytes = timeSeriesArrowBytes(query, times);
                reservation.resize(heldBytes(values, form, arrowBytes) + 16 * largest);
                DataOperationResults r = storage.get().postProcessing(dataset.dataIdentifier(),
                        new DataOperation.DataProcessingOutputTimeSeriesOP(dataset.dataIdentifier(),
                                PostProcessingMapper.toJobSpec(query, catalogue.times()), null,
                                PostProcessingMapper.unboxedTimes(catalogue)));
                abandoned(reservation);
                TimeSeriesJobResults results = r instanceof DataOperationResults.DataProcessingOutputTimeSeriesValues ts
                        ? ts.getTimeSeriesJobResults() : null;
                if (!(results instanceof TSJobResultsNoStats noStats)) {
                    throw new DataAccessException("the post-processing time series of " + dataset + " came back as "
                            + (results == null ? "nothing" : results.getClass().getSimpleName()));
                }
                PostProcessingTimeSeries dto;
                try {
                    dto = PostProcessingMapper.toDto(noStats, query, catalogue.times());
                } catch (IllegalArgumentException e) {
                    throw new DataAccessException("the post-processing time series of " + dataset + ": " + e.getMessage(), e);
                }
                reservation.countRead(8 * read);
                reservation.resize(heldBytes(values, form, arrowBytes));
                lg.info("post-processing time series of {}: {} variables x {} times, {} values, {} values read, {} ({} ms)",
                        dataset, query.variables().size(), times, values, read, form,
                        (System.nanoTime() - started) / 1_000_000);
                return new HeldRead<>(dto, reservation, "this post-processing time series' response");
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    // ------------------------------------------------------------------ shared steps

    /** {@code 400 no-output} unless the dataset's info says it has post-processing results. */
    private void requireOutput(ResolvedDataset dataset) throws DataAccessException {
        DatasetInfo info = infos.info(dataset);
        if (info.outputs() == null || !info.outputs().postProcessing()) {
            throw invalid(List.of(NfsimSpeciesMapper.noOutput(dataset.describe() + " has no post-processing results "
                    + "(info.outputs.postProcessing is false).")));
        }
    }

    /**
     * RPC's {@code DataProcessingOutputInfoOP} without an {@code OutputContext} (PP-2): with the statistics' values for
     * P1; without for P2 and P3, which need only the times and the images' catalogue (reading every statistic opens
     * one dataset per post-processing time: minutes and much memory for a run of many thousands of times).
     */
    private DataOperationResults.DataProcessingOutputInfo readInfo(ResolvedDataset dataset, boolean statistics)
            throws DataAccessException {
        SimResampleInfoProvider id = dataset.dataIdentifier();
        DataOperationResults r = storage.get().postProcessing(id,
                new DataOperation.DataProcessingOutputInfoOP(id, statistics, null));
        if (r == null) {
            // RPC answers null for results that are not a simulation's own data; info said there is a file
            throw invalid(List.of(NfsimSpeciesMapper.noOutput(dataset.describe() + " has no post-processing results.")));
        }
        if (!(r instanceof DataOperationResults.DataProcessingOutputInfo info)) {
            throw new DataAccessException("the post-processing info of " + dataset + " came back as "
                    + r.getClass().getSimpleName());
        }
        return info;
    }

    /**
     * P1's {@code 413}s for {@code channels} statistics over {@code times} times holding {@code values} values in all:
     * without {@code from}, over {@code json-max-values}; a page (with values to carry), when one page of one time does
     * not fit or all the values are more than one unknown-size read may hold (each page reads them all). A page with no
     * values (past the last time, or no statistics) is the times and images alone, which the request without the
     * parameter answers whatever their number: so does this one.
     */
    private void refuseOverCaps(Integer from, int channels, int times, long values,
                                ByteReservations.Reservation reservation) {
        if (from == null) {
            if (values > jsonMaxValues) {
                throw new ProblemException(ProblemType.TOO_LARGE, "The post-processing results have " + values
                        + " statistic values, more than the " + jsonMaxValues + " one response may carry. "
                        + (fitsAPage(channels, times) ? "Ask for them a page at a time with "
                        + PostProcessingMapper.STATISTICS_FROM_PARAM + "." : "Export the results instead."));
            }
            return;
        }
        boolean noValues = channels == 0 || from >= times;
        if (!noValues && (!fitsAPage(channels, times) || 8 * values > unknownSize(reservation))) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The post-processing results have " + times
                    + " times and " + channels + " statistics (" + values + " values): more than one "
                    + "response may page through. Export the results instead.");
        }
    }

    /** Whether a page of one time fits: the times, then one value of each statistic, within {@code json-max-values}. */
    private boolean fitsAPage(int channels, int times) {
        return (long) times + channels <= jsonMaxValues;
    }

    private long unknownSize(ByteReservations.Reservation reservation) {
        return Math.max(1, reservation.capacity() / 4);
    }

    private void requireResultWithin(long values, BulkRepresentations.Form form) {
        if (values > maxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The answer would have " + values + " values, more than the "
                    + maxValues + " one response may carry. Export the results instead.");
        }
        if (form == BulkRepresentations.Form.JSON && values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The answer would have " + values + " values, over the JSON "
                    + "limit of " + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
    }

    /**
     * The bytes the response holds: the answer's doubles and the DTO's boxed values (both forms: the DTO is always built);
     * for Arrow, also the unboxed copy the stream writes from and its batch ({@code arrowBytes}, off-heap).
     */
    static long heldBytes(long values, BulkRepresentations.Form form, long arrowBytes) {
        long answer = (8 + JSON_BYTES_PER_VALUE) * values + OVERHEAD_BYTES;
        return form == BulkRepresentations.Form.JSON ? answer : answer + 8 * values + arrowBytes;
    }

    /**
     * P3's Arrow batch: one float64 vector per column (the time, then each variable and index), each of the rows
     * {@code PostProcessingMapper.toArrow} puts in a batch, plus the Fields and metadata of each column.
     */
    static long timeSeriesArrowBytes(PostProcessingTimeSeriesQuery query, int times) {
        long columns = 1;
        for (List<Integer> list : query.indices()) {
            columns += list.size();
        }
        int batchRows = (int) Math.max(1, ArrowStream.DEFAULT_BATCH_VALUES / columns);
        return columns * (FieldReader.arrowVectorBytes(times, batchRows, 8) + 512);
    }

    static String infoVersion(ResolvedDataset dataset, String fingerprint) {
        return hash(INFO_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), fingerprint);
    }

    static String imageVersion(ResolvedDataset dataset, String fingerprint, String variable, int timeIndex,
                               BulkRepresentations.Form form) {
        return hash(IMAGE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), fingerprint, variable, Integer.toString(timeIndex), form.name());
    }

    private static String hash(String... parts) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private static void abandoned(ByteReservations.Reservation reservation) {
        if (reservation.isClosed()) {
            throw new ServiceUnavailableException("The read was abandoned. Try again later.",
                    SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, null);
        }
    }

    static ProblemException invalid(List<FieldError> errors) {
        return new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        return w.call(dataset.share(), what, () -> store.onPrimary(id) ? read.call() : w.onSecondary(what, read));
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
