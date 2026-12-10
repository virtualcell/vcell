package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import cbit.vcell.math.RowColumnResultSet;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.NonSpatialTableId;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.NfsimSpeciesMapper;
import org.vcell.api.mapping.data.NonSpatialTableMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.solver.nfsim.NFSimMolecularConfigurations;
import org.vcell.util.DataAccessException;
import org.vcell.util.document.SimResampleInfoProvider;

/**
 * Reads the non-spatial results of a job for a response (docs/api-v2-nonspatial-results-design.md §2-§5), for
 * {@link SimulationDataStore}: the tables ({@code values}, RPC D6, and the Langevin batch tables, D7), the trajectory
 * files (D8) and the NFSim species list (D25). After resolution (the database steps), all of a read's storage access is
 * on one storage worker (with a secondary permit for a dataset not on primary storage), as for fields.
 *
 * <p><b>A table</b> ({@link #table}):
 * <ol>
 *   <li>the dataset's {@code DatasetInfo} (cached by its {@code resultsVersion}): results that are not non-spatial are
 *       {@code 400 not-nonspatial}, a table {@code info.outputs.tables} does not list {@code 404 not-found};</li>
 *   <li>the version from {@code stat}s of the table's file, {@code .functions} and the data file, before anything is
 *       read;</li>
 *   <li>the reservation, before the read: the table's size is known only once its file is parsed, so it is reserved at
 *       its upper bound (at most {@code field-max-values} values, and at most the file's length over
 *       {@value #MIN_BYTES_PER_VALUE} bytes a value), but at most a quarter of the budget, as a field of unknown size
 *       is (field-values design §4.3);</li>
 *   <li>the table, from v2's own table cache ({@link TableCache}, NS-7) or parsed as RPC parses it, never put in the
 *       shared {@code Cachetable} (§5.2; {@link DatasetStorage#readTable}). Only a parse reserves the upper bound of
 *       step 3; a table answered from the cache (or from a concurrent read's parse) reserves only what its response
 *       holds, step 5;</li>
 *   <li>the limits: more than {@code field-max-values} values (rows × data columns) is {@code 413} pointing to the
 *       export (NS-5), the JSON form over {@code json-max-values} {@code 413} naming the Arrow form; then the reservation
 *       is resized to the table and its response ({@code 503} if the budget cannot take it now, {@code 413} if the whole
 *       budget, or the anonymous share, could never).</li>
 * </ol>
 *
 * <p><b>A file</b> ({@link #file}): checked against {@code info.outputs} ({@code 400 no-output} when the run saved no
 * trajectory; the site names {@code 404} when only they are missing), then its length: over
 * {@code vcell.api.data.file-max-bytes} is {@code 413} (NS-5), and for an anonymous caller over the anonymous share of
 * {@code inflight-bytes} {@code 413} with "sign in" (D20-6). Its reservation holds the copy buffer only: the file is
 * streamed, never loaded ({@link OutputFileRead}).
 *
 * <p><b>The NFSim species</b> ({@link #nfsimSpecies}): {@code 400 no-output} without them, the same length limits as a
 * file, then the file parsed by {@code NFSimMolecularConfigurations.getTimePointMap} as RPC parses it, reserving
 * {@value #SPECIES_BYTES_PER_FILE_BYTE} bytes a byte of the file.
 *
 * <p><b>Versions</b> (the {@code ETag}s, §5.5): the data simulation, the job, the latest task id, the resource, the
 * {@code stat}s of its files, and for a table the representation; a repeat is answered by {@code 304}. A table's cache
 * key is the same basis without the representation ({@link #tableCacheKey}), so a changed file is a new key. Files
 * and the species list are not cached: they are streamed, or cheap to parse.
 *
 * <p><b>What a read is charged</b> (D-20, NS-7): a parse reserves the table's upper bound while it parses (step 3); a
 * table from the cache reserves what its response holds, the table's rows and its serialization (the JSON form's boxed
 * values, or the Arrow form's record batch). The rows are counted again although the cache's entry already counts them,
 * because an entry evicted while a response is written stays live until the response ends. The cache's own bytes are
 * retained from the same {@code inflight-bytes} budget and give way to reads ({@link TableCache}).
 */
