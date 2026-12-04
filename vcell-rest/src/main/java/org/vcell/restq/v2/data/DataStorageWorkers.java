package org.vcell.restq.v2.data;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.vcell.restq.limits.QueuedPermits;
import org.vcell.restq.v2.problems.ServiceUnavailableException;
import org.vcell.util.DataAccessException;

/**
 * The only threads that touch simulation storage in the data area (docs/api-v2-dataset-metadata-design.md §3.3, DM-9).
 *
 * <p>Simulation storage is NFS mounted hard: a thread blocked in a {@code stat} or {@code read} on a server that stopped
 * answering cannot be interrupted, and stays blocked until the server answers (seven stalls of 7 to 25 minutes on
 * 2026-11-25/26, {@code c74bd5d23f}). So storage is read only here, on a fixed number of threads that are not the
 * event loop or Quarkus' shared worker pool, and:
 * <ul>
 *   <li><b>each read waits at most {@code timeout}</b>, then the request answers {@code 503 service-unavailable} with
 *       {@code Retry-After}. The worker is <b>not</b> interrupted (an interrupt cannot unblock a hard mount, and it
 *       would close the NIO channels a cached {@code SimulationData} shares); it stays busy until storage answers;</li>
 *   <li><b>when every worker is busy</b>, a read answers {@code 503} at once. There is no waiting: a request never
 *       waits behind a stall, and stalled reads beyond the pool's size cost no thread;</li>
 *   <li><b>reads that fall through to secondary storage</b> also take one of a smaller number of secondary permits
 *       ({@link #secondary}): a stalled secondary server can hold at most that many workers, and the rest keep
 *       serving datasets on primary storage.</li>
 * </ul>
 *
 * <p><b>Bound.</b> A read first takes one of {@code workers} permits ({@link Semaphore#tryAcquire()}, never waiting),
 * then is handed to a fixed pool of as many threads with an unbounded queue. The permit is returned only when the read
 * has finished, so at most {@code workers} reads are ever submitted and unfinished, and a submitted read never finds
 * the pool full: no read is refused while a worker is idle (a {@code SynchronousQueue} could refuse one in the moment
 * between a worker finishing a task and taking the next).
 *
 * <p><b>Saturation.</b> The time since every worker became busy is tracked ({@link #saturatedFor()}); the data store
 * logs a {@code WARN} and exports it as a metric when it lasts. It is not a readiness check: readiness is about primary
 * storage only (DM-23), and a pod whose workers are all held by a secondary stall still serves primary datasets once
 * some are released.
 *
 * <p><b>The anonymous share</b> (docs/api-v2-anonymous-limits-design.md §3.3, D20-6): a read for a caller with no
 * token or an unlinked login ({@link DataShare#anonymous()}) first takes one of {@code anonymous-workers} permits, then
 * the pod-wide one, and returns both. When the share is full it answers {@code 503} at once with
 * {@code anonymous-retry-after} (5 s, {@link DataShare#ANONYMOUS_RETRY_AFTER_SECONDS}), so anonymous reads, from however many addresses, never hold more than
 * the share, and signed-in reads always keep {@code workers - anonymous-workers}. Its secondary-storage reads are taken
 * within the share, and take besides one of {@code min(anonymous-workers, secondary-workers - 1)} anonymous secondary
 * permits, so anonymous reads stalled on a slow secondary server always leave signed-in reads a secondary permit
 * (pre-merge review of #2435); none free is the same {@code 503}, {@code Retry-After: 5}.
 *
 * <p><b>Waiting for the anonymous share</b> (amended 2026-12-04, docs/api-v2-anonymous-limits-design.md §3.3, §4.2): a
 * classroom opening a result together sent 20 reads at once from one address, and the share of 4 refused 18 of them
 * at once, though each read takes about a second. So an anonymous read that finds the share full now <b>waits</b> for
 * one of its permits, first come first served, at most {@code anonymous-queue-wait} (10 s), if fewer than
 * {@code anonymous-queue-max} (50) wait already; it answers the share's {@code 503} only when the queue is full, the
 * wait passes, or its client has gone. It waits on its own request thread (a worker thread of the blocking route, never
 * the event loop: there, and on a storage worker, it never waits), before it takes a storage worker, and after the
 * endpoint's resolution has returned its database connections, so a waiting read holds neither. A permit freed by an
 * anonymous read goes straight to the first waiter. The pod-wide pool is unchanged: none free is still {@code 503} at
 * once, so signed-in reads never queue behind anonymous ones, and a read that waited and then finds the pod-wide pool
 * full gives its anonymous permit back at once (to the next waiter).
 *
 * <p>Threads are daemons, created on first use, and live for the process.
 */
