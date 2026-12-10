package org.vcell.restq.v2.data;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.api.dto.problem.ProblemType;
import org.vcell.restq.v2.problems.ProblemException;
import org.vcell.restq.v2.problems.ServiceUnavailableException;

/**
 * The memory budget of field reads in flight, {@code vcell.api.data.inflight-bytes}
 * (docs/api-v2-field-values-mesh-design.md §4.3, FM-12). The worker pool bounds threads; this bounds what they hold: a
 * 10⁷-value field is an 80 MB {@code double[]}, and its Arrow stream holds a record batch off the heap besides.
 *
 * <p>A read {@linkplain #open opens} a reservation before it is handed to a worker, and the worker
 * {@linkplain Reservation#resize sizes} it before reading anything, counting every array the read and its response
 * will hold ({@link FieldReader}). It never waits: when the budget cannot take it, the request answers {@code 503}
 * with {@code Retry-After} at once, like a full worker pool (DM-9). A reservation larger than the whole budget could
 * never be granted, so it is {@code 413 too-large} instead.
 *
 * <p><b>Lifetime.</b> A reservation is released when its response ends ({@link Reservation#close}, idempotent, from any
 * thread). {@link #expireOverdue}, run every few seconds, releases the ones that will not be:
 * <ul>
 *   <li>a response whose writing has not <b>started</b> ({@link Reservation#start}) within
 *       {@code vcell.api.data.unwritten-timeout} (60 s) of the reservation's opening: a body that is never written (a
 *       response abandoned before its writer ran) holds nothing for long;</li>
 *   <li>a response that has not ended by its <b>write deadline</b> ({@code vcell.api.data.write-timeout}, 5 min from
 *       the opening): a slow or stalled client.</li>
 * </ul>
 * An expired reservation runs its expiry hooks (an endpoint registers one that closes the connection), and its stream
 * stops before its next batch. A worker still reading when its request has given up (a stalled storage read) finds its
 * reservation closed: it cannot grow it, though what it read is still cached (within the cache's budget) for the retry. Until that read finishes, the memory it
 * allocates is held by a thread nobody waits for and is <b>not counted</b>: a stalled read cannot be interrupted
 * (see {@link DataStorageWorkers}).
 *
 * <p><b>The anonymous share</b> (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): a reservation opened for an
 * anonymous read ({@link DataShare#anonymous()}: no token, or an unlinked login) takes its bytes from
 * {@code vcell.api.data.anonymous-inflight-bytes} <b>and</b> from the pod-wide budget. More than the share is
 * {@code 413 too-large} with "sign in" (a signed-in caller may read it); the share full now is {@code 503} with
 * {@link DataShare#ANONYMOUS_RETRY_AFTER_SECONDS}. Signed-in reads always keep {@code inflight-bytes} minus the share.
 *
 * <p><b>The size debit</b> (§3.2, D20-5): once per reservation, when its response starts writing or, if it never does,
 * when it is released, the most bytes it held are charged to its share ({@link DataShare#debitReservedBytes}).
 *
 * <p><b>Retained bytes</b> (docs/api-v2-nonspatial-results-design.md §5.2, NS-7): a cache that keeps what reads parsed
 * ({@link TableCache}) {@linkplain #retain retains} its entries' bytes from the same budget, so reads and the cache
 * together never hold more than {@code inflight-bytes}. Retained bytes have no deadline and no share, and are not
 * {@link #reservedBytes}. They give way to reads: when a reservation cannot grow, the {@linkplain #setReclaimer
 * reclaimers} are asked to release retained bytes (the caches evict entries) before the read is refused. A retain never
 * reclaims and never waits: a cache entry the budget cannot take now is not kept. More than one cache may retain here,
 * each with its own reclaimer under its own role ({@link #setReclaimer(String, Reclaimer)}): the table cache, and the
 * FEniCSx mesh cache ({@link FenicsBundleReader}, docs/api-v2-3d-viewer-data-design.md §6).
 */
public final class ByteReservations {

    private static final Logger lg = LogManager.getLogger(ByteReservations.class);

    /** The default of {@code vcell.api.data.unwritten-timeout}. */
    public static final Duration DEFAULT_UNWRITTEN_TIMEOUT = Duration.ofSeconds(60);

