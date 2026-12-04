package org.vcell.restq.health;

import java.sql.Connection;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * The database readiness probe behind {@link DatabaseReadinessCheck}: validate a connection of its own with
 * {@link Connection#isValid(int)}, on one dedicated thread, and answer within {@code timeout} whatever the database
 * does.
 *
 * <p><b>It never touches the request pool.</b> A probe that borrowed a pooled connection would wait whenever requests
 * hold every connection (up to the pool's acquisition timeout, 20 s on prod), and report DOWN at the bound: under load
 * every replica would go unready at once, and a slowdown would become an outage of {@code /api/v0}, {@code /api/v1}
 * and {@code /api/v2}. So the probe keeps <b>one connection</b>, opened outside the pool with the pool's own driver,
 * URL and credentials ({@link Connections#open()}), validates it on every check, and opens a new one when it is not
 * valid. An exhausted pool is UP, because the database answers; a database that refuses or does not answer is DOWN
 * within the bound. It costs one database session per pod. The other side of that choice: this check stays UP while
 * the pod's pool is exhausted or leaking, or holds stale connections after a database failover; those show only in
 * the data source's metrics.
 *
 * <p>While the previous probe is still blocked, a check answers DOWN at once <b>without starting another probe</b>, so a
 * hung database holds exactly one thread and at most one connection attempt however often the probe runs (the same
 * rule as the storage check, {@code org.vcell.restq.v2.data.StorageReadiness}). The attempt itself is bounded by the
 * connection's own driver timeouts ({@link Connections#open()}), so once the database answers again the next probe
 * runs. A connection found bad is discarded with {@link Connection#abort}, which does not wait on the network as a
 * {@code close} (logoff) could.
 */
final class DatabaseReadiness implements AutoCloseable {

    /**
     * Where the probe gets its connection: a new one, outside the request pool, which the probe discards. Its connect,
     * logon and reads must time out on their own (driver timeouts), or a database that accepts TCP and never answers
     * holds the probe for as long as TCP keeps the socket.
     */
    interface Connections {
        Connection open() throws Exception;
    }

    /** The answer of one check: UP, or DOWN with a reason for the health response. */
    record Result(boolean up, String reason) {
        static Result ok() {
            return new Result(true, null);
        }

        static Result failed(String reason) {
            return new Result(false, reason);
        }
    }

    private final Connections connections;
    private final Duration timeout;
    private final ExecutorService prober = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "vcell-database-readiness");
        t.setDaemon(true);
        return t;
    });
    private Future<Result> inFlight;

    /** Guards {@link #held} and {@link #closed}, so a probe never keeps a connection after {@link #close()}. */
    private final Object lock = new Object();

    /** The probe's own connection, outside the pool. */
    private Connection held;

    private boolean closed;

    /**
     * @param connections opens a connection to the database the application uses, outside its pool
     * @param timeout     the longest a check waits; also the {@code isValid} timeout (whole seconds, at least 1)
     */
    DatabaseReadiness(Connections connections, Duration timeout) {
        this.connections = connections;
        this.timeout = timeout;
    }

    /** One readiness check; returns within the timeout. */
    synchronized Result check() {
        if (inFlight != null && !inFlight.isDone()) {
            return Result.failed("the previous database probe has not answered yet");
        }
        inFlight = prober.submit(this::probe);
        try {
            return inFlight.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return Result.failed("the database did not answer within " + timeout.toMillis() + " ms");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Result.failed("interrupted");
        } catch (ExecutionException e) {
            return Result.failed(String.valueOf(e.getCause()));
        }
    }

    /**
     * Discards the probe's connection, so the next check opens a new one. For tests that replace the data source
     * between checks.
     */
    void dropConnection() {
        Connection c;
        synchronized (lock) {
            c = held;
            held = null;
        }
        discard(c);
    }

    /** On the prober thread: the held connection is valid, or a new one is opened and is valid. */
    private Result probe() {
        Connection c;
        synchronized (lock) {
            if (closed) {
                return Result.failed("closed");
            }
            c = held;
        }
        if (c != null) {
            if (isValid(c)) {
                return Result.ok();
            }
            synchronized (lock) {
                if (held == c) {
                    held = null;
                }
            }
            discard(c);
        }
        Connection opened;
        try {
            opened = connections.open();
        } catch (Exception e) {
            return Result.failed(e.getClass().getSimpleName());
        }
        boolean kept = false;
        try {
            if (!isValid(opened)) {
                return Result.failed("connection not valid");
            }
            synchronized (lock) {
                if (closed) {
                    return Result.failed("closed");
                }
                held = opened;
                kept = true;
            }
            return Result.ok();
        } finally {
            if (!kept) {
                discard(opened);
            }
        }
    }

    /** Whether the connection answers within the timeout; anything it throws counts as not valid. */
    private boolean isValid(Connection c) {
        try {
            return c.isValid((int) Math.max(1, timeout.toSeconds()));
        } catch (Exception e) {
            return false;
        }
    }

    /** Drops a connection without waiting on the network: abort, not close (which may attempt a logoff). */
    private static void discard(Connection c) {
        if (c == null) {
            return;
        }
        try {
            c.abort(Runnable::run);
        } catch (Exception ignored) {
            // a broken connection may fail to abort; it is dropped either way
        }
    }

    @Override
    public void close() {
        Connection c;
        synchronized (lock) {
            closed = true;
            c = held;
            held = null;
        }
        prober.shutdownNow();
        discard(c);
    }
}