public final class DataStorageWorkers implements AutoCloseable {

    private static final Logger lg = LogManager.getLogger(DataStorageWorkers.class);

    private final int size;
    private final Semaphore permits;
    private final Semaphore secondary;
    private final int secondarySize;
    private final ExecutorService pool;
    private final Duration timeout;
    private final int retryAfterSeconds;
    private final int anonymousSize;
    private final QueuedPermits anonymous;
    private final Duration anonymousWait;
    private final AtomicLong anonymousWaits = new AtomicLong();
    private final int anonymousRetryAfterSeconds;
    /** Marks this pool's threads: a read already on a storage worker never waits for the share (it holds a worker). */
    private static final ThreadLocal<Boolean> ON_WORKER = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** How often a waiting read checks that its client is still there. */
    private static final long CLIENT_CHECK_MILLIS = 100;
    private final int anonymousSecondarySize;
    private final QueuedPermits anonymousSecondary;
    /** On a worker thread: whether the read it runs now is anonymous (for {@link #onSecondary}). */
    private static final ThreadLocal<Boolean> ANONYMOUS_READ = ThreadLocal.withInitial(() -> Boolean.FALSE);
    /** On a worker thread: the lease of the anonymous read it runs now (for {@link #onSecondary}). */
    private static final ThreadLocal<AnonymousLease> CURRENT_LEASE = new ThreadLocal<>();

    /**
     * Thrown on a worker by an anonymous read that has found its dataset on secondary storage while the anonymous
     * secondary permits are taken: the worker gives up the read before touching secondary storage, and the request's
     * thread waits for a secondary permit (never on the worker), then sends the read again.
     */
    private static final class NeedsSecondaryPermit extends RuntimeException {
        NeedsSecondaryPermit() {
            super(null, null, false, false);
        }
    }
    /** {@code System.nanoTime()} when the last permit was taken, while none is free; 0 otherwise. */
    private final AtomicLong saturatedSince = new AtomicLong();

    /**
     * @param workers           the number of threads (at least 1); also the most reads in progress at once
     * @param secondaryWorkers  the most reads in progress at once that fall through to secondary storage (1 to workers)
     * @param timeout           the longest a request waits for its read
     * @param retryAfterSeconds the {@code Retry-After} of the {@code 503}
     */
    public DataStorageWorkers(int workers, int secondaryWorkers, Duration timeout, int retryAfterSeconds) {
        this(workers, secondaryWorkers, workers, timeout, retryAfterSeconds);
    }

    /**
     * @param anonymousWorkers the most anonymous reads in progress at once (1 to workers; {@code workers} is no share of
     *                         its own), {@code vcell.api.data.anonymous-workers}
     */
    public DataStorageWorkers(int workers, int secondaryWorkers, int anonymousWorkers, Duration timeout, int retryAfterSeconds) {
        this(workers, secondaryWorkers, anonymousWorkers, Duration.ZERO, 0, timeout, retryAfterSeconds);
    }

    /**
     * @param anonymousWait     the longest an anonymous read waits for the anonymous share,
     *                          {@code vcell.api.data.anonymous-queue-wait} (zero: refused at once when it is full)
     * @param anonymousQueueMax the most anonymous reads that wait at once, {@code vcell.api.data.anonymous-queue-max}
     */
    public DataStorageWorkers(int workers, int secondaryWorkers, int anonymousWorkers, Duration anonymousWait,
                              int anonymousQueueMax, Duration timeout, int retryAfterSeconds) {
        this(workers, secondaryWorkers, anonymousWorkers, 0, anonymousWait, anonymousQueueMax,
                DataShare.ANONYMOUS_RETRY_AFTER_SECONDS, timeout, retryAfterSeconds);
    }