    private final long capacity;
    private final Duration writeTimeout;
    private final Duration unwrittenTimeout;
    private final int retryAfterSeconds;
    private final int anonymousRetryAfterSeconds;
    private final long anonymousCapacity;
    /** Bytes reserved by reads ({@link #reserved}) plus bytes retained by caches ({@link #retained}): what the budget bounds. */
    private final AtomicLong used = new AtomicLong();
    /** Bytes reserved by open reservations. */
    private final AtomicLong reserved = new AtomicLong();
    /** Bytes retained by caches ({@link #retain}), also counted in {@link #used}. */
    private final AtomicLong retained = new AtomicLong();
    /** Asked for retained bytes when a reservation cannot grow; null when no cache retains here. */
    /** The reclaimers by role, asked in turn when a reservation cannot grow (class comment). */
    private final ConcurrentHashMap<String, Reclaimer> reclaimers = new ConcurrentHashMap<>();
    /** The role of {@link #setReclaimer(Reclaimer)}: the table cache's. */
    static final String DEFAULT_RECLAIMER_ROLE = "tables";
    /** Bytes reserved by anonymous reservations, also counted in {@link #reserved}. */
    private final AtomicLong anonymousReserved = new AtomicLong();
    /** The most bytes reserved at once since the last {@link #resetPeak} (tests compare it with what a read held). */
    private final AtomicLong peak = new AtomicLong();
    private final Set<Reservation> open = ConcurrentHashMap.newKeySet();

    /** With the default {@code unwritten-timeout}. */
    public ByteReservations(long capacity, Duration writeTimeout, int retryAfterSeconds) {
        this(capacity, writeTimeout, DEFAULT_UNWRITTEN_TIMEOUT, retryAfterSeconds);
    }

    /**
     * @param capacity          {@code vcell.api.data.inflight-bytes}
     * @param writeTimeout      {@code vcell.api.data.write-timeout}: the longest a reservation is held
     * @param unwrittenTimeout  {@code vcell.api.data.unwritten-timeout}: the longest a response may take to start writing
     * @param retryAfterSeconds the {@code Retry-After} of the {@code 503}
     */
    public ByteReservations(long capacity, Duration writeTimeout, Duration unwrittenTimeout, int retryAfterSeconds) {
        this(capacity, capacity, writeTimeout, unwrittenTimeout, retryAfterSeconds);
    }

    /**
     * @param anonymousCapacity {@code vcell.api.data.anonymous-inflight-bytes}: the most anonymous reservations hold
     *                          together (1 to capacity; {@code capacity} is no share of its own)
     */
    public ByteReservations(long capacity, long anonymousCapacity, Duration writeTimeout, Duration unwrittenTimeout,
                            int retryAfterSeconds) {
        this(capacity, anonymousCapacity, writeTimeout, unwrittenTimeout, retryAfterSeconds,
                DataShare.ANONYMOUS_RETRY_AFTER_SECONDS);
    }

    /**
     * @param anonymousRetryAfterSeconds {@code vcell.api.data.anonymous-retry-after}: the {@code Retry-After} of the
     *                                   anonymous share's {@code 503} (5 s; amended 2026-12-04: a setting)
     */
    public ByteReservations(long capacity, long anonymousCapacity, Duration writeTimeout, Duration unwrittenTimeout,
                            int retryAfterSeconds, int anonymousRetryAfterSeconds) {
        this.anonymousRetryAfterSeconds = anonymousRetryAfterSeconds;
        if (capacity < 1) {
            throw new IllegalArgumentException("vcell.api.data.inflight-bytes must be positive: " + capacity);
        }
        if (anonymousCapacity < 1 || anonymousCapacity > capacity) {
            throw new IllegalArgumentException("vcell.api.data.anonymous-inflight-bytes must be 1 to "
                    + "vcell.api.data.inflight-bytes (" + capacity + "): " + anonymousCapacity);
        }
        this.anonymousCapacity = anonymousCapacity;
        if (writeTimeout.isNegative() || writeTimeout.isZero()) {
            throw new IllegalArgumentException("vcell.api.data.write-timeout must be positive: " + writeTimeout);
        }
        if (unwrittenTimeout.isNegative() || unwrittenTimeout.isZero() || unwrittenTimeout.compareTo(writeTimeout) > 0) {
            throw new IllegalArgumentException("vcell.api.data.unwritten-timeout must be positive and at most "
                    + "vcell.api.data.write-timeout: " + unwrittenTimeout);
        }
        this.capacity = capacity;
        this.writeTimeout = writeTimeout;
        this.unwrittenTimeout = unwrittenTimeout;
        this.retryAfterSeconds = retryAfterSeconds;
    }