public final class NonSpatialReader {

    private static final Logger lg = LogManager.getLogger(NonSpatialReader.class);

    /** Changes whenever the representation of the same files changes: every {@code ETag} here changes. */
    static final String TABLE_VERSION = "nonspatial-table/1";
    static final String FILE_VERSION = "nonspatial-file/1";

    /** The fewest bytes a stored value takes in any non-spatial results file (a one-digit number and a separator). */
    static final int MIN_BYTES_PER_VALUE = 2;

    /** Heap bytes a value holds while its file is parsed: its row array, the list of rows, and the parser's garbage. */
    static final long READ_BYTES_PER_VALUE = 12;

    /** Heap bytes a value of the parsed table holds (its slot in its row's array). */
    static final long TABLE_BYTES_PER_VALUE = 8;

    /** Heap bytes a row of the parsed table holds besides its values: the array's header and the list's slot. */
    static final long TABLE_BYTES_PER_ROW = 32;

    /** Heap bytes a value of the JSON form holds: a boxed double and its slot. */
    static final long JSON_BYTES_PER_VALUE = 24;

    /** Reserved besides the values: the column list, the function expressions, and an Arrow column's least buffer. */
    static final long TABLE_OVERHEAD_BYTES = 256 << 10;

    /** Heap bytes the NFSim species map holds per byte of its file (patterns, map entries, the JSON records). */
    static final long SPECIES_BYTES_PER_FILE_BYTE = 6;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final long maxValues;
    private final long jsonMaxValues;
    private final long fileMaxBytes;
    private final int batchValues;
    private final TableCache tables;

