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
 * The database readiness probe behind {@link DatabaseReadinessCheck}: take a connection from the pool, ask it
 * {@link Connection#isValid(int)}, return it, all on one dedicated thread, and answer within {@code timeout} whatever
 * the database does. Taking a connection can block for the pool's acquisition timeout (20 s on prod) when the database
 * hangs or the pool is exhausted, longer than a Kubernetes probe waits (vcell-fluxcd: 3 s).
 *
 * <p>While the previous probe is still blocked, a check answers DOWN at once <b>without starting another probe</b>, so a
 * hung database holds exactly one thread however often the probe runs (the same rule as the storage check,
 * {@code org.vcell.restq.v2.data.StorageReadiness}).
 */
final class DatabaseReadiness implements AutoCloseable {

    /** Where the probe gets its connection and where it gives it back. */
    interface Connections {
        Connection get() throws Exception;

        void release(Connection connection) throws Exception;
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

    /**
     * @param connections the pool the application uses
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

    private Result probe() {
        Connection connection = null;
        try {
            connection = connections.get();
            int validSeconds = (int) Math.max(1, timeout.toSeconds());
            return connection.isValid(validSeconds) ? Result.ok() : Result.failed("connection not valid");
        } catch (Exception e) {
            return Result.failed(e.getClass().getSimpleName());
        } finally {
            if (connection != null) {
                try {
                    connections.release(connection);
                } catch (Exception ignored) {
                    // the pool discards a broken connection
                }
            }
        }
    }

    @Override
    public void close() {
        prober.shutdownNow();
    }
}
