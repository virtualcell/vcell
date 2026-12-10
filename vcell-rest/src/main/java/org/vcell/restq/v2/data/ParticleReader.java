package org.vcell.restq.v2.data;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Supplier;

import org.vcell.util.document.SimResampleInfoProvider;
import org.vcell.api.dto.data.DatasetInfo;
import org.vcell.api.dto.problem.FieldError;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.api.mapping.arrow.ArrowStream;
import org.vcell.api.mapping.data.ParticlesMapper;
import org.vcell.restq.v2.arrow.BulkRepresentations;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;

/**
 * Reads the particle positions of one saved time for a response (docs/api-v2-field-values-mesh-design.md §2.1 #9,
 * §2.3, §4.3; build step 8), for {@link SimulationDataStore}.
 *
 * <p><b>The read path</b>, after resolution (the database steps), all of it on one storage worker (with a secondary
 * permit for a dataset not on primary storage):
 * <ol>
 *   <li>the dataset's {@code DatasetInfo} (cached by its {@code resultsVersion}); the request validated against it
 *       ({@code 400 validation-failed}: {@code not-spatial} as {@code field-values} answers non-spatial results,
 *       {@code no-particles} for spatial results that saved none ({@code info.outputs.particles}), and
 *       {@code out-of-range});</li>
 *   <li>the version from {@code stat}s of that time's particle file, <b>before</b> it is read;</li>
 *   <li>the file, read one line at a time into primitive arrays ({@link ParticlesMapper.ParticleTable.Collector}),
 *       keeping only the species asked for, <b>never holding more than is reserved</b> ({@link ByteReservations};
 *       #2421 review): the number of particles is known only once the text file is read, so the reservation starts
 *       small (at most the file's bound, its length over the shortest line, {@value #MIN_LINE_BYTES} bytes) and grows
 *       by doubling before each particle that would need more, counting the collector's peak while its arrays grow
 *       ({@value #READ_BYTES_PER_PARTICLE} bytes a particle) and the species names. A set over {@code field-max-values}
 *       particles, over the JSON cap ({@code json-max-values}, 3 values a particle), or over what the whole budget can
 *       hold while reading is {@code 413 too-large} at its first particle over that limit, without reading the rest;
 *       a budget that cannot grow now is {@code 503}; a reservation closed meanwhile (its request gave up) stops the
 *       read within {@value #CLOSED_CHECK_LINES} lines. The reservation is then resized to the table and its
 *       response.</li>
 * </ol>
 *
 * <p><b>Version</b> (the {@code ETag}): the data simulation, the job, the latest task id, the time index and time, the
 * particle file's {@code stat}s, the species asked for and the representation. A live run that saves a later time
 * does not change an earlier time's version. No cache: the file is read for each response, as RPC reads it (its
 * {@code Cachetable} keeps the block, which v2's does not).
 */
public final class ParticleReader {

    /** Changes whenever the representation of the same file changes: every particles {@code ETag} changes. */
    static final String PARTICLES_VERSION = "particles/1";

    /** The shortest line of a particle file: a one-letter species, three one-digit numbers, three spaces, a newline. */
    static final int MIN_LINE_BYTES = 8;

    /**
     * Heap bytes a particle holds while the file is read: its species index and position (28 bytes) in arrays grown by
     * doubling (up to three copies while one grows), and the regrouped position (24 bytes) once it is built.
     */
    static final long READ_BYTES_PER_PARTICLE = 84;

    /** Heap bytes a particle of the table holds: its position. */
    static final long TABLE_BYTES_PER_PARTICLE = 24;

    /** Heap bytes a particle of the JSON form holds: a list of three boxed doubles and its slot. */
    static final long JSON_BYTES_PER_PARTICLE = 120;

    /** Reserved for the Arrow form's species dictionary before the species are known. */
    static final long DICTIONARY_BYTES = 64 << 10;

    /** The particles reserved for before the read (at most the file's bound); grown by doubling as it reads. */
    static final long INITIAL_RESERVED_PARTICLES = 1 << 16;

    /** Reserved beyond the species names read so far: room for the next new one. */
    static final long SPECIES_SLACK_BYTES = 64 << 10;

    /** How often (in lines, kept or not) the read checks that its reservation is still held. */
    static final int CLOSED_CHECK_LINES = 1024;

    /**
     * Test only: the accounting before the #2421 review ({@link #readWithTheOldAccounting}), so a test can show its
     * invariant fails without the fix (as {@code FunctionEvaluationTestModes} does for function evaluation).
     */
    volatile boolean oldAccountingForTesting;