    /** With no table cache: every read parses its table. */
    public NonSpatialReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                            Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxValues,
                            long jsonMaxValues, long fileMaxBytes, int batchValues) {
        this(storage, workers, reservations, infos, maxValues, jsonMaxValues, fileMaxBytes, batchValues, 0);
    }

    /**
     * @param maxValues     {@code vcell.api.data.field-max-values}: the most values (rows × data columns) of a table
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}: the most values of the JSON form
     * @param fileMaxBytes  {@code vcell.api.data.file-max-bytes}: the longest file served (NS-5)
     * @param batchValues   values per Arrow record batch ({@link ArrowStream#DEFAULT_BATCH_VALUES})
     * @param tableCacheBytes {@code vcell.api.data.table-cache-bytes}: the parsed tables kept (NS-7); 0 keeps none
     */
    public NonSpatialReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                            Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxValues,
                            long jsonMaxValues, long fileMaxBytes, int batchValues, long tableCacheBytes) {
        if (maxValues < 1 || jsonMaxValues < 0 || fileMaxBytes < 1 || batchValues < 1) {
            throw new IllegalArgumentException("non-spatial limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.maxValues = maxValues;
        this.jsonMaxValues = jsonMaxValues;
        this.fileMaxBytes = fileMaxBytes;
        this.batchValues = batchValues;
        this.tables = new TableCache(tableCacheBytes, t -> tableBytes(t.getRowCount(), t.getDataColumnCount()));
    }

    // ------------------------------------------------------------------ tables (D6, D7)

    /**
     * The table for a response in {@code form}, holding the response's memory reservation (the caller releases it,
     * {@link NonSpatialTableRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code not-found}, {@code too-large}, {@code no-results}, or
     *                          {@code service-unavailable} with {@code Retry-After}
     */
    public NonSpatialTableRead table(ResolvedDataset dataset, NonSpatialTableId table, BulkRepresentations.Form form)
            throws DataAccessException {
        String what = "table " + table.value() + " of " + dataset;
        ByteReservations budget = reservations.get();
        ByteReservations.Reservation reservation = budget.open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> tableOnWorker(dataset, table, form, budget, reservation));
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * The {@code ETag} {@link #table} would answer, from {@code stat}s only, after the same checks against the dataset's
     * {@code info}; nothing is read or reserved.
     */
    public String tableVersion(ResolvedDataset dataset, NonSpatialTableId table, BulkRepresentations.Form form)
            throws DataAccessException {
        return onStorage(dataset, "table " + table.value() + " version of " + dataset, () -> {
            DatasetStorage.TableFile file = tableFile(dataset, table);
            return tableVersion(dataset, table, file.fingerprint(), form);
        });
    }

    private NonSpatialTableRead tableOnWorker(ResolvedDataset dataset, NonSpatialTableId table,
                                              BulkRepresentations.Form form, ByteReservations budget,
                                              ByteReservations.Reservation reservation)
            throws DataAccessException {
        long started = System.nanoTime();
        DatasetStorage store = storage.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        // 1. and 2. the request against the dataset's metadata, and the version from stats, before the file is read
        DatasetStorage.TableFile file = tableFile(dataset, table);
        String version = tableVersion(dataset, table, file.fingerprint(), form);
        // 3. and 4. the table from the cache, or a concurrent read's parse, or parsed here as RPC parses it, after
        // reserving its upper bound (at most a quarter of the budget it is taken from) for the parse
        TableCache.Lookup found = tables.getOrLoad(tableCacheKey(dataset, table, file.fingerprint()), () -> {
            long bound = Math.max(1, Math.min(maxValues, file.length() / MIN_BYTES_PER_VALUE + 1));
            long boundBytes = READ_BYTES_PER_VALUE * bound + responseBoundBytes(bound, form);
            reservation.resize(Math.min(boundBytes, Math.max(1, reservation.capacity() / 4)));
            return store.readTable(id, table);
        }, budget);
        RowColumnResultSet data = found.data;
        if (data == null) {
            throw noSuchTable(dataset, table);   // its file went away since it was listed
        }
        if (reservation.isClosed()) {
            // the request gave up (the worker timeout): nothing will be written
            throw new ServiceUnavailableException("The read was abandoned. Try again later.",
                    SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, null);
        }
        // 5. the limits, then what the response holds from now on
        long values = NonSpatialTableMapper.valueCount(data);
        if (values > maxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The table has " + values + " values (" + data.getRowCount()
                    + " rows of " + data.getDataColumnCount() + " data columns), more than the " + maxValues
                    + " one response may carry. Export the results instead.");
        }
        if (form == BulkRepresentations.Form.JSON && values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The table has " + values + " values, over the JSON limit "
                    + "of " + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
        reservation.resize(heldBytes(data.getRowCount(), data.getDataColumnCount(), form));
        lg.info("non-spatial table {} of {}: {} rows x {} data columns, {} functions, {} bytes reserved, {}, {} ({} ms)",
                table.value(), dataset, data.getRowCount(), data.getDataColumnCount(), data.getFunctionColumnCount(),
                reservation.bytes(), form, found.parsedHere ? "parsed" : "cached", (System.nanoTime() - started) / 1_000_000);
        return new NonSpatialTableRead(data, table, version, file.modified(), reservation, batchValues);
    }

    /** The table's file after the checks against the dataset's {@code info} (class comment, steps 1 and 2). */
    private DatasetStorage.TableFile tableFile(ResolvedDataset dataset, NonSpatialTableId table) throws DataAccessException {
        DatasetInfo info = infos.info(dataset);
        FieldError notNonSpatial = NonSpatialTableMapper.validateFormat(info);
        if (notNonSpatial != null) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, notNonSpatial.message(), List.of(notNonSpatial));
        }
        if (!NonSpatialTableMapper.listed(info, table)) {
            throw noSuchTable(dataset, table);
        }
        DatasetStorage.TableFile file = storage.get().tableFile(dataset.dataIdentifier(), table);
        if (file == null) {
            throw noSuchTable(dataset, table);
        }
        return file;
    }

    /**
     * The bytes a read holds once its table is parsed: the table's rows, and its response, the JSON form's boxed values
     * or the Arrow form's record batch (one float64 vector a data column, rounded as Arrow allocates).
     */
    long heldBytes(long rows, int dataColumns, BulkRepresentations.Form form) {
        long values = rows * dataColumns;
        long table = tableBytes(rows, dataColumns);
        if (form == BulkRepresentations.Form.JSON) {
            return table + JSON_BYTES_PER_VALUE * values;
        }
        int batchRows = NonSpatialTableMapper.batchRows(dataColumns, batchValues);
        return table + (long) dataColumns * FieldReader.arrowVectorBytes(rows, batchRows, 8);
    }

    /** The bytes a parsed table holds: its rows, and its columns and function expressions; the table cache's weight. */
    static long tableBytes(long rows, int dataColumns) {
        return TABLE_BYTES_PER_VALUE * rows * dataColumns + TABLE_BYTES_PER_ROW * rows + TABLE_OVERHEAD_BYTES;
    }

    /** The response's bytes for a table of at most {@code values} values, before its columns are known. */
    private long responseBoundBytes(long values, BulkRepresentations.Form form) {
        if (form == BulkRepresentations.Form.JSON) {
            return JSON_BYTES_PER_VALUE * Math.min(values, jsonMaxValues) + TABLE_OVERHEAD_BYTES;
        }
        // a batch holds about batchValues values, each vector rounded up to a power of two
        return 16L * Math.min(values, batchValues) + TABLE_OVERHEAD_BYTES;
    }

    private static ProblemException noSuchTable(ResolvedDataset dataset, NonSpatialTableId table) {
        return new ProblemException(ProblemType.NOT_FOUND, dataset.describe() + " has no table '" + table.value()
                + "' (its info.outputs.tables lists those it has).");
    }

    /** A table's {@code ETag}. 16 hex digits. */
    static String tableVersion(ResolvedDataset dataset, NonSpatialTableId table, String fileFingerprint,
                               BulkRepresentations.Form form) {
        return hash(TABLE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), table.value(), fileFingerprint, form.name());
    }

    /**
     * The table cache's key (NS-7): {@link #tableVersion}'s basis without the representation, since one parsed table
     * answers both forms.
     */
    static String tableCacheKey(ResolvedDataset dataset, NonSpatialTableId table, String fileFingerprint) {
        return hash(TABLE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), table.value(), fileFingerprint, "parsed");
    }

    /** The table cache (tests, gauges). */
    TableCache tableCache() {
        return tables;
    }

    /** Bytes the table cache holds. */
    public long tableCacheBytes() {
        return tables.bytes();
    }

    /** Empties the table cache. */
    public void clearTableCache() {
        tables.clear();
    }

    // ------------------------------------------------------------------ files (D8)

    /**
     * A trajectory file for a response, holding the response's memory reservation (the caller releases it,
     * {@link OutputFileRead}).
     *
     * @param which {@link DatasetStorage.OutputFile#LANGEVIN_TRAJECTORY} or {@link DatasetStorage.OutputFile#LANGEVIN_SITE_IDS}
     * @throws ProblemException {@code validation-failed} ({@code no-output}), {@code not-found}, {@code too-large},
     *                          {@code no-results}, or {@code service-unavailable} with {@code Retry-After}
     */
    public OutputFileRead file(ResolvedDataset dataset, DatasetStorage.OutputFile which) throws DataAccessException {
        String what = which + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                DatasetStorage.StoredFile file = servedFile(dataset, which);
                withinFileLimits(file, reservation);
                reservation.resize(OutputFileRead.copyBufferBytes(file.length()));
                boolean primary = storage.get().onPrimary(dataset.dataIdentifier());
                return new OutputFileRead(file, fileVersion(dataset, which, file.fingerprint()), reservation,
                        storageCalls(dataset, what, primary));
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** The {@code ETag} {@link #file} or {@link #nfsimSpecies} would answer, from {@code stat}s only. */
    public String fileVersion(ResolvedDataset dataset, DatasetStorage.OutputFile which) throws DataAccessException {
        return onStorage(dataset, which + " version of " + dataset,
                () -> fileVersion(dataset, which, servedFile(dataset, which).fingerprint()));
    }

    /** The file after the checks against the dataset's {@code info} (class comment). */
    private DatasetStorage.StoredFile servedFile(ResolvedDataset dataset, DatasetStorage.OutputFile which)
            throws DataAccessException {
        DatasetInfo info = infos.info(dataset);
        boolean saved = info.outputs() != null && switch (which) {
            case LANGEVIN_TRAJECTORY, LANGEVIN_SITE_IDS -> info.outputs().langevinTrajectory();
            case NFSIM_SPECIES -> info.outputs().nfsimMolecularConfigurations();
        };
        if (!saved) {
            String output = which == DatasetStorage.OutputFile.NFSIM_SPECIES
                    ? "no NFSim species list (info.outputs.nfsimMolecularConfigurations is false)"
                    : "no SpringSaLaD trajectory (info.outputs.langevinTrajectory is false)";
            FieldError e = NfsimSpeciesMapper.noOutput("These results saved " + output + ".");
            throw new ProblemException(ProblemType.VALIDATION_FAILED, e.message(), List.of(e));
        }
        if (which == DatasetStorage.OutputFile.LANGEVIN_SITE_IDS && !info.outputs().langevinSiteIds()) {
            throw new ProblemException(ProblemType.NOT_FOUND, dataset.describe() + " saved no names of its trajectory's "
                    + "sites (info.outputs.langevinSiteIds is false).");
        }
        DatasetStorage.StoredFile file = storage.get().outputFile(dataset.dataIdentifier(), which);
        if (file == null) {
            throw new ProblemException(ProblemType.NOT_FOUND, dataset.describe() + " has no such file now.");
        }
        return file;
    }

    /**
     * Each access of a streamed file on a storage worker, as {@link #onStorage} runs a read: the pool's timeout and the
     * request's share, and a secondary permit for a dataset not on primary storage (found once, when the file was
     * checked). A refusal, a timeout or a failure is an {@link java.io.IOException}, which aborts the stream.
     */
    private OutputFileRead.StorageCalls storageCalls(ResolvedDataset dataset, String what, boolean primary) {
        DataStorageWorkers w = workers.get();
        return new OutputFileRead.StorageCalls() {
            @Override
            public <T> T call(Callable<T> access) throws java.io.IOException {
                try {
                    return w.call(dataset.share(), what, primary ? access : () -> w.onSecondary(what, access));
                } catch (DataAccessException | RuntimeException e) {
                    Throwable cause = e.getCause() instanceof java.io.IOException io ? io : e;
                    throw cause instanceof java.io.IOException io ? io : new java.io.IOException(e.getMessage(), e);
                }
            }
        };
    }

    /** {@code file-max-bytes}, and for an anonymous caller the anonymous share of {@code inflight-bytes} (D20-6). */
    private void withinFileLimits(DatasetStorage.StoredFile file, ByteReservations.Reservation reservation) {
        if (file.length() > fileMaxBytes) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The file has " + file.length() + " bytes, more than the "
                    + fileMaxBytes + " one response may carry. Export the results instead.");
        }
        if (reservation.share().anonymous() && file.length() > reservation.capacity()) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The file has " + file.length() + " bytes, more than the "
                    + reservation.capacity() + " the server reads for visitors who are not signed in. Sign in to read "
                    + "files this large, or export the results.");
        }
    }

    // ------------------------------------------------------------------ NFSim species (D25)

    /**
     * The species list, holding the response's memory reservation (the caller releases it, {@link NfsimSpeciesRead}).
     *
     * @throws ProblemException as {@link #file}
     */
    public NfsimSpeciesRead nfsimSpecies(ResolvedDataset dataset) throws DataAccessException {
        String what = "NFSim species of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> {
                DatasetStorage.StoredFile file = servedFile(dataset, DatasetStorage.OutputFile.NFSIM_SPECIES);
                withinFileLimits(file, reservation);
                String version = fileVersion(dataset, DatasetStorage.OutputFile.NFSIM_SPECIES, file.fingerprint());
                reservation.resize(SPECIES_BYTES_PER_FILE_BYTE * file.length() + TABLE_OVERHEAD_BYTES);
                // as RPC reads it (DataSetControllerImpl.getNFSimMolecularConfigurations)
                Map<String, Integer> species = NFSimMolecularConfigurations.getTimePointMap(file.file());
                return new NfsimSpeciesRead(species, version, reservation);
            });
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /** A file's {@code ETag}. 16 hex digits. */
    static String fileVersion(ResolvedDataset dataset, DatasetStorage.OutputFile which, String fileFingerprint) {
        return hash(FILE_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), which.name(), fileFingerprint);
    }

    // ------------------------------------------------------------------ helpers

    private static String hash(String... parts) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what, () -> store.onPrimary(dataset.dataIdentifier()) ? read.call() : w.onSecondary(what, read)));
    }
}