    /** A reservation of no bytes yet, for a signed-in read; its deadlines count from now. */
    public Reservation open(String what) {
        return open(what, DataShare.SIGNED_IN);
    }

    /** A reservation of no bytes yet, for a read of {@code share}; its deadlines count from now. */
    public Reservation open(String what, DataShare share) {
        long now = System.nanoTime();
        Reservation r = new Reservation(what, share, now + unwrittenTimeout.toNanos(), now + writeTimeout.toNanos());
        open.add(r);
        return r;
    }

    /** The budget. */
    public long capacity() {
        return capacity;
    }

    /** The anonymous share of the budget. */
    public long anonymousCapacity() {
        return anonymousCapacity;
    }

    /** Bytes reserved by open anonymous reservations (also in {@link #reservedBytes}). */
    public long anonymousReservedBytes() {
        return anonymousReserved.get();
    }

    /** Bytes reserved by open reservations. */
    public long reservedBytes() {
        return reserved.get();
    }

    /** The most bytes reserved at once since the last {@link #resetPeak}. */
    public long peakBytes() {
        return peak.get();
    }

    /** Starts {@link #peakBytes} again from what is reserved now. */
    public void resetPeak() {
        peak.set(reserved.get());
    }

    /** The number of open reservations. */
    public int openCount() {
        return open.size();
    }

    public Duration writeTimeout() {
        return writeTimeout;
    }

    public Duration unwrittenTimeout() {
        return unwrittenTimeout;
    }

    public int retryAfterSeconds() {
        return retryAfterSeconds;
    }

    /** Expires every reservation past one of its deadlines; returns how many. */
    public int expireOverdue() {
        return expireOverdue(System.nanoTime());
    }

    int expireOverdue(long now) {
        int n = 0;
        for (Reservation r : open) {
            if (r.expire(now)) {
                n++;
            }
        }
        return n;
    }

    /** Takes {@code bytes} from the budget for a read if it has them, without waiting. */
    private boolean take(long bytes) {
        if (!takeUsed(bytes)) {
            return false;
        }
        long now = reserved.addAndGet(bytes);
        peak.accumulateAndGet(now, Math::max);
        return true;
    }

    /** Attempts of {@link #takeOrReclaim} that reclaim only what is missing, before it reclaims everything retained. */
    static final int RECLAIM_ATTEMPTS = 3;

    /**
     * Takes {@code bytes} from the budget for a read, asking the reclaimers for retained bytes if it must. A cache may
     * retain bytes a reclaim just freed, and other reads take bytes concurrently, so it asks again, and at last for
     * everything retained: a read is refused only when the caches hold nothing they could give up (#review of NS-7).
     * Each round asks the reclaimers in turn for what is still missing, so one cache is not emptied for bytes another
     * already gave back.
     */
    private boolean takeOrReclaim(long bytes) {
        for (int attempt = 0; ; attempt++) {
            if (take(bytes)) {
                return true;
            }
            if (reclaimers.isEmpty() || retained.get() == 0 || attempt > RECLAIM_ATTEMPTS) {
                return false;
            }
            boolean asked = false;
            for (Reclaimer r : reclaimers.values()) {
                long missing = attempt < RECLAIM_ATTEMPTS ? used.get() + bytes - capacity : Long.MAX_VALUE;
                if (missing <= 0 && asked) {
                    break;   // an earlier reclaimer freed enough
                }
                r.reclaim(Math.max(1, missing));
                asked = true;
            }
        }
    }

    /** Takes {@code bytes} from {@link #used} if the budget has them. */
    private boolean takeUsed(long bytes) {
        while (true) {
            long now = used.get();
            if (now + bytes > capacity) {
                return false;
            }
            if (used.compareAndSet(now, now + bytes)) {
                return true;
            }
        }
    }

    /** Gives {@code bytes} of a read back to the budget. */
    private void giveBack(long bytes) {
        reserved.addAndGet(-bytes);
        used.addAndGet(-bytes);
    }

    // ------------------------------------------------------------------ retained bytes (class comment)

    /** Releases retained bytes when reads need the budget: the cache that retains here. */
    @FunctionalInterface
    public interface Reclaimer {
        /**
         * Releases (through {@link #release}) at least {@code bytes} of what is retained if it can, least valuable
         * first. Called on a reading thread holding the lock of the reservation being resized: it must not open,
         * resize or close any reservation (lock order: a reservation, then the reclaimer's own lock).
         */
        void reclaim(long bytes);
    }