    private final Supplier<DatasetStorage> storage;
    private final Supplier<DataStorageWorkers> workers;
    private final Supplier<ByteReservations> reservations;
    private final FieldReader.InfoSource infos;
    private final long maxParticles;
    private final long jsonMaxValues;
    private final int batchRows;

    /**
     * @param maxParticles  {@code vcell.api.data.field-max-values}: the most particles of a response
     * @param jsonMaxValues {@code vcell.api.data.json-max-values}: the most values (3 a particle) of the JSON form
     * @param batchRows     rows per Arrow record batch ({@link ArrowStream#DEFAULT_BATCH_VALUES})
     */
    public ParticleReader(Supplier<DatasetStorage> storage, Supplier<DataStorageWorkers> workers,
                          Supplier<ByteReservations> reservations, FieldReader.InfoSource infos, long maxParticles,
                          long jsonMaxValues, int batchRows) {
        if (maxParticles < 1 || jsonMaxValues < 0 || batchRows < 1) {
            throw new IllegalArgumentException("particle limits must be positive");
        }
        this.storage = storage;
        this.workers = workers;
        this.reservations = reservations;
        this.infos = infos;
        this.maxParticles = maxParticles;
        this.jsonMaxValues = jsonMaxValues;
        this.batchRows = batchRows;
    }

    /**
     * The particles at {@code timeIndex} (all species, or {@code species}) for a response in {@code form}, holding the
     * response's memory reservation (the caller releases it, {@link ParticleRead}).
     *
     * @throws ProblemException {@code validation-failed}, {@code too-large}, {@code no-results}, or
     *                          {@code service-unavailable} with {@code Retry-After}
     */
    public ParticleRead read(ResolvedDataset dataset, int timeIndex, String species, BulkRepresentations.Form form)
            throws DataAccessException {
        String what = "particles at time index " + timeIndex + " of " + dataset;
        ByteReservations.Reservation reservation = reservations.get().open(what, dataset.share());
        try {
            return onStorage(dataset, what, () -> readOnWorker(dataset, timeIndex, species, form, reservation));
        } catch (RuntimeException | Error | DataAccessException e) {
            reservation.close();
            throw e;
        }
    }

    /**
     * The {@code ETag} {@link #read} would answer, from {@code stat}s only, after the same checks against the dataset's
     * {@code info} (a version for particles no longer served is never answered); nothing is read or reserved.
     */
    public String version(ResolvedDataset dataset, int timeIndex, String species, BulkRepresentations.Form form)
            throws DataAccessException {
        return onStorage(dataset, "particles version at time index " + timeIndex + " of " + dataset, () -> {
            DatasetInfo info = infos.info(dataset);
            double time = served(info, timeIndex);
            DatasetStorage.ParticleFile file = storage.get().particleFile(dataset.dataIdentifier(), time);
            return version(dataset, timeIndex, time, file.fingerprint(), species, form);
        });
    }

    private ParticleRead readOnWorker(ResolvedDataset dataset, int timeIndex, String species,
                                      BulkRepresentations.Form form, ByteReservations.Reservation reservation)
            throws DataAccessException {
        DatasetStorage store = storage.get();
        SimResampleInfoProvider id = dataset.dataIdentifier();
        // 1. the request against the dataset's metadata
        DatasetInfo info = infos.info(dataset);
        double time = served(info, timeIndex);
        // 2. the version, from stats, before the file is read
        DatasetStorage.ParticleFile file = store.particleFile(id, time);
        String version = version(dataset, timeIndex, time, file.fingerprint(), species, form);
        // 3. and 4. the file, one line at a time, never holding more than is reserved
        ParticlesMapper.ParticleTable.Collector collector = new ParticlesMapper.ParticleTable.Collector(species);
        if (oldAccountingForTesting) {
            readWithTheOldAccounting(store, id, time, file, form, collector, reservation);
        } else {
            readWithinTheReservation(store, id, time, file, species, form, collector, reservation);
        }
        ParticlesMapper.ParticleTable table = collector.build();
        // what the response holds from now on: the table, and its JSON or Arrow form
        long dictionary = 0;
        for (String s : table.species()) {
            dictionary += s.getBytes(StandardCharsets.UTF_8).length + 4;
        }
        reservation.resize(TABLE_BYTES_PER_PARTICLE * table.count() + responseBytes(table.count(), form, 2 * (dictionary + 64)));
        return new ParticleRead(table, timeIndex, time, species, version, reservation, batchRows);
    }

