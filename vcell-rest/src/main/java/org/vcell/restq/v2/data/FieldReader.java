package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.BitSet;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import cbit.vcell.solver.AnnotatedFunction;
import org.vcell.util.document.SimResampleInfoProvider;
import cbit.vcell.solvers.CartesianMesh;
import cbit.vcell.solvers.CartesianMeshFactory;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.google.common.util.concurrent.ExecutionError;
import com.google.common.util.concurrent.UncheckedExecutionException;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.data.DatasetVariable;
import org.vcell.api.dto.data.FieldValuesQuery;
import org.vcell.api.dto.data.ResultsFormat;
import org.vcell.api.dto.data.VariableKind;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ClientFunctions;
import org.vcell.api.mapping.data.FieldValuesMapper;
import org.vcell.api.mapping.data.MeshMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.util.DataAccessException;

/**
 * Reads the values of one variable at one saved time for a response (docs/api-v2-field-values-mesh-design.md §4.2,
 * §4.3, §5; build step 4), for {@link SimulationDataStore}. {@code getFieldValues} ({@link FieldValuesResource}, step 6)
 * calls {@link #valuesVersion} for a conditional request and {@link #read} otherwise.
 *
 * <p><b>The read path</b>, after resolution (the database steps, {@link SimulationDataStore#resolve}), all of it on one
 * storage worker ({@link DataStorageWorkers}, with a secondary permit for a dataset not on primary storage):
 * <ol>
 *   <li>the dataset's {@code DatasetInfo} (cached by its {@code resultsVersion}); the request validated against it
 *       ({@code 400 validation-failed}: {@code not-spatial}, {@code unsupported-variable}, {@code unknown-name},
 *       {@code out-of-range}, and for a subdomain {@code wrong-domain});</li>
 *   <li>the dataset's mesh, as the {@code Cachetable} holds it, read without changing it (row 3 (a)); from it the
 *       field's size, so a field over {@code vcell.api.data.field-max-values} is {@code 413 too-large}, and a JSON form
 *       over {@code vcell.api.data.json-max-values} too, <b>before the block is read</b>;</li>
 *   <li>the field's version from {@code stat}s of that time's data files (§5.2, FM-14);</li>
 *   <li>the memory reservation ({@link ByteReservations}, §4.3): {@code 503} with {@code Retry-After} at once when the
 *       budget is spent; a field whose size the mesh does not give before the read (Chombo and moving boundary
 *       non-volume kinds, and a function of a kind the mesh has no elements of) is reserved at its upper bound
 *       ({@code field-max-values}) but at most a quarter of the budget, and the reservation resized to the size read;</li>
 *   <li>the field cache, or storage: a stored variable's block as stored, a stored function evaluated; Chombo's
 *       sentinel and FM-5's outside-the-domain values become missing; the result cached for the next request.</li>
 *   <li>the response is labelled with the kind of the block storage produced, which for a function is the kind its
 *       evaluation produced: where the mesh has no elements of the declared kind (Chombo's regions, a mesh without
 *       membranes) {@code DataSetControllerImpl.evaluateFunction} evaluates it over its arguments' kind or every volume
 *       element, and RPC labels the block so. The size check, FM-5's masking, a subdomain's elements and the
 *       response's {@code kind} all use that kind. {@code info} still lists the declared kind, as RPC D1 does.</li>
 * </ol>
 *
 * <p><b>The field cache</b> (§5.1, FM-13): (data simulation, job, variable, time index, block version) to the masked
 * whole-mesh values, weighed at 8 bytes a value (plus the mask), {@code vcell.api.data.field-cache-bytes} in all, 20
 * minutes after loading, loaded once for concurrent misses. A field over a quarter of the budget is not cached. Stored
 * variables and stored functions both: a function costs 5× a stored read even warm (§1.4). The cached arrays are
 * shared by every response that reads them and are never changed.
 *
 * <p><b>The reservation</b> counts every array the read and its response hold: the whole field's {@code double[]}, its
 * mask and the mask built while it is read; while a function is evaluated, one block per argument besides
 * ({@link #argumentSizes}: a function of k arguments holds k + 1 arrays, and a membrane function of a volume
 * variable's {@code _INSIDE}/{@code _OUTSIDE} values holds volume-sized ones; dropped after the read, and
 * {@code field-max-values} applies to the largest), and for each field data set it resamples because the resampled file
 * is missing, the set's own block, which may be larger than the mesh (CD-19); a subdomain's copy, mask and element
 * list; a JSON form's boxed
 * list ({@value #JSON_BYTES_PER_VALUE} bytes a value), and an Arrow form's off-heap record batch
 * ({@link #arrowBatchBytes}: Arrow rounds a 1 M-value batch up to 16 MB). Cache hits reserve the array too: an entry
 * evicted while it is written is still held by the response. The masking itself holds nothing per element beyond the
 * mask ({@code FieldValuesMapper.outsideDomain} reads the region of each element from the mesh).
 *
 * <p><b>A read its request gave up on</b> (the worker timeout) goes on until storage answers, as a stalled read cannot
 * be interrupted ({@link DataStorageWorkers}); its memory is not counted from then on. What it read is still cached, within the cache's own budget, so the client's
 * retry is answered from the cache instead of waiting on slow storage again.
 */
public final class FieldReader {

    /**
     * Changes whenever the values read from the same files change (masking rules): every block version changes. 2: a
     * Chombo function's NaN values are missing (CD-14 (2)), so a client holding version 1's NaN must not get a 304.
     */
    static final String BLOCK_VERSION = "field-block/2";

    /**
     * Changes whenever the representation of the same values changes: every {@code valuesVersion} changes. 2: a
     * function's {@code kind} is the kind its evaluation produced, not always the declared one (a client holding a
     * Chombo constant function labelled {@code volume-region} under version 1 must not revalidate it with a 304).
     */
    static final String VALUES_REPRESENTATION_VERSION = "field-values/2";

