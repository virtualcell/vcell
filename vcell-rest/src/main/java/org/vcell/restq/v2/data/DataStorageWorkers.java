package org.vcell.restq.v2.data;

import java.time.Duration;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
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
 *   <li><b>when every worker is busy</b>, a read answers {@code 503} at once. There is no queue: a request never waits
 *       behind a stall, and stalled reads beyond the pool's size cost no thread.</li>
 * </ul>
 * Threads are daemons, created on first use, and live for the process.
 */
public final class DataStorageWorkers implements AutoCloseable {

    private static final Logger lg = LogManager.getLogger(DataStorageWorkers.class);

    private final ThreadPoolExecutor pool;
    private final Duration timeout;
    private final int retryAfterSeconds;

    /**
     * @param workers           the number of threads (at least 1); also the most reads in progress at once
     * @param timeout           the longest a request waits for its read
     * @param retryAfterSeconds the {@code Retry-After} of the {@code 503}
     */
    public DataStorageWorkers(int workers, Duration timeout, int retryAfterSeconds) {
        if (workers < 1) {
            throw new IllegalArgumentException("vcell.api.data.workers must be at least 1: " + workers);
        }
        if (timeout.isNegative() || timeout.isZero()) {
            throw new IllegalArgumentException("vcell.api.data.timeout must be positive: " + timeout);
        }
        this.timeout = timeout;
        this.retryAfterSeconds = retryAfterSeconds;
        AtomicInteger n = new AtomicInteger();
        ThreadFactory threads = r -> {
            Thread t = new Thread(r, "vcell-data-storage-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
        // core = max and a SynchronousQueue: a task is handed to an idle worker or to a new one up to the bound, and is
        // otherwise rejected (AbortPolicy), never queued
        this.pool = new ThreadPoolExecutor(workers, workers, 0L, TimeUnit.MILLISECONDS, new SynchronousQueue<>(), threads,
                new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * Runs {@code read} on a storage worker and waits for it at most the timeout.
     *
     * @param what a short description for the log, such as {@code "dataset info SimID_123_0_"}; never sent to a client
     * @throws ServiceUnavailableException every worker is busy, or the read did not finish in time
     * @throws DataAccessException         the read failed with a checked exception (wrapped unless it is one)
     */
    public <T> T call(String what, Callable<T> read) throws DataAccessException {
        Future<T> future;
        try {
            future = pool.submit(read);
        } catch (RejectedExecutionException e) {
            lg.warn("simulation storage: all {} workers busy, refusing {}", pool.getMaximumPoolSize(), what);
            throw new ServiceUnavailableException("Simulation storage is busy. Try again later.", retryAfterSeconds, e);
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

    /** The number of workers. */
    public int size() {
        return pool.getMaximumPoolSize();
    }

    /** The number of threads created so far (never more than {@link #size()}). */
    public int threads() {
        return pool.getPoolSize();
    }

    /** The number of workers running a read now, a stalled one included. */
    public int busy() {
        return pool.getActiveCount();
    }

    public Duration timeout() {
        return timeout;
    }

    @Override
    public void close() {
        pool.shutdownNow();
    }
}