    /**
     * Reads the file into {@code collector} so that the memory it holds never exceeds what {@code reservation} holds
     * (#2421 review): before a particle is kept, the reservation covers {@link #heldWhileReading} of one particle more
     * and the species names so far (with {@value #SPECIES_SLACK_BYTES} bytes for a new one), grown by doubling, at most
     * to the file's bound; a set the reservation could never hold ({@link #particleLimit}: {@code field-max-values},
     * the JSON cap, and the most the whole budget can read) is {@code 413} at its first particle over the limit, and a
     * budget that cannot grow now is {@code 503}. The reservation is checked every {@value #CLOSED_CHECK_LINES} lines,
     * kept or not: once it is closed (the request gave up, the worker timeout) the read stops.
     */
    private void readWithinTheReservation(DatasetStorage store, SimResampleInfoProvider id, double time,
                                          DatasetStorage.ParticleFile file, String species, BulkRepresentations.Form form,
                                          ParticlesMapper.ParticleTable.Collector collector,
                                          ByteReservations.Reservation reservation) throws DataAccessException {
        // the budget this read is taken from: an anonymous read grows within the anonymous share (pre-merge review of #2435)
        long capacity = reservation.capacity();
        long byFile = file.length() / MIN_LINE_BYTES + 1;
        long limit = particleLimit(form, capacity);
        boolean shareLimited = reservation.share().anonymous() && capacity < reservations.get().capacity()
                && limit < particleLimit(form, reservations.get().capacity());
        long[] reservedFor = {Math.min(Math.min(limit, byFile), INITIAL_RESERVED_PARTICLES)};
        long[] reservedSpecies = {SPECIES_SLACK_BYTES};
        reservation.resize(heldWhileReading(reservedFor[0], form) + reservedSpecies[0]);
        long[] lines = {0};
        store.readParticles(id, time, (s, x, y, z) -> {
            if (++lines[0] % CLOSED_CHECK_LINES == 0 && reservation.isClosed()) {
                throw abandoned();
            }
            if (species != null && !species.equals(s)) {
                collector.accept(s, x, y, z);   // not kept: holds nothing
                return;
            }
            long next = collector.rows() + 1L;
            if (next > limit) {
                throw shareLimited ? tooLargeForAnonymous(limit) : tooLarge(form, limit);
            }
            long speciesBytes = collector.speciesBytes();
            if (next > reservedFor[0] || speciesBytes + SPECIES_SLACK_BYTES > reservedSpecies[0]) {
                long particles = Math.max(reservedFor[0], Math.min(limit, Math.max(next, Math.min(byFile, 2 * reservedFor[0]))));
                long names = Math.max(reservedSpecies[0], 2 * (speciesBytes + SPECIES_SLACK_BYTES));
                // never grow past what the budget holds beside the names: a set that fits is not refused for the
                // doubling's overshoot (the limit leaves the names only 2 slacks)
                particles = Math.max(next, Math.min(particles,
                        particleLimit(form, capacity - names + 2 * SPECIES_SLACK_BYTES)));
                reservation.resize(heldWhileReading(particles, form) + names);   // 413 over the budget, 503 if busy, closed
                reservedFor[0] = particles;
                reservedSpecies[0] = names;
            }
            collector.accept(s, x, y, z);
        });
    }

    /**
     * The accounting before the #2421 review, for the negative control only: one reservation at the file's bound capped
     * at a quarter of the budget, and only {@code field-max-values} checked while reading, so a large set is read whole
     * (holding far more than reserved) before its {@code 413}.
     */
    private void readWithTheOldAccounting(DatasetStorage store, SimResampleInfoProvider id, double time,
                                          DatasetStorage.ParticleFile file, BulkRepresentations.Form form,
                                          ParticlesMapper.ParticleTable.Collector collector,
                                          ByteReservations.Reservation reservation) throws DataAccessException {
        long bound = Math.min(maxParticles, file.length() / MIN_LINE_BYTES + 1);
        long cap = Math.max(1, reservations.get().capacity() / 4);
        reservation.resize(Math.min(cap, READ_BYTES_PER_PARTICLE * bound + responseBytes(bound, form, DICTIONARY_BYTES)));
        store.readParticles(id, time, (s, x, y, z) -> {
            collector.accept(s, x, y, z);
            if (collector.rows() > maxParticles) {
                throw tooLarge(form, maxParticles);
            }
        });
    }