    /** Heap bytes a value of the JSON form holds: a boxed {@code Double} and its list slot. */
    static final long JSON_BYTES_PER_VALUE = 24;

    /**
     * The default of {@code vcell.api.data.function-max-work}: the most operations × values the client's functions of
     * one query may take to evaluate (build step 7). Measured at about 3.5 ns an operation a value in VCell's expression
     * evaluator, so about 2 s of one storage worker at most, well inside {@code vcell.api.data.timeout}: a read the
     * request gives up on cannot be stopped, so the limit, not the timeout, bounds a worker's time.
     */
    public static final long DEFAULT_FUNCTION_MAX_WORK = 500_000_000L;

    /**
     * Test only: hands storage the query's functions as sent (nested, looked up by name while evaluated) instead of the
     * requested one expanded, putting back the evaluation the step 7 review found racy, for its negative control.
     */
    static volatile boolean nestedClientFunctionsForTesting = false;

    /** How long a cached field is kept after it was loaded (§5.1). */
    static final Duration CACHE_EXPIRY = Duration.ofMinutes(20);

    /** The {@code DatasetInfo} of a dataset, on the calling storage worker (the store's cached read). */
    @FunctionalInterface
    public interface InfoSource {
        DatasetInfo info(ResolvedDataset dataset) throws DataAccessException;
    }

    /**
     * A cache entry: a whole field's values, masked, and their kind as storage produced them
     * ({@link DatasetStorage.StoredField#kind}). Never changed once cached.
     */
    static final class CachedField {
        final double[] values;
        final BitSet missing;
        final VariableKind kind;

        CachedField(double[] values, BitSet missing, VariableKind kind) {
            this.values = values;
            this.missing = missing;
            this.kind = kind;
        }

        int weight() {
            return (int) Math.min(Integer.MAX_VALUE, 8L * values.length + values.length / 8 + 64);
        }
    }

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final ByteReservations reservations;
    private final InfoSource infos;
    private final long fieldMaxValues;
    private final long jsonMaxValues;
    private final long fieldCacheBytes;
    private final int batchValues;
    private final long functionMaxWork;
    private final Cache<String, CachedField> cache;
    private final AtomicInteger storageReads = new AtomicInteger();