    /**
     * Every number a setting (amended 2026-12-04: each is tunable per site, design section 4.2).
     *
     * @param anonymousSecondaryWorkers  {@code vcell.api.data.anonymous-secondary-workers}: the secondary permits anonymous
     *                                   reads may hold together; 0 for the default {@code min(anonymous-workers,
     *                                   secondary-workers - 1)}
     * @param anonymousRetryAfterSeconds {@code vcell.api.data.anonymous-retry-after}: the {@code Retry-After} of the
     *                                   anonymous share's {@code 503} (5 s)
     */
    public DataStorageWorkers(int workers, int secondaryWorkers, int anonymousWorkers, int anonymousSecondaryWorkers,
                              Duration anonymousWait, int anonymousQueueMax, int anonymousRetryAfterSeconds,
                              Duration timeout, int retryAfterSeconds) {
        if (workers < 1) {
            throw new IllegalArgumentException("vcell.api.data.workers must be at least 1: " + workers);
        }
        if (secondaryWorkers < 1 || secondaryWorkers > workers) {
            throw new IllegalArgumentException("vcell.api.data.secondary-workers must be 1 to vcell.api.data.workers ("
                    + workers + "): " + secondaryWorkers);
        }
        if (anonymousWorkers < 1 || anonymousWorkers > workers) {
            throw new IllegalArgumentException("vcell.api.data.anonymous-workers must be 1 to vcell.api.data.workers ("
                    + workers + "): " + anonymousWorkers);
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("vcell.api.data.timeout must be positive: " + timeout);
        }
        this.size = workers;
        this.anonymousSize = anonymousWorkers;
        if (anonymousWait == null || anonymousWait.isNegative()) {
            throw new IllegalArgumentException("vcell.api.data.anonymous-queue-wait cannot be negative: " + anonymousWait);
        }
        if (anonymousQueueMax < 0) {
            throw new IllegalArgumentException("vcell.api.data.anonymous-queue-max cannot be negative: " + anonymousQueueMax);
        }
        this.anonymous = new QueuedPermits(anonymousWorkers, anonymousQueueMax);
        this.anonymousWait = anonymousWait;
        if (anonymousSecondaryWorkers < 0 || anonymousSecondaryWorkers > secondaryWorkers) {
            throw new IllegalArgumentException("vcell.api.data.anonymous-secondary-workers must be 0 (the default) to "
                    + "vcell.api.data.secondary-workers (" + secondaryWorkers + "): " + anonymousSecondaryWorkers);
        }
        this.anonymousSecondarySize = anonymousSecondaryWorkers > 0 ? anonymousSecondaryWorkers
                : anonymousWorkers >= workers ? secondaryWorkers
                : Math.max(1, Math.min(anonymousWorkers, secondaryWorkers - 1));
        this.anonymousRetryAfterSeconds = anonymousRetryAfterSeconds;
        this.anonymousSecondary = new QueuedPermits(anonymousSecondarySize, anonymousQueueMax);
        this.permits = new Semaphore(workers);
        this.secondarySize = secondaryWorkers;
        this.secondary = new Semaphore(secondaryWorkers);
        this.timeout = timeout;
        this.retryAfterSeconds = retryAfterSeconds;
        AtomicInteger n = new AtomicInteger();
        ThreadFactory threads = r -> {
            Thread t = new Thread(() -> {
                ON_WORKER.set(Boolean.TRUE);
                r.run();
            }, "vcell-data-storage-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        // permits <= threads, so the queue only ever holds a read for the moment a finished worker needs to take it
        this.pool = Executors.newFixedThreadPool(workers, threads);
    }

    /**
     * Runs {@code read} on a storage worker and waits for it at most the timeout.
     *
     * @param what a short description for the log, such as {@code "dataset info SimID_123_0_"}; never sent to a client
     * @throws ServiceUnavailableException every worker is busy, or the read did not finish in time
     * @throws DataAccessException         the read failed with a checked exception (wrapped unless it is one)
     */
    public <T> T call(String what, Callable<T> read) throws DataAccessException {
        return call(false, null, what, read);
    }

    /**
     * {@link #call(String, Callable)} for a read of {@code share}: an anonymous one also takes a permit of the anonymous
     * share first (class comment).
     *
     * @throws ServiceUnavailableException also when the anonymous share is full ({@code Retry-After} 5 s)
     */
    public <T> T call(DataShare share, String what, Callable<T> read) throws DataAccessException {
        if (!share.anonymous()) {
            return call(false, null, what, read);
        }
        // one wait budget per request (review of #2450, item 1): a later read of the same request reuses its permits
        AnonymousLease lease = share.lease();
        boolean ownLease = lease == null;
        if (ownLease) {
            lease = new AnonymousLease();   // a read not tied to a request: the same rules, for this call
        }
        try {
            if (!lease.reuse(this)) {
                acquire(anonymous, lease, share, what, "an anonymous worker");
                if (!lease.adopt(this)) {
                    // it holds another pool's permit (a test that swapped pools): this call gets a lease of its own
                    lease = new AnonymousLease();
                    ownLease = true;
                    lease.adopt(this);
                }
            }
            try {
                return call(true, lease, what, read);
            } catch (NeedsSecondaryPermit e) {
                return retryOnSecondary(lease, share, what, read);
            }
        } finally {
            if (ownLease) {
                lease.end();
            } else {
                lease.releaseIfEndedAndIdle();   // permits taken after the request ended, by a call that then failed
            }
        }
    }

    /**
     * The read found its dataset on secondary storage while no anonymous secondary permit was free, and gave its worker
     * back before touching secondary storage. Never holding one share while waiting for another (review of #2454, item
     * 2): the request gives its worker-share permit back, waits for a secondary permit, then takes a worker-share permit
     * again (waiting if need be), both waits within its one budget, and sends the read again. A request whose client has
     * gone is refused before it waits or takes anything. {@link NeedsSecondaryPermit} never leaves this method.
     *
     * <p>No deadlock: a request waits for a worker-share permit here only while it holds none; a request that holds one
     * never waits for a secondary permit (it gives the worker-share permit back first), and between its reads it waits
     * for nothing. So no request holding a worker-share permit waits for one held by a request that waits for it.
     */
    private <T> T retryOnSecondary(AnonymousLease lease, DataShare share, String what, Callable<T> read)
            throws DataAccessException {
        lease.releaseWorkerPermit(this);
        if (share.clientGone()) {
            throw anonymousShareFull();
        }
        if (!lease.holdsSecondary(this)) {
            acquire(anonymousSecondary, lease, share, what, "an anonymous secondary-storage permit");
            if (!lease.adoptSecondary(this)) {
                anonymousSecondary.release();
                throw anonymousShareFull();
            }
        }
        if (share.clientGone()) {
            throw anonymousShareFull();   // the secondary permit stays with the lease, given back at the request's end
        }
        if (!lease.reuse(this)) {
            acquire(anonymous, lease, share, what, "an anonymous worker");
            if (!lease.adopt(this)) {
                anonymous.release();   // the lease holds another pool's permit (a test that swapped pools)
                throw anonymousShareFull();
            }
        }
        try {
            return call(true, lease, what, read);
        } catch (NeedsSecondaryPermit again) {
            throw anonymousShareFull();   // it lost its secondary permit (cannot happen while it reads): never a 500
        }
    }

    /** Gives an anonymous secondary permit back (the next waiter gets it); called by an {@link AnonymousLease}. */
    void releaseAnonymousSecondaryPermit() {
        anonymousSecondary.release();
    }

    /** Gives an anonymous permit back to the share (the next waiter gets it); called by an {@link AnonymousLease}. */
    void releaseAnonymousPermit() {
        anonymous.release();
    }

    /** A read's anonymous permit is done with: its lease's, or its own. */
    private void anonymousReadDone(AnonymousLease lease) {
        lease.readDone();
    }

    /**
     * Takes a permit of {@code permits} (the anonymous worker share, or its secondary-storage share), waiting for one,
     * first come first served, within the request's one wait budget ({@link AnonymousLease#remainingWait}), or answers
     * the share's {@code 503}. Waits only on a thread that may block and holds no worker: never on the event loop, never
     * on a storage worker.
     */
    private void acquire(QueuedPermits permits, AnonymousLease lease, DataShare share, String what, String permit) {
        boolean mayWait = !anonymousWait.isZero() && !ON_WORKER.get() && !io.vertx.core.Context.isOnEventLoopThread();
        QueuedPermits.Ticket ticket = permits.acquire(mayWait);
        if (ticket.state() == QueuedPermits.State.REFUSED) {
            lg.debug("simulation storage: no {} free ({} held, {} waiting), refusing {}", permit, permits.inUse(),
                    permits.waiting(), what);
            throw anonymousShareFull();
        }
        if (!ticket.queued()) {
            return;
        }
        anonymousWaits.incrementAndGet();
        // every wait of a request draws on one budget of anonymous-queue-wait, from its first wait
        long deadline = System.nanoTime() + lease.remainingWait(anonymousWait);
        try {
            while (true) {
                long left = deadline - System.nanoTime();
                if (left <= 0) {
                    break;
                }
                try {
                    if (Boolean.TRUE.equals(ticket.outcome().get(Math.min(left, TimeUnit.MILLISECONDS.toNanos(CLIENT_CHECK_MILLIS)),
                            TimeUnit.NANOSECONDS))) {
                        return;
                    }
                    break;   // left the queue: leaveOrHold below says it holds nothing
                } catch (TimeoutException e) {
                    if (share.clientGone()) {
                        lg.debug("simulation storage: the client of {} left while it waited for {}", what, permit);
                        break;
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());   // the outcome is only ever completed normally
        }
        if (ticket.leaveOrHold()) {
            return;   // granted, at the last moment: it holds the permit
        }
        lg.debug("simulation storage: no {} within the request's {} ms, refusing {}", permit, anonymousWait.toMillis(), what);
        throw anonymousShareFull();
    }

    private ServiceUnavailableException anonymousShareFull() {
        return new ServiceUnavailableException(DataShare.ANONYMOUS_BUSY_DETAIL, anonymousRetryAfterSeconds, null);
    }

    /**
     * The anonymous permit has been taken already ({@link #acquire}, or held by {@code lease}) when
     * {@code anonymousRead}; it is given back through {@code lease} when there is one.
     */
    private <T> T call(boolean anonymousRead, AnonymousLease lease, String what, Callable<T> read) throws DataAccessException {
        if (!permits.tryAcquire()) {
            if (anonymousRead) {
                anonymousReadDone(lease);
            }
            saturatedSince.compareAndSet(0, System.nanoTime());
            lg.debug("simulation storage: all {} workers busy, refusing {}", size, what);
            throw new ServiceUnavailableException("Simulation storage is busy. Try again later.", retryAfterSeconds, null);
        }
        if (permits.availablePermits() == 0) {
            saturatedSince.compareAndSet(0, System.nanoTime());
        } else {
            saturatedSince.set(0);   // approximate by design: a metric, not a decision
        }
        Future<T> future;
        try {
            future = pool.submit(() -> {
                ANONYMOUS_READ.set(anonymousRead);
                CURRENT_LEASE.set(lease);
                try {
                    return read.call();
                } finally {
                    ANONYMOUS_READ.set(Boolean.FALSE);
                    CURRENT_LEASE.remove();
                    permits.release();
                    if (anonymousRead) {
                        anonymousReadDone(lease);
                    }
                    saturatedSince.set(0);
                }
            });
        } catch (RuntimeException e) {
            permits.release();   // the pool was shut down
            if (anonymousRead) {
                anonymousReadDone(lease);
            }
            throw e;
        }
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            // not interrupted: the worker stays blocked until storage answers (class comment)
            future.cancel(false);
            lg.warn("simulation storage did not answer within {} ms for {}; its worker stays busy until it does",
                    timeout.toMillis(), what);
            throw new ServiceUnavailableException("Simulation storage did not answer in time. Try again later.", retryAfterSeconds, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ServiceUnavailableException("The read of simulation storage was interrupted. Try again later.", retryAfterSeconds, e);
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            if (cause instanceof DataAccessException dae) {
                throw dae;
            }
            throw new DataAccessException("simulation storage read failed: " + cause.getMessage(), cause);
        }
    }

    /**
     * Runs {@code read}, already on a worker, holding a secondary permit: called by a read that has found its dataset is
     * not on primary storage, so falls through to secondary storage.
     *
     * @throws ServiceUnavailableException every secondary permit is taken (secondary storage is slow or stalled)
     */
    public <T> T onSecondary(String what, Callable<T> read) throws Exception {
        boolean anonymousRead = ANONYMOUS_READ.get();
        AnonymousLease lease = CURRENT_LEASE.get();
        boolean ownPermit = false;
        if (anonymousRead && (lease == null || !lease.holdsSecondary(this))) {
            // never waits here, on a worker: a free permit (with nobody waiting) is taken at once, else the request's
            // thread waits for one (NeedsSecondaryPermit), or, with no wait configured, it is refused as before
            QueuedPermits.Ticket ticket = anonymousSecondary.acquire(false);
            if (ticket.state() == QueuedPermits.State.GRANTED) {
                if (lease == null || !lease.adoptSecondary(this)) {
                    ownPermit = true;   // given back below, when this read ends
                }
            } else if (lease != null && !anonymousWait.isZero()) {
                throw new NeedsSecondaryPermit();
            } else {
                lg.debug("secondary simulation storage: {} anonymous reads in progress, refusing {}", anonymousSecondarySize, what);
                throw anonymousShareFull();
            }
        }
        try {
            if (!secondary.tryAcquire()) {
                lg.debug("secondary simulation storage: {} reads in progress, refusing {}", secondarySize, what);
                throw new ServiceUnavailableException("Secondary simulation storage is busy. Try again later.", retryAfterSeconds, null);
            }
            try {
                return read.call();
            } finally {
                secondary.release();
            }
        } finally {
            if (ownPermit) {
                anonymousSecondary.release();
            }
        }
    }

    /** The number of workers. */
    public int size() {
        return size;
    }

    /** The number of reads in progress, stalled ones included. */
    public int busy() {
        return size - permits.availablePermits();
    }

    /** The anonymous share of the workers ({@code vcell.api.data.anonymous-workers}). */
    public int anonymousSize() {
        return anonymousSize;
    }

    /**
     * The secondary permits anonymous reads may hold together: {@code min(anonymous-workers, secondary-workers - 1)}
     * with a share of their own, so signed-in reads always keep one; {@code secondary-workers} without.
     */
    public int anonymousSecondarySize() {
        return anonymousSecondarySize;
    }

    /** The number of anonymous reads in progress, stalled ones included. */
    public int anonymousBusy() {
        return anonymous.inUse();
    }

    /** How many anonymous reads have had to wait for the anonymous share, since the pool was made. */
    public long anonymousWaits() {
        return anonymousWaits.get();
    }

    /** The number of anonymous reads waiting for the anonymous secondary-storage share now. */
    public int anonymousSecondaryWaiting() {
        return anonymousSecondary.waiting();
    }

    /** The anonymous secondary-storage permits held now. */
    public int anonymousSecondaryBusy() {
        return anonymousSecondary.inUse();
    }

    /** The number of anonymous reads waiting for the anonymous share now. */
    public int anonymousWaiting() {
        return anonymous.waiting();
    }

    /** {@code vcell.api.data.anonymous-queue-wait}. */
    public Duration anonymousWait() {
        return anonymousWait;
    }

    /** The number of reads in progress on secondary storage, stalled ones included. */
    public int busyOnSecondary() {
        return secondarySize - secondary.availablePermits();
    }

    /** How long every worker has been busy without a break; zero when one is free. */
    public Duration saturatedFor() {
        long since = saturatedSince.get();
        return since == 0 || permits.availablePermits() > 0 ? Duration.ZERO : Duration.ofNanos(System.nanoTime() - since);
    }

    public Duration timeout() {
        return timeout;
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