    /** Sets the table cache's {@link Reclaimer} ({@value #DEFAULT_RECLAIMER_ROLE}); replaces any earlier one. */
    public void setReclaimer(Reclaimer reclaimer) {
        setReclaimer(DEFAULT_RECLAIMER_ROLE, reclaimer);
    }

    /**
     * Sets the {@link Reclaimer} of the cache retaining here under {@code role}, replacing any earlier one of that role;
     * null removes it.
     */
    public void setReclaimer(String role, Reclaimer reclaimer) {
        if (reclaimer == null) {
            reclaimers.remove(role);
        } else {
            reclaimers.put(role, reclaimer);
        }
    }

    /**
     * Retains {@code bytes} of the budget for a cache entry, if the budget has them now; never waits and never reclaims.
     * The caller {@linkplain #release releases} them when the entry goes.
     */
    public boolean retain(long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("cannot retain a negative size: " + bytes);
        }
        if (!takeUsed(bytes)) {
            return false;
        }
        retained.addAndGet(bytes);
        return true;
    }

    /** Releases {@code bytes} {@linkplain #retain retained} earlier. */
    public void release(long bytes) {
        if (bytes < 0) {
            throw new IllegalArgumentException("cannot release a negative size: " + bytes);
        }
        retained.addAndGet(-bytes);
        used.addAndGet(-bytes);
    }

    /** Bytes retained by caches (not in {@link #reservedBytes}; with it, at most {@link #capacity}). */
    public long retainedBytes() {
        return retained.get();
    }

    /** Takes {@code bytes} from the anonymous share if it has them, without waiting. */
    private boolean takeAnonymous(long bytes) {
        while (true) {
            long now = anonymousReserved.get();
            if (now + bytes > anonymousCapacity) {
                return false;
            }
            if (anonymousReserved.compareAndSet(now, now + bytes)) {
                return true;
            }
        }
    }

    /** One response's share of the budget. Thread-safe: a worker sizes it, the response's end or the sweep closes it. */
    public final class Reservation implements AutoCloseable {
        private final String what;
        private final DataShare share;
        private final long startBy;
        private final long deadline;
        private long bytes;               // guarded by this
        private long mostBytes;           // guarded by this: the size debit's measure
        private boolean debited;          // guarded by this
        private boolean closed;           // guarded by this
        private boolean started;          // guarded by this
        private volatile boolean expired;
        private final List<Runnable> onExpiry = new CopyOnWriteArrayList<>();

        private Reservation(String what, DataShare share, long startBy, long deadline) {
            this.what = what;
            this.share = share;
            this.startBy = startBy;
            this.deadline = deadline;
        }

        /**
         * Grows or shrinks the reservation to {@code newBytes}. Shrinking always succeeds; growing takes the difference
         * from the budget without waiting.
         *
         * @throws ProblemException            {@code too-large}: {@code newBytes} is more than the whole budget
         * @throws ServiceUnavailableException the budget does not have the bytes now, or the reservation was closed
         *                                     (its request gave up, or a deadline passed)
         */
        public synchronized void resize(long newBytes) {
            if (newBytes < 0) {
                throw new IllegalArgumentException("a reservation cannot be negative: " + newBytes);
            }
            if (closed) {
                throw new ServiceUnavailableException("The read was abandoned. Try again later.", retryAfterSeconds, null);
            }
            long delta = newBytes - bytes;
            boolean anonymous = share.anonymous();
            if (delta > 0) {
                if (newBytes > capacity) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "Reading this result needs " + newBytes
                            + " bytes of server memory, more than the " + capacity + " the server reads with. Export the results instead.");
                }
                if (anonymous && newBytes > anonymousCapacity) {
                    throw new ProblemException(ProblemType.TOO_LARGE, "Reading this result needs " + newBytes
                            + " bytes of server memory, more than the " + anonymousCapacity + " the server reads with for "
                            + "visitors who are not signed in. Sign in to read fields this large, or export the results.");
                }
                if (anonymous && !takeAnonymous(delta)) {
                    lg.debug("field reads: {} anonymous bytes reserved of {}, refusing {} more for {}", anonymousReserved.get(),
                            anonymousCapacity, delta, what);
                    throw new ServiceUnavailableException(DataShare.ANONYMOUS_BUSY_DETAIL,
                            anonymousRetryAfterSeconds, null);
                }
                if (!takeOrReclaim(delta)) {
                    if (anonymous) {
                        anonymousReserved.addAndGet(-delta);
                    }
                    lg.debug("field reads: {} bytes reserved and {} retained of {}, refusing {} more for {}", reserved.get(),
                            retained.get(), capacity, delta, what);
                    throw new ServiceUnavailableException("The server is reading too much data now. Try again later.",
                            retryAfterSeconds, null);
                }
            } else if (delta < 0) {
                giveBack(-delta);
                if (anonymous) {
                    anonymousReserved.addAndGet(delta);
                }
            }
            bytes = newBytes;
            mostBytes = Math.max(mostBytes, newBytes);
        }

        /**
         * The budget this reservation is taken from: the anonymous share for an anonymous read, else the whole budget.
         * A reader that reserves a fraction of "the budget" (a field of unknown size, a quarter) takes it of this.
         */
        public long capacity() {
            return share.anonymous() ? anonymousCapacity : ByteReservations.this.capacity;
        }

        /** The share the reservation is taken from. */
        public DataShare share() {
            return share;
        }

        /**
         * Counts {@code bytes} toward the size debit (class comment) besides the bytes this reservation held: a read
         * whose storage work exceeds what it holds (a time series reads every selected time's block but holds only the
         * values it answers) is debited by the larger (docs/api-v2-time-series-design.md §5.2, D-20).
         */
        public synchronized void countRead(long bytes) {
            if (bytes > 0) {
                mostBytes = Math.max(mostBytes, bytes);
            }
        }

        /** Charges the size debit once (class comment); outside the lock, since the share's limiter is not ours. */
        private void debit() {
            long charged;
            synchronized (this) {
                if (debited || mostBytes == 0) {
                    return;
                }
                debited = true;
                charged = mostBytes;
            }
            try {
                share.debitReservedBytes(charged);
            } catch (RuntimeException e) {
                lg.warn("size debit of {} failed: {}", what, e.getMessage());
            }
        }

        /**
         * Marks the response's writing as started (an Arrow stream's {@code writeTo}, or a JSON body built): from now
         * only the write deadline applies. False when it had already started, or the reservation is closed: a second
         * write of the same response, or one whose memory was released, must be refused.
         */
        public boolean start() {
            synchronized (this) {
                if (closed || started) {
                    return false;
                }
                started = true;
            }
            debit();
            return true;
        }

        /** The {@code Retry-After} of a {@code 503} about this reservation. */
        public int retryAfterSeconds() {
            return retryAfterSeconds;
        }

        /** The bytes held. */
        public synchronized long bytes() {
            return bytes;
        }

        /** True once a deadline passed and the reservation was expired: the stream must stop. */
        public boolean expired() {
            return expired;
        }

        /**
         * Runs {@code hook} if the reservation expires (at once if it already has); an endpoint closes its connection.
         * A hook added while the reservation expires may run twice, so it must be idempotent.
         */
        public void onExpiry(Runnable hook) {
            onExpiry.add(hook);
            if (expired) {
                runHook(hook);
            }
        }

        /** Releases the bytes; idempotent. */
        @Override
        public void close() {
            synchronized (this) {
                if (closed) {
                    return;
                }
                closed = true;
                giveBack(bytes);
                if (share.anonymous()) {
                    anonymousReserved.addAndGet(-bytes);
                }
                bytes = 0;
            }
            open.remove(this);
            debit();
        }

        public synchronized boolean isClosed() {
            return closed;
        }

        // guarded by this: expire decides and acts under one acquisition
        private boolean overdue(long now) {
            return now - deadline >= 0 || (!started && now - startBy >= 0);
        }

        /**
         * Expires the reservation if it is overdue at {@code now}, deciding under the same lock {@link #start} takes, so
         * a response that has just started writing is judged by its write deadline, never by the unwritten one.
         */
        boolean expire(long now) {
            long held;
            boolean wasStarted;
            synchronized (this) {
                if (closed || !overdue(now)) {
                    return false;
                }
                held = bytes;
                wasStarted = started;
                expired = true;
            }
            close();
            if (wasStarted) {
                lg.warn("field read {} still held {} bytes at its write deadline ({} s); released, and its response closed",
                        what, held, writeTimeout.toSeconds());
            } else {
                lg.warn("field read {} held {} bytes for {} s without its response being written; released",
                        what, held, unwrittenTimeout.toSeconds());
            }
            for (Runnable hook : onExpiry) {
                runHook(hook);
            }
            return true;
        }

        private void runHook(Runnable hook) {
            try {
                hook.run();
            } catch (RuntimeException e) {
                lg.warn("expiry hook of {} failed: {}", what, e.getMessage());
            }
        }

        @Override
        public String toString() {
            return what;
        }
    }
}
