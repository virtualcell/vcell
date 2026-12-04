package org.vcell.restq.health;

import java.sql.Connection;
import java.sql.SQLException;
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
 * within the bound. It costs one database session per pod.
 *
 * <p>While the previous probe is still blocked, a check answers DOWN at once <b>without starting another probe</b>, so a
 * hung database holds exactly one thread and at most one connection attempt however often the probe runs (the same
 * rule as the storage check, {@code org.vcell.restq.v2.data.StorageReadiness}).
 */
final class DatabaseReadiness implements AutoCloseable {

    /** Where the probe gets its connection: a new one, outside the request pool, which the probe closes. */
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

    /** The probe's own connection, outside the pool; used on the prober thread, closed by {@link #close()}. */
    private volatile Connection held;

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
     * Closes the probe's connection, so the next check opens a new one. For tests that replace the data source
     * between checks.
     */
    void dropConnection() {
        Connection c = held;
        held = null;
        if (c != null) {
            closeQuietly(c);
        }
    }

    /** On the prober thread: the held connection is valid, or a new one is opened and is valid. */
    private Result probe() {
        Connection c = held;
        if (c != null) {
            if (isValid(c)) {
                return Result.ok();
            }
            held = null;
            closeQuietly(c);
        }
        Connection opened;
        try {
            opened = connections.open();
        } catch (Exception e) {
            return Result.failed(e.getClass().getSimpleName());
        }
        if (isValid(opened)) {
            held = opened;
            return Result.ok();
        }
        closeQuietly(opened);
        return Result.failed("connection not valid");
    }

    private boolean isValid(Connection c) {
        try {
            return c.isValid((int) Math.max(1, timeout.toSeconds()));
        } catch (SQLException e) {
            return false;
        }
    }

    private static void closeQuietly(Connection c) {
        try {
            c.close();
        } catch (Exception ignored) {
            // a broken connection may fail to close; it is dropped either way
        }
    }

    @Override
    public void close() {
        prober.shutdownNow();
        dropConnection();
    }
}