    /**
     * The bytes a read holds while it keeps {@code particles} particles, and the response it builds from them: the
     * collector's arrays (at least their initial capacity) at {@value #READ_BYTES_PER_PARTICLE} bytes a particle, their
     * peak while one grows or the table is built, and the response's form.
     */
    long heldWhileReading(long particles, BulkRepresentations.Form form) {
        long arrays = Math.max(particles, ParticlesMapper.ParticleTable.Collector.INITIAL_CAPACITY);
        return READ_BYTES_PER_PARTICLE * arrays + responseBytes(particles, form, DICTIONARY_BYTES);
    }

    /**
     * The most particles a read keeps: {@code field-max-values}, the JSON cap ({@value
     * ParticlesMapper#JSON_VALUES_PER_PARTICLE} values a particle) for the JSON form, and the most the whole budget
     * ({@code capacity}) can hold while reading, so a set no reservation could hold is refused at once, not after it is
     * read.
     */
    long particleLimit(BulkRepresentations.Form form, long capacity) {
        long limit = maxParticles;
        if (form == BulkRepresentations.Form.JSON) {
            limit = Math.min(limit, jsonMaxValues / ParticlesMapper.JSON_VALUES_PER_PARTICLE);
        }
        long budget = capacity - 2 * SPECIES_SLACK_BYTES;
        long lo = 0, hi = limit;   // the largest n <= limit with heldWhileReading(n) <= budget
        while (lo < hi) {
            long mid = lo + (hi - lo + 1) / 2;
            if (heldWhileReading(mid, form) <= budget) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        return lo;
    }

    private ProblemException tooLarge(BulkRepresentations.Form form, long limit) {
        if (form == BulkRepresentations.Form.JSON && limit >= jsonMaxValues / ParticlesMapper.JSON_VALUES_PER_PARTICLE) {
            return new ProblemException(ProblemType.TOO_LARGE, "The particle set has more than " + jsonMaxValues
                    + " values (" + ParticlesMapper.JSON_VALUES_PER_PARTICLE + " a particle), over the JSON limit. "
                    + "Ask for it as " + ArrowStream.MEDIA_TYPE + " (the Accept header), or for one species.");
        }
        return new ProblemException(ProblemType.TOO_LARGE, "The particle set has more than " + limit
                + " particles, the most one response may carry. Export the results instead.");
    }

    /** A set over what the anonymous share can read, though a signed-in caller could read it (D20-6). */
    private static ProblemException tooLargeForAnonymous(long limit) {
        return new ProblemException(ProblemType.TOO_LARGE, "The particle set has more than " + limit + " particles, the "
                + "most the server reads for visitors who are not signed in. Sign in to read sets this large, or export "
                + "the results.");
    }

    private static ServiceUnavailableException abandoned() {
        return new ServiceUnavailableException("The read was abandoned. Try again later.",
                SimulationDataStore.FIELD_RETRY_AFTER_SECONDS, null);
    }

    /**
     * The bytes a response's form holds: the JSON form's boxed positions, or the Arrow form's off-heap record batch
     * (an int32 species column and three float64 columns, each rounded up as Arrow allocates them) and its dictionary.
     */
    long responseBytes(long particles, BulkRepresentations.Form form, long dictionaryBytes) {
        if (form == BulkRepresentations.Form.JSON) {
            return JSON_BYTES_PER_PARTICLE * particles;
        }
        return FieldReader.arrowVectorBytes(particles, batchRows, 4) + 3 * FieldReader.arrowVectorBytes(particles, batchRows, 8)
                + dictionaryBytes;
    }

    /** The saved time of {@code timeIndex}, if the dataset has particles there to serve. */
    private static double served(DatasetInfo info, int timeIndex) {
        List<FieldError> errors = ParticlesMapper.validate(info, timeIndex);
        if (!errors.isEmpty()) {
            throw new ProblemException(ProblemType.VALIDATION_FAILED, errors.get(0).message(), errors);
        }
        return info.times().get(timeIndex);
    }

    /** The particles' {@code ETag}. 16 hex digits. */
    static String version(ResolvedDataset dataset, int timeIndex, double time, String fileFingerprint, String species,
                          BulkRepresentations.Form form) {
        return hash(PARTICLES_VERSION, dataset.storageKey(), Integer.toString(dataset.jobIndex()),
                Integer.toString(dataset.taskId()), Integer.toString(timeIndex), Double.toString(time), fileFingerprint,
                species == null ? "" : "species=" + species, form.name());
    }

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