    /**
     * @param fieldMaxValues  {@code vcell.api.data.field-max-values}
     * @param jsonMaxValues   {@code vcell.api.data.json-max-values}
     * @param fieldCacheBytes {@code vcell.api.data.field-cache-bytes}
     * @param batchValues     values per Arrow record batch ({@link ArrowStream#DEFAULT_BATCH_VALUES})
     */
    public FieldReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers, ByteReservations reservations,
                       InfoSource infos, long fieldMaxValues, long jsonMaxValues, long fieldCacheBytes, int batchValues) {
        this(storage, workers, reservations, infos, fieldMaxValues, jsonMaxValues, fieldCacheBytes, batchValues,
                DEFAULT_FUNCTION_MAX_WORK);
    }

    /**
     * @param functionMaxWork {@code vcell.api.data.function-max-work}: operations × values a query's functions may take
     */
    public FieldReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers, ByteReservations reservations,
                       InfoSource infos, long fieldMaxValues, long jsonMaxValues, long fieldCacheBytes, int batchValues,
                       long functionMaxWork) {
        if (fieldMaxValues < 1 || jsonMaxValues < 0 || fieldCacheBytes < 0 || batchValues < 1 || functionMaxWork < 1) {
            throw new IllegalArgumentException("field limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.fieldMaxValues = fieldMaxValues;
        this.jsonMaxValues = jsonMaxValues;
        this.fieldCacheBytes = fieldCacheBytes;
        this.batchValues = batchValues;
        this.functionMaxWork = functionMaxWork;
        this.cache = CacheBuilder.newBuilder()
                .maximumWeight(fieldCacheBytes)
                .weigher((String key, CachedField f) -> f.weight())
                // one segment: Guava splits the weight between segments, and a field of a quarter of the budget must fit
                .concurrencyLevel(1)
                .expireAfterWrite(CACHE_EXPIRY.toNanos(), TimeUnit.NANOSECONDS)
                .recordStats().build();
    }

    // ------------------------------------------------------------------ reads

    /**
     * The values of {@code variable} at {@code timeIndex} (of the whole mesh, or of {@code subdomain}) for a response in
     * {@code form}, holding the response's memory reservation (the caller releases it, {@link FieldRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code too-large}, {@code no-results} (storage has no results
     *                          files), or {@code service-unavailable} with {@code Retry-After} (every worker busy, the
     *                          read too slow, or no memory reservation free)
     */
    public FieldRead read(ResolvedDataset dataset, String variable, int timeIndex, String subdomain,
                          BulkRepresentations.Form form) throws DataAccessException {
        String what = "field " + variable + " at time index " + timeIndex + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> readOnWorker(dataset, variable, timeIndex, subdomain, form, null, reservation));
        } catch (RuntimeException | Error | DataAccessException e) {
            // also when the request gave up on a stalled read: the worker then cannot grow the closed reservation
            reservation.close();
            throw e;
        }
    }

    /**
     * {@link #read} for {@code POST …/field-values/query} (design §2.1 #8, build step 7): the query's variable may be one
     * of its own functions ({@link ClientFunctions}), which are checked against the dataset ({@code duplicate},
     * {@code expression-rejected}, {@code too-many}) and their domains against the mesh, then evaluated beside the
     * functions stored with the results. Everything {@link #read} checks, reserves and caches is the same: a client
     * function is read as a stored function would be, its arguments counted in the reservation, its values masked
     * outside its domain, cached under a version that adds the hash of the query's functions. Its evaluation's work,
     * operations × values, is checked against {@code function-max-work} before any block is read. A query for a
     * variable or stored function is {@link #read}'s read exactly (the same cache entry), whatever functions it defines.
     *
     * @param query a query {@link ClientFunctions#validateQuery} found valid
     */
    public FieldRead query(ResolvedDataset dataset, FieldValuesQuery query, BulkRepresentations.Form form)
            throws DataAccessException {
        String what = "field query " + query.variable() + " at time index " + query.timeIndex() + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> readOnWorker(dataset, query.variable(), query.timeIndex(),
                    query.subdomain(), form, query, reservation));
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * The {@code valuesVersion} (the {@code ETag}) {@link #read} would answer, from {@code stat}s only (§4.2): no block
     * is read, no memory reserved. A function that reads field data also looks its sets up in the owner's field data
     * list (one database query, as its evaluation makes; CD-19). A subdomain is not checked against the mesh (a version never issued never matches).
     */
    public String valuesVersion(ResolvedDataset dataset, String variable, int timeIndex, String subdomain,
                                BulkRepresentations.Form form) throws DataAccessException {
        String what = "field version " + variable + " at time index " + timeIndex + " of " + dataset;
        return onStorage(dataset, what, () -> {
            DatasetStorage store = storage.get();
            DatasetInfo info = infos.info(dataset);
            DatasetVariable v = validated(info, variable, timeIndex);
            double time = info.times().get(timeIndex);
            String fingerprint = v.kind() == VariableKind.POST_PROCESSING
                    ? POST_PROCESSING_FINGERPRINT + store.postProcessingFingerprint(dataset.dataIdentifier())
                    : fingerprint(store.timeFingerprint(dataset.dataIdentifier(), time, v.function()),
                            fieldDataInputs(store, dataset.dataIdentifier(), fieldDataCalls(info, v)));
            String block = blockVersion(dataset, variable, timeIndex, time, fingerprint);
            return valuesVersion(block, subdomain, form);
        });
    }

    private FieldRead readOnWorker(ResolvedDataset dataset, String variable, int timeIndex, String subdomain,
                                   BulkRepresentations.Form form, FieldValuesQuery query,
                                   ByteReservations.Reservation reservation)
            throws DataAccessException {
        DatasetStorage store = storage.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        // 1. the dataset's metadata, and the request against it (with a query's own functions added to it)
        DatasetInfo info = infos.info(dataset);
        ClientFunctions.Resolved functions = null;
        if (query != null && query.functions() != null && !query.functions().isEmpty()
                && FieldValuesMapper.FIELD_FORMATS.contains(info.format())) {
            functions = ClientFunctions.resolve(info, query);
            if (!functions.errors().isEmpty()) {
                throw invalid(functions.errors());
            }
            info = functions.info();
        }
        DatasetVariable v = validated(info, variable, timeIndex);
        double time = info.times().get(timeIndex);
        if (v.kind() == VariableKind.POST_PROCESSING) {
            // VD-5: served as stored, on the variable's own grid, not on the dataset's mesh
            return readPostProcessing(dataset, store, id, info, v, timeIndex, time, subdomain, form, reservation);
        }
        if (FieldValuesMapper.isStoredPoint(v)) {
            // FM-20: a point object's position, its one value at the time
            return readPoint(dataset, store, id, info, v, timeIndex, time, subdomain, form, reservation);
        }
        // 2. the mesh, shared and never changed; the field's size before any block is read
        CartesianMesh mesh = store.mesh(id);
        if (functions != null) {
            List<FieldError> domainErrors = ClientFunctions.validateDomains(mesh, functions, query);
            if (!domainErrors.isEmpty()) {
                throw invalid(domainErrors);
            }
        }
        List<FieldError> subdomainErrors = FieldValuesMapper.validateSubdomain(mesh, v.kind(), subdomain);
        if (!subdomainErrors.isEmpty()) {
            throw invalid(subdomainErrors);
        }
        // a client function is evaluated with the query's functions; anything else is read exactly as GET reads it
        ClientFunctions.Resolved client = functions != null && functions.defines(variable) ? functions : null;
        int declared = expectedValues(mesh, v.kind());
        // a function of a kind the mesh has no elements of is evaluated over its arguments' kind instead, or over every
        // volume element (DataSetControllerImpl.evaluateFunction, as RPC): its size is known only after the read, and
        // sizing it by the declared kind would reserve nothing for the array evaluation produces
        int whole = v.function() && declared == 0 ? -1 : declared;
        requireWithinFieldMax(whole);
        boolean sub = subdomain != null;
        // counted, not listed: the element list is allocated only once it is reserved
        int selected = sub ? FieldValuesMapper.countOf(mesh, v.kind(), subdomain) : whole;
        requireWithinJsonCap(form, selected);
        // a function's evaluation holds one block per argument besides its result: their sizes, the largest in the limit
        long[] arguments = v.function() ? argumentSizes(info, v, mesh, whole) : new long[0];
        for (long a : arguments) {
            requireWithinFieldMax(a);
        }
        if (client != null && declared == 0) {
            // RPC sizes the result by the arguments instead and labels it with their kind; that is not this function
            throw invalid(List.of(ClientFunctions.noValues(query, variable, v.kind())));
        }
        if (client != null) {
            // the evaluation's time: a read the request gives up on cannot be stopped, so this bounds a worker's time
            long values = whole >= 0 ? whole : Math.max(expectedValues(mesh, VariableKind.VOLUME), 0);
            long work = evaluationWork(client, variable, v.kind(), values, arguments, mesh);
            if (work > functionMaxWork) {
                // a work limit answers 413 too-large, as the time-series one does (CD-12, CD-106)
                throw new ProblemException(ProblemType.TOO_LARGE,
                        ClientFunctions.tooCostly(variable, work, values, functionMaxWork));
            }
        }
        // the field data its vcField calls read (CD-19): their version, and the blocks resampling a missing
        // resampled file holds beside the resampled arrays counted above
        DatasetStorage.FieldDataInputs fieldData = fieldDataInputs(store, id, fieldDataCalls(info, v));
        long resamplingBytes = 8 * fieldData.resamplingValues();
        // 3. the version, from stats (and the hash of the query's functions)
        String fingerprint = fingerprint(store.timeFingerprint(id, time, v.function()), fieldData);
        String block = blockVersion(dataset, client == null ? variable : variable + "\n" + client.version(variable), timeIndex,
                time, fingerprint);
        String valuesVersion = valuesVersion(block, subdomain, form);
        // 4. the reservation, and 5. the values
        String key = dataset.storageKey() + "/" + dataset.jobIndex() + "/" + variable + "/" + timeIndex + "/" + block;
        boolean sizeKnown = whole >= 0;
        boolean cacheable = sizeKnown && fits(whole);
        CachedField field = cacheable || !sizeKnown ? cache.getIfPresent(key) : null;
        boolean fromCache = field != null;
        if (fromCache) {
            int n = field.values.length;
            reservation.resize(reservedBytes(n, sub ? selected : n, sub, form));
        } else if (sizeKnown) {
            reservation.resize(reservedBytes(whole, selected, sub, form) + evaluationBytes(arguments) + resamplingBytes);
        } else {
            // a size not known before the read (Chombo, moving boundary non-volume; their meshes cannot tell it without
            // reading what this must not change): the most the read may hold (field-max-values, checked after the
            // read, and json-max-values for the JSON form), but at most a quarter of the budget, so concurrent reads of
            // these fields still fit beside steady volume traffic. Resized to the size read below: 503 only if the
            // budget cannot take it then, 413 only if the field is larger than the whole budget.
            int bound = (int) Math.min(fieldMaxValues, Integer.MAX_VALUE);
            int selectedBound = sub && selected >= 0 ? selected
                    : (form == BulkRepresentations.Form.JSON ? (int) Math.min(bound, jsonMaxValues) : bound);
            reservation.resize(Math.min(unknownSizeReservationCap(reservation),
                    reservedBytes(bound, selectedBound, sub, form) + evaluationBytes(arguments)) + resamplingBytes);
        }
        if (!fromCache) {
            // a read its request gave up on (the worker timeout) still caches what it read, within the cache's own
            // budget: the client's retry is then answered from the cache instead of waiting on slow storage again
            ResultsFormat format = info.format();
            // the function alone, expanded to stored variables: nothing is looked up by name while it is evaluated
            AnnotatedFunction[] clientFunctions = client == null ? null : nestedClientFunctionsForTesting
                    ? client.outputFunctions() : new AnnotatedFunction[]{client.evaluated(variable)};
            Callable<CachedField> load = () -> load(store, id, v, time, mesh, format, whole, clientFunctions);
            if (cacheable) {
                field = cached(key, load);
            } else {
                field = call(load);
                if (!sizeKnown && fits(field.values.length)) {
                    cache.put(key, field);   // no single flight for these (Chombo, moving boundary non-volume: rare)
                }
            }
        }
        // the kind the values are of: a function's is the kind its evaluation produced, served as RPC labels its block
        VariableKind kind = field.kind;
        if (sub && kind != v.kind()) {
            // the subdomain was checked against the declared kind; the values are indexed by another
            List<FieldError> errors = FieldValuesMapper.validateSubdomain(mesh, kind, subdomain);
            if (!errors.isEmpty()) {
                throw invalid(errors);
            }
            selected = FieldValuesMapper.countOf(mesh, kind, subdomain);
            requireWithinJsonCap(form, selected);
        }
        if (!sizeKnown) {
            // a mesh that does not give the size up front (Chombo, moving boundary), or a function of a kind the mesh
            // has no elements of: the checks after the read, which was reserved at its upper bound
            requireWithinFieldMax(field.values.length);
            selected = sub ? selected : field.values.length;
            requireWithinJsonCap(form, selected);
        }
        // the function's arguments are gone: the response holds the field, a subdomain's copy and its stream
        reservation.resize(reservedBytes(field.values.length, selected, sub, form));
        int[] elements = sub ? FieldValuesMapper.elementsOf(mesh, kind, subdomain) : null;
        double[] values = elements == null ? field.values : FieldValuesMapper.select(field.values, elements);
        BitSet missing = elements == null ? field.missing : FieldValuesMapper.select(field.missing, elements);
        return new FieldRead(variable, kind, v.domain(), timeIndex, time, MeshMapper.MESH_ID, subdomain,
                valuesVersion, info.format(), values, missing, fromCache, reservation, batchValues);
    }

    /**
     * The {@code meshId} of a post-processing variable's values (VD-5): they are indexed by the variable's own image
     * grid ({@code SimulationData.getPostProcessingMesh}), not by a mesh of the dataset's {@code info}.
     */
    public static final String POST_PROCESSING_MESH_ID = "post-processing";

    /** Prefixes a post-processing variable's storage fingerprint, so it never equals a block's. */
    static final String POST_PROCESSING_FINGERPRINT = "post-processing|";

    /**
     * A post-processing variable's values at one saved time (docs/api-v2-3d-viewer-data-design.md §4 E1, VD-5): the
     * block {@code DataSetControllerImpl} answers for it, as stored, on the variable's own grid. Its size is not known
     * before the read, so it is reserved as a field of unknown size (at most a quarter of the budget) and checked
     * against {@code field-max-values} and the JSON cap after; nothing is masked; a subdomain is refused (the grid has
     * none). Its version is the post-processing file's {@code stat}s; cached as any field.
     */
    private FieldRead readPostProcessing(ResolvedDataset dataset, DatasetStorage store, SimResampleInfoProvider id,
                                         DatasetInfo info, DatasetVariable v, int timeIndex, double time, String subdomain,
                                         BulkRepresentations.Form form, ByteReservations.Reservation reservation)
            throws DataAccessException {
        if (subdomain != null) {
            throw invalid(List.of(FieldValuesMapper.postProcessingSubdomain(v.name())));
        }
        String fingerprint = POST_PROCESSING_FINGERPRINT + store.postProcessingFingerprint(id);
        String block = blockVersion(dataset, v.name(), timeIndex, time, fingerprint);
        String valuesVersion = valuesVersion(block, null, form);
        String key = dataset.storageKey() + "/" + dataset.jobIndex() + "/" + v.name() + "/" + timeIndex + "/" + block;
        CachedField field = cache.getIfPresent(key);
        boolean fromCache = field != null;
        if (!fromCache) {
            int bound = (int) Math.min(fieldMaxValues, Integer.MAX_VALUE);
            int selectedBound = form == BulkRepresentations.Form.JSON ? (int) Math.min(bound, jsonMaxValues) : bound;
            reservation.resize(Math.min(unknownSizeReservationCap(reservation),
                    reservedBytes(bound, selectedBound, false, form)));
            field = call(() -> {
                storageReads.incrementAndGet();
                DatasetStorage.StoredField stored = store.readField(id, v.name(), time, v.function());
                if (stored.kind() != VariableKind.POST_PROCESSING) {
                    throw new DataAccessException("the stored values of post-processing variable " + v.name()
                            + " at time " + time + " are of kind " + stored.kind().value());
                }
                return new CachedField(stored.values(), new BitSet(stored.values().length), VariableKind.POST_PROCESSING);
            });
            if (fits(field.values.length)) {
                cache.put(key, field);
            }
        }
        requireWithinFieldMax(field.values.length);
        requireWithinJsonCap(form, field.values.length);
        reservation.resize(reservedBytes(field.values.length, field.values.length, false, form));
        return new FieldRead(v.name(), VariableKind.POST_PROCESSING, v.domain(), timeIndex, time, POST_PROCESSING_MESH_ID,
                null, valuesVersion, info.format(), field.values, field.missing, fromCache, reservation, batchValues);
    }

    /**
     * A stored point variable's value at one saved time (FM-20): the one-value block {@code DataSetControllerImpl}
     * answers for it (a moving boundary point object's position), as stored. Reserved as one value; nothing is masked;
     * a subdomain is refused (the point is in none of the mesh's). Its version is the time's {@code stat}s, as any
     * stored variable's (and as {@link #valuesVersion} computes it); cached as any field.
     */
    private FieldRead readPoint(ResolvedDataset dataset, DatasetStorage store, SimResampleInfoProvider id,
                                DatasetInfo info, DatasetVariable v, int timeIndex, double time, String subdomain,
                                BulkRepresentations.Form form, ByteReservations.Reservation reservation)
            throws DataAccessException {
        if (subdomain != null) {
            throw invalid(List.of(FieldValuesMapper.pointSubdomain(v.name())));
        }
        String fingerprint = fingerprint(store.timeFingerprint(id, time, v.function()),
                fieldDataInputs(store, id, fieldDataCalls(info, v)));
        String block = blockVersion(dataset, v.name(), timeIndex, time, fingerprint);
        String valuesVersion = valuesVersion(block, null, form);
        String key = dataset.storageKey() + "/" + dataset.jobIndex() + "/" + v.name() + "/" + timeIndex + "/" + block;
        requireWithinJsonCap(form, 1);
        reservation.resize(reservedBytes(1, 1, false, form));
        CachedField field = cache.getIfPresent(key);
        boolean fromCache = field != null;
        if (!fromCache) {
            field = cached(key, () -> {
                storageReads.incrementAndGet();
                DatasetStorage.StoredField stored = store.readField(id, v.name(), time, v.function());
                if (stored.kind() != VariableKind.POINT || stored.values().length != 1) {
                    throw new DataAccessException("the stored values of point variable " + v.name() + " at time "
                            + time + " are " + stored.values().length + " of kind " + stored.kind().value());
                }
                return new CachedField(stored.values(), new BitSet(1), VariableKind.POINT);
            });
        }
        return new FieldRead(v.name(), VariableKind.POINT, v.domain(), timeIndex, time, MeshMapper.MESH_ID, null,
                valuesVersion, info.format(), field.values, field.missing, fromCache, reservation, batchValues);
    }

    /** Reads and masks a whole field. */
    private CachedField load(DatasetStorage store, SimResampleInfoProvider id, DatasetVariable v, double time,
                             CartesianMesh mesh, ResultsFormat format, int whole, AnnotatedFunction[] clientFunctions)
            throws DataAccessException {
        storageReads.incrementAndGet();
        DatasetStorage.StoredField stored;
        if (clientFunctions == null) {
            stored = store.readField(id, v.name(), time, v.function());
        } else {
            try {
                stored = store.readField(id, v.name(), time, clientFunctions);
            } catch (DatasetStorage.ClientFunctionException e) {
                // the client's expression, not storage: 400 (a region size or normal the results do not store)
                throw invalid(List.of(ClientFunctions.notEvaluable(v.name(), e.getMessage())));
            }
        }
        double[] values = stored.values();
        VariableKind kind = stored.kind();
        // the size of the kind the values are of: the declared kind's, known before the read, or the evaluated kind's
        int expected = kind == v.kind() && whole >= 0 ? whole : expectedValues(mesh, kind);
        if (expected >= 0 && values.length != expected) {
            throw new DataAccessException("the stored values of " + v.name() + " at time " + time + " are " + values.length
                    + " of kind " + kind.value() + ", the mesh has " + expected);
        }
        BitSet missing = new BitSet(values.length);
        if (format == ResultsFormat.CHOMBO && !v.function()) {
            // FM-8: the sentinel is missing; read from storage, so it is still there (row 3 (b)). The array is this
            // read's own, so the sentinel is also replaced by NaN in it, never sent as a number by any path.
            BitSet sentinel = FieldValuesMapper.chomboSentinel(values);
            for (int i = sentinel.nextSetBit(0); i >= 0; i = sentinel.nextSetBit(i + 1)) {
                values[i] = Double.NaN;
            }
            missing.or(sentinel);
        } else if (format == ResultsFormat.CHOMBO) {
            // CD-14 (2), lead architect 2026-12-10: a Chombo function is evaluated through DSI, whose arguments carry
            // NaN for the sentinel, so its values outside the domain are NaN; they are missing, as outside the domain
            // on finite volume (FM-5). Chombo results cannot tell such a NaN from one the expression makes inside the
            // domain (0/0) without reading every argument again, so every NaN of a Chombo function is missing. The
            // desktop fills missing Chombo values with NaN (FieldValuesMapper.fillFor), so it reads what RPC gives.
            for (int i = 0; i < values.length; i++) {
                if (Double.isNaN(values[i])) {
                    missing.set(i);
                }
            }
        }
        try {
            // FM-5, by the kind the values are indexed by; nothing for a mesh that cannot tell (Chombo, moving boundary,
            // results without subdomain names)
            missing.or(FieldValuesMapper.outsideDomain(mesh, kind, v.domain()));
        } catch (IllegalArgumentException e) {
            if (kind == v.kind()) {
                throw new DataAccessException("could not mask " + v.name() + " to its domain " + v.domain() + ": "
                        + e.getMessage(), e);
            }
            // evaluated as another kind, whose elements are not in the declared domain's sort (a membrane function of
            // a mesh without membranes, evaluated over the volume): its domain does not apply, nothing is masked, as RPC
        }
        return new CachedField(values, missing, kind);
    }

    // ------------------------------------------------------------------ sizes and limits

    /**
     * The number of values of a {@code kind} field on {@code mesh}, from the mesh alone: a volume field has one per grid
     * element on every mesh; on Chombo and moving boundary meshes, which {@code CartesianMeshFactory} does not take
     * apart, any other kind is -1 (not known before the read). Reads only what the factory reads, so it never inflates
     * the shared mesh (its getters inflate only a missing field, and a mesh read from files has them all).
     */
    static int expectedValues(CartesianMesh mesh, VariableKind kind) {
        if (MeshMapper.kindOf(mesh) != org.vcell.api.dto.data.MeshKind.CARTESIAN || !CartesianMeshFactory.isRepresentable(mesh)) {
            return kind == VariableKind.VOLUME && mesh.getISize() != null ? mesh.getISize().getXYZ() : -1;
        }
        return switch (kind) {
            case VOLUME -> mesh.getISize().getXYZ();
            case MEMBRANE -> {
                var elements = CartesianMeshFactory.membraneElements(mesh);
                yield elements == null ? 0 : elements.length;
            }
            case VOLUME_REGION -> CartesianMeshFactory.volumeRegions(mesh).size();
            case MEMBRANE_REGION -> CartesianMeshFactory.membraneRegions(mesh).size();
            default -> throw new IllegalArgumentException("no field values of a " + kind.value() + " variable");
        };
    }

    /**
     * The bytes a response holds while it is written (class comment): the whole field, its mask and the mask being
     * built while it is read; a subdomain's copy, its mask and its element list; the JSON form's boxed values or the
     * Arrow form's off-heap batch.
     */
    long reservedBytes(int whole, int selected, boolean subdomain, BulkRepresentations.Form form) {
        long n = Math.max(whole, 0);
        long s = Math.max(selected, 0);
        long bytes = 8 * n + 2 * (n / 8 + 8);
        if (subdomain) {
            bytes += 8 * s + (s / 8 + 8) + 4 * s;
        }
        return bytes + (form == BulkRepresentations.Form.JSON ? JSON_BYTES_PER_VALUE * s : arrowBatchBytes(s, batchValues));
    }

    /**
     * The most reserved before the read of a field whose size is not known until then: a quarter of the budget the
     * reservation is taken from (the anonymous share for an anonymous read, D20-6).
     */
    long unknownSizeReservationCap(ByteReservations.Reservation reservation) {
        return Math.max(1, reservation.capacity() / 4);
    }

    /**
     * The work of evaluating a client function, in the unit of {@code function-max-work} (one expression operation at
     * one value): its operations at every value; reading each argument block (one unit a value); re-reading and
     * re-binding the functions stored with the results and the function itself, which storage does once for the
     * function and once per argument it reads ({@code SimulationData.readFunctions} on each lookup); and, for a
     * membrane-region function, the scan for the membrane element of each region that each of its {@code _INSIDE}/
     * {@code _OUTSIDE} arguments makes (regions × membrane elements per such argument,
     * {@code DataSetControllerImpl.evaluateFunction}).
     */
    static long evaluationWork(ClientFunctions.Resolved client, String variable, VariableKind kind, long values,
                               long[] arguments, CartesianMesh mesh) {
        long work = saturatingMultiply(client.operations(variable), values);
        for (long a : arguments) {
            work = saturatingAdd(work, Math.max(a, 0));
        }
        long rebind = saturatingAdd(client.storedFunctionOperations(), client.operations(variable));
        work = saturatingAdd(work, saturatingMultiply(rebind, arguments.length + 1L));
        if (kind == VariableKind.MEMBRANE_REGION) {
            long membraneElements = Math.max(expectedValues(mesh, VariableKind.MEMBRANE), 0);
            work = saturatingAdd(work, saturatingMultiply(saturatingMultiply(values, membraneElements),
                    client.insideOutsideSymbols(variable)));
        }
        return work;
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

    /** The bytes a function's evaluation holds besides its result: one array per argument ({@link #argumentSizes}). */
    static long evaluationBytes(long[] argumentSizes) {
        long bytes = 0;
        for (long a : argumentSizes) {
            bytes += 8 * Math.max(a, 0);
        }
        return bytes;
    }

    /**
     * The sizes of the arrays a stored function's evaluation holds besides its result, as
     * {@code DataSetControllerImpl.evaluateFunction} reads them: functions it uses are substituted by their expressions
     * first ({@code SimulationData.simplifyFunction}), then each distinct symbol that is a stored variable is one block
     * of that variable's kind, and each {@code X_INSIDE} or {@code X_OUTSIDE} symbol one block of {@code X} (a volume
     * block for a membrane function of a volume variable). Time and space ({@code t, x, y, z}) hold nothing. A size the
     * mesh does not give before the read (Chombo and moving boundary non-volume kinds) is taken as the field's own, or
     * 0 when that is not known either. An expression that cannot be parsed is taken as one argument of the field's size.
     *
     * <p>A field-data function, {@code vcField('name', 'variable', time, 'Volume')}, has only literal arguments, so
     * {@code getSymbols} does not list it; evaluation replaces each distinct call by the field data resampled to the
     * mesh ({@code fieldFunctionSubstitution}), so each is one more array, counted at the volume grid's size.
     */
    static long[] argumentSizes(DatasetInfo info, DatasetVariable function, CartesianMesh mesh, int whole) {
        java.util.Set<String> symbols = new java.util.LinkedHashSet<>();
        List<cbit.vcell.field.FieldFunctionArguments> fieldData = new java.util.ArrayList<>();
        try {
            cbit.vcell.math.VariableType.VariableDomain domain =
                    org.vcell.api.mapping.data.DatasetVariableMapper.toVariableType(function.kind()).getVariableDomain();
            collectArguments(info, function, domain, symbols, fieldData, new java.util.HashSet<>());
        } catch (cbit.vcell.parser.ExpressionException | RuntimeException e) {
            return new long[]{Math.max(whole, 0)};
        }
        long volume = Math.max(expectedValues(mesh, VariableKind.VOLUME), 0);
        long[] sizes = new long[symbols.size() + fieldData.size()];
        int i = 0;
        for (cbit.vcell.field.FieldFunctionArguments ignored : fieldData) {
            sizes[i++] = Math.max(volume, Math.max(whole, 0));
        }
        for (String symbol : symbols) {
            DatasetVariable v = FieldValuesMapper.variableOf(info, symbol);
            String base = baseOfInsideOutside(symbol);
            if (v == null && base != null) {
                v = FieldValuesMapper.variableOf(info, base);
            }
            long size;
            if (v != null && FieldValuesMapper.FIELD_KINDS.contains(v.kind())) {
                int expected = expectedValues(mesh, v.kind());
                size = expected >= 0 ? expected : Math.max(whole, 0);
            } else {
                // a symbol the results store but the dataset's variables do not list (a region size such as
                // vcRegionVolume, a normal): read as a block of a size not known here, so bounded by the largest
                size = Math.max(volume, Math.max(whole, 0));
            }
            sizes[i++] = size;
        }
        return sizes;
    }

    /**
     * The distinct field data calls ({@code vcField}) {@code v}'s evaluation reads, through the functions it uses too, as
     * {@link #argumentSizes} counts them; none for a stored variable, or for an expression that cannot be parsed (its
     * evaluation fails anyway).
     */
    static List<cbit.vcell.field.FieldFunctionArguments> fieldDataCalls(DatasetInfo info, DatasetVariable v) {
        if (!v.function()) {
            return List.of();
        }
        List<cbit.vcell.field.FieldFunctionArguments> calls = new java.util.ArrayList<>();
        try {
            cbit.vcell.math.VariableType.VariableDomain domain =
                    org.vcell.api.mapping.data.DatasetVariableMapper.toVariableType(v.kind()).getVariableDomain();
            collectArguments(info, v, domain, new java.util.LinkedHashSet<>(), calls, new java.util.HashSet<>());
        } catch (cbit.vcell.parser.ExpressionException | RuntimeException e) {
            return List.of();
        }
        return calls;
    }

    /** {@link DatasetStorage#fieldDataInputs}, without touching storage when there are no calls. */
    static DatasetStorage.FieldDataInputs fieldDataInputs(DatasetStorage store, SimResampleInfoProvider id,
                                                          List<cbit.vcell.field.FieldFunctionArguments> calls)
            throws DataAccessException {
        return calls.isEmpty() ? DatasetStorage.FieldDataInputs.NONE : store.fieldDataInputs(id, calls);
    }

    /**
     * A time's storage fingerprint with the version of the field data a function reads (CD-19): unchanged for anything
     * that reads none, so only those fields' versions changed when this was added.
     */
    static String fingerprint(String timeFingerprint, DatasetStorage.FieldDataInputs fieldData) {
        return fieldData.fingerprint().isEmpty() ? timeFingerprint : timeFingerprint + "|field data|" + fieldData.fingerprint();
    }

    /** {@code t, x, y, z}: evaluation reads no block for them. */
    private static final java.util.Set<String> SPACE_AND_TIME = java.util.Set.of("t", "x", "y", "z");

    /**
     * The data symbols of {@code function} as evaluation sees them: region-size and normal functions replaced as
     * {@code SolverUtilities.substituteSizeAndNormalFunctions} replaces them for the evaluated function's domain, and the
     * functions it uses replaced by their own symbols.
     */
    private static void collectArguments(DatasetInfo info, DatasetVariable function,
                                         cbit.vcell.math.VariableType.VariableDomain domain, java.util.Set<String> symbols,
                                         List<cbit.vcell.field.FieldFunctionArguments> fieldData, java.util.Set<String> expanding)
            throws cbit.vcell.parser.ExpressionException {
        if (function.expression() == null || !expanding.add(function.name())) {
            return;   // a cycle cannot be evaluated anyway
        }
        cbit.vcell.parser.Expression exp = cbit.vcell.solver.SolverUtilities.substituteSizeAndNormalFunctions(
                new cbit.vcell.parser.Expression(function.expression()), domain);
        cbit.vcell.field.FieldFunctionArguments[] fieldCalls = cbit.vcell.field.FieldUtilities.getFieldFunctionArguments(exp);
        for (cbit.vcell.field.FieldFunctionArguments call : fieldCalls == null ? new cbit.vcell.field.FieldFunctionArguments[0] : fieldCalls) {
            if (!fieldData.contains(call)) {
                fieldData.add(call);   // distinct calls, as FieldFunctionArguments compares them
            }
        }
        String[] names = exp.getSymbols();
        for (String name : names == null ? new String[0] : names) {
            if (SPACE_AND_TIME.contains(name)) {
                continue;
            }
            DatasetVariable v = FieldValuesMapper.variableOf(info, name);
            if (v != null && v.function()) {
                collectArguments(info, v, domain, symbols, fieldData, expanding);
            } else {
                symbols.add(name);
            }
        }
    }

    /** {@code X} of {@code X_INSIDE} or {@code X_OUTSIDE}; null for any other name. */
    private static String baseOfInsideOutside(String name) {
        for (String suffix : new String[]{cbit.vcell.math.InsideVariable.INSIDE_VARIABLE_SUFFIX,
                cbit.vcell.math.OutsideVariable.OUTSIDE_VARIABLE_SUFFIX}) {
            if (name.endsWith(suffix)) {
                return name.substring(0, name.length() - suffix.length());
            }
        }
        return null;
    }

    /**
     * The off-heap bytes an Arrow stream of {@code values} float64 values allocates: one buffer holding a batch's
     * validity bitmap and values, each padded to 8 bytes, which Arrow's allocator rounds up to a power of two (a 1 M
     * value batch is 8.1 MB, allocated as 16 MB).
     */
    static long arrowBatchBytes(long values, int batchValues) {
        return arrowVectorBytes(values, batchValues, 8);
    }

    /**
     * The off-heap bytes one fixed-width Arrow vector of {@code width}-byte values allocates for a stream of
     * {@code values} rows, {@code batchValues} per batch (an element table's int32 or float64 column): its validity
     * bitmap and values in one buffer, each padded to 8 bytes, rounded up to a power of two.
     */
    static long arrowVectorBytes(long values, int batchValues, int width) {
        long rows = Math.max(1, Math.min(values, batchValues));
        long bytes = roundUp8((rows + 7) / 8) + roundUp8(width * rows);
        return Long.highestOneBit(bytes - 1) << 1;
    }

    private static long roundUp8(long n) {
        return (n + 7) & ~7L;
    }

    /** Whether a field of {@code values} values is cached: at most a quarter of the cache's budget (§5.1). */
    private boolean fits(long values) {
        return 8L * values <= fieldCacheBytes / 4;
    }

    private void requireWithinFieldMax(long values) {
        if (values > fieldMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The field has " + values + " values, over the limit of "
                    + fieldMaxValues + " for one response. Export the results instead.");
        }
    }

    private void requireWithinJsonCap(BulkRepresentations.Form form, long values) {
        if (form == BulkRepresentations.Form.JSON && values > jsonMaxValues) {
            throw new ProblemException(ProblemType.TOO_LARGE, "The result has " + values + " values, over the JSON limit of "
                    + jsonMaxValues + ". Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header).");
        }
    }

    // ------------------------------------------------------------------ versions (§5.2)

    /**
     * The version of the stored block (or stored function) of one saved time, the field cache's key: a hash of the data
     * simulation, the job index, the latest task id, the variable, the time index and time, and the {@code stat}s of that
     * time's files (and of {@code .functions} for a function, and of the field data its {@code vcField} calls read:
     * {@link DatasetStorage#fieldDataInputs}, CD-19). Not of the results' {@code .log}, so a live run saving later times
     * does not change it (FM-14).
     */
    static String blockVersion(ResolvedDataset dataset, String variable, int timeIndex, double time, String timeFingerprint) {
        return hash(BLOCK_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), variable, Integer.toString(timeIndex), Double.toString(time), timeFingerprint);
    }

    /** The {@code valuesVersion}: the block version, the subdomain and the representation. */
    static String valuesVersion(String blockVersion, String subdomain, BulkRepresentations.Form form) {
        return hash(VALUES_REPRESENTATION_VERSION, blockVersion, subdomain == null ? "" : "subdomain=" + subdomain, form.name());
    }

    private static String hash(String... parts) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(String.join("\n", parts).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 8);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is always available", e);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static DatasetVariable validated(DatasetInfo info, String variable, int timeIndex) {
        List<FieldError> errors = FieldValuesMapper.validate(info, variable, timeIndex);
        if (!errors.isEmpty()) {
            throw invalid(errors);
        }
        return FieldValuesMapper.variableOf(info, variable);
    }

    private static ProblemException invalid(List<FieldError> errors) {
        return TimeSeriesResource.validationFailed(errors);
    }

    private <T> T onStorage(ResolvedDataset dataset, String what, Callable<T> read) throws DataAccessException {
        DatasetStorage store = storage.get();
        DataStorageWorkers w = workers.get();
        return ResultsInProgress.guard(dataset, () -> w.call(dataset.share(), what, () -> store.onPrimary(dataset.dataIdentifier()) ? read.call() : w.onSecondary(what, read)));
    }

    private CachedField cached(String key, Callable<CachedField> load) throws DataAccessException {
        try {
            return cache.get(key, load);   // single flight: concurrent misses of one key wait for the one load
        } catch (ExecutionException | UncheckedExecutionException | ExecutionError e) {
            throw rethrow(e.getCause() == null ? e : e.getCause());
        }
    }

    private static CachedField call(Callable<CachedField> load) throws DataAccessException {
        try {
            return load.call();
        } catch (Exception e) {
            throw rethrow(e);
        }
    }

    private static DataAccessException rethrow(Throwable cause) {
        if (cause instanceof Error err) {
            throw err;
        }
        if (cause instanceof RuntimeException re) {
            throw re;
        }
        if (cause instanceof DataAccessException dae) {
            return dae;
        }
        return new DataAccessException("field read failed: " + cause.getMessage(), cause);
    }

    // ------------------------------------------------------------------ state, for metrics and tests

    /** The field cache's weight in bytes. */
    long cachedBytes() {
        long total = 0;
        for (CachedField f : cache.asMap().values()) {
            total += f.weight();
        }
        return total;
    }

    long cachedFields() {
        return cache.size();
    }

    /** How many fields were read from storage (cache misses and uncached fields). */
    int storageReads() {
        return storageReads.get();
    }

    void clearCache() {
        cache.invalidateAll();
    }

    public ByteReservations reservations() {
        return reservations;
    }
}
